"""固定真实轨迹尺度的全模型自由采样；CPU 数学模拟，不执行 NPU。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import time

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import AnimaBlockReference, finite_stats, load_block, load_tensors
from calibrate_dit import (LEGACY_PROFILE, PARTITIONS, contract_hashes, error_metrics, plan_class,
                           restore_ranges, validate_calibration, write_json)
from dit_reference import OUTER_NAMES, forward_dit
from quantization_ablation import EXPERIMENTS, PRECISIONS, configure_ablation
from sampling_reference import euler_flow_step, load_sampling_trajectory, model_to_vae_latent
from model_recipe import add_recipe_arguments, load_recipe
from sampling_overlap import classify_overlap


def verified_calibration_overlap(reference_root: Path, origin: dict, fixture: dict, calibration: dict,
                                lock: dict, references: list[Path] | None) -> tuple[dict, dict]:
    """Only original reports/fixtures may resolve an actual noise/context exclusion claim."""
    inputs, matches = {}, None
    if references is not None:
        paths = {sha256(root / "report.json"): root for root in references}
        if (len(paths) != len(references) or
                set(paths) != {item["report_sha256"] for item in calibration["trajectories"]}):
            raise ContractError("explicit calibration references must exactly cover the frozen reports")
        matches = []
        for item in calibration["trajectories"]:
            directory = paths[item["report_sha256"]]
            known, actual = load_sampling_trajectory(directory, lock)
            if (known["sources"] != origin["sources"] or known["precision"] != "fp32" or
                    known["artifacts"]["trajectory.pt"]["sha256"] != item["fixture_sha256"]):
                raise ContractError("original calibration trajectory identity mismatch")
            matches.append(torch.equal(fixture["noise"], actual["noise"]) and
                           torch.equal(fixture["context"], actual["context"]))
            for name in ("report.json", "trajectory.pt"):
                expected = item["report_sha256"] if name == "report.json" else item["fixture_sha256"]
                if sha256(directory / name) != expected:
                    raise ContractError("original calibration reference changed during loading")
                inputs[str(directory / name)] = expected
            del actual
    return classify_overlap(origin, sha256(reference_root / "report.json"), calibration["trajectories"], matches), inputs


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--partition", choices=PARTITIONS, default=LEGACY_PROFILE)
    parser.add_argument("--calibration", type=Path, required=True)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--calibration-reference", type=Path, action="append",
                        help="All original frozen calibration trajectories, for actual noise/context overlap checks")
    parser.add_argument("--experiment", choices=EXPERIMENTS, default="w8a16",
                        help="Explicit CPU-only error ablation; only w8a16 matches the deployment FC recipe")
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64 or args.output.exists():
        raise ContractError("requires pinned torch, 1..64 threads and new output directory")
    source_hashes = {name: sha256(HERE / name) for name in
        ("quantized_sampling.py", "quantization_ablation.py", "calibrate_dit.py", "sampling_reference.py",
         "sampling_overlap.py", "source_lock.json")}
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    torch.set_num_threads(args.threads)
    reference_digest = sha256(args.reference / "report.json")
    origin, fixture = load_sampling_trajectory(args.reference, lock)
    if sha256(args.reference / "report.json") != reference_digest:
        raise ContractError("sampling reference changed during loading")
    path = args.calibration / "report.json"
    if not 0 < path.stat().st_size <= 16 * 1024 * 1024:
        raise ContractError("calibration report exceeds size limit")
    calibration_digest = sha256(path)
    calibration = json.loads(path.read_text(encoding="utf-8"))
    if sha256(path) != calibration_digest:
        raise ContractError("calibration report changed during loading")
    validate_calibration(calibration, sources, list(fixture["noise"].shape), args.partition)
    if origin["sources"] != sources:
        raise ContractError("sampling reference source mismatch")
    overlap, calibration_inputs = verified_calibration_overlap(
        args.reference, origin, fixture, calibration, lock, args.calibration_reference)
    torch.use_deterministic_algorithms(True)
    args.output.mkdir(parents=True)
    latent = fixture["noise"].clone()
    context, sigmas = fixture["context"], fixture["sigmas"]
    history, predictions, stats = [], [], []
    started = time.perf_counter()
    with torch.inference_mode():
        weights = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
        for step in range(origin["steps"]):
            step_started = time.perf_counter()
            block_statistics, activations = {}, {}
            def load_module(index: int):
                module = AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index),
                                             gelu_approximate="tanh").eval()
                def execute(*inputs):
                    plan = plan_class(args.partition)(module, inputs)
                    # 只读取冻结范围；不对当前自由采样输入重新观测范围或调整尺度。
                    ranges = restore_ranges(calibration["blocks"][str(index)], plan)
                    configure_ablation(plan, ranges, calibration["headroom"], args.experiment)
                    statistics = {}
                    result = plan.evaluate(inputs, statistics=statistics)
                    block_statistics[str(index)] = statistics
                    return result
                return execute
            def observe(name: str, value: torch.Tensor):
                activations[name] = finite_stats(value)
            sigma, next_sigma = float(sigmas[step]), float(sigmas[step + 1])
            history.append(latent)
            prediction = forward_dit(weights, load_module, latent, sigma, context, observe)
            predictions.append(prediction)
            latent = euler_flow_step(latent, prediction, sigma, next_sigma)
            sites = [site for block in block_statistics.values() for branch in block.values() for site in branch]
            record = {"step": step, "sigma": sigma, "sigma_next": next_sigma,
                "latent_vs_fp32_free_trajectory": error_metrics(latent,
                    fixture["step_latents"][step + 1] if step + 1 < origin["steps"] else fixture["model_latent"]),
                "prediction_vs_fp32_different_inputs_after_step0": error_metrics(prediction, fixture["predictions"][step]),
                "clipping": {"clipped": sum(site["clipped"] for site in sites),
                    "elements": sum(site["elements"] for site in sites), "sites": len(sites)},
                "block_statistics": block_statistics, "activations": activations,
                "host_seconds": time.perf_counter() - step_started}
            stats.append(record)
            write_json(args.output / "progress.json", stats)
            print(json.dumps({"step_completed": step + 1, "clipping": record["clipping"],
                "latent_relative_rmse": record["latent_vs_fp32_free_trajectory"]["relative_rmse"],
                "host_seconds": record["host_seconds"]}), flush=True)
    target = args.output / "trajectory.pt"
    if (any(sha256(HERE / name) != value for name, value in source_hashes.items()) or
            contract_hashes(args.partition) != calibration["contract_sha256"] or
            sha256(path) != calibration_digest or sha256(args.reference / "report.json") != reference_digest or
            sha256(args.reference / "trajectory.pt") != origin["artifacts"]["trajectory.pt"]["sha256"] or
            any(sha256(Path(name)) != digest for name, digest in calibration_inputs.items())):
        raise ContractError("sampling source changed during execution; no final success report")
    torch.save({"noise": fixture["noise"], "context": context, "sigmas": sigmas, "step_latents": history,
        "predictions": predictions, "model_latent": latent, "vae_latent": model_to_vae_latent(latent)}, target)
    report = {"schema_version": 1, "status": ("host_quantized_sampling_completed" if args.experiment == "w8a16"
                                              else "host_ablation_sampling_completed"), "sources": sources,
        "source_sha256": source_hashes,
        "partition_profile": args.partition,
        "contract_sha256": calibration["contract_sha256"], "torch_version": torch.__version__,
        "threads": args.threads, "seed": origin["seed"], "context_origin": origin["context_origin"],
        "steps": origin["steps"], "cfg": 1., "shift": 3., "multiplier": 1., "sampler": "euler",
        "scheduler": "simple", "precision": PRECISIONS[args.experiment], "experiment": args.experiment, "gelu": "tanh",
        "calibration_report_sha256": calibration_digest, "fixed_calibration": True,
        "reference_report_sha256": reference_digest,
        "reference_was_calibration_input": overlap["detected"],
        "reference_calibration_overlap": overlap, "verified_calibration_references_sha256": calibration_inputs,
        "step_stats": stats, "final_latent_vs_fp32": error_metrics(latent, fixture["model_latent"]),
        "host_seconds": time.perf_counter() - started,
        "artifacts": {target.name: {"size": target.stat().st_size, "sha256": sha256(target)}},
        "device_executed": False, "verification_pending": ["held-out prompt/seed quality evaluation",
            "all-layer Neuron AOT and device numerical execution", "Android text encoder, VAE and engine"],
        "limits": ["Fixed ranges, free latent evolution; no adaptive recalibration or automatic backend fallback.",
            "Non-FC graph operations execute FP32; this does not simulate compiler FP16 relaxation error.",
            "INT8/INT16 dequantized CPU arithmetic is not bit-exact Neuron execution or phone performance."]}
    write_json(args.output / "report.json", report)
    print(json.dumps({"output": str(args.output), "final_latent_vs_fp32": report["final_latent_vs_fp32"],
                      "host_seconds": report["host_seconds"]}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
