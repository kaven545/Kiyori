"""Harem v1 容器的有界只读解析；格式有效不代表来源可信、图兼容或 NPU 执行通过。"""

from __future__ import annotations

from dataclasses import dataclass
import math
from pathlib import Path
import struct
from typing import BinaryIO


class ContainerError(ValueError):
    pass


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ContainerError(message)


# 对应当前公开 v1 数据的存储宽度，不能作为 Neuron OperandCode 直接传给驱动。
STORAGE_BYTES = {0: 1, 1: 2, 2: 4, 3: 4, 4: 1}
MAX_FILE = 8 * 1024**3
MAX_METADATA = 16 * 1024**2


class Reader:
    def __init__(self, stream: BinaryIO, limit: int):
        self.stream = stream
        self.limit = limit

    @property
    def position(self) -> int:
        return self.stream.tell()

    def read(self, size: int) -> bytes:
        require(0 <= size <= self.limit - self.position, "HAREM_TRUNCATED_METADATA")
        result = self.stream.read(size)
        require(len(result) == size, "HAREM_TRUNCATED_METADATA")
        return result

    def unpack(self, fmt: str) -> tuple:
        return struct.unpack("<" + fmt, self.read(struct.calcsize("<" + fmt)))

    def u32(self) -> int:
        return self.unpack("I")[0]

    def count(self, maximum: int, *, allow_zero: bool = False) -> int:
        value = self.u32()
        require((0 if allow_zero else 1) <= value <= maximum, "HAREM_INVALID_COUNT")
        return value

    def header(self, magic: bytes) -> None:
        require(self.read(4) == magic, "HAREM_INVALID_MAGIC")
        require(self.u32() == 1, "HAREM_UNSUPPORTED_VERSION")


def elements(shape: tuple[int, ...]) -> int:
    require(len(shape) <= 8 and all(0 < size <= 1_000_000 for size in shape), "HAREM_INVALID_SHAPE")
    result = math.prod(shape)
    require(result <= MAX_FILE, "HAREM_SHAPE_TOO_LARGE")
    return result


def non_overlapping(ranges: list[tuple[int, int]]) -> None:
    ordered = sorted(ranges)
    require(all(left[1] <= right[0] for left, right in zip(ordered, ordered[1:])), "HAREM_OVERLAPPING_DATA")


def file_extent(path: Path, prefix_total_bytes: int | None) -> tuple[int, int]:
    physical = path.stat().st_size
    total = physical if prefix_total_bytes is None else prefix_total_bytes
    require(0 < physical <= total <= MAX_FILE, "HAREM_INVALID_FILE_SIZE")
    return physical, total


@dataclass(frozen=True)
class Operand:
    kind: int
    storage: int
    quantization: int
    shape: tuple[int, ...]
    scale: float
    zero_point: int
    channel_axis: int | None
    channel_scales: tuple[float, ...]
    offset: int
    size: int

    @property
    def bytes(self) -> int:
        return elements(self.shape) * STORAGE_BYTES[self.storage]


@dataclass(frozen=True)
class Operation:
    code: int
    inputs: tuple[int, ...]
    outputs: tuple[int, ...]


@dataclass(frozen=True)
class Npug:
    operands: tuple[Operand, ...]
    operations: tuple[Operation, ...]
    inputs: tuple[int, ...]
    outputs: tuple[int, ...]
    payload_offset: int
    total_bytes: int
    complete_file: bool


