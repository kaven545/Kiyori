"""公开格式的独立小夹具与坏文件；不包含上游权重或参考引擎。"""

import json
from pathlib import Path
import struct
import tempfile
import unittest

from harem_containers import ContainerError, read_actx, read_amod, read_atxw, read_npug
from inspect_harem import inspect


def u32(*values):
    return struct.pack("<" + "I" * len(values), *values)


def operand(kind, storage=1, quantization=1, shape=(2,), scale=0.5, zero=0, offset=0, size=0):
    quant = u32(0, shape[0]) + struct.pack("<" + "f" * shape[0], *([0.25] * shape[0])) if quantization == 2 else struct.pack("<fi", scale, zero)
    return bytes([kind, storage, quantization, len(shape)]) + u32(*shape) + quant + struct.pack("<QQ", offset, size)


def npug(*, operands=None, operation=None, input_ids=(0,), output_ids=(2,), payload=b"\x01\x02"):
    operands = operands if operands is not None else [operand(0), operand(1, 0, 2, size=2), operand(3)]
    operation = operation if operation is not None else u32(9, 2, 0, 1, 1, 2)
    return b"NPUG" + u32(1, len(operands)) + b"".join(operands) + u32(1) + operation + u32(len(input_ids), *input_ids, len(output_ids), *output_ids) + payload


def atxw(*, entries=(("q.norm", (2,), 0),), padding=0, payload=b"\x00\x3c\x00\xbc"):
    table = b"ATXW" + u32(1, len(entries))
    for name, shape, offset in entries:
        name = name.encode("ascii")
        table += struct.pack("<H", len(name)) + name + bytes([len(shape)]) + u32(*shape) + struct.pack("<Q", offset)
    return table + bytes([padding]) * (-len(table) % 64) + payload


class HaremContainerTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)

    def file(self, data, name="fixture.bin"):
        path = self.root / name
        path.write_bytes(data)
        return path

    def rejects(self, parser, data, code=None, **kwargs):
        with self.assertRaisesRegex(ContainerError, code or "HAREM_"):
            parser(self.file(data), **kwargs)

    def test_graph_preserves_quantization_and_does_not_treat_prefix_as_full_weights(self):
        data = npug()
        graph = read_npug(self.file(data))
        self.assertEqual((graph.inputs, graph.outputs, graph.payload_offset), ((0,), (2,), len(data) - 2))
        self.assertEqual(graph.operands[1].channel_scales, (0.25, 0.25))
        self.assertEqual(graph.operands[0].bytes, 4)
        self.assertTrue(graph.complete_file)
        prefix = read_npug(self.file(data[:-2]), prefix_total_bytes=len(data))
        self.assertFalse(prefix.complete_file)
        self.assertEqual(prefix.payload_offset, graph.payload_offset)

    def test_every_metadata_truncation_is_rejected(self):
        data = npug()
        for end in range(len(data) - 2):
            with self.subTest(end=end):
                self.rejects(read_npug, data[:end], prefix_total_bytes=len(data))

    def test_explicit_stub_requires_exact_metadata_and_never_claims_full_weights(self):
        data = npug()
        graph = read_npug(self.file(data[:-2]), stub_only=True)
        self.assertFalse(graph.complete_file)
        self.assertEqual(graph.total_bytes, len(data))
        self.rejects(read_npug, data, "STUB_EXTENT_MISMATCH", stub_only=True)
        self.rejects(read_npug, data[:-3], stub_only=True)
        self.rejects(read_npug, data[:-2], "STUB_PREFIX_CONFLICT", stub_only=True, prefix_total_bytes=len(data))

    def test_unknown_versions_and_oversized_counts_are_rejected(self):
        self.rejects(read_npug, b"NPUG" + u32(2, 3), "UNSUPPORTED_VERSION")
        self.rejects(read_npug, b"NPUG" + u32(1, 0xFFFFFFFF), "INVALID_COUNT")
        self.rejects(read_npug, b"NOPE" + u32(1, 3), "INVALID_MAGIC")

    def test_unknown_types_shapes_and_nonfinite_scales_are_rejected(self):
        for replacement in [operand(0, storage=9), operand(0, shape=(0,)), operand(0, scale=float("nan")),
                            operand(0, scale=-1), operand(0, zero=1), operand(0, quantization=3),
                            operand(0, shape=(1_000_000,) * 4)]:
            with self.subTest(replacement=replacement):
                self.rejects(read_npug, npug(operands=[replacement, operand(1, 0, 2, size=2), operand(3)]))

    def test_constant_length_range_and_unexpected_input_payload_are_rejected(self):
        for first, const in [(operand(0, size=4), operand(1, 0, 2, size=2)),
                             (operand(0), operand(1, 0, 2, size=1)),
                             (operand(0), operand(1, 0, 2, size=2, offset=2**64 - 1))]:
            self.rejects(read_npug, npug(operands=[first, const, operand(3)]))
        self.rejects(read_npug, npug() + b"trailing", "PAYLOAD_SIZE_MISMATCH")

    def test_operation_dependencies_and_external_identity_are_checked(self):
        self.rejects(read_npug, npug(operation=u32(9, 2, 0, 2, 1, 2)), "UNDEFINED_INPUT")
        self.rejects(read_npug, npug(operation=u32(9, 2, 0, 1, 1, 0)), "INVALID_OUTPUT")
        self.rejects(read_npug, npug(input_ids=(0, 0)), "INPUT_IDENTITY_MISMATCH")
        self.rejects(read_npug, npug(output_ids=(1,)), "OUTPUT_IDENTITY_MISMATCH")

    def test_overlapping_constants_and_channel_axis_are_rejected(self):
        data = npug(operands=[operand(0), operand(1, 0, 2, size=2), operand(1, 0, 2, size=2), operand(3)],
                    operation=u32(9, 3, 0, 1, 2, 1, 3), output_ids=(3,))
        self.rejects(read_npug, data, "OVERLAPPING_DATA")
        data = bytearray(npug())
        axis_offset = 12 + len(operand(0)) + 8
        data[axis_offset:axis_offset + 4] = u32(5)
        self.rejects(read_npug, data, "INVALID_CHANNEL_QUANTIZATION")

    def test_text_index_shape_alignment_and_extent(self):
        data = atxw()
        value = read_atxw(self.file(data))
        self.assertEqual(value.payload_offset, 64)
        self.assertEqual((value.tensors[0].name, value.tensors[0].size), ("q.norm", 4))
        prefix = read_atxw(self.file(data[:64]), prefix_total_bytes=len(data))
        self.assertFalse(prefix.complete_file)
        self.rejects(read_atxw, atxw(padding=1), "ALIGNMENT_PADDING")
        self.rejects(read_atxw, data + b"extra", "PAYLOAD_SIZE_MISMATCH")

    def test_text_duplicate_names_overlaps_and_overflow_are_rejected(self):
        self.rejects(read_atxw, atxw(entries=(("a", (1,), 0), ("a", (1,), 2))), "TENSOR_NAME")
        self.rejects(read_atxw, atxw(entries=(("a", (1,), 0), ("b", (1,), 0))), "OVERLAPPING_DATA")
        self.rejects(read_atxw, atxw(entries=(("a", (2,), 2**64 - 2),)), "TENSOR_RANGE")
        self.rejects(read_atxw, atxw(entries=(("../a", (2,), 0),)), "TENSOR_NAME")
        self.rejects(read_atxw, atxw(entries=(("a", (0,), 0),)), "INVALID_SHAPE")

    def test_modulation_step_layout_is_bounded(self):
        data = b"AMOD" + u32(1, 2, 4, 1) + bytes(2 * 11 * 4 * 2)
        value = read_amod(self.file(data))
        self.assertEqual((value.steps, value.dimension, value.layers, value.step_bytes), (2, 4, 1, 88))
        self.rejects(read_amod, data[:-1], "PAYLOAD_SIZE_MISMATCH")
        self.rejects(read_amod, b"AMOD" + u32(1, 2**32 - 1, 4, 1), "INVALID_COUNT")

    def test_context_requires_complete_finite_float32(self):
        data = b"ACTX" + u32(1, 1, 2) + struct.pack("<ff", 1.25, -3)
        self.assertEqual(read_actx(self.file(data)).dimension, 2)
        self.rejects(read_actx, data[:-1], "PAYLOAD_SIZE_MISMATCH")
        self.rejects(read_actx, data[:-4] + struct.pack("<f", float("inf")), "NONFINITE_CONTEXT")

    def test_manifest_matches_target_and_stub_without_claiming_dla_identity(self):
        data = npug()
        path = self.file(data)
        manifest = self.root / "manifest.json"
        metadata = {"soc": "mt6991", "runtimeMajor": 8, "graphs": {
            "graph": {"stub": len(data) - 2, "dla": 100, "sha256": "a" * 64}}}
        manifest.write_text(json.dumps(metadata), encoding="utf-8")
        report = inspect(path, manifest=manifest, graph="graph")
        self.assertFalse(report["manifest"]["compiled_file_verified"])
        self.assertFalse(report["execution_compatible"])
        self.assertFalse(report["device_executed"])
        prefix = inspect(self.file(data[:-2], "prefix.bin"), total_bytes=len(data))
        self.assertIsNone(prefix["full_file_sha256"])
        metadata["runtimeMajor"] = 9
        manifest.write_text(json.dumps(metadata), encoding="utf-8")
        with self.assertRaisesRegex(ContainerError, "MANIFEST_TARGET_MISMATCH"):
            inspect(path, manifest=manifest, graph="graph")

    def test_manifest_duplicate_keys_and_missing_graphs_are_rejected(self):
        path = self.file(npug())
        manifest = self.root / "manifest.json"
        manifest.write_text('{"soc":"mt6991","runtimeMajor":9,"runtimeMajor":8,"graphs":{}}', encoding="utf-8")
        with self.assertRaisesRegex(ContainerError, "DUPLICATE_MANIFEST_KEY"):
            inspect(path, manifest=manifest, graph="graph")
        manifest.write_text('{"soc":"mt6991","runtimeMajor":8,"graphs":[]}', encoding="utf-8")
        with self.assertRaisesRegex(ContainerError, "MANIFEST_GRAPHS_INVALID"):
            inspect(path, manifest=manifest, graph="graph")


if __name__ == "__main__":
    unittest.main()
