"""匹配锁定Qwen/Adapter来源的固定512文本图；保留原因果/掩码与缩放残差语义。"""
from __future__ import annotations

import torch
from torch.nn import functional as F

from export_global_block import ANIMA
from block_reference import rotate_split_half
from qwen_reference import QWEN_SHAPES
from fp16_math import RESIDUAL_SCALE, stable_rms_norm


def contract(kind):
    hidden = [1, 512, 1024]
    mask = [1, 1, 1, 512]
    if kind == 'qwen':
        return {'hidden': hidden, 'valid_keys': mask}, {'out_hidden': hidden}
    if kind == 'qwen_final':
        return {'hidden': hidden}, {'source': hidden}
    if kind == 'adapter':
        return {'hidden': hidden, 'source': hidden, 'valid_source': mask, 'valid_target': mask}, {'out_hidden': hidden}
    if kind == 'adapter_final':
        return {'hidden': hidden, 'valid_target': mask}, {'context': hidden}
    raise ValueError('unknown text stage')


def selected_names(header, kind, index):
    if kind == 'qwen':
        if index is None or not 0 <= index < 28:
            raise ValueError('Qwen layer index must be in 0..27')
        return [f'model.layers.{index}.' + name for name in QWEN_SHAPES]
    if kind == 'qwen_final':
        if index is not None:
            raise ValueError('final graph has no layer index')
        return ['model.norm.weight']
    if kind == 'adapter':
        if index is None or not 0 <= index < 6:
            raise ValueError('adapter index must be in 0..5')
        prefix = f'net.llm_adapter.blocks.{index}.'
        names = [name for name in header['tensors'] if name.startswith(prefix)]
        if len(names) != 19:
            raise ValueError('locked adapter layer requires 19 tensors')
        return sorted(names)
    if kind == 'adapter_final':
        if index is not None:
            raise ValueError('final graph has no layer index')
        return ['net.llm_adapter.out_proj.weight', 'net.llm_adapter.out_proj.bias', 'net.llm_adapter.norm.weight']
    raise ValueError('unknown text stage')


class TextStage(torch.nn.Module):
    def __init__(self, weights, kind):
        super().__init__()
        self.kind = kind
        for name, value in weights.items():
            self.register_buffer(name.replace('.', '__'), value)
        if kind == 'qwen':
            angle = torch.arange(512).float()[:, None] * (1000000. ** (-torch.arange(0, 128, 2).float() / 128.))
            self.register_buffer('cosine', angle.cos().reshape(1, 1, 512, 64))
            self.register_buffer('sine', angle.sin().reshape(1, 1, 512, 64))
            self.register_buffer('causal', torch.ones(512, 512, dtype=torch.bool).tril().reshape(1, 1, 512, 512))
        if kind == 'adapter':
            angle = torch.arange(512).float()[:, None] * (10000. ** (-torch.arange(0, 64, 2).float() / 64.))
            self.register_buffer('cosine', angle.cos().reshape(1, 512, 1, 32))
            self.register_buffer('sine', angle.sin().reshape(1, 512, 1, 32))

    def weight(self, name):
        return getattr(self, name.replace('.', '__'))

    def linear(self, value, name, bias=False):
        return F.linear(value, self.weight(name + '.weight'), self.weight(name + '.bias') if bias else None)

    def norm(self, value, name, scaled=False):
        return stable_rms_norm(value, self.weight(name + '.weight'), RESIDUAL_SCALE if scaled else 1.)

    @staticmethod
    def masked_attention(query, key, value, valid, dimension):
        score = (query * (dimension ** -.5)) @ key.transpose(-1, -2)
        # 有效key由宿主保证至少一个；padding必须严格排除，不能用未经证明的有限负常数。
        score = torch.where(valid, score, torch.full_like(score, float('-inf')))
        return score.softmax(-1) @ value

    def qwen(self, hidden, valid):
        value = self.norm(hidden, 'input_layernorm', scaled=True)
        q = self.linear(value, 'self_attn.q_proj').reshape(1, 512, 16, 128).transpose(1, 2)
        k = self.linear(value, 'self_attn.k_proj').reshape(1, 512, 8, 128).transpose(1, 2)
        v = self.linear(value, 'self_attn.v_proj').reshape(1, 512, 8, 128).transpose(1, 2)
        q = rotate_split_half(self.norm(q, 'self_attn.q_norm'), self.cosine, self.sine)
        k = rotate_split_half(self.norm(k, 'self_attn.k_norm'), self.cosine, self.sine)
        # KV头各对应连续两个Q头；显式展开，不借用未注册的QNN GroupQueryAttention算子。
        k = k.repeat_interleave(2, 1)
        v = v.repeat_interleave(2, 1)
        attended = self.masked_attention(q, k, v, self.causal & (valid > .5), 128)
        attended = attended.transpose(1, 2).reshape(1, 512, 2048)
        hidden = hidden + self.linear(attended, 'self_attn.o_proj') / RESIDUAL_SCALE
        value = self.norm(hidden, 'post_attention_layernorm', scaled=True)
        return hidden + self.linear(F.silu(self.linear(value, 'mlp.gate_proj')) *
                                    self.linear(value, 'mlp.up_proj'), 'mlp.down_proj') / RESIDUAL_SCALE

    def adapter_attention(self, value, source, name, valid):
        q = self.linear(value, name + '.q_proj').reshape(1, 512, 16, 64)
        k = self.linear(source, name + '.k_proj').reshape(1, 512, 16, 64)
        v = self.linear(source, name + '.v_proj').reshape(1, 512, 16, 64).transpose(1, 2)
        q = rotate_split_half(self.norm(q, name + '.q_norm'), self.cosine, self.sine).transpose(1, 2)
        k = rotate_split_half(self.norm(k, name + '.k_norm'), self.cosine, self.sine).transpose(1, 2)
        result = self.masked_attention(q, k, v, valid > .5, 64).transpose(1, 2).reshape(1, 512, 1024)
        return self.linear(result, name + '.o_proj')

    def forward(self, hidden, *inputs):
        if self.kind == 'qwen':
            return self.qwen(hidden, *inputs)
        if self.kind == 'qwen_final':
            return self.norm(hidden, 'model.norm', scaled=True)
        if self.kind == 'adapter':
            source, valid_source, valid_target = inputs
            value = self.norm(hidden, 'norm_self_attn', scaled=True)
            hidden = hidden + self.adapter_attention(value, value, 'self_attn', valid_target) / RESIDUAL_SCALE
            value = self.norm(hidden, 'norm_cross_attn', scaled=True)
            hidden = hidden + self.adapter_attention(value, source, 'cross_attn', valid_source) / RESIDUAL_SCALE
            value = self.norm(hidden, 'norm_mlp', scaled=True)
            return hidden + self.linear(F.gelu(self.linear(value, 'mlp.0', bias=True)), 'mlp.2', bias=True) / RESIDUAL_SCALE
        # 线性投影的bias仍以原单位计算，只有输入残差在读取时恢复；不把bias错误乘128。
        # 未参与请求的query可带任意有限填充；先清除它们，不能让恢复单位时的Inf经乘零传播。
        target = inputs[0].reshape(1, 512, 1)
        value = self.linear((hidden * target) * RESIDUAL_SCALE, 'net.llm_adapter.out_proj', bias=True)
        value = self.norm(value, 'net.llm_adapter.norm')
        return value * target
