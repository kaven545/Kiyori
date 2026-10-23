"""成对核验宿主轨迹与 VAE 输出并记录差异；不自动判定语义质量。"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import torch

from anima_toolchain import ContractError, HERE, sha256
from block_reference import finite_stats
from calibrate_dit import error_metrics, write_json
from sampling_reference import load_sampling_trajectory


def load_decoded(root: Path, sampling_root: Path, sampling: dict, fixture: dict, lock: dict) -> torch.Tensor:
    report = json.loads((root / "report.json").read_text(encoding="utf-8"))
    # 早期 FP32 decoder 报告没有 sampling_precision 字段，只允许其精确绑定 FP32 轨迹。
    precision = report.get("sampling_precision", "fp32" if sampling["precision"] == "fp32" else None)
    comparison = report.get("sampler_comparison", {})
    if (report.get("status") != "upstream_host_image_decoded" or
            report.get("sampling_report_sha256") != sha256(sampling_root / "report.json") or
            report.get("sources") != sampling["sources"] or report.get("vae_source") != lock["models"]["vae"] or
            report.get("device") != "cpu" or report.get("precision") != "fp32" or
            precision != sampling["precision"] or comparison.get("sigmas_exact") is not True or
            comparison.get("steps_replayed") != sampling["steps"]):
        raise ContractError("decoder source, sampling identity or precision mismatch")
    for key in ("sampler_max_absolute_error", "latent_transform_max_absolute_error"):
        value = comparison.get(key)
        if type(value) not in (int, float) or not math.isfinite(value) or not 0 <= value <= 1e-6:
            raise ContractError("decoder upstream sampler comparison did not pass")
    for name, maximum in (("decoded.pt", 16 * 1024 ** 2), ("image.png", 8 * 1024 ** 2)):
        path, row = root / name, report["artifacts"][name]
        if (not 0 < path.stat().st_size <= maximum or path.stat().st_size != row["size"] or
                sha256(path) != row["sha256"]):
            raise ContractError("decoder artifact size/hash mismatch")
    values = torch.load(root / "decoded.pt", weights_only=True, map_location="cpu")
    decoded = values["raw_decoded"]
    shape = fixture["noise"].shape
    if (not torch.equal(values["vae_latent"], fixture["vae_latent"]) or decoded.dtype != torch.float32 or
            decoded.shape != (1, 3, 1, shape[-2] * 8, shape[-1] * 8)):
        raise ContractError("decoder tensor shape, dtype or latent mismatch")
    finite_stats(decoded)
    return ((decoded + 1) / 2).clamp(0, 1)


def compare_pair(reference_root: Path, reference_decoded: Path, candidate_root: Path,
                 candidate_decoded: Path, lock: dict, *, reference_tanh_fp32: bool = False) -> dict:
    origin, expected = load_sampling_trajectory(reference_root, lock, allow_ablation=reference_tanh_fp32)
    if origin["precision"] != ("fp32_tanh_ablation" if reference_tanh_fp32 else "fp32"):
        raise ContractError("comparison reference must match the explicitly selected high-precision GELU recipe")
    candidate, actual = load_sampling_trajectory(candidate_root, lock, allow_hybrid_simulation=True, allow_ablation=True)
    if (origin["sources"] != candidate["sources"] or origin["steps"] != candidate["steps"] or
            any(not torch.equal(expected[key], actual[key]) for key in ("noise", "context", "sigmas"))):
        raise ContractError("paired comparison requires identical source, initial noise, text context and sigma grid")
    baseline_image = load_decoded(reference_decoded, reference_root, origin, expected, lock)
    candidate_image = load_decoded(candidate_decoded, candidate_root, candidate, actual, lock)
    difference = candidate_image.double() - baseline_image.double()
    mse = float(difference.square().mean())
    return {"reference_precision": origin["precision"], "precision": candidate["precision"], "experiment": candidate.get("experiment",
            "w8a16" if candidate["precision"] == "w8a16_host_simulation" else "fp32"),
        "reference_report_sha256": sha256(reference_root / "report.json"),
        "candidate_report_sha256": sha256(candidate_root / "report.json"),
        "reference_decoder_report_sha256": sha256(reference_decoded / "report.json"),
        "candidate_decoder_report_sha256": sha256(candidate_decoded / "report.json"),
        "final_latent": error_metrics(actual["model_latent"], expected["model_latent"]),
        "normalized_float_rgb": {"mae": float(difference.abs().mean()), "rmse": mse ** .5,
                                 "psnr_db": 10 * math.log10(1 / mse) if mse else None, "identical": mse == 0},
        "reference_was_calibration_input": candidate.get("reference_was_calibration_input"),
        "quality_accepted": False}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference-sampling", type=Path, required=True)
    parser.add_argument("--reference-decoded", type=Path, required=True)
    parser.add_argument("--reference-tanh-fp32", action="store_true",
                        help="Explicitly use the high-precision tanh ablation as the controlled reference")
    parser.add_argument("--candidate-sampling", type=Path, action="append", required=True)
    parser.add_argument("--candidate-decoded", type=Path, action="append", required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if (args.report.exists() or not 1 <= len(args.candidate_sampling) <= 8 or
            len(args.candidate_sampling) != len(args.candidate_decoded)):
        raise ContractError("requires 1..8 paired candidates and new report path")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    pairs = [compare_pair(args.reference_sampling, args.reference_decoded, sampling, decoded, lock,
                          reference_tanh_fp32=args.reference_tanh_fp32)
             for sampling, decoded in zip(args.candidate_sampling, args.candidate_decoded)]
    report = {"schema_version": 1, "status": "paired_host_generation_compared", "pairs": pairs,
        "quality_accepted": False, "source_sha256": sha256(Path(__file__)),
        "limits": ["Pixel differences before uint8 conversion are not semantic quality scores.",
            "Ablation errors interact nonlinearly; percentages cannot be subtracted to apportion causes.",
            "This does not execute or validate a phone, Neuron kernels or compiler FP16 relaxation."]}
    write_json(args.report, report)
    print(json.dumps(report))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
