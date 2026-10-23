"""用于 P1 的显式 Neuron 基础算子图、宿主重放与版本化实验格式。"""

from __future__ import annotations

from collections import Counter
import copy
from dataclasses import dataclass
import io
import json
import math
from pathlib import Path
import shutil
import struct
import zipfile

import torch
from torch.nn import functional as F

from anima_toolchain import ContractError
from block_reference import AnimaBlockReference


@dataclass(frozen=True)
class Tensor:
    index: int
    shape: tuple[int, ...]


def write_tensor_storage(stream, value: torch.Tensor) -> None:
    """PyTorch 写出 storage，标准库流式读取；不依赖 NumPy 或私有 storage API。"""
    buffer = io.BytesIO()
    torch.save(value.contiguous().clone(), buffer)
    buffer.seek(0)
    with zipfile.ZipFile(buffer) as archive:
        names = [name for name in archive.namelist() if name.endswith("/data/0")]
        if len(names) != 1:
            raise ContractError("unexpected internal tensor storage archive")
        with archive.open(names[0]) as source:
            shutil.copyfileobj(source, stream)


class Graph:
    def __init__(self) -> None:
        self.operands: list[dict] = []
        self.values: dict[int, object] = {}
        self.operations: list[dict] = []
        self.inputs: list[int] = []
        self.outputs: list[int] = []
        self._scalars: dict[tuple, Tensor] = {}

    def operand(self, shape: tuple, name: str, dtype: int = 3, value=None) -> Tensor:
        if len(shape) > 4 or any(type(d) is not int or d <= 0 for d in shape):
            raise ContractError(f"invalid static operand shape: {shape}")
        index = len(self.operands)
        self.operands.append({"id": index, "name": name, "type": dtype, "shape": list(shape)})
        if value is not None:
            self.values[index] = value
        return Tensor(index, tuple(shape))

    def input(self, value: torch.Tensor, name: str) -> Tensor:
        tensor = self.operand(tuple(value.shape), name)
        self.inputs.append(tensor.index)
        return tensor

    def constant(self, value: torch.Tensor, name: str) -> Tensor:
        if value.dtype != torch.float32:
            raise ContractError("P1 floating graph requires FP32 source constants")
        return self.operand(tuple(value.shape), name, value=value)

    def scalar(self, value: int | float | bool, dtype: int) -> Tensor:
        key = (dtype, value)
        if key not in self._scalars:
            self._scalars[key] = self.operand((), f"scalar_{dtype}_{value}", dtype, value)
        return self._scalars[key]

    def int_vector(self, value: tuple, name: str) -> Tensor:
        return self.operand((len(value),), name, 4, torch.tensor(value, dtype=torch.int32))

    def float_constant(self, value: float) -> Tensor:
        key = (3, value)
        if key not in self._scalars:
            self._scalars[key] = self.constant(torch.tensor([value], dtype=torch.float32), f"float_{value}")
        return self._scalars[key]

    def op(self, code: int, inputs: list[Tensor], shapes: list[tuple], name: str) -> list[Tensor]:
        outputs = [self.operand(shape, f"{name}:{i}") for i, shape in enumerate(shapes)]
        self.operations.append({"id": len(self.operations), "name": name, "code": code,
                                "inputs": [t.index for t in inputs], "outputs": [t.index for t in outputs]})
        return outputs

    def binary(self, code: int, left: Tensor, right: Tensor, name: str) -> Tensor:
        shape = tuple(torch.broadcast_shapes(left.shape, right.shape))
        return self.op(code, [left, right, self.scalar(0, 1)], [shape], name)[0]

    def unary(self, code: int, value: Tensor, name: str) -> Tensor:
        return self.op(code, [value], [value.shape], name)[0]

    def reshape(self, value: Tensor, shape: tuple, name: str) -> Tensor:
        if math.prod(shape) != math.prod(value.shape):
            raise ContractError("reshape changes the element count")
        return self.op(22, [value, self.int_vector(shape, name + ".shape")], [shape], name)[0]

    def transpose(self, value: Tensor, permutation: tuple, name: str) -> Tensor:
        if sorted(permutation) != list(range(len(value.shape))):
            raise ContractError("invalid transpose permutation")
        return self.op(37, [value, self.int_vector(permutation, name + ".permutation")],
                       [tuple(value.shape[i] for i in permutation)], name)[0]

    def split(self, value: Tensor, count: int, name: str) -> list[Tensor]:
        if value.shape[-1] % count:
            raise ContractError("split does not divide last dimension")
        shape = value.shape[:-1] + (value.shape[-1] // count,)
        return self.op(87, [value, self.scalar(len(value.shape) - 1, 1), self.scalar(count, 1)], [shape] * count, name)

    def mean_last(self, value: Tensor, name: str) -> Tensor:
        shape = value.shape[:-1] + (1,)
        return self.op(31, [value, self.int_vector((len(value.shape) - 1,), name + ".axis"), self.scalar(1, 1)], [shape], name)[0]

    def normalize(self, value: Tensor, name: str, weight: Tensor | None = None) -> Tensor:
        centered = value
        if weight is None:
            centered = self.binary(36, value, self.mean_last(value, name + ".mean"), name + ".center")
        squares = self.binary(18, centered, centered, name + ".squares")
        variance = self.mean_last(squares, name + ".variance")
        inverse = self.unary(83, self.binary(0, variance, self.float_constant(1e-6), name + ".epsilon"), name + ".rsqrt")
        result = self.binary(18, centered, inverse, name + ".normalized")
        return self.binary(18, result, weight, name + ".affine") if weight is not None else result

    def subgraph(self, inputs: list[int], output: int) -> Graph:
        """在显式边界截取依赖闭包；任何漏声明输入均失败，不能把未知依赖变成常量。"""
        if len(set(inputs)) != len(inputs) or not inputs:
            raise ContractError("subgraph requires unique explicit inputs")
        if any(type(index) is not int or not 0 <= index < len(self.operands) for index in inputs + [output]):
            raise ContractError("subgraph boundary out of bounds")
        if any(index in self.values for index in inputs):
            raise ContractError("subgraph input cannot replace a constant")
        producers = {}
        for operation in self.operations:
            for index in operation["outputs"]:
                if index in producers or index in self.values or index in self.inputs:
                    raise ContractError("graph operand has multiple producers")
                producers[index] = operation["id"]
        needed, selected, visiting = set(), set(), set()

        def visit(index: int) -> None:
            if index in visiting:
                raise ContractError("cycle in subgraph dependency")
            if index in needed:
                return
            if index in inputs or index in self.values:
                needed.add(index)
                return
            if index not in producers:
                raise ContractError(f"unbound subgraph dependency: {self.operands[index]['name']}")
            operation = self.operations[producers[index]]
            visiting.add(index)
            for source in operation["inputs"]:
                visit(source)
            visiting.remove(index)
            needed.update(operation["outputs"])
            selected.add(operation["id"])

        visit(output)
        if not set(inputs) <= needed:
            raise ContractError("subgraph declares an unused input")
        graph = Graph()
        mapping = {old: new for new, old in enumerate(sorted(needed))}
        graph.operands = [dict(copy.deepcopy(self.operands[old]), id=mapping[old]) for old in sorted(needed)]
        graph.values = {mapping[old]: value for old, value in self.values.items() if old in needed}
        graph.operations = [dict(copy.deepcopy(operation), id=index,
                                 inputs=[mapping[i] for i in operation["inputs"]],
                                 outputs=[mapping[i] for i in operation["outputs"]])
                            for index, operation in enumerate(self.operations[i] for i in sorted(selected))]
        graph.inputs = [mapping[index] for index in inputs]
        graph.outputs = [mapping[output]]
        return graph

    def evaluate(self, inputs: tuple, ranges: dict[int, float] | None = None,
                 quantization_stats: list[dict] | None = None) -> torch.Tensor:
        if len(inputs) != len(self.inputs):
            raise ContractError("graph input count mismatch")
        values = dict(self.values)
        for index, value in zip(self.inputs, inputs):
            if list(value.shape) != self.operands[index]["shape"] or value.dtype != torch.float32:
                raise ContractError("graph input shape or dtype mismatch")
            values[index] = value
            if ranges is not None:
                ranges[index] = float(value.abs().max())

        def quantize(value: torch.Tensor, scale: float, name: str) -> torch.Tensor:
            normalized = value / scale
            if quantization_stats is not None:
                quantization_stats.append({"name": name, "elements": value.numel(),
                                           "clipped": int((normalized.abs() > 32767).count_nonzero())})
            return (normalized.sign() * (normalized.abs() + 0.5).floor()).clamp(-32767, 32767).to(torch.int16)

        for operation in self.operations:
            args = [values[i] for i in operation["inputs"]]
            code = operation["code"]
            if code in (0, 18, 36):
                result = {0: torch.add, 18: torch.mul, 36: torch.sub}[code](args[0], args[1])
            elif code == 9:
                operand = self.operands[operation["inputs"][0]]
                if operand["type"] == 7:
                    weight = self.operands[operation["inputs"][1]]
                    bias = self.operands[operation["inputs"][2]]
                    # 宿主模拟只核对量化边界；浮点累加不代表设备定点累加/舍入的逐位结果。
                    result = F.linear(args[0].float() * operand["scale"],
                                      args[1].float() * torch.tensor(weight["channel_scales"])[:, None],
                                      args[2].float() * torch.tensor(bias["channel_scales"]))
                    result = quantize(result, self.operands[operation["outputs"][0]]["scale"], operation["name"] + ".output")
                else:
                    result = F.linear(args[0], args[1], args[2])
            elif code == 14:
                result = args[0].sigmoid()
            elif code == 22:
                result = args[0].reshape(tuple(args[1].tolist()))
            elif code == 25:
                result = (args[0] * args[1]).softmax(dim=args[2])
            elif code == 31:
                result = args[0].mean(dim=tuple(args[1].tolist()), keepdim=bool(args[2]))
            elif code == 37:
                result = args[0].permute(tuple(args[1].tolist()))
            elif code == 83:
                result = args[0].rsqrt()
            elif code == 87:
                result = args[0].chunk(args[2], dim=args[1])
            elif code == 2:
                result = torch.cat(args[:-1], dim=args[-1])
            elif code == 102:
                a, b = args[:2]
                result = (a.transpose(-1, -2) if args[2] else a) @ (b.transpose(-1, -2) if args[3] else b)
            elif code == 109 and args[1] in (1, 2):
                result = F.gelu(args[0], approximate="tanh" if args[1] == 1 else "none")
            elif code == 72:
                scale = self.operands[operation["outputs"][0]]["scale"]
                result = quantize(args[0], scale, operation["name"])
            elif code == 6:
                result = args[0].float() * self.operands[operation["inputs"][0]]["scale"]
            else:
                raise ContractError(f"unsupported host replay opcode: {code}")
            results = result if isinstance(result, tuple) else (result,)
            if len(results) != len(operation["outputs"]):
                raise ContractError("graph operation output count mismatch")
            for index, value in zip(operation["outputs"], results):
                if list(value.shape) != self.operands[index]["shape"] or not bool(torch.isfinite(value).all()):
                    raise ContractError(f"invalid lowered output: {operation['name']}")
                values[index] = value
                if ranges is not None:
                    ranges[index] = float(value.abs().max())
        return values[self.outputs[0]]

    def write(self, directory: Path) -> None:
        records = [dict(record, offset=0, bytes=0) for record in self.operands]
        with (directory / "constants.bin").open("xb") as stream:
            for index, value in self.values.items():
                padding = (-stream.tell()) % 8
                stream.write(bytes(padding))
                start = stream.tell()
                if isinstance(value, torch.Tensor):
                    write_tensor_storage(stream, value)
                else:
                    dtype = self.operands[index]["type"]
                    stream.write(struct.pack({0: "<f", 1: "<i", 6: "<?"}[dtype], value))
                records[index].update(offset=start, bytes=stream.tell() - start)
        with (directory / "graph.bin").open("xb") as stream:
            stream.write(b"ANIMANG2")
            stream.write(struct.pack("<4I", len(records), len(self.operations), len(self.inputs), len(self.outputs)))
            for record in records:
                stream.write(struct.pack("<iI", record["type"], len(record["shape"])))
                stream.write(struct.pack("<" + "I" * len(record["shape"]), *record["shape"]))
                stream.write(struct.pack("<QQ", record["offset"], record["bytes"]))
                scales = record.get("channel_scales", [])
                stream.write(struct.pack("<fiI", record.get("scale", 0), record.get("channel_dimension", -1), len(scales)))
                stream.write(struct.pack("<" + "f" * len(scales), *scales))
            for operation in self.operations:
                stream.write(struct.pack("<iI", operation["code"], len(operation["inputs"])))
                stream.write(struct.pack("<" + "I" * len(operation["inputs"]), *operation["inputs"]))
                stream.write(struct.pack("<I", len(operation["outputs"])))
                stream.write(struct.pack("<" + "I" * len(operation["outputs"]), *operation["outputs"]))
            stream.write(struct.pack("<" + "I" * len(self.inputs), *self.inputs))
            stream.write(struct.pack("<" + "I" * len(self.outputs), *self.outputs))
        (directory / "graph.json").write_text(json.dumps({"schema_version": 2, "precision": "Explicit operand types; FP32 operations may relax to FP16 at compile",
                                                         "operands": records, "operations": self.operations,
                                                         "inputs": self.inputs, "outputs": self.outputs}, indent=2) + "\n", encoding="utf-8", newline="\n")


def quantize_linear_layers(graph: Graph, ranges: dict[int, float], headroom: float = 1.1) -> list[dict]:
    """显式 W8A16 FC 边界；范围来自指定夹具，不能宣称为真实 prompt 校准。"""
    if not math.isfinite(headroom) or headroom < 1:
        raise ContractError("quantization headroom must be finite and >= 1")
    operations, reports = [], []
    uses = Counter(index for operation in graph.operations for index in operation["inputs"])
    float32 = lambda value: struct.unpack("<f", struct.pack("<f", value))[0]
    for operation in graph.operations:
        if operation["code"] != 9:
            operations.append(operation)
            continue
        source, weight, bias, activation = operation["inputs"]
        output, = operation["outputs"]
        if uses[weight] != 1 or uses[bias] != 1:
            raise ContractError("quantized FC requires unshared weight and bias operands")
        weights = graph.values[weight]
        if weights.dtype != torch.float32 or bool(torch.count_nonzero(graph.values[bias])):
            raise ContractError("quantized block expects FP32 weight and zero bias")
        if any(index not in ranges or not math.isfinite(ranges[index]) or ranges[index] < 0 for index in (source, output)):
            raise ContractError("missing or invalid explicit FC calibration range")
        input_scale, output_scale = [float32(max(ranges[index] * headroom / 32767, 1e-12)) for index in (source, output)]
        scales = weights.abs().amax(dim=1) / 127
        scales = torch.where(scales > 0, scales, torch.ones_like(scales))
        normalized = weights / scales[:, None]
        quantized = (normalized.sign() * (normalized.abs() + 0.5).floor()).clamp(-127, 127).to(torch.int8)
        graph.values[weight] = quantized
        graph.operands[weight].update(type=11, channel_dimension=0, channel_scales=scales.tolist())
        graph.values[bias] = torch.zeros(weights.shape[0], dtype=torch.int32)
        graph.operands[bias].update(type=9014, channel_dimension=0, channel_scales=(scales * input_scale).tolist())
        quantized_input = graph.operand(tuple(graph.operands[source]["shape"]), operation["name"] + ".input_int16", 7)
        quantized_output = graph.operand(tuple(graph.operands[output]["shape"]), operation["name"] + ".output_int16", 7)
        graph.operands[quantized_input.index]["scale"] = input_scale
        graph.operands[quantized_output.index]["scale"] = output_scale
        operations.extend([
            {"name": operation["name"] + ".quantize", "code": 72, "inputs": [source], "outputs": [quantized_input.index]},
            dict(operation, inputs=[quantized_input.index, weight, bias, activation], outputs=[quantized_output.index]),
            {"name": operation["name"] + ".dequantize", "code": 6, "inputs": [quantized_output.index], "outputs": [output]},
        ])
        signal = weights.square().sum()
        reports.append({"name": operation["name"], "input_scale": input_scale, "output_scale": output_scale,
                        "weight_relative_rmse": float(((weights - quantized.float() * scales[:, None]).square().sum()
                                                       / signal).sqrt()) if signal > 0 else 0.0})
    graph.operations = [dict(operation, id=index) for index, operation in enumerate(operations)]
    return reports


def lower_block(module: AnimaBlockReference, inputs: tuple) -> Graph:
    graph = Graph()
    image, embedding, context, adaln, cosine, sine = [graph.input(value, name) for value, name in
        zip(inputs, ("image", "embedding", "context", "adaln", "cosine", "sine"))]
    weights = {name.replace("__", "."): graph.constant(value, name) for name, value in module.named_buffers()}
    dimension, heads, head_dimension = module.dimension, module.heads, module.head_dimension

    def linear(value: Tensor, name: str) -> Tensor:
        weight = weights[name + ".weight"]
        rows, columns = weight.shape
        if value.shape[-1] != columns:
            raise ContractError(f"linear input dimension mismatch: {name}")
        flattened = graph.reshape(value, (math.prod(value.shape[:-1]), columns), name + ".flatten")
        bias = graph.constant(torch.zeros(rows), name + ".bias")
        result = graph.op(9, [flattened, weight, bias, graph.scalar(0, 1)], [(flattened.shape[0], rows)], name)[0]
        return graph.reshape(result, value.shape[:-1] + (rows,), name + ".restore")

    def modulation(name: str) -> list[Tensor]:
        silu = graph.binary(18, embedding, graph.unary(14, embedding, name + ".sigmoid"), name + ".silu")
        result = linear(linear(silu, "adaln_modulation_" + name + ".1"), "adaln_modulation_" + name + ".2")
        return graph.split(graph.binary(0, result, adaln, name + ".shared_adaln"), 3, name + ".modulation")

    def rotary(value: Tensor, name: str) -> Tensor:
        first, second = graph.split(value, 2, name + ".halves")
        left = graph.binary(36, graph.binary(18, first, cosine, name + ".first_cos"),
                            graph.binary(18, second, sine, name + ".second_sin"), name + ".left")
        right = graph.binary(0, graph.binary(18, first, sine, name + ".first_sin"),
                             graph.binary(18, second, cosine, name + ".second_cos"), name + ".right")
        return graph.op(2, [left, right, graph.scalar(3, 1)], [value.shape], name + ".concat")[0]

    def attention(value: Tensor, source: Tensor, name: str) -> Tensor:
        query, key, values = [linear(v, name + "." + projection) for v, projection in
                              ((value, "q_proj"), (source, "k_proj"), (source, "v_proj"))]
        query = graph.reshape(query, query.shape[:2] + (heads, head_dimension), name + ".q_heads")
        key = graph.reshape(key, key.shape[:2] + (heads, head_dimension), name + ".k_heads")
        values = graph.reshape(values, values.shape[:2] + (heads, head_dimension), name + ".v_heads")
        query = graph.normalize(query, name + ".q_norm", weights[name + ".q_norm.weight"])
        key = graph.normalize(key, name + ".k_norm", weights[name + ".k_norm.weight"])
        if name == "self_attn":
            query, key = rotary(query, name + ".q_rope"), rotary(key, name + ".k_rope")
        query, key, values = [graph.transpose(t, (0, 2, 1, 3), name + suffix) for t, suffix in
                              ((query, ".q_transpose"), (key, ".k_transpose"), (values, ".v_transpose"))]
        flags = [graph.scalar(False, 6), graph.scalar(True, 6)]
        scores = graph.op(102, [query, key] + flags, [query.shape[:-1] + (key.shape[-2],)], name + ".qk")[0]
        probabilities = graph.op(25, [scores, graph.scalar(head_dimension ** -0.5, 0), graph.scalar(3, 1)],
                                 [scores.shape], name + ".softmax")[0]
        attended = graph.op(102, [probabilities, values, flags[0], flags[0]], [query.shape], name + ".pv")[0]
        attended = graph.transpose(attended, (0, 2, 1, 3), name + ".output_transpose")
        attended = graph.reshape(attended, value.shape, name + ".merge_heads")
        return linear(attended, name + ".output_proj")

    for component in ("self_attn", "cross_attn", "mlp"):
        shift, scale, gate = modulation(component)
        normalized = graph.normalize(image, component + ".layer_norm")
        value = graph.binary(0, graph.binary(18, normalized,
            graph.binary(0, scale, graph.float_constant(1.0), component + ".one_plus_scale"), component + ".scaled"),
            shift, component + ".shifted")
        if component == "mlp":
            hidden = linear(value, "mlp.layer1")
            method = 1 if module.gelu_approximate == "tanh" else 2
            hidden = graph.op(109, [hidden, graph.scalar(method, 1)], [hidden.shape],
                              "mlp.gelu_" + ("tanh" if method == 1 else "erf"))[0]
            result = linear(hidden, "mlp.layer2")
        else:
            result = attention(value, value if component == "self_attn" else context, component)
        image = graph.binary(0, image, graph.binary(18, gate, result, component + ".gated"), component + ".residual")
    if image.shape[-1] != dimension:
        raise ContractError("block output dimension changed")
    graph.outputs = [image.index]
    return graph
