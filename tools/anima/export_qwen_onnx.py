"""固定 Qwen3 0.6B 按层导出动态 token 长度 ONNX，并核验完整文本 hidden。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import time

from anima_toolchain import ContractError, HERE, read_safetensors, sha256, verify_file


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--text-encoder", type=Path, required=True)
    parser.add_argument("--conditions", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--export-onnx", action="store_true")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 CPU threads")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    verify_file(args.text_encoder, lock["models"]["text_encoder"])
    tracked = ("export_qwen_onnx.py", "qwen_reference.py", "block_reference.py", "anima_toolchain.py",
               "export_text_conditions.py", "source_lock.json")
    hashes = {name: sha256(HERE / name) for name in tracked}
    import torch
    from block_reference import finite_stats, load_tensors
    from qwen_reference import QWEN_SHAPES, QwenLayer, load_conditions, qwen_auxiliary, selected_embeddings
    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("requires verified ComfyUI reference Python")
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    origin, cases = load_conditions(args.conditions, lock)
    if origin.get("source_sha256") != hashes["export_text_conditions.py"]:
        raise ContractError("text condition exporter source mismatch")
    inputs = {"report.json": sha256(args.conditions / "report.json"),
              **{row["file"]: row["sha256"] for row in cases}}
    header = read_safetensors(args.text_encoder)
    expected_names = {"model.embed_tokens.weight", "model.norm.weight"} | {
        f"model.layers.{layer}.{name}" for layer in range(28) for name in QWEN_SHAPES}
    if set(header["tensors"]) != expected_names:
        raise ContractError("expected exactly 310 fixed Qwen tensors")
    args.output.mkdir(parents=True)
    for case in cases:
        case["initial"] = selected_embeddings(args.text_encoder, header, case["ids"])
        case["torch"] = case["initial"].clone()
        case["onnx"] = case["initial"].clone()
        case["aux"] = qwen_auxiliary(case["ids"])
    embedding = header["tensors"]["model.embed_tokens.weight"]
    embedding_path = args.output / "embedding.bf16"
    with args.text_encoder.open("rb") as source, embedding_path.open("xb") as target:
        source.seek(embedding["file_offset"])
        remaining = 151936 * 1024 * 2
        while remaining:
            block = source.read(min(remaining, 1024 ** 2))
            if not block:
                raise ContractError("embedding source truncated")
            target.write(block)
            remaining -= len(block)
    if embedding_path.stat().st_size != 311164928:
        raise ContractError("embedding copy size mismatch")
    artifacts = {embedding_path.name: {"bytes": embedding_path.stat().st_size, "sha256": sha256(embedding_path)}}
    onnx_options = None
    if args.export_onnx:
        import onnx
        import onnxruntime as ort
        onnx_options = ort.SessionOptions()
        onnx_options.intra_op_num_threads = args.threads
        onnx_options.inter_op_num_threads = 1
        onnx_options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    started, layers = time.perf_counter(), []
    with torch.inference_mode():
        for index in range(28):
            prefix = f"model.layers.{index}."
            names = [prefix + name for name in QWEN_SHAPES]
            module = QwenLayer({name.removeprefix(prefix): tensor for name, tensor in
                load_tensors(args.text_encoder, header, None, [], names).items()}).eval()
            path = args.output / f"qwen-layer-{index:02d}.onnx"
            session = None
            if args.export_onnx:
                torch.onnx.export(module, (cases[0]["torch"], *cases[0]["aux"]), str(path),
                    input_names=["hidden", "bias", "cosine", "sine"], output_names=["next_hidden"],
                    dynamic_axes={"hidden": {1: "tokens"}, "bias": {2: "tokens", 3: "tokens"},
                        "cosine": {2: "tokens"}, "sine": {2: "tokens"}, "next_hidden": {1: "tokens"}},
                    opset_version=17, dynamo=False, external_data=False)
                onnx.checker.check_model(onnx.load(str(path)))
                session = ort.InferenceSession(str(path), sess_options=onnx_options, providers=["CPUExecutionProvider"])
                if session.get_providers() != ["CPUExecutionProvider"]:
                    raise ContractError("Qwen ONNX must use only CPU provider")
                artifacts[path.name] = {"bytes": path.stat().st_size, "sha256": sha256(path)}
            records = []
            for case in cases:
                case["torch"] = module(case["torch"], *case["aux"])
                finite_stats(case["torch"])
                if session:
                    feed = dict(zip(("hidden", "bias", "cosine", "sine"),
                                    [value.numpy() for value in (case["onnx"], *case["aux"])]))
                    case["onnx"] = torch.from_numpy(session.run(["next_hidden"], feed)[0])
                    finite_stats(case["onnx"])
                    difference = case["onnx"].double() - case["torch"].double()
                    relative = float(difference.square().mean().sqrt() /
                        case["torch"].double().square().mean().sqrt().clamp_min(1e-30))
                    maximum = float(difference.abs().max())
                    records.append({"relative_rmse": relative, "max_absolute_error": maximum})
                    if relative > 1e-4 or maximum > 1e-2:
                        raise ContractError("Qwen cumulative ONNX layer error exceeds fixed FP32 bounds")
            layers.append({"index": index, "onnx_comparisons": records})
            print(json.dumps(layers[-1]), flush=True)
            del session, module
        norm = load_tensors(args.text_encoder, header, None, [], ["model.norm.weight"])["model.norm.weight"]
        norm_path = args.output / "final-norm.f32"
        norm.numpy().astype("<f4").tofile(norm_path)
        artifacts[norm_path.name] = {"bytes": norm_path.stat().st_size, "sha256": sha256(norm_path)}
        comparisons, fixtures = [], []
        for case in cases:
            item = {"file": case["file"], "tokens": case["ids"].shape[1]}
            fixture = {"ids": case["ids"], "initial": case["initial"], "expected": case["expected"],
                       "bias": case["aux"][0], "cosine": case["aux"][1], "sine": case["aux"][2]}
            for kind in ("torch", "onnx") if args.export_onnx else ("torch",):
                hidden = case[kind]
                actual = hidden * torch.rsqrt(hidden.square().mean(dim=-1, keepdim=True) + 1e-6) * norm
                finite_stats(actual)
                delta = actual.double() - case["expected"].double()
                relative = float(delta.square().mean().sqrt() / case["expected"].double().square().mean().sqrt().clamp_min(1e-30))
                maximum = float(delta.abs().max())
                item[kind] = {"relative_rmse": relative, "max_absolute_error": maximum}
                if relative > (1e-5 if kind == "torch" else 1e-4) or maximum > (1e-3 if kind == "torch" else 1e-2):
                    raise ContractError(f"independent full Qwen {kind} differs from ComfyUI reference: {item}")
                fixture[kind + "_hidden"] = actual
            fixtures.append(fixture)
            comparisons.append(item)
        fixture_path = args.output / "fixtures.pt"
        torch.save(fixtures, fixture_path)
        artifacts[fixture_path.name] = {"bytes": fixture_path.stat().st_size, "sha256": sha256(fixture_path)}
    if hashes != {name: sha256(HERE / name) for name in tracked} or any(sha256(args.conditions / name) != value for name, value in inputs.items()):
        raise ContractError("Qwen sources/reference fixtures changed during execution")
    verify_file(args.text_encoder, lock["models"]["text_encoder"])
    report = {"status": "qwen_fp32_and_onnx_verified" if args.export_onnx else "qwen_fp32_verified",
        "schema_version": 1, "source_sha256": hashes, "text_encoder": lock["models"]["text_encoder"],
        "condition_inputs_sha256": inputs, "artifacts": artifacts, "layers": layers, "comparisons": comparisons,
        "torch_version": torch.__version__, "threads": args.threads, "host_seconds": time.perf_counter() - started,
        "input_names": ["hidden", "bias", "cosine", "sine"], "output_names": ["next_hidden"],
        "hidden_size": 1024, "layers_count": 28, "tokens_min": 1, "tokens_max": 512,
        "padding_token_supported": False, "device_executed": False,
        "limits": ["CPU FP32 per-layer model candidate, not Android text encoding acceptance.",
                   "Token IDs supplied by locked upstream tokenizer; no Android tokenizer implementation.",
                   "Real paired fixtures cover recorded lengths, not every length up to 512."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "comparisons": comparisons}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
