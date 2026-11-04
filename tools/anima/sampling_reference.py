"""显式 Anima Turbo 配方的 FP32 Flow/Euler 宿主采样参考与校准轨迹。"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import time

import torch

from adapter_reference import load_verified_context
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import AnimaBlockReference, finite_stats, load_block, load_tensors
from dit_reference import OUTER_NAMES, forward_dit
from model_recipe import add_recipe_arguments, load_recipe, validate_sampling_sources


LATENT_MEAN = (-.7571, -.7089, -.9113, .1075, -.1745, .9653, -.1517, 1.5508,
               .4134, -.0715, .5517, -.3632, -.1922, -.9497, .2503, -.2921)
LATENT_STD = (2.8184, 1.4541, 2.3275, 2.6558, 1.2196, 1.7708, 2.6052, 2.0743,
              3.2687, 2.1526, 2.8652, 1.5579, 1.6382, 1.1253, 2.8251, 1.9160)


def simple_flow_sigmas(steps: int, shift: float = 3.) -> torch.Tensor:
    if type(steps) is not int or not 1 <= steps <= 1000 or not math.isfinite(shift) or shift <= 0:
        raise ContractError("simple flow scheduler requires 1..1000 steps and positive finite shift")
    # 与 ComfyUI 的 1000 点离散 Flow 表和 simple 索引完全一致；不是 linspace 的近似替代。
    times = torch.arange(1, 1001, dtype=torch.float32) / 1000
    table = shift * times / (1 + (shift - 1) * times)
    return torch.tensor([float(table[-(1 + int(index * 1000 / steps))]) for index in range(steps)] + [0.])


def check_latent(value: torch.Tensor) -> None:
    if (value.ndim != 4 or value.shape[:2] != (1, 16) or min(value.shape[-2:]) < 2 or
            any(size % 2 for size in value.shape[-2:]) or value.dtype != torch.float32 or value.device.type != "cpu"):
        raise ContractError("flow reference requires CPU FP32 [1,16,even H,even W]")
    finite_stats(value)


def euler_flow_step(latent: torch.Tensor, velocity: torch.Tensor, sigma: float, sigma_next: float) -> torch.Tensor:
    check_latent(latent)
    if velocity.shape != latent.shape or velocity.dtype != latent.dtype or velocity.device != latent.device:
        raise ContractError("flow velocity must exactly match latent shape, dtype and device")
    finite_stats(velocity)
    if not math.isfinite(sigma) or not math.isfinite(sigma_next) or not 0 <= sigma_next < sigma <= 1:
        raise ContractError("flow step requires strictly descending finite sigma in [0,1]")
    # 保留上游 CONST -> to_d -> Euler 的 FP32 运算顺序，避免代数化简改变误差基线。
    denoised = latent - velocity * sigma
    derivative = (latent - denoised) / sigma
    result = latent + derivative * (sigma_next - sigma)
    finite_stats(result)
    return result


def model_to_vae_latent(latent: torch.Tensor) -> torch.Tensor:
    check_latent(latent)
    mean = torch.tensor(LATENT_MEAN).reshape(1, 16, 1, 1)
    std = torch.tensor(LATENT_STD).reshape(1, 16, 1, 1)
    result = (latent * std + mean).unsqueeze(2)
    finite_stats(result)
    return result


def load_sampling_trajectory(root: Path, lock: dict, *, allow_hybrid_simulation: bool = False,
                             allow_ablation: bool = False) -> tuple[dict, dict]:
    """VAE 与后续量化校准共用同一个轨迹来源和有界形状合同。"""
    report = json.loads((root / "report.json").read_text(encoding="utf-8"))
    sources = report.get("sources", {})
    validate_sampling_sources(sources, lock)
    fp32 = report.get("status") == "host_sampling_completed" and report.get("precision") == "fp32"
    calibration_hash = report.get("calibration_report_sha256", "")
    frozen = (report.get("fixed_calibration") is True and report.get("gelu") == "tanh" and
              isinstance(calibration_hash, str) and len(calibration_hash) == 64 and
              all(char in "0123456789abcdef" for char in calibration_hash))
    hybrid = (allow_hybrid_simulation and report.get("status") == "host_quantized_sampling_completed" and
              report.get("precision") == "w8a16_host_simulation" and frozen)
    ablation = False
    if allow_ablation:
        from quantization_ablation import PRECISIONS
        experiment = report.get("experiment")
        ablation = (experiment in ("tanh-fp32", "w8-only", "a16-only") and
                    report.get("status") == "host_ablation_sampling_completed" and frozen and
                    report.get("precision") == PRECISIONS[experiment])
    if (not (fp32 or hybrid or ablation) or report.get("steps") not in (8, 12) or
            report.get("cfg") != 1. or report.get("shift") != 3. or report.get("multiplier") != 1. or
            report.get("sampler") != "euler" or report.get("scheduler") != "simple" or
            type(report.get("threads")) is not int or not 1 <= report["threads"] <= 64):
        raise ContractError("trajectory requires the locked recipe and explicitly accepted precision")
    fixture_path = root / "trajectory.pt"
    artifact = report["artifacts"][fixture_path.name]
    if (not 0 < fixture_path.stat().st_size <= 64 * 1024 * 1024 or
            fixture_path.stat().st_size != artifact["size"] or sha256(fixture_path) != artifact["sha256"]):
        raise ContractError("trajectory fixture size/hash mismatch")
    fixture = torch.load(fixture_path, map_location="cpu", weights_only=True)
    steps = report["steps"]
    if (len(fixture["step_latents"]) != steps or len(fixture["predictions"]) != steps or
            fixture["sigmas"].shape != (steps + 1,) or fixture["sigmas"].dtype != torch.float32 or
            not torch.equal(fixture["sigmas"], simple_flow_sigmas(steps)) or
            fixture["context"].shape != (1, 512, 1024) or fixture["context"].dtype != torch.float32):
        raise ContractError("trajectory lengths, sigma grid or context contract mismatch")
    finite_stats(fixture["context"])
    check_latent(fixture["noise"])
    shape = fixture["noise"].shape
    if max(shape[-2:]) > 64 or not torch.equal(fixture["step_latents"][0], fixture["noise"]):
        raise ContractError("trajectory requires supported latent size and exact initial noise")
    for value in [*fixture["step_latents"], *fixture["predictions"], fixture["model_latent"]]:
        check_latent(value)
        if value.shape != shape:
            raise ContractError("trajectory latent/prediction shape mismatch")
    for index in range(steps):
        expected = euler_flow_step(fixture["step_latents"][index], fixture["predictions"][index],
                                   float(fixture["sigmas"][index]), float(fixture["sigmas"][index + 1]))
        recorded = fixture["step_latents"][index + 1] if index + 1 < steps else fixture["model_latent"]
        if not torch.equal(recorded, expected):
            raise ContractError("trajectory step does not follow the recorded Euler velocity")
    if (fixture["vae_latent"].dtype != torch.float32 or fixture["vae_latent"].shape !=
            (1, 16, 1, shape[-2], shape[-1]) or
            not torch.equal(fixture["vae_latent"], model_to_vae_latent(fixture["model_latent"]))):
        raise ContractError("trajectory VAE latent transform mismatch")
    return report, fixture


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--conditions", type=Path, required=True)
    parser.add_argument("--condition-index", type=int, default=0)
    parser.add_argument("--steps", type=int, choices=(8, 12), default=8)
    parser.add_argument("--latent-height", type=int, choices=(16, 32, 64), default=64)
    parser.add_argument("--latent-width", type=int, choices=(16, 32, 64), default=64)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 64 or args.output.exists():
        raise ContractError("requires pinned torch, 1..64 threads and new output directory")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    context, provenance = load_verified_context(args.conditions, args.condition_index, sources)
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    sigmas = simple_flow_sigmas(args.steps)
    noise = torch.randn(1, 16, args.latent_height, args.latent_width,
                        generator=torch.Generator().manual_seed(args.seed))
    latent = noise.clone()
    args.output.mkdir(parents=True)
    history, predictions, stats = [], [], []
    started = time.perf_counter()
    with torch.inference_mode():
        weights = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
        def load_module(index: int):
            return AnimaBlockReference(load_block(recipe.path, base, args.lora, pairs, index)).eval()
        for index in range(args.steps):
            step_started = time.perf_counter()
            activations = {}
            def observe(name: str, value: torch.Tensor) -> None:
                activations[name] = finite_stats(value)
            sigma, sigma_next = float(sigmas[index]), float(sigmas[index + 1])
            history.append(latent)
            prediction = forward_dit(weights, load_module, latent, sigma, context, observe)
            predictions.append(prediction)
            latent = euler_flow_step(latent, prediction, sigma, sigma_next)
            record = {"step": index, "sigma": sigma, "sigma_next": sigma_next,
                "input": finite_stats(history[-1]), "output": finite_stats(latent),
                "prediction": finite_stats(prediction), "activations": activations,
                "host_seconds_including_block_load": time.perf_counter() - step_started}
            stats.append(record)
            (args.output / "progress.json").write_text(json.dumps(stats, indent=2) + "\n", encoding="utf-8", newline="\n")
            print(json.dumps({"step_completed": index + 1, "steps": args.steps,
                              "sigma": sigma, "output_absmax": record["output"]["absmax"]}), flush=True)
    fixture = args.output / "trajectory.pt"
    torch.save({"noise": noise, "context": context, "sigmas": sigmas, "step_latents": history,
        "predictions": predictions, "model_latent": latent, "vae_latent": model_to_vae_latent(latent)}, fixture)
    report = {"schema_version": 1, "status": "host_sampling_completed", "sources": sources,
        "source_sha256": {name: sha256(HERE / name) for name in
            ("sampling_reference.py", "dit_reference.py", "block_reference.py", "adapter_reference.py",
             "model_recipe.py", "turbo_source.py", "source_lock.json")},
        "torch_version": torch.__version__, "seed": args.seed, "threads": args.threads,
        "steps": args.steps, "cfg": 1., "shift": 3., "multiplier": 1., "sampler": "euler",
        "scheduler": "simple", "context_origin": provenance, "precision": "fp32",
        "step_stats": stats, "host_seconds": time.perf_counter() - started,
        "artifacts": {fixture.name: {"size": fixture.stat().st_size, "sha256": sha256(fixture)}},
        "device_executed": False, "verification_pending": ["independent sampler/latent transform replay",
            "VAE image decode", "full-model quantization and Android execution"]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "steps": args.steps, "host_seconds": report["host_seconds"]}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
