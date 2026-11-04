"""Anima P1 的只读权重校验、固定 SDK 准备与 MT6991 编译实验。仅使用标准库。"""

from __future__ import annotations

import argparse
from collections import Counter
import hashlib
import json
import math
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tarfile
import tempfile


HERE = Path(__file__).resolve().parent
PROJECTION = "net.blocks.0.self_attn.q_proj.weight"
DTYPE_BYTES = {"BF16": 2, "F16": 2, "F32": 4, "F64": 8, "I64": 8,
               "I32": 4, "I16": 2, "I8": 1, "U8": 1, "BOOL": 1}


class ContractError(ValueError):
    """输入不满足固定实验的合同，不尝试替代模型或后端。"""


def _reference_torch_version() -> str:
    # 固定轮子的哈希锁也是宿主运行时身份的唯一来源。
    lock = (HERE / "requirements-reference-windows.txt").read_text(encoding="utf-8")
    pins = re.findall(
        r"^torch @ https://download-r2\.pytorch\.org/whl/cpu/torch-([\d.]+)%2Bcpu-"
        r"cp\d+-cp\d+-win_amd64\.whl --hash=sha256:[0-9a-f]{64}$",
        lock, re.MULTILINE,
    )
    if len(pins) != 1:
        raise ContractError("Expected one hash-pinned Windows CPU reference Torch wheel")
    return pins[0] + "+cpu"


REFERENCE_TORCH_VERSION = _reference_torch_version()


def sha256(path: Path) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def unique_object(pairs: list[tuple[str, object]]) -> dict:
    result = {}
    for key, value in pairs:
        if key in result:
            raise ContractError(f"JSON duplicate key: {key}")
        result[key] = value
    return result


def read_safetensors(path: Path) -> dict:
    """只解析头部；拒绝越界、重叠、孔洞、重复键及不支持的存储类型。"""
    size = path.stat().st_size
    with path.open("rb") as stream:
        prefix = stream.read(8)
        if len(prefix) != 8:
            raise ContractError("safetensors: missing length prefix")
        length = struct.unpack("<Q", prefix)[0]
        if not 2 <= length <= min(100_000_000, size - 8):
            raise ContractError("safetensors: invalid header length")
        raw = stream.read(length)
    if not raw.startswith(b"{"):
        raise ContractError("safetensors: header must start with '{'")
    header = json.loads(raw, object_pairs_hook=unique_object)
    if not isinstance(header, dict):
        raise ContractError("safetensors: header must be an object")
    metadata = header.pop("__metadata__", {})
    if not isinstance(metadata, dict) or not all(isinstance(v, str) for v in metadata.values()):
        raise ContractError("safetensors: metadata must contain strings")
    tensors = {}
    spans = []
    for name, value in header.items():
        if not isinstance(value, dict) or set(value) != {"dtype", "shape", "data_offsets"}:
            raise ContractError(f"safetensors: malformed tensor {name}")
        dtype, shape, offsets = value["dtype"], value["shape"], value["data_offsets"]
        if not isinstance(dtype, str) or dtype not in DTYPE_BYTES:
            raise ContractError(f"safetensors: unsupported dtype for {name}")
        if not isinstance(shape, list) or not all(type(d) is int and d >= 0 for d in shape):
            raise ContractError(f"safetensors: invalid shape for {name}")
        if not isinstance(offsets, list) or len(offsets) != 2 or not all(type(d) is int for d in offsets):
            raise ContractError(f"safetensors: invalid offsets for {name}")
        start, end = offsets
        if not 0 <= start <= end <= size - 8 - length:
            raise ContractError(f"safetensors: out of bounds for {name}")
        if end - start != math.prod(shape) * DTYPE_BYTES[dtype]:
            raise ContractError(f"safetensors: byte count disagrees with shape for {name}")
        tensors[name] = {**value, "file_offset": 8 + length + start}
        spans.append((start, end, name))
    cursor = 0
    # 空张量排序在同起点的非空张量之前，允许规范中的零长度区间。
    for start, end, name in sorted(spans):
        if start != cursor:
            raise ContractError(f"safetensors: overlapping or missing data before {name}")
        cursor = end
    if cursor != size - 8 - length:
        raise ContractError("safetensors: trailing or unindexed data")
    return {"path": str(path.resolve()), "size": size, "metadata": metadata, "tensors": tensors}


