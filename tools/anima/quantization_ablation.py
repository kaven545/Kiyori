"""仅用于 CPU 误差归因的消融图；不能作为 Neuron 导出配方。"""

from __future__ import annotations

import copy

import torch

from anima_toolchain import ContractError
from hybrid_block import HybridBlockPlan


EXPERIMENTS = ("w8a16", "tanh-fp32", "w8-only", "a16-only")
PRECISIONS = {"w8a16": "w8a16_host_simulation", "tanh-fp32": "fp32_tanh_ablation",
              "w8-only": "w8_only_host_simulation", "a16-only": "a16_only_host_simulation"}


def configure_ablation(plan: HybridBlockPlan, ranges: dict, headroom: float, experiment: str) -> None:
    if experiment not in EXPERIMENTS:
        raise ContractError("unknown explicit quantization experiment")
    if experiment == "tanh-fp32":
        return
    # 保存原始 FP32 描述和引用，复用唯一 W8A16 量化 owner 生成相同权重与尺度。
    # 不修改 module buffer；AdaLN 和残差在所有实验中保持同一份 FP32 数学。
    originals = {name: (copy.deepcopy(graph.operands), copy.deepcopy(graph.operations), dict(graph.values))
                 for name, graph in plan.graphs.items()} if experiment != "w8a16" else {}
    plan.quantize(ranges, headroom)
    if experiment == "w8a16":
        return
    for name, graph in plan.graphs.items():
        operands, operations, values = originals[name]
        linear = {op["name"]: op for op in operations if op["code"] == 9}
        if experiment == "w8-only":
            for operation in linear.values():
                weight = operation["inputs"][1]
                values[weight] = graph.values[weight].float() * torch.tensor(
                    graph.operands[weight]["channel_scales"])[:, None]
            graph.operands, graph.operations, graph.values = operands, operations, values
            continue
        revised = []
        for operation in graph.operations:
            if operation["code"] != 9:
                revised.append(operation)
                continue
            original = linear[operation["name"]]
            quantized_input = operation["inputs"][0]
            quantized_output, = operation["outputs"]
            # 保留相同 INT16 输入/输出 Q/DQ，FC 改回原始 FP32 权重与零 bias。
            # 新中间 operand 的类型真实反映 FP32；不把浮点常量伪装成 INT8。
            for index in original["inputs"][1:3]:
                graph.operands[index] = operands[index]
                graph.values[index] = values[index]
            restored_input = graph.operand(tuple(graph.operands[quantized_input]["shape"]),
                                           operation["name"] + ".ablation_input_fp32").index
            restored_output = graph.operand(tuple(graph.operands[quantized_output]["shape"]),
                                            operation["name"] + ".ablation_output_fp32").index
            revised.extend([
                {"name": operation["name"] + ".ablation_input_dequantize", "code": 6,
                 "inputs": [quantized_input], "outputs": [restored_input]},
                dict(original, inputs=[restored_input] + original["inputs"][1:], outputs=[restored_output]),
                {"name": operation["name"] + ".ablation_output_quantize", "code": 72,
                 "inputs": [restored_output], "outputs": [quantized_output]},
            ])
        graph.operations = [dict(operation, id=index) for index, operation in enumerate(revised)]
