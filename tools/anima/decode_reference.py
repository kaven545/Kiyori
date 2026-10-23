"""以 ComfyUI 自有 Python 独立重放 Euler/latent 变换，并直接运行 CPU FP32 VAE 解码。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time

from anima_toolchain import ContractError, HERE, read_safetensors, sha256, verify_file


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--comfy-root", type=Path, required=True)
    parser.add_argument("--vae", type=Path, required=True)
    parser.add_argument("--sampling", type=Path, required=True)
    parser.add_argument("--allow-hybrid-simulation", action="store_true",
                        help="Explicitly decode a fixed-calibration W8A16 CPU simulation trajectory")
    parser.add_argument("--allow-ablation", action="store_true", help="Explicitly decode a diagnostic CPU ablation")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("decode output already exists")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    verify_file(args.vae, lock["models"]["vae"])
    for name, expected in lock["sampling_reference"]["files"].items():
        if sha256(args.comfy_root / name) != expected:
            raise ContractError(f"upstream sampling reference source mismatch: {name}")
    args.output.mkdir(parents=True)
    sys.path.insert(0, str(args.comfy_root.resolve()))
    sys.argv = ["anima-decode-reference", "--cpu", "--use-pytorch-cross-attention"]
    import comfy.options
    comfy.options.enable_args_parsing()
    import torch
    from PIL import Image
    from comfy.model_sampling import CONST, ModelSamplingDiscreteFlow
    from comfy.samplers import simple_scheduler
    from comfy.k_diffusion.sampling import sample_euler
    from comfy.latent_formats import Wan21
    from comfy.ldm.wan.vae import WanVAE
    from block_reference import finite_stats, load_tensors
    from sampling_reference import load_sampling_trajectory

    origin, fixture = load_sampling_trajectory(args.sampling, lock,
        allow_hybrid_simulation=args.allow_hybrid_simulation, allow_ablation=args.allow_ablation)
    torch.set_num_threads(origin["threads"])
    torch.use_deterministic_algorithms(True)
    steps = origin["steps"]
    flow = ModelSamplingDiscreteFlow()
    flow.set_parameters(shift=origin["shift"], multiplier=origin["multiplier"])
    sigmas = simple_scheduler(flow, steps)
    torch.testing.assert_close(sigmas, fixture["sigmas"], atol=0, rtol=0)
    replay_index = 0
    const = CONST()
    def replay_model(latent, sigma):
        nonlocal replay_index
        torch.testing.assert_close(latent, fixture["step_latents"][replay_index], atol=1e-6, rtol=1e-6)
        result = const.calculate_denoised(sigma, fixture["predictions"][replay_index], latent)
        replay_index += 1
        return result
    with torch.inference_mode():
        replay = sample_euler(replay_model, fixture["noise"].clone(), sigmas, disable=True)
        torch.testing.assert_close(replay, fixture["model_latent"], atol=1e-6, rtol=1e-6)
        vae_latent = Wan21().process_out(replay.unsqueeze(2))
        torch.testing.assert_close(vae_latent, fixture["vae_latent"], atol=1e-6, rtol=1e-6)
    comparison = {"sigmas_exact": torch.equal(sigmas, fixture["sigmas"]), "steps_replayed": replay_index,
        "sampler_max_absolute_error": float((replay - fixture["model_latent"]).abs().max()),
        "latent_transform_max_absolute_error": float((vae_latent - fixture["vae_latent"]).abs().max())}
    (args.output / "sampler-comparison.json").write_text(json.dumps(comparison, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"sampler_replay": comparison}), flush=True)
    source = read_safetensors(args.vae)
    if len(source["tensors"]) != 194:
        raise ContractError("expected 194 official Qwen-Image VAE tensors")
    # 直接运行明确的未分块 CPU FP32 解码；不进入 ComfyUI OOM 后自动 tiling 的包装层。
    vae = WanVAE(dim=96, z_dim=16, dim_mult=[1, 2, 4, 4], num_res_blocks=2,
        attn_scales=[], temperal_downsample=[False, True, True], image_channels=3, conv_out_channels=3, dropout=0.)
    vae.load_state_dict(load_tensors(args.vae, source, None, [], list(source["tensors"])), strict=True, assign=True)
    vae.eval()
    started = time.perf_counter()
    with torch.inference_mode():
        decoded = vae.decode(vae_latent)
    elapsed = time.perf_counter() - started
    expected_shape = (1, 3, 1, vae_latent.shape[-2] * 8, vae_latent.shape[-1] * 8)
    if decoded.shape != expected_shape:
        raise ContractError(f"VAE output shape mismatch: {tuple(decoded.shape)}")
    raw_stats = finite_stats(decoded)
    image = ((decoded[0, :, 0].permute(1, 2, 0) + 1) / 2).clamp(0, 1)
    png = args.output / "image.png"
    Image.fromarray((image * 255).to(torch.uint8).numpy()).save(png)
    tensors = args.output / "decoded.pt"
    torch.save({"vae_latent": vae_latent, "raw_decoded": decoded}, tensors)
    report = {"schema_version": 1, "status": "upstream_host_image_decoded",
        "sampling_report_sha256": sha256(args.sampling / "report.json"), "sources": origin["sources"],
        "sampling_precision": origin["precision"],
        "calibration_report_sha256": origin.get("calibration_report_sha256"),
        "vae_source": lock["models"]["vae"], "upstream_reference": lock["sampling_reference"],
        "source_sha256": sha256(Path(__file__)), "torch_version": torch.__version__, "python": sys.executable,
        "sampler_comparison": comparison, "decode_seconds": elapsed, "raw_output": raw_stats,
        "image_shape": list(image.shape), "artifacts": {p.name: {"size": p.stat().st_size, "sha256": sha256(p)} for p in (png, tensors)},
        "device": "cpu", "precision": "fp32", "tiled": False, "device_executed": False,
        "limits": ["Euler replay uses recorded DiT velocities; does not independently rerun every DiT forward.",
            "VAE is the upstream CPU reference; not an owned Android/NPU decoder.",
            "A single generated image is not full-model quantization or broad image-quality acceptance."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "decode_seconds": elapsed, "image_shape": list(image.shape)}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
