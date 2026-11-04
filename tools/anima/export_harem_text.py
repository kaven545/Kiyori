"""从固定 Harem ATXW 导出 FP16 embedding 与动态 FP32 ONNX；不生成手机安装包。"""

from __future__ import annotations

import argparse
import importlib.metadata
import json
from pathlib import Path
import shutil
import time

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from harem_text_contract import TEXT_SOURCE


VERSIONS = {"torch": REFERENCE_TORCH_VERSION, "numpy": "2.5.4", "onnx": "1.23.2",
            "protobuf": "7.36.2", "ml_dtypes": "0.6.0"}
REFERENCE_SOURCES = ("harem_text_reference.py", "harem_text_contract.py", "harem_containers.py",
                     "qwen_reference.py", "adapter_portable.py", "adapter_reference.py",
                     "block_reference.py", "anima_toolchain.py", "source_lock.json")


def reference_inputs(root: Path) -> tuple[dict, dict[str, str]]:
    """消费者必须核对完整生产者身份，不能只相信报告中的成功字符串。"""
    report_path = root / "report.json"
    report = json.loads(report_path.read_text(encoding="utf-8"))
    cases = report.get("cases", [])
    if (report.get("status") != "harem_text_fp32_cpu_verified" or report.get("text_source") != TEXT_SOURCE or
            report.get("tensor_count") != 428 or report.get("context_shape") != [1, 256, 1024] or
            report.get("torch_version") != VERSIONS["torch"] or not 1 <= len(cases) <= 32 or
            report.get("source_sha256") != {name: sha256(HERE / name) for name in REFERENCE_SOURCES} or
            set(report.get("artifacts", {})) != {f"condition-{i:02d}.pt" for i in range(len(cases))}):
        raise ContractError("Harem FP32 reference identity mismatch")
    inputs = {str(report_path.resolve()): sha256(report_path)}
    for name, row in report["artifacts"].items():
        path = root / name
        if path.stat().st_size != row["size"] or sha256(path) != row["sha256"]:
            raise ContractError("Harem reference fixture identity mismatch")
        inputs[str(path.resolve())] = row["sha256"]
    return report, inputs