def match_lora(base: dict, lora: dict) -> list[dict]:
    """只支持官方 Anima 的显式 A/B 矩阵命名；未知变体一律报告错误。"""
    pairs = {}
    for key, tensor in lora["tensors"].items():
        match = re.fullmatch(r"diffusion_model\.(.+)\.lora_([AB])\.weight", key)
        if not match:
            raise ContractError(f"unsupported LoRA key: {key}")
        target = "net." + match[1] + ".weight"
        pairs.setdefault(target, {})[match[2]] = tensor
    if not pairs:
        raise ContractError("LoRA has no A/B pairs")
    result = []
    for target, pair in sorted(pairs.items()):
        if set(pair) != {"A", "B"} or target not in base["tensors"]:
            raise ContractError(f"LoRA missing pair or base target: {target}")
        weight, a, b = base["tensors"][target], pair["A"], pair["B"]
        if any(t["dtype"] != "BF16" or len(t["shape"]) != 2 for t in (weight, a, b)):
            raise ContractError(f"expected BF16 matrices: {target}")
        rows, columns = weight["shape"]
        rank = a["shape"][0]
        if rank <= 0 or a["shape"] != [rank, columns] or b["shape"] != [rows, rank]:
            raise ContractError(f"LoRA shape mismatch: {target}")
        result.append({"target": target, "rank": rank, "a": a, "b": b})
    return result


def verify_file(path: Path, expected: dict) -> None:
    if path.stat().st_size != expected["size"] or sha256(path) != expected["sha256"]:
        raise ContractError(f"source lock mismatch: {path}")


def verify_anima(base: dict) -> None:
    blocks = {int(m[1]) for key in base["tensors"] if (m := re.match(r"net\.blocks\.(\d+)\.", key))}
    tensor = base["tensors"].get(PROJECTION)
    if blocks != set(range(28)) or tensor is None or tensor["shape"] != [2048, 2048] or tensor["dtype"] != "BF16":
        raise ContractError("expected official Anima 2B: 28 blocks, BF16, hidden dimension 2048")


def inspect(base_path: Path, lora_path: Path | None, lock: dict) -> tuple[dict, dict, list[dict]]:
    verify_file(base_path, lock["models"]["base"])
    base = read_safetensors(base_path)
    verify_anima(base)
    pairs = []
    if lora_path:
        verify_file(lora_path, lock["models"]["turbo_lora"])
        pairs = match_lora(base, read_safetensors(lora_path))
    report = {
        "schema_version": 1, "source_verified": True,
        "base": lock["models"]["base"],
        "base_tensor_count": len(base["tensors"]),
        "dtype_counts": dict(Counter(t["dtype"] for t in base["tensors"].values())),
        "turbo_lora": lock["models"]["turbo_lora"] if lora_path else None,
        "lora_target_count": len(pairs), "lora_ranks": sorted({p["rank"] for p in pairs}),
        "limits": ["Shape compatibility only; not generation quality or runtime LoRA support."],
    }
    return report, base, pairs


def verify_projection_samples(native: dict, base_path: Path, projection: dict,
                              lora_path: Path | None, pair: dict | None) -> None:
    """独立逐值参考检验实际 C++ LoRA 合并，避免只相信 native 的成功标志。"""
    def f32(value: float) -> float:
        return struct.unpack("<f", struct.pack("<f", value))[0]

    def bf16_at(stream, tensor: dict, index: int) -> float:
        stream.seek(tensor["file_offset"] + index * 2)
        raw = stream.read(2)
        if len(raw) != 2:
            raise ContractError("source changed while checking projection")
        return struct.unpack("<f", b"\x00\x00" + raw)[0]

    samples = native.get("weight_samples", [])
    if [s.get("index") for s in samples] != [0, 1, 2047, 2048, 2048 * 2048 - 1]:
        raise ContractError("native sample coverage mismatch")
    with base_path.open("rb") as base_stream:
        lora_stream = lora_path.open("rb") if lora_path else None
        try:
            for sample in samples:
                index = sample["index"]
                expected = bf16_at(base_stream, projection, index)
                if pair is not None:
                    row, col = divmod(index, 2048)
                    for r in range(pair["rank"]):
                        a = bf16_at(lora_stream, pair["a"], r * 2048 + col)
                        b = bf16_at(lora_stream, pair["b"], row * pair["rank"] + r)
                        expected = f32(expected + f32(a * b))
                if not math.isfinite(sample["merged"]) or not math.isclose(expected, sample["merged"], rel_tol=1e-6, abs_tol=1e-9):
                    raise ContractError(f"native LoRA merge disagrees with independent reference at {index}")
        finally:
            if lora_stream is not None:
                lora_stream.close()


