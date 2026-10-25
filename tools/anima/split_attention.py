"""独立的五分支实验：Q/K RMSNorm 与 RoPE 留在 FP32 host，不改写三分支制品。"""

from __future__ import annotations

from pathlib import Path

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from block_reference import AnimaBlockReference, rotate_split_half
from hybrid_block import COMPONENTS, HybridBlockPlan
from neuron_graph import Tensor, lower_block, quantize_linear_layers, write_tensor_storage


PROFILE = "fp32_host_qk_v1"
BRANCHES = ("self_attn.pre", "self_attn.post", "cross_attn.pre", "cross_attn.post", "mlp")


class SplitAttentionBlockPlan(HybridBlockPlan):
    def __init__(self, module: AnimaBlockReference, inputs: tuple) -> None:
        self.module = module
        complete = lower_block(module, inputs)
        self.graphs = {}

        def operand(name: str) -> int:
            matches = [row["id"] for row in complete.operands if row["name"] == name]
            if len(matches) != 1:
                raise ContractError(f"split attention boundary missing or ambiguous: {name}")
            return matches[0]

        for component in COMPONENTS:
            normalized = operand(component + ".shifted:0")
            if component == "mlp":
                self.graphs[component] = complete.subgraph([normalized], operand("mlp.layer2.restore:0"))
                continue
            # 当前 Graph/运行时单输出合同保持不变。显式拼接 Q、K、V，大小由各自静态形状决定。
            raw = [Tensor(index, tuple(complete.operands[index]["shape"])) for index in
                   [operand(component + "." + letter + "_proj.restore:0") for letter in ("q", "k", "v")]]
            flattened = [complete.reshape(value, (torch.Size(value.shape).numel(),), component + ".raw_" + letter)
                         for value, letter in zip(raw, ("q", "k", "v"))]
            packed = complete.op(2, flattened + [complete.scalar(0, 1)],
                                 [(sum(value.shape[0] for value in flattened),)], component + ".packed_qkv")[0]
            # 保留全部 Q/K/V 的顺序与数值；用显式三维外部边界避免 Neuron 一维
            # 大张量的 padded-size 查询返回 0。host 消费的仍是连续 FP32 字节。
            packed = complete.reshape(packed, (1, packed.shape[0] // module.dimension, module.dimension),
                                      component + ".packed_qkv_boundary")
            boundaries = [normalized] + ([operand("context")] if component == "cross_attn" else [])
            self.graphs[component + ".pre"] = complete.subgraph(boundaries, packed.index)
            # Q/K 直接接收 head-major 的 host 结果；V 仍是 token-major，图内负责 transpose。
            self.graphs[component + ".post"] = complete.subgraph(
                [operand(component + suffix) for suffix in (".q_transpose:0", ".k_transpose:0", ".v_heads:0")],
                operand(component + ".output_proj.restore:0"))
        if tuple(self.graphs) != BRANCHES:
            raise ContractError("split attention branch order changed")

    def evaluate(self, inputs: tuple, ranges: dict | None = None, statistics: dict | None = None,
                 boundary_fixtures: dict | None = None) -> torch.Tensor:
        if len(inputs) != 6 or any(value.dtype != torch.float32 or not bool(torch.isfinite(value).all()) for value in inputs):
            raise ContractError("split host inputs must be six finite FP32 tensors")
        image, embedding, context, adaln, cosine, sine = inputs

        def execute(name: str, values: tuple) -> torch.Tensor:
            observed = {} if ranges is not None else None
            clipping = [] if statistics is not None else None
            result = self.graphs[name].evaluate(values, observed, clipping)
            if ranges is not None:
                ranges[name] = observed
            if statistics is not None:
                statistics[name] = clipping
            if boundary_fixtures is not None:
                boundary_fixtures[name] = {"inputs": values, "output": result}
            return result

        for component in COMPONENTS:
            shift, scale, gate = self.module.modulation(embedding, adaln, component)
            normalized = F.layer_norm(image, (self.module.dimension,), eps=1e-6) * (1 + scale) + shift
            if component == "mlp":
                result = execute(component, (normalized,))
            else:
                values = (normalized, context) if component == "cross_attn" else (normalized,)
                packed = execute(component + ".pre", values).reshape(-1)
                batch, query_rows, dimension = normalized.shape
                key_rows = context.shape[1] if component == "cross_attn" else query_rows
                q_count, k_count = batch * query_rows * dimension, batch * key_rows * dimension
                if packed.numel() != q_count + k_count * 2:
                    raise ContractError("split QKV element count mismatch")
                heads, width = self.module.heads, self.module.head_dimension
                query = packed[:q_count].reshape(batch, query_rows, heads, width)
                key = packed[q_count:q_count + k_count].reshape(batch, key_rows, heads, width)
                value = packed[q_count + k_count:].reshape(batch, key_rows, heads, width)
                query = F.rms_norm(query, (width,), self.module.weight(component + ".q_norm.weight"), eps=1e-6)
                key = F.rms_norm(key, (width,), self.module.weight(component + ".k_norm.weight"), eps=1e-6)
                if component == "self_attn":
                    query, key = (rotate_split_half(tensor, cosine, sine) for tensor in (query, key))
                result = execute(component + ".post", (query.transpose(1, 2), key.transpose(1, 2), value))
            image = image + gate * result
            if not bool(torch.isfinite(image).all()):
                raise ContractError(f"non-finite FP32 split residual: {component}")
        return image

    def quantize(self, ranges: dict, headroom: float = 1.1) -> dict:
        if set(ranges) != set(BRANCHES):
            raise ContractError("split quantization requires all five explicit branch ranges")
        return {name: quantize_linear_layers(graph, ranges[name], headroom) for name, graph in self.graphs.items()}

    def boundary_report(self) -> dict:
        report = super().boundary_report()
        report.update(profile=PROFILE, npu_calls_per_block=5)
        report["host_components"] += ["Q/K RMSNorm", "self-attention RoPE"]
        report["limits"].append("Additional host/NPU transfers and five driver calls require device latency measurement.")
        return report

    def write_host_weights(self, path: Path) -> list[dict]:
        records = super().write_host_weights(path)
        with path.open("ab") as stream:
            for component in ("self_attn", "cross_attn"):
                for letter in ("q", "k"):
                    name = component + "." + letter + "_norm.weight"
                    tensor = self.module.weight(name)
                    if tensor.dtype != torch.float32 or not bool(torch.isfinite(tensor).all()):
                        raise ContractError("host QK weights must remain finite FP32")
                    stream.write(bytes((-stream.tell()) % 8))
                    offset = stream.tell()
                    write_tensor_storage(stream, tensor)
                    records.append({"name": name, "dtype": "FP32", "shape": list(tensor.shape),
                                    "offset": offset, "bytes": stream.tell() - offset})
        return records