def load_fixtures(root: Path, report: dict) -> list[dict]:
    import torch
    from block_reference import finite_stats
    from harem_text_reference import context_256, validate_ids
    from qwen_reference import qwen_auxiliary
    fixtures = []
    for index, row in enumerate(report["cases"]):
        value = torch.load(root / f"condition-{index:02d}.pt", map_location="cpu", weights_only=True)
        if set(value) != {"qwen_ids", "t5_ids", "t5_weights", "qwen_hidden", "adapter_output", "context"}:
            raise ContractError("Harem fixture fields mismatch")
        qwen_auxiliary(value["qwen_ids"])
        validate_ids(value["t5_ids"], 32128, 256)
        if (value["qwen_hidden"].shape != (1, row["qwen_tokens"], 1024) or
                value["qwen_ids"].shape[1] != row["qwen_tokens"] or
                value["t5_ids"].shape[1] != row["target_tokens"] or row["context_tokens"] != 256):
            raise ContractError("Harem fixture token boundary mismatch")
        for key in ("qwen_hidden", "adapter_output", "context"):
            if value[key].dtype != torch.float32 or value[key].device.type != "cpu":
                raise ContractError("Harem fixture must be CPU FP32")
            finite_stats(value[key])
        expected = context_256(value["adapter_output"], value["t5_ids"], value["t5_weights"])
        if value["context"].shape != expected.shape or not torch.equal(expected, value["context"]):
            raise ContractError("Harem fixture context weighting/padding mismatch")
        fixtures.append(value)
    return fixtures


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--text", type=Path, required=True)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=8)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 threads")
    if {name: importlib.metadata.version(name) for name in VERSIONS} != VERSIONS:
        raise ContractError("requires pinned requirements-harem-export-windows.txt runtime")
    import onnx
    import torch
    from adapter_portable import AdapterFinal, AdapterLayer, auxiliary
    from harem_text_reference import HaremWeights, compare
    from qwen_reference import QwenLayer, qwen_auxiliary
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    tracked = (*REFERENCE_SOURCES, "export_harem_text.py", "requirements-harem-export-windows.txt",
               "requirements-reference-windows.txt")
    hashes = {name: sha256(HERE / name) for name in tracked}
    reference, inputs = reference_inputs(args.reference)
    cases = load_fixtures(args.reference, reference)
    text = HaremWeights(args.text)
    args.output.mkdir(parents=True)
    artifacts, graphs = {}, []
    started = time.perf_counter()

    def artifact(path: Path) -> None:
        artifacts[path.relative_to(args.output).as_posix()] = {"bytes": path.stat().st_size, "sha256": sha256(path)}

    def embedding(name: str, directory: Path) -> None:
        directory.mkdir()
        tensor = text.tensors[name]
        path = directory / "embedding.fp16"
        # 容器的原始FP16字节直接复制；Qwen官方BF16文件不能替换此表。
        with args.text.open("rb") as source, path.open("xb") as target:
            source.seek(text.index.payload_offset + tensor.offset)
            remaining = tensor.size
            while remaining:
                block = source.read(min(remaining, 1024 ** 2))
                if not block:
                    raise ContractError("Harem embedding truncated")
                target.write(block)
                remaining -= len(block)
        artifact(path)

    def export(module, sample, path, names, axes, output):
        torch.onnx.export(module, sample, str(path), input_names=names, output_names=[output],
                          dynamic_axes=axes, opset_version=17, dynamo=False, external_data=False)
        model = onnx.load(str(path), load_external_data=False)
        onnx.checker.check_model(model, full_check=True)
        if ([item.name for item in model.graph.input] != names or
                [item.name for item in model.graph.output] != [output] or
                any(tensor.data_location == onnx.TensorProto.EXTERNAL for tensor in model.graph.initializer)):
            raise ContractError("Harem ONNX boundary/external weight mismatch")
        artifact(path)
        graphs.append(path.relative_to(args.output).as_posix())
        print(json.dumps({"exported": graphs[-1], "bytes": path.stat().st_size}), flush=True)

    qroot, aroot = args.output / "qwen", args.output / "adapter"
    embedding("q.embed", qroot)
    embedding("a.embed", aroot)
    with torch.inference_mode():
        values = [text.embeddings("q.embed", case["qwen_ids"]) for case in cases]
        aux = [qwen_auxiliary(case["qwen_ids"]) for case in cases]
        names = ["hidden", "bias", "cosine", "sine"]
        axes = {"hidden": {1: "tokens"}, "bias": {2: "tokens", 3: "tokens"},
                "cosine": {2: "tokens"}, "sine": {2: "tokens"}, "next_hidden": {1: "tokens"}}
        for index in range(28):
            module = QwenLayer(text.weights(f"model.layers.{index}.")).eval()
            export(module, (values[0], *aux[0]), qroot / f"qwen-layer-{index:02d}.onnx", names, axes, "next_hidden")
            values = [module(value, *positions) for value, positions in zip(values, aux)]
            del module
        norm = text.tensor("q.norm")
        norm.numpy().astype("<f4").tofile(qroot / "final-norm.f32")
        artifact(qroot / "final-norm.f32")
        comparisons = [{"qwen": compare(value * torch.rsqrt(value.square().mean(-1, keepdim=True) + 1e-6) * norm,
                                          case["qwen_hidden"], 1e-5)} for value, case in zip(values, cases)]
        values = [text.embeddings("a.embed", case["t5_ids"]) for case in cases]
        aux = [(*auxiliary(case["t5_ids"].shape[1]), *auxiliary(case["qwen_ids"].shape[1])) for case in cases]
        names = ["value", "source", "target_cos", "target_sin", "source_cos", "source_sin"]
        axes = {name: {1: "target_tokens" if name in ("value", "target_cos", "target_sin") else "source_tokens"}
                for name in names}
        axes["next_value"] = {1: "target_tokens"}
        for index in range(7):
            if index < 6:
                module = AdapterLayer(text.weights(f"blocks.{index}.")).eval()
                sample = (values[0], cases[0]["qwen_hidden"], *aux[0])
                export(module, sample, aroot / f"adapter-layer-{index:02d}.onnx", names, axes, "next_value")
                values = [module(value, case["qwen_hidden"], *positions)
                          for value, case, positions in zip(values, cases, aux)]
            else:
                module = AdapterFinal({text.contract[name][0]: text.tensor(name)
                                       for name in ("a.out", "a.outb", "a.norm")}).eval()
                export(module, (values[0],), aroot / "adapter-final.onnx", ["value"],
                       {"value": {1: "target_tokens"}, "next_value": {1: "target_tokens"}}, "next_value")
                values = [module(value) for value in values]
            del module
        for index, (value, case) in enumerate(zip(values, cases)):
            comparisons[index]["adapter"] = compare(value, case["adapter_output"], 1e-5)
    fixture_root = args.output / "reference"
    fixture_root.mkdir()
    for path in inputs:
        target = fixture_root / Path(path).name
        shutil.copyfile(path, target)
        if sha256(target) != inputs[path]:
            raise ContractError("Harem copied reference changed")
        artifact(target)
    text.check_unchanged(full=True)
    if (hashes != {name: sha256(HERE / name) for name in tracked} or
            any(sha256(Path(path)) != value for path, value in inputs.items())):
        raise ContractError("Harem export sources/reference changed")
    report = {"schema_version": 1, "status": "harem_text_onnx_exported", "text_source": TEXT_SOURCE,
              "source_sha256": hashes, "input_sha256": inputs, "versions": VERSIONS,
              "artifacts": artifacts, "graphs": graphs, "comparisons": comparisons,
              "embedding_storage": "fp16", "context_tokens": 256, "threads": args.threads,
              "host_seconds": time.perf_counter() - started, "device_executed": False,
              "limits": ["ONNX structure checked; numerical ONNX execution must be checked through native MNN separately.",
                         "Not an Android install manifest or NPU denoiser; no image generation acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "graphs": len(graphs), "comparisons": comparisons}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