def prepare_sdk(archive: Path, output: Path, lock: dict) -> None:
    verify_file(archive, lock["sdk"])
    if output.exists():
        raise ContractError(f"SDK output already exists: {output}")
    output.parent.mkdir(parents=True, exist_ok=True)
    # 只提取锁定的常规文件，不跟随符号链接，不提取 Android 运行库。
    with tempfile.TemporaryDirectory(prefix=".anima-sdk-", dir=output.parent) as temporary:
        staged = Path(temporary) / "sdk"
        staged.mkdir()
        with tarfile.open(archive, "r:gz") as bundle:
            for name, digest in lock["sdk"]["files"].items():
                member = bundle.getmember("neuro_pilot/" + name)
                if not member.isfile():
                    raise ContractError(f"SDK member is not a regular file: {name}")
                path = staged / name
                path.parent.mkdir(parents=True, exist_ok=True)
                with bundle.extractfile(member) as src, path.open("xb") as dst:
                    shutil.copyfileobj(src, dst)
                if sha256(path) != digest:
                    raise ContractError(f"SDK member hash mismatch: {name}")
        library = staged / lock["target"]["sdk_directory"] / "host/lib"
        # SDK 文件名没有 SONAME 后缀；宿主加载器要求 .so.8。保留原件并物化同哈希别名。
        shutil.copyfile(library / "libneuron_adapter.so", library / "libneuron_adapter.so.8")
        staged.rename(output)


def verify_sdk(sdk: Path, lock: dict) -> None:
    for name, digest in lock["sdk"]["files"].items():
        if sha256(sdk / name) != digest:
            raise ContractError(f"SDK member hash mismatch: {name}")
    library = sdk / lock["target"]["sdk_directory"] / "host/lib"
    if sha256(library / "libneuron_adapter.so.8") != sha256(library / "libneuron_adapter.so"):
        raise ContractError("SDK SONAME alias hash mismatch")


def run_checked(command: list[str], output: Path, env: dict | None = None) -> None:
    with output.open("w", encoding="utf-8", newline="\n") as log:
        try:
            # SDK 即使只查询算子支持也会转储 .dla，工作目录必须属于本次实验。
            result = subprocess.run(command, stdout=log, stderr=subprocess.STDOUT, env=env,
                                    cwd=output.parent.resolve(), timeout=300)
        except subprocess.TimeoutExpired as error:
            raise ContractError(f"host command timed out; inspect {output}") from error
    if result.returncode:
        raise ContractError(f"host command failed ({result.returncode}); inspect {output}")