def read_npug(path: Path, *, prefix_total_bytes: int | None = None, stub_only: bool = False) -> Npug:
    """可读取完整文件或显式声明总尺寸的前缀；前缀不能证明常量内容和整文件摘要。"""
    require(not stub_only or prefix_total_bytes is None, "HAREM_STUB_PREFIX_CONFLICT")
    physical, total = file_extent(path, MAX_FILE if stub_only else prefix_total_bytes)
    with path.open("rb") as stream:
        reader = Reader(stream, min(physical, MAX_METADATA))
        reader.header(b"NPUG")
        operands = []
        for _ in range(reader.count(50_000)):
            kind, storage, quantization, rank = reader.unpack("BBBB")
            require(kind in (0, 1, 2, 3) and storage in STORAGE_BYTES and rank <= 8,
                    "HAREM_UNKNOWN_OPERAND")
            shape = reader.unpack("I" * rank)
            elements(shape)
            axis, scales, scale, zero = None, (), 0.0, 0
            if quantization == 2:
                axis = reader.u32()
                count = reader.count(16_384)
                require(axis < rank and count == shape[axis] and storage == 0, "HAREM_INVALID_CHANNEL_QUANTIZATION")
                scales = reader.unpack("f" * count)
                require(all(math.isfinite(value) and value > 0 for value in scales), "HAREM_INVALID_SCALE")
            else:
                require(quantization in (0, 1), "HAREM_UNKNOWN_QUANTIZATION")
                scale, zero = reader.unpack("fi")
                require(math.isfinite(scale), "HAREM_INVALID_SCALE")
                if quantization == 1:
                    require(storage == 1 and scale > 0 and zero == 0, "HAREM_INVALID_SYMMETRIC_QUANTIZATION")
                else:
                    require(storage in (2, 3, 4) and scale == 0 and zero == 0, "HAREM_INVALID_UNQUANTIZED_TYPE")
            offset, size = reader.unpack("QQ")
            operand = Operand(kind, storage, quantization, shape, scale, zero, axis, scales, offset, size)
            require(operand.bytes <= MAX_FILE, "HAREM_SHAPE_TOO_LARGE")
            if kind == 1:
                require(size == operand.bytes and offset <= total and size <= total - offset, "HAREM_INVALID_CONSTANT")
            else:
                require(offset == 0 and size == 0, "HAREM_UNEXPECTED_PAYLOAD")
            operands.append(operand)
        operations = []
        # 拒绝前向引用、重复写入和写入外部输入；不只验证索引落在数组中。
        available = {index for index, operand in enumerate(operands) if operand.kind in (0, 1)}
        for _ in range(reader.count(100_000)):
            code = reader.u32()
            require(code <= 65535, "HAREM_INVALID_OPERATION_CODE")
            inputs = reader.unpack("I" * reader.count(256))
            outputs = reader.unpack("I" * reader.count(256))
            require(all(index in available for index in inputs), "HAREM_UNDEFINED_INPUT")
            require(len(set(outputs)) == len(outputs) and all(index < len(operands) and index not in available
                    and operands[index].kind in (2, 3) for index in outputs), "HAREM_INVALID_OUTPUT")
            available.update(outputs)
            operations.append(Operation(code, inputs, outputs))
        inputs = reader.unpack("I" * reader.count(256))
        outputs = reader.unpack("I" * reader.count(256))
        require(len(set(inputs)) == len(inputs) and set(inputs) == {
            index for index, operand in enumerate(operands) if operand.kind == 0}, "HAREM_INPUT_IDENTITY_MISMATCH")
        require(len(set(outputs)) == len(outputs) and set(outputs) == {
            index for index, operand in enumerate(operands) if operand.kind == 3}
            and all(index in available for index in outputs), "HAREM_OUTPUT_IDENTITY_MISMATCH")
        payload_offset = reader.position
        constants = [(operand.offset, operand.offset + operand.size) for operand in operands if operand.kind == 1]
        non_overlapping(constants)
        if stub_only:
            # 官方aot/stub只有完整元数据，常量仍由另行校验的DLA持有。
            # 明确区分stub和截断下载，不能将推导的原始NPUG尺寸当作已核验的完整文件。
            require(physical == payload_offset and constants, "HAREM_STUB_EXTENT_MISMATCH")
            total = payload_offset + max(end for _, end in constants)
            require(total <= MAX_FILE, "HAREM_PAYLOAD_SIZE_MISMATCH")
        else:
            require(constants and payload_offset + max(end for _, end in constants) == total, "HAREM_PAYLOAD_SIZE_MISMATCH")
        return Npug(tuple(operands), tuple(operations), inputs, outputs, payload_offset, total, not stub_only and physical == total)


