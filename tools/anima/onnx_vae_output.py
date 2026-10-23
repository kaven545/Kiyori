"""固定 VAE 单输出别名规范化；显式拒绝不符合已知导出结构的图。"""

from __future__ import annotations

from anima_toolchain import ContractError


def remove_terminal_single_concat(model) -> dict:
    """Concat(x) == x；将唯一生产者的输出名直接设为公开输出名，避免别名丢图。"""
    graph = model.graph
    if len(graph.output) != 1 or graph.output[0].name != "raw_decoded":
        raise ContractError("VAE normalization requires one raw_decoded output")
    targets = [node for node in graph.node if "raw_decoded" in node.output]
    if len(targets) != 1:
        raise ContractError("VAE output must have exactly one producer")
    terminal = targets[0]
    if (terminal.op_type != "Concat" or terminal.domain not in ("", "ai.onnx") or
            len(terminal.input) != 1 or list(terminal.output) != ["raw_decoded"] or
            len(terminal.attribute) != 1 or terminal.attribute[0].name != "axis" or
            terminal.attribute[0].i != 2):
        raise ContractError("expected fixed first-frame single-input axis=2 terminal Concat")
    internal = terminal.input[0]
    producers = [(node, index) for node in graph.node if node is not terminal
                 for index, name in enumerate(node.output) if name == internal]
    uses = sum(name == internal for node in graph.node for name in node.input)
    if (len(producers) != 1 or uses != 1 or
            any(value.name == internal for value in (*graph.input, *graph.initializer))):
        raise ContractError("terminal VAE alias must have a unique private producer and use")
    producer, index = producers[0]
    if producer.op_type != "Conv":
        raise ContractError("expected terminal VAE Conv producer")
    producer.output[index] = "raw_decoded"
    graph.node.remove(terminal)
    # value_info 可能保留内部旧名；它是可选元数据，不代表额外输出。
    for value in list(graph.value_info):
        if value.name == internal:
            graph.value_info.remove(value)
    return {"removed_op": "Concat", "axis": 2, "inputs": 1, "renamed_producer": producer.name,
            "output": "raw_decoded", "semantic_rule": "Concat(single_tensor,axis)=single_tensor"}