class NeuronHostCompiler:
    """投影与完整图共用同一 SDK、宿主选择、命令和转储隔离合同。"""

    def __init__(self, sdk: Path, output: Path, distribution: str | None, lock: dict) -> None:
        verify_sdk(sdk, lock)
        self.output, self.distribution, self.lock = output, distribution, lock
        self.prefix = ["wsl", "-d", distribution, "--exec"] if os.name == "nt" else []
        self.library = self.path(sdk / lock["target"]["sdk_directory"] / "host/lib")
        self.include = self.path(sdk / lock["target"]["sdk_directory"] / "host/include")

    def path(self, path: Path) -> str:
        path = path.resolve()
        if os.name == "nt":
            if not self.distribution:
                raise ContractError("Windows host requires explicit --wsl-distribution; no implicit environment")
            # --exec 避免默认 shell 二次解释反斜杠；盘符路径用正斜杠传给 wslpath。
            result = subprocess.run(["wsl", "-d", self.distribution, "--exec", "wslpath", "-a", path.as_posix()],
                                    capture_output=True, timeout=30)
            # Windows WSL 的诊断可能为 UTF-16，路径 stdout 为 UTF-8，分别保留，不能混用 text=True。
            with (self.output / "wslpath.log").open("ab") as log:
                log.write(result.stderr)
            if result.returncode:
                raise ContractError(f"wslpath failed; inspect {self.output / 'wslpath.log'}")
            return result.stdout.decode("utf-8").strip()
        return str(path)

    def build(self, source: str, extra_sources: tuple[str, ...] = (), link_neuron: bool = True) -> tuple[str, list[str]]:
        binary = self.path(self.output / Path(source).stem)
        run_checked(self.prefix + ["g++", "--version"], self.output / "host-compiler.log")
        command = self.prefix + ["g++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror",
                                "-fno-fast-math", "-ffp-contract=off"]
        command += [self.path(HERE / name) for name in (source,) + extra_sources]
        if link_neuron:
            command += ["-I" + self.include, "-L" + self.library, "-Wl,-rpath," + self.library,
                        "-Wl,-rpath-link," + self.library, "-lneuron_adapter", "-ldl"]
        command += ["-o", binary]
        run_checked(command, self.output / "build.log")
        return binary, command

    def execute(self, binary: str, arguments: list[str], log_name: str = "compile.log") -> list[str]:
        command = self.prefix + ["env", "MTKNN_ADAPTER_DLA_PLATFORM=" + self.lock["target"]["soc"],
                                  "MTKNN_ADAPTER_DLA_DIR=" + self.path(self.output),
                                  "LD_LIBRARY_PATH=" + self.library, binary] + arguments
        run_checked(command, self.output / log_name)
        return command

    def compile_graph(self, operations: int, allow_fp16: bool) -> dict:
        binary, build_command = self.build("compile_graph.cpp")
        compile_command = self.execute(binary, [self.path(self.output / name) for name in
                                               ("graph.bin", "constants.bin", "block.dla", "native.json")]
                                       + ["true" if allow_fp16 else "false"])
        native = json.loads((self.output / "native.json").read_text(encoding="utf-8"))
        artifact = self.output / "block.dla"
        if (native.get("status") != "compiled" or native.get("all_operations_supported") is not True
                or native.get("operation_count") != operations or native.get("fp16_relaxation") is not allow_fp16
                or native.get("dla_bytes") != artifact.stat().st_size or not artifact.stat().st_size):
            raise ContractError("native graph result violates operation, precision or artifact contract")
        return {"native": native, "artifact": {"file": artifact.name, "size": artifact.stat().st_size, "sha256": sha256(artifact)},
                "commands": {"build": build_command, "compile": compile_command}}


def host_elf_dependencies(data: bytes) -> list[str]:
    """读取本工程 Linux x86_64 宿主制品的 DT_NEEDED，避免解析 WSL 混合编码诊断。"""
    def unpack(format_string: str, offset: int) -> tuple:
        if offset < 0 or offset + struct.calcsize(format_string) > len(data):
            raise ContractError("truncated host ELF structure")
        return struct.unpack_from(format_string, data, offset)

    if len(data) < 64 or data[:7] != b"\x7fELF\x02\x01\x01" or unpack("<H", 18)[0] != 62:
        raise ContractError("expected little-endian x86_64 ELF64 host binary")
    offset, = unpack("<Q", 40)
    size, count = unpack("<HH", 58)
    if size != 64 or not 0 < count <= 4096:
        raise ContractError("invalid host ELF section table")
    sections = [unpack("<IIQQQQIIQQ", offset + index * size) for index in range(count)]
    needed, dynamic_count = set(), 0
    for section in sections:
        if section[1] != 6:
            continue
        dynamic_count += 1
        if section[9] != 16 or section[5] % 16 or section[6] >= count or section[4] + section[5] > len(data):
            raise ContractError("invalid host ELF dynamic table")
        strings = sections[section[6]]
        if strings[1] != 3 or strings[4] + strings[5] > len(data):
            raise ContractError("invalid host ELF dependency strings")
        names = data[strings[4]:strings[4] + strings[5]]
        terminated = False
        for position in range(section[4], section[4] + section[5], 16):
            tag, value = unpack("<qQ", position)
            if tag == 0:
                terminated = True
                break
            if tag == 1:
                if value >= len(names):
                    raise ContractError("invalid host ELF dependency name")
                end = names.find(b"\0", value)
                if end < 0:
                    raise ContractError("invalid host ELF dependency name")
                needed.add(names[value:end].decode("ascii"))
        if not terminated:
            raise ContractError("unterminated host ELF dynamic table")
    if dynamic_count != 1:
        raise ContractError("host ELF requires exactly one dynamic dependency table")
    return sorted(needed)