@dataclass(frozen=True)
class TextTensor:
    name: str
    shape: tuple[int, ...]
    offset: int
    size: int


@dataclass(frozen=True)
class Atxw:
    tensors: tuple[TextTensor, ...]
    payload_offset: int
    total_bytes: int
    complete_file: bool


def read_atxw(path: Path, *, prefix_total_bytes: int | None = None) -> Atxw:
    physical, total = file_extent(path, prefix_total_bytes)
    with path.open("rb") as stream:
        reader = Reader(stream, min(physical, MAX_METADATA))
        reader.header(b"ATXW")
        tensors, names = [], set()
        for _ in range(reader.count(4096)):
            length = reader.unpack("H")[0]
            require(0 < length <= 128, "HAREM_INVALID_TENSOR_NAME")
            try:
                name = reader.read(length).decode("ascii")
            except UnicodeDecodeError as error:
                raise ContainerError("HAREM_INVALID_TENSOR_NAME") from error
            require(all(character.isalnum() or character in "._" for character in name)
                    and name not in names, "HAREM_INVALID_TENSOR_NAME")
            names.add(name)
            rank = reader.unpack("B")[0]
            require(0 < rank <= 8, "HAREM_INVALID_SHAPE")
            shape = reader.unpack("I" * rank)
            size = elements(shape) * 2  # 此容器 v1 的文本 tensor 全部为 little-endian FP16。
            offset = reader.unpack("Q")[0]
            require(offset % 2 == 0 and offset <= total and size <= total - offset, "HAREM_INVALID_TENSOR_RANGE")
            tensors.append(TextTensor(name, shape, offset, size))
        payload_offset = (reader.position + 63) // 64 * 64
        padding = payload_offset - reader.position
        require(reader.read(padding) == bytes(padding),
                "HAREM_INVALID_ALIGNMENT_PADDING")
        non_overlapping([(tensor.offset, tensor.offset + tensor.size) for tensor in tensors])
        require(payload_offset + max(tensor.offset + tensor.size for tensor in tensors) == total,
                "HAREM_PAYLOAD_SIZE_MISMATCH")
        return Atxw(tuple(tensors), payload_offset, total, physical == total)


@dataclass(frozen=True)
class Modulations:
    steps: int
    dimension: int
    layers: int
    step_bytes: int


def read_amod(path: Path) -> Modulations:
    physical, _ = file_extent(path, None)
    with path.open("rb") as stream:
        reader = Reader(stream, min(physical, 20))
        reader.header(b"AMOD")
        steps, dimension, layers = reader.count(64), reader.count(4096), reader.count(64)
        step_bytes = (layers * 9 + 2) * dimension * 2
        require(physical == 20 + steps * step_bytes, "HAREM_PAYLOAD_SIZE_MISMATCH")
        return Modulations(steps, dimension, layers, step_bytes)


@dataclass(frozen=True)
class Context:
    tokens: int
    dimension: int


def read_actx(path: Path) -> Context:
    physical, _ = file_extent(path, None)
    with path.open("rb") as stream:
        reader = Reader(stream, min(physical, 16))
        reader.header(b"ACTX")
        tokens, dimension = reader.count(4096), reader.count(4096)
        require(physical == 16 + tokens * dimension * 4, "HAREM_PAYLOAD_SIZE_MISMATCH")
        while chunk := stream.read(64 * 1024):
            require(all(math.isfinite(value[0]) for value in struct.iter_unpack("<f", chunk)), "HAREM_NONFINITE_CONTEXT")
        return Context(tokens, dimension)
