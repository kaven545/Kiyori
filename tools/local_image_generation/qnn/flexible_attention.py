"""可复用、无学习权重的全局query注意力研究图；尚未接入生产采样器。"""
from __future__ import annotations

import torch


class AttentionTile(torch.nn.Module):
    def forward(self, query, key, value, valid_keys):
        # 只分割query；有效query始终访问整幅图的K/V。
        # 使用真正的排除值，避免未经范围证明的-1e4在FP16下泄漏无效key。
        scores = (query * (query.shape[-1] ** -.5)) @ key.transpose(-1, -2)
        scores = torch.where(valid_keys, scores, torch.full_like(scores, -float("inf")))
        return scores.softmax(-1) @ value


class AttentionPartialTile(torch.nn.Module):
    """一个K/V批次的最大值、归一化和局部加权均值；供全局在线合并。"""
    def forward(self, query, key, value, valid_keys):
        scores = (query * (query.shape[-1] ** -.5)) @ key.transpose(-1, -2)
        scores = torch.where(valid_keys, scores, torch.full_like(scores, -float('inf')))
        maximum = scores.amax(dim=-1, keepdim=True)
        probability = scores.softmax(-1)
        # max(softmax(scores)) = 1 / sum(exp(scores-max(scores)))。
        # 真机上Exp处理被掩码的-inf得到错误的归一化和；复用已归一化的概率，
        # 避免把排除哨兵送入Exp。至少一个有效key且块长<=8192，倒数仍在half范围内。
        total = probability.amax(dim=-1, keepdim=True).reciprocal()
        # 输出归一化均值而非未归一化的加权和，避免后者在FP16下乘key数后溢出。
        mean = probability @ value
        return maximum, total, mean


def streamed_attention(query, key, value, *, query_tile=64, key_tile=4096):
    """两轴分批宿主参考，合并在FP32/FP64执行；每个query仍访问全部K/V。"""
    if (type(query_tile) is not int or query_tile < 1 or type(key_tile) is not int or
            not 1 <= key_tile <= 8192 or key.ndim != 4):
        raise ValueError('invalid streamed attention tiles')
    mask = torch.ones(1, 1, 1, key.shape[2], dtype=torch.bool, device=key.device)
    validate_inputs(query, key, value, mask)
    dtype = torch.float64 if query.dtype == torch.float64 else torch.float32
    rows, module = [], AttentionPartialTile()
    for q_start in range(0, query.shape[2], query_tile):
        q = query[:, :, q_start:q_start + query_tile]
        maximum, total, mean = None, None, None
        for k_start in range(0, key.shape[2], key_tile):
            count = min(key_tile, key.shape[2] - k_start)
            k = key[:, :, k_start:k_start + count]
            v = value[:, :, k_start:k_start + count]
            local_mask = torch.ones(1, 1, 1, count, dtype=torch.bool, device=key.device)
            local_max, local_total, local_mean = [x.to(dtype) for x in module(q, k, v, local_mask)]
            if maximum is None:
                maximum, total, mean = local_max, local_total, local_mean
            else:
                merged_max = torch.maximum(maximum, local_max)
                a = total * (maximum - merged_max).exp()
                b = local_total * (local_max - merged_max).exp()
                merged_total = a + b
                mean = mean * (a / merged_total) + local_mean * (b / merged_total)
                maximum, total = merged_max, merged_total
        rows.append(mean)
    return torch.cat(rows, dim=2).to(query.dtype)


def validate_inputs(query, key, value, valid_keys):
    if (query.ndim != 4 or key.ndim != 4 or value.shape != key.shape or
            query.shape[:2] != key.shape[:2] or query.shape[-1] != key.shape[-1] or
            not query.shape[2] or not key.shape[2] or
            valid_keys.shape != (1, 1, 1, key.shape[2]) or valid_keys.dtype != torch.bool or
            query.dtype != key.dtype or key.dtype != value.dtype or
            query.device != key.device or key.device != value.device or key.device != valid_keys.device):
        raise ValueError("invalid attention tile IO")
    if not bool(valid_keys.any()) or any(not bool(torch.isfinite(x).all()) for x in (query, key, value)):
        raise ValueError("attention requires finite inputs and at least one valid key")


def tiled_attention(query, key, value, *, query_tile=128, key_capacity=None):
    """宿主调度参考：仅执行实际query批次，key尾部补齐且严格掩码。"""
    if type(query_tile) is not int or query_tile < 1 or query.ndim != 4 or key.ndim != 4:
        raise ValueError("invalid query tile or tensor rank")
    n, capacity = key.shape[2], key_capacity if key_capacity is not None else key.shape[2]
    if type(capacity) is not int or capacity < n or n < 1:
        raise ValueError("key capacity smaller than actual keys")
    padding = capacity - n
    padded_key = torch.nn.functional.pad(key, (0, 0, 0, padding))
    padded_value = torch.nn.functional.pad(value, (0, 0, 0, padding))
    valid = (torch.arange(capacity, device=key.device) < n).reshape(1, 1, 1, capacity)
    validate_inputs(query, padded_key, padded_value, valid)
    module, outputs = AttentionTile(), []
    for start in range(0, query.shape[2], query_tile):
        count = min(query_tile, query.shape[2] - start)
        tile = torch.nn.functional.pad(query[:, :, start:start + count], (0, 0, 0, query_tile - count))
        outputs.append(module(tile, padded_key, padded_value, valid)[:, :, :count])
    return torch.cat(outputs, dim=2)