def compile_projection(args: argparse.Namespace, lock: dict) -> dict:
    report, base, pairs = inspect(args.base, args.lora, lock)
    if args.output.exists():
        raise ContractError(f"experiment output already exists: {args.output}")
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    binary, command = compiler.build("compile_projection.cpp")
    projection = base["tensors"][PROJECTION]
    pair = next((p for p in pairs if p["target"] == PROJECTION), None)
    arguments = [compiler.path(args.base), str(projection["file_offset"]), compiler.path(args.output / "projection.dla"),
                 compiler.path(args.output / "native.json"), args.quantization]
    if args.lora:
        if pair is None:
            raise ContractError("Turbo LoRA missing projection")
        arguments += [compiler.path(args.lora), str(pair["a"]["file_offset"]), str(pair["b"]["file_offset"]), str(pair["rank"])]
    invocation = compiler.execute(binary, arguments)
    native = json.loads((args.output / "native.json").read_text(encoding="utf-8"))
    dla = args.output / "projection.dla"
    if native.get("operation_supported") is not True or dla.stat().st_size == 0 or native.get("neuron_major") != 8:
        raise ContractError("native compilation result violates MT6991/Neuron 8 contract")
    verify_projection_samples(native, args.base, projection, args.lora, pair)
    report.update({"target": lock["target"], "sdk_archive_sha256": lock["sdk"]["sha256"],
                   "litert_reference": lock["litert_reference"],
                   "tool_source_sha256": {name: sha256(HERE / name) for name in
                                          ("anima_toolchain.py", "compile_projection.cpp", "source_lock.json")},
                   "projection": PROJECTION, "native": native, "independent_merge_samples_verified": True,
                   "artifact": {"file": "projection.dla", "size": dla.stat().st_size, "sha256": sha256(dla)},
                   "commands": {"build": command, "compile": invocation},
                   "verification_pending": ["device_restore", "NPU_execution", "calibrated_activation_ranges",
                                            "complete_DiT_block", "text_encoder_VAE_sampler", "image_quality"]})
    (args.output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    prepare = commands.add_parser("prepare-sdk", help="Verify a local official archive and extract four locked host files")
    prepare.add_argument("--archive", type=Path, required=True)
    prepare.add_argument("--output", type=Path, required=True)
    for name in ("inspect", "compile-projection"):
        command = commands.add_parser(name)
        command.add_argument("--base", type=Path, required=True)
        command.add_argument("--lora", type=Path)
        if name == "compile-projection":
            command.add_argument("--sdk", type=Path, required=True)
            command.add_argument("--output", type=Path, required=True)
            command.add_argument("--wsl-distribution")
            command.add_argument("--quantization", choices=("per-tensor", "per-channel"), default="per-channel")
    args = parser.parse_args()
    try:
        lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
        if args.command == "prepare-sdk":
            prepare_sdk(args.archive, args.output, lock)
            report = {"sdk_verified": True, "output": str(args.output.resolve())}
        elif args.command == "inspect":
            report, _, _ = inspect(args.base, args.lora, lock)
        else:
            report = compile_projection(args, lock)
        print(json.dumps(report, ensure_ascii=False, indent=2))
        return 0
    except (ContractError, OSError, ValueError, KeyError, tarfile.TarError, subprocess.SubprocessError) as error:
        print(json.dumps({"status": "failed", "error": str(error)}, ensure_ascii=False), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
