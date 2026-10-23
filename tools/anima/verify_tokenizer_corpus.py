"""从当前 Rust 源构建分词探针，对照已锁定 ComfyUI 语料；使用工程 Python。"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import struct
import subprocess
import time

from anima_toolchain import ContractError, HERE, sha256


def compare(expected: list[dict], actual: list[dict]) -> tuple[int, int]:
    if not 1 <= len(expected) <= 128 or len(expected) != len(actual):
        raise ContractError("tokenizer corpus case count mismatch")
    valid = rejected = 0
    for index, (reference, result) in enumerate(zip(expected, actual)):
        if reference.get("index") != index or result.get("index") != index:
            raise ContractError("tokenizer corpus index mismatch")
        if "error" in reference:
            if result != reference:
                raise ContractError(f"tokenizer rejected contract mismatch at index {index}")
            rejected += 1
            continue
        tokens = result.get("tokens", {})
        if (set(result) != {"index", "tokens"} or set(tokens) != {"qwenIds", "t5Ids", "t5Weights"} or
                any(reference[key] != tokens[key] for key in ("qwenIds", "t5Ids")) or
                [struct.pack("<f", value) for value in reference["t5Weights"]] !=
                [struct.pack("<f", value) for value in tokens["t5Weights"]]):
            raise ContractError(f"tokenizer IDs or FP32 weight bits mismatch at index {index}")
        valid += 1
    return valid, rejected


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--fixtures", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("tokenizer verification output must be new")
    repository = HERE.parent.parent
    source_paths = [Path(__file__), HERE / "export_tokenizer_fixtures.py", HERE / "source_lock.json",
        *[repository / name for name in ("Cargo.toml", "Cargo.lock", "crates/kiyori_core/Cargo.toml",
            "crates/kiyori_core/src/lib.rs", "crates/kiyori_core/src/anima.rs",
            "crates/kiyori_core/examples/anima_tokenize.rs")]]
    fingerprints = {str(path.resolve()): sha256(path) for path in source_paths}
    origin_path = args.fixtures / "report.json"
    origin = json.loads(origin_path.read_text(encoding="utf-8"))
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    names = ("qwen-tokenizer.json", "t5-tokenizer.json", "prompts.json")
    if (origin.get("status") != "upstream_tokenizer_fixtures_exported" or
            origin.get("source_sha256") != sha256(HERE / "export_tokenizer_fixtures.py") or
            origin.get("upstream_source_sha256") != lock["text_reference"]["files"] or
            origin.get("tokenizers_version") != "0.22.2" or set(origin.get("artifacts", {})) != set(names)):
        raise ContractError("tokenizer reference provenance mismatch")
    inputs = {str(origin_path.resolve()): sha256(origin_path)}
    for name in names:
        path, record = args.fixtures / name, origin["artifacts"][name]
        if path.stat().st_size != record["bytes"] or sha256(path) != record["sha256"]:
            raise ContractError("tokenizer fixture artifact mismatch")
        inputs[str(path.resolve())] = record["sha256"]
    args.output.mkdir(parents=True)
    started = time.perf_counter()
    commands = [["cargo", "build", "--locked", "-p", "kiyori_core", "--features", "anima-tokenizer",
                 "--example", "anima_tokenize"]]
    binary = repository / "target/debug/examples/anima_tokenize.exe"
    for command in commands:
        with (args.output / "build.log").open("ab") as stream:
            subprocess.run(command, cwd=repository, stdout=stream, stderr=subprocess.STDOUT, check=True,
                env={**os.environ, "CARGO_TARGET_DIR": str(repository / "target")})
    binary_hash = sha256(binary)
    actual_path = args.output / "actual.json"
    command = [str(binary), *[str((args.fixtures / name).resolve()) for name in names], str(actual_path.resolve())]
    commands.append(command)
    with (args.output / "execution.log").open("wb") as stream:
        subprocess.run(command, cwd=repository, stdout=stream, stderr=subprocess.STDOUT, check=True, timeout=120)
    actual = json.loads(actual_path.read_text(encoding="utf-8"))
    if actual.get("status") != "anima_tokenizer_executed":
        raise ContractError("unexpected tokenizer execution status")
    valid, rejected = compare(origin["records"], actual["records"])
    if (sha256(binary) != binary_hash or any(sha256(Path(name)) != value for name, value in
            {**fingerprints, **inputs}.items())):
        raise ContractError("tokenizer source, executable or fixture changed during verification")
    report = {"status": "rust_tokenizer_corpus_verified", "schema_version": 1,
        "valid_cases": valid, "rejected_cases": rejected, "comparison": "exact IDs and FP32 weight bits",
        "source_sha256": fingerprints, "input_sha256": inputs, "commands": commands,
        "executable": {"bytes": binary.stat().st_size, "sha256": binary_hash},
        "actual_sha256": sha256(actual_path), "elapsed_seconds": time.perf_counter() - started,
        "device_executed": False, "limits": ["Windows host build and execution; Android JNI needs device validation."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n",
                                            encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "valid": valid, "rejected": rejected}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
