"""固定 FP32 host / NPU 分支合同及宿主数学验证；没有运行失败后的后端选择。"""

from __future__ import annotations

from pathlib import Path

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from block_reference import AnimaBlockReference
from neuron_graph import Graph, lower_block, quantize_linear_layers, write_tensor_storage


COMPONENTS = ("self_attn", "cross_attn", "mlp")


class HybridBlockPlan:
    def __init__(self, module: AnimaBlockReference, inputs: tuple) -> None:
        self.module = module
        complete = lower_block(module, inputs)
        self.graphs: dict[str, Graph] = {}

        def operand(name: str) -> int:
            matches = [record["id"] for record in complete.operands if record["name"] == name]
            if len(matches) != 1:
                raise ContractError(f"hybrid boundary missing or ambiguous: {name}")
            return matches[0]

        for component in COMPONENTS:
            boundaries = [operand(component + ".shifted:0")]
            if component == "self_attn":
                boundaries += [operand("cosine"), operand("sine")]
            elif component == "cross_attn":
                boundaries += [operand("context")]
            final = "mlp.layer2.restore:0" if component == "mlp" else component + ".output_proj.restore:0"
            self.graphs[component] = complete.subgraph(boundaries, operand(final))

    def evaluate(self, inputs: tuple, ranges: dict | None = None, statistics: dict | None = None,
                 boundary_fixtures: dict | None = None) -> torch.Tensor:
        if len(inputs) != 6 or any(value.dtype != torch.float32 or not bool(torch.isfinite(value).all()) for value in inputs):
            raise ContractError("hybrid host inputs must be six finite FP32 tensors")
        image, embedding, context, adaln, cosine, sine = inputs
        for component, graph in self.graphs.items():
            shift, scale, gate = self.module.modulation(embedding, adaln, component)
            # 残差、norm、调制和 gate 累加不进入允许 FP16 relaxation 的 NPU 图。
            value = F.layer_norm(image, (self.module.dimension,), eps=1e-6) * (1 + scale) + shift
            values = (value, cosine, sine) if component == "self_attn" else ((value, context) if component == "cross_attn" else (value,))
            branch_ranges = {} if ranges is not None else None
            branch_statistics = [] if statistics is not None else None
            result = graph.evaluate(values, branch_ranges, branch_statistics)
            image = image + gate * result
            if not bool(torch.isfinite(image).all()):
                raise ContractError(f"non-finite FP32 hybrid residual: {component}")
            if ranges is not None:
                ranges[component] = branch_ranges
            if statistics is not None:
                statistics[component] = branch_statistics
            if boundary_fixtures is not None:
                boundary_fixtures[component] = {"inputs": values, "output": result, "gate": gate, "residual": image}
        return image

    def quantize(self, ranges: dict, headroom: float = 1.1) -> dict:
        if set(ranges) != set(COMPONENTS):
            raise ContractError("hybrid quantization requires all explicit branch ranges")
        return {name: quantize_linear_layers(graph, ranges[name], headroom) for name, graph in self.graphs.items()}

    def boundary_report(self) -> dict:
        result = {}
        for name, graph in self.graphs.items():
            records = [graph.operands[index] for index in graph.inputs + graph.outputs]
            result[name] = {"inputs": [graph.operands[index]["name"] for index in graph.inputs],
                            "output": graph.operands[graph.outputs[0]]["name"],
                            "fp32_io_bytes_without_buffer_reuse": sum(4 * torch.Size(record["shape"]).numel() for record in records),
                            "operation_count": len(graph.operations),
                            "linear_count": sum(operation["code"] == 9 for operation in graph.operations)}
        return {"host_precision": "FP32", "host_components": ["AdaLN modulation", "LayerNorm", "gate multiply", "residual add"],
                "npu_calls_per_block": 3, "branches": result,
                "io_estimate_is_measured_copy_or_DMA_bytes": False,
                "limits": ["FP32 API boundaries; allocation reuse and copies require device measurement.",
                           "Host graph replay is not device execution or bit-exact NPU simulation."]}

    def write_host_weights(self, path: Path) -> list[dict]:
        records = []
        with path.open("xb") as stream:
            for component in COMPONENTS:
                for layer in (1, 2):
                    name = f"adaln_modulation_{component}.{layer}.weight"
                    tensor = self.module.weight(name)
                    if tensor.dtype != torch.float32 or not bool(torch.isfinite(tensor).all()):
                        raise ContractError("host modulation weights must remain finite FP32")
                    stream.write(bytes((-stream.tell()) % 8))
                    offset = stream.tell()
                    write_tensor_storage(stream, tensor)
                    records.append({"name": name, "dtype": "FP32", "shape": list(tensor.shape),
                                    "offset": offset, "bytes": stream.tell() - offset})
        return records
