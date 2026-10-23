from __future__ import annotations

import copy
import io
import json
from pathlib import Path
import struct
import sys
import tarfile
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools" / "anima"))
from anima_toolchain import (  # noqa: E402
    ContractError, match_lora, prepare_sdk, read_safetensors, run_checked,
    sha256, verify_file, verify_projection_samples,
    host_elf_dependencies,
)


class AnimaToolchainTest(unittest.TestCase):
    def host_elf(self) -> bytearray:
        header = bytearray(64)
        header[:7] = b"\x7fELF\x02\x01\x01"
        struct.pack_into("<H", header, 18, 62)
        struct.pack_into("<Q", header, 40, 64)
        struct.pack_into("<HH", header, 58, 64, 3)
        names = b"\0libstdc++.so.6\0libm.so.6\0"
        strings_offset = 64 + 3 * 64
        dynamic_offset = strings_offset + len(names)
        strings = struct.pack("<IIQQQQIIQQ", 0, 3, 0, 0, strings_offset, len(names), 0, 0, 1, 0)
        dynamic = struct.pack("<IIQQQQIIQQ", 0, 6, 0, 0, dynamic_offset, 48, 1, 0, 8, 16)
        values = struct.pack("<qQqQqQ", 1, 1, 1, names.index(b"libm"), 0, 0)
        return header + bytes(64) + strings + dynamic + names + values

    def test_host_elf_dependencies_use_binary_table_without_text_decoding(self) -> None:
        self.assertEqual(host_elf_dependencies(self.host_elf()), ["libm.so.6", "libstdc++.so.6"])

    def test_host_elf_rejects_truncation_wrong_arch_or_invalid_dependency_table(self) -> None:
        for kind in ("truncated", "arch", "link", "name", "huge_name", "unterminated"):
            value = self.host_elf()
            if kind == "truncated":
                value = value[:100]
            elif kind == "arch":
                struct.pack_into("<H", value, 18, 183)
            elif kind == "link":
                struct.pack_into("<I", value, 64 + 2 * 64 + 40, 99)
            elif kind in ("name", "huge_name"):
                struct.pack_into("<Q", value, len(value) - 40, 9999 if kind == "name" else 2**64 - 1)
            else:
                struct.pack_into("<q", value, len(value) - 16, 99)
            with self.subTest(kind=kind), self.assertRaises(ContractError):
                host_elf_dependencies(value)

    def setUp(self) -> None:
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)

    def write_tensors(self, header: dict | str, data: bytes, name: str = "weights.safetensors") -> Path:
        raw = (json.dumps(header) if isinstance(header, dict) else header).encode()
        path = self.root / name
        path.write_bytes(struct.pack("<Q", len(raw)) + raw + data)
        return path

    def test_valid_scalar_empty_and_matrix_with_absolute_offset(self) -> None:
        path = self.write_tensors({
            "__metadata__": {"format": "pt"},
            "empty": {"dtype": "BF16", "shape": [0], "data_offsets": [0, 0]},
            "matrix": {"dtype": "BF16", "shape": [2, 3], "data_offsets": [0, 12]},
            "scalar": {"dtype": "F32", "shape": [], "data_offsets": [12, 16]},
        }, bytes(16))
        result = read_safetensors(path)
        self.assertEqual(result["tensors"]["matrix"]["shape"], [2, 3])
        self.assertEqual(result["tensors"]["scalar"]["file_offset"], path.stat().st_size - 4)

    def test_reject_duplicate_header_keys(self) -> None:
        path = self.write_tensors('{"x": {}, "x": {}}', b"")
        with self.assertRaisesRegex(ContractError, "duplicate"):
            read_safetensors(path)

    def test_reject_truncated_length_or_header(self) -> None:
        for raw in (b"123", struct.pack("<Q", 10_000_000_000), struct.pack("<Q", 99) + b"{}"):
            with self.subTest(raw=raw):
                path = self.root / "broken"
                path.write_bytes(raw)
                with self.assertRaises(ContractError):
                    read_safetensors(path)

    def test_reject_overlap_gap_and_unindexed_tail(self) -> None:
        for second, data_size in (([2, 6], 6), ([6, 10], 10), ([4, 8], 9)):
            with self.subTest(second=second, data_size=data_size):
                path = self.write_tensors({
                    "a": {"dtype": "BF16", "shape": [2], "data_offsets": [0, 4]},
                    "b": {"dtype": "BF16", "shape": [2], "data_offsets": second},
                }, bytes(data_size))
                with self.assertRaises(ContractError):
                    read_safetensors(path)

    def test_reject_tensor_contract_corruption(self) -> None:
        original = {"dtype": "BF16", "shape": [2, 2], "data_offsets": [0, 8]}
        for change in ({"shape": [True, 4]}, {"shape": [-1, 4]}, {"shape": [1, 4.0]},
                       {"data_offsets": [0, 9]}, {"data_offsets": [-1, 7]}, {"dtype": "GGUF"},
                       {"extra": 1}, {"shape": [2, 3]}):
            with self.subTest(change=change):
                path = self.write_tensors({"x": {**original, **change}}, bytes(8))
                with self.assertRaises(ContractError):
                    read_safetensors(path)

    def pair_fixtures(self) -> tuple[dict, dict]:
        def tensor(shape: list[int]) -> dict:
            return {"dtype": "BF16", "shape": shape, "file_offset": 0}
        base = {"tensors": {"net.blocks.0.test.weight": tensor([3, 4])}}
        lora = {"tensors": {
            "diffusion_model.blocks.0.test.lora_A.weight": tensor([2, 4]),
            "diffusion_model.blocks.0.test.lora_B.weight": tensor([3, 2]),
        }}
        return base, lora

    def test_match_explicit_lora_target_without_lossy_name_remap(self) -> None:
        base, lora = self.pair_fixtures()
        result = match_lora(base, lora)
        self.assertEqual([(p["target"], p["rank"]) for p in result], [("net.blocks.0.test.weight", 2)])

    def test_reject_missing_target_pair_rank_or_unknown_lora_format(self) -> None:
        base, lora = self.pair_fixtures()
        variants = []
        lone_a = copy.deepcopy(lora)
        lone_a["tensors"].pop("diffusion_model.blocks.0.test.lora_B.weight")
        variants.append((base, lone_a))
        variants.append(({"tensors": {}}, lora))
        wrong_shape = copy.deepcopy(lora)
        wrong_shape["tensors"]["diffusion_model.blocks.0.test.lora_B.weight"]["shape"] = [3, 1]
        variants.append((base, wrong_shape))
        variants.append((base, {"tensors": {"lora_unet_unknown": {}}}))
        variants.append((base, {"tensors": {}}))
        for candidate_base, candidate_lora in variants:
            with self.subTest(candidate_lora=candidate_lora):
                with self.assertRaises(ContractError):
                    match_lora(candidate_base, candidate_lora)

    def test_content_hash_rejects_same_size_modified_file(self) -> None:
        path = self.root / "source"
        path.write_bytes(b"original")
        lock = {"size": 8, "sha256": sha256(path)}
        verify_file(path, lock)
        path.write_bytes(b"modified")
        with self.assertRaisesRegex(ContractError, "source lock mismatch"):
            verify_file(path, lock)

    def sdk_fixture(self, symlink: bool = False) -> tuple[Path, dict]:
        archive = self.root / "sdk.tar.gz"
        files = {
            "LICENSE AGREEMENT.pdf": b"license fixture",
            "v8_0_10/host/lib/libneuron_adapter.so": b"adapter fixture",
        }
        digests = {}
        with tarfile.open(archive, "w:gz") as bundle:
            for name, data in files.items():
                info = tarfile.TarInfo("neuro_pilot/" + name)
                info.size = len(data)
                if symlink and name.endswith(".so"):
                    info.type, info.linkname, info.size = tarfile.SYMTYPE, "../../outside", 0
                    bundle.addfile(info)
                else:
                    bundle.addfile(info, io.BytesIO(data))
                source = self.root / name.replace("/", "_")
                source.write_bytes(data)
                digests[name] = sha256(source)
        lock = {"target": {"sdk_directory": "v8_0_10"}, "sdk": {
            "size": archive.stat().st_size, "sha256": sha256(archive), "files": digests,
        }}
        return archive, lock

    def test_sdk_extracts_only_locked_files_and_materializes_verified_soname(self) -> None:
        archive, lock = self.sdk_fixture()
        output = self.root / "sdk"
        prepare_sdk(archive, output, lock)
        library = output / "v8_0_10/host/lib"
        self.assertEqual(sha256(library / "libneuron_adapter.so"), sha256(library / "libneuron_adapter.so.8"))
        with self.assertRaisesRegex(ContractError, "already exists"):
            prepare_sdk(archive, output, lock)
        self.assertEqual(len(list(output.rglob("*.so*"))), 2)

    def test_sdk_rejects_link_and_never_publishes_partial_output(self) -> None:
        archive, lock = self.sdk_fixture(symlink=True)
        output = self.root / "sdk"
        with self.assertRaisesRegex(ContractError, "not a regular file"):
            prepare_sdk(archive, output, lock)
        self.assertFalse(output.exists())

    def test_independent_reference_detects_incorrect_native_merge(self) -> None:
        indices = [0, 1, 2047, 2048, 2048 * 2048 - 1]
        base, lora = self.root / "base", self.root / "lora"
        def bf16(value: float) -> bytes:
            return struct.pack("<f", value)[2:]
        with base.open("wb") as stream:
            for index in indices:
                stream.seek(index * 2)
                stream.write(bf16(1.0))
        # A=[2,...,2], B=[3,...,3], rank=1 => 每个采样点 merged=1+3*2=7。
        lora.write_bytes(bf16(2.0) * 2048 + bf16(3.0) * 2048)
        pair = {"rank": 1, "a": {"file_offset": 0}, "b": {"file_offset": 4096}}
        native = {"weight_samples": [{"index": i, "merged": 7.0} for i in indices]}
        verify_projection_samples(native, base, {"file_offset": 0}, lora, pair)
        native["weight_samples"][3]["merged"] = 8.0
        with self.assertRaisesRegex(ContractError, "disagrees"):
            verify_projection_samples(native, base, {"file_offset": 0}, lora, pair)

    def test_host_command_keeps_implicit_outputs_in_its_experiment_directory(self) -> None:
        experiment = self.root / "experiment"
        experiment.mkdir()
        run_checked([sys.executable, "-c", "from pathlib import Path; Path('sdk_dump.dla').write_bytes(b'graph')"],
                    experiment / "native.log")
        self.assertEqual((experiment / "sdk_dump.dla").read_bytes(), b"graph")


if __name__ == "__main__":
    unittest.main()
