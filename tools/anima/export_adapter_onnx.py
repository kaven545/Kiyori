"""导出六层 Anima Adapter 与末端投影，并对照 ComfyUI 真实文本条件。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import time

from anima_toolchain import ContractError, HERE, sha256, verify_file
from model_recipe import add_recipe_arguments, load_recipe


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--conditions", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=8)
    args = parser.parse_args()
    if args.output.exists() or not 1 <= args.threads <= 8:
        raise ContractError("requires new output and 1..8 CPU threads")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    tracked = ("export_adapter_onnx.py", "adapter_portable.py", "adapter_reference.py", "block_reference.py",
        "qwen_reference.py", "model_recipe.py", "turbo_source.py", "anima_toolchain.py", "source_lock.json")
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    import numpy as np
    import onnx
    import onnxruntime as ort
    import torch
    from adapter_portable import AdapterFinal, AdapterLayer, auxiliary
    from adapter_reference import weighted_context
    from block_reference import finite_stats, load_tensors
    from qwen_reference import load_conditions
    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("requires verified ComfyUI reference Python")
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    origin, cases = load_conditions(args.conditions, lock)
    if origin.get("sources") != recipe.sources:
        raise ContractError("adapter condition/checkpoint recipe mismatch")
    inputs = {"report.json": sha256(args.conditions / "report.json"),
              **{case["file"]: case["sha256"] for case in cases}}
    prefix = "net.llm_adapter."
    names = [name for name in recipe.header["tensors"] if name.startswith(prefix)]
    if len(names) != 118:
        raise ContractError("expected exactly 118 locked adapter weights")
    embedding_name = prefix + "embed.weight"
    embedding = recipe.header["tensors"][embedding_name]
    if embedding["shape"] != [32128, 1024] or embedding["dtype"] != "BF16":
        raise ContractError("adapter embedding requires locked BF16 [32128,1024]")
    args.output.mkdir(parents=True)
    embedding_path = args.output / "embedding.bf16"
    with recipe.path.open("rb") as source, embedding_path.open("xb") as target:
        source.seek(embedding["file_offset"])
        remaining = 32128 * 1024 * 2
        while remaining:
            raw = source.read(min(remaining, 1024 ** 2))
            if not raw:
                raise ContractError("adapter embedding source truncated")
            target.write(raw)
            remaining -= len(raw)
    artifacts = {embedding_path.name: {"bytes": embedding_path.stat().st_size, "sha256": sha256(embedding_path)}}
    for case in cases:
        fixture = torch.load(args.conditions / case["file"], map_location="cpu", weights_only=True)
        ids = fixture["t5_ids"]
        if (ids.dtype != torch.int64 or ids.ndim != 2 or ids.shape[0] != 1 or not 1 <= ids.shape[1] <= 512 or
                int(ids.min()) < 0 or int(ids.max()) >= 32128):
            raise ContractError("adapter fixture target IDs invalid")
        rows = []
        with embedding_path.open("rb") as stream:
            for token in ids.flatten().tolist():
                stream.seek(token * 2048)
                raw = bytearray(stream.read(2048))
                if len(raw) != 2048:
                    raise ContractError("adapter embedding row truncated")
                rows.append(torch.frombuffer(raw, dtype=torch.bfloat16).float())
        case.update(initial=torch.stack(rows).unsqueeze(0), target_ids=ids, weights=fixture["t5_weights"],
            adapter_expected=fixture["adapter_output"], context_expected=fixture["context"],
            aux=(*auxiliary(ids.shape[1]), *auxiliary(case["expected"].shape[1])))
        case["torch"] = case["initial"].clone()
        case["onnx"] = case["initial"].clone()
    options = ort.SessionOptions()
    options.intra_op_num_threads, options.inter_op_num_threads = args.threads, 1
    options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    input_names = ("value", "source", "target_cos", "target_sin", "source_cos", "source_sin")
    axes = {name: {1: "target_tokens" if name in ("value", "target_cos", "target_sin") else "source_tokens"}
            for name in input_names}
    axes["next_value"] = {1: "target_tokens"}
    started = time.perf_counter()
    with torch.inference_mode():
        for index in range(7):
            if index < 6:
                layer_prefix = prefix + f"blocks.{index}."
                selected = [name for name in names if name.startswith(layer_prefix)]
                module = AdapterLayer({name.removeprefix(layer_prefix): value for name, value in
                    load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, selected).items()}).eval()
                path = args.output / f"adapter-layer-{index:02d}.onnx"
                sample = (cases[0]["torch"], cases[0]["expected"], *cases[0]["aux"])
                export_names, dynamic_axes = list(input_names), axes
            else:
                selected = [prefix + name for name in ("out_proj.weight", "out_proj.bias", "norm.weight")]
                module = AdapterFinal({name.removeprefix(prefix): value for name, value in
                    load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, selected).items()}).eval()
                path, sample = args.output / "adapter-final.onnx", (cases[0]["torch"],)
                export_names, dynamic_axes = ["value"], {"value": {1: "target_tokens"}, "next_value": {1: "target_tokens"}}
            torch.onnx.export(module, sample, str(path), input_names=export_names, output_names=["next_value"],
                dynamic_axes=dynamic_axes, opset_version=17, dynamo=False, external_data=False)
            onnx.checker.check_model(onnx.load(str(path)))
            session = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
            if session.get_providers() != ["CPUExecutionProvider"]:
                raise ContractError("adapter ONNX requires CPU only")
            for case in cases:
                torch_args = (case["torch"], case["expected"], *case["aux"]) if index < 6 else (case["torch"],)
                onnx_args = (case["onnx"], case["expected"], *case["aux"]) if index < 6 else (case["onnx"],)
                case["torch"] = module(*torch_args)
                case["onnx"] = torch.from_numpy(session.run(["next_value"],
                    dict(zip(export_names, [value.numpy() for value in onnx_args])))[0])
                finite_stats(case["torch"])
                finite_stats(case["onnx"])
            artifacts[path.name] = {"bytes": path.stat().st_size, "sha256": sha256(path)}
            del module, session
    comparisons = []
    for case in cases:
        record = {"file": case["file"], "source_tokens": case["expected"].shape[1], "target_tokens": case["target_ids"].shape[1]}
        for kind, limit in (("torch", 1e-5), ("onnx", 1e-4)):
            delta = case[kind].double() - case["adapter_expected"].double()
            relative = float((delta.square().sum() / case["adapter_expected"].double().square().sum()).sqrt())
            maximum = float(delta.abs().max())
            if not np.isfinite(relative) or relative > limit or maximum > 1e-2:
                raise ContractError(f"adapter {kind} full-chain mismatch")
            torch.testing.assert_close(weighted_context(case[kind], case["weights"]), case["context_expected"], atol=1e-3, rtol=1e-3)
            record[kind] = {"relative_rmse": relative, "max_absolute_error": maximum}
        comparisons.append(record)
    fixture_path = args.output / "fixtures.pt"
    torch.save([{key: case[key] for key in ("initial", "target_ids", "weights", "expected", "aux", "adapter_expected", "context_expected")}
                for case in cases], fixture_path)
    artifacts[fixture_path.name] = {"bytes": fixture_path.stat().st_size, "sha256": sha256(fixture_path)}
    verify_file(recipe.path, lock["models"]["turbo" if args.turbo else "base"])
    if (any(sha256(HERE / name) != value for name, value in fingerprints.items()) or
            any(sha256(args.conditions / name) != value for name, value in inputs.items())):
        raise ContractError("adapter source or reference changed during export")
    report = {"status": "adapter_onnx_cpu_verified", "schema_version": 1, "sources": recipe.sources,
        "source_sha256": fingerprints, "condition_sha256": inputs, "artifacts": artifacts, "comparisons": comparisons,
        "precision": "fp32", "layers": 6, "elapsed_seconds": time.perf_counter() - started, "device_executed": False,
        "limits": ["Dynamic source/target lengths 1..512; numerical evidence only for recorded real prompt lengths.",
                   "CPU ONNX execution, not Android MNN or NPU execution."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "comparisons": comparisons, "seconds": report["elapsed_seconds"]}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
