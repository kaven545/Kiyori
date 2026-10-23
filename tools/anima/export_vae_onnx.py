"""用 ComfyUI 自有运行时导出固定 512/T=1 VAE，并独立执行 ONNX CPU 数值检查。"""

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
    parser.add_argument("--sampling", type=Path, action="append", required=True)
    parser.add_argument("--decoded", type=Path, action="append", required=True)
    parser.add_argument("--threads", type=int, default=8)
    parser.add_argument("--lower-exact-2x-nearest", action="store_true")
    parser.add_argument("--canonicalize-terminal-concat", action="store_true")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or not 1 <= args.threads <= 16 or
            not 1 <= len(args.sampling) <= 4 or len(args.sampling) != len(args.decoded)):
        raise ContractError("requires a new output, 1..4 paired references and 1..16 threads")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    verify_file(args.vae, lock["models"]["vae"])
    hashes = {name: sha256(HERE / name) for name in ("export_vae_onnx.py", "block_reference.py",
        "sampling_reference.py", "compare_generation.py", "anima_toolchain.py", "source_lock.json", "onnx_exact_nearest.py",
        "onnx_vae_output.py")}
    upstream = lock["sampling_reference"]["files"]
    if any(sha256(args.comfy_root / name) != expected for name, expected in upstream.items()):
        raise ContractError("upstream VAE/sampling source differs from lock")
    sys.path.insert(0, str(args.comfy_root.resolve()))
    sys.argv = ["anima-vae-onnx", "--cpu", "--use-pytorch-cross-attention"]
    import comfy.options
    comfy.options.enable_args_parsing()
    import torch
    import onnx
    import onnxruntime as ort
    from comfy.ldm.wan.vae import WanVAE
    from block_reference import load_tensors
    from compare_generation import load_decoded
    from sampling_reference import load_sampling_trajectory

    if torch.__version__ != "2.9.1+cu130":
        raise ContractError("requires the independently verified ComfyUI reference torch runtime")
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    if args.lower_exact_2x_nearest:
        from onnx_exact_nearest import register_exact_2x
        register_exact_2x(torch)
    pairs = []
    for sampling, decoded in zip(args.sampling, args.decoded):
        report, fixture = load_sampling_trajectory(sampling, lock, allow_hybrid_simulation=True)
        load_decoded(decoded, sampling, report, fixture, lock)
        values = torch.load(decoded / "decoded.pt", weights_only=True, map_location="cpu")
        if fixture["vae_latent"].shape != (1, 16, 1, 64, 64):
            raise ContractError("VAE ONNX experiment is fixed to 512x512/T=1")
        pairs.append((sampling, decoded, fixture["vae_latent"], values["raw_decoded"]))
    source = read_safetensors(args.vae)
    if len(source["tensors"]) != 194:
        raise ContractError("expected official 194-tensor VAE")
    vae = WanVAE(dim=96, z_dim=16, dim_mult=[1, 2, 4, 4], num_res_blocks=2,
        attn_scales=[], temperal_downsample=[False, True, True], image_channels=3, conv_out_channels=3, dropout=0.)
    vae.load_state_dict(load_tensors(args.vae, source, None, [], list(source["tensors"])), strict=True, assign=True)
    vae.eval().requires_grad_(False)

    class Decoder(torch.nn.Module):
        def __init__(self):
            super().__init__()
            self.vae = vae

        def forward(self, latent):
            return self.vae.decode(latent)

    decoder = Decoder().eval()
    args.output.mkdir(parents=True)
    model_path = args.output / "vae-512-fp32.onnx"
    started = time.perf_counter()
    # 固定 T=1 首帧路径，无缓存/分块/OOM 替换；旧 exporter 是显式选择，不是失败重试。
    with torch.inference_mode():
        torch.onnx.export(decoder, (pairs[0][2],), str(model_path), input_names=["vae_latent"],
            output_names=["raw_decoded"], opset_version=17, dynamo=False, external_data=False)
    export_seconds = time.perf_counter() - started
    if not 0 < model_path.stat().st_size <= 1024 ** 3:
        raise ContractError("unexpected VAE ONNX size")
    model = onnx.load(str(model_path))
    onnx.checker.check_model(model)
    normalization, original_path = None, None
    if args.canonicalize_terminal_concat:
        from onnx_vae_output import remove_terminal_single_concat
        original_path = args.output / "vae-512-before-output-normalization.onnx"
        model_path.rename(original_path)
        normalization = remove_terminal_single_concat(model)
        onnx.checker.check_model(model)
        onnx.save(model, str(model_path))
    options = ort.SessionOptions()
    options.intra_op_num_threads = args.threads
    options.inter_op_num_threads = 1
    options.execution_mode = ort.ExecutionMode.ORT_SEQUENTIAL
    session = ort.InferenceSession(str(model_path), sess_options=options, providers=["CPUExecutionProvider"])
    original_session = (ort.InferenceSession(str(original_path), sess_options=options,
        providers=["CPUExecutionProvider"]) if original_path else None)
    if session.get_providers() != ["CPUExecutionProvider"]:
        raise ContractError("VAE reference must use only the explicit ONNX CPU provider")
    records = []
    for sampling, decoded, latent, expected in pairs:
        started = time.perf_counter()
        actual = torch.from_numpy(session.run(["raw_decoded"], {"vae_latent": latent.numpy()})[0])
        seconds = time.perf_counter() - started
        if actual.shape != expected.shape or actual.dtype != torch.float32 or not bool(torch.isfinite(actual).all()):
            raise ContractError("invalid ONNX VAE output")
        if original_session:
            original = torch.from_numpy(original_session.run(["raw_decoded"], {"vae_latent": latent.numpy()})[0])
            if not torch.equal(original, actual):
                raise ContractError("terminal output normalization changed ONNX CPU values")
        difference = actual.double() - expected.double()
        relative = float(difference.square().mean().sqrt() / expected.double().square().mean().sqrt().clamp_min(1e-30))
        maximum = float(difference.abs().max())
        if relative > 1e-3 or maximum > 1e-2:
            raise ContractError(f"ONNX VAE differs from independent FP32 decode: {relative=}, {maximum=}")
        records.append({"sampling_report_sha256": sha256(sampling / "report.json"),
            "decoder_report_sha256": sha256(decoded / "report.json"), "relative_rmse": relative,
            "max_absolute_error": maximum, "onnx_cpu_seconds": seconds,
            "output_normalization_bitexact": True if original_session else None})
    if (hashes != {name: sha256(HERE / name) for name in hashes} or
            any(sha256(args.comfy_root / name) != value for name, value in upstream.items())):
        raise ContractError("export/reference sources changed; no final success report")
    report = {"status": "vae_onnx_cpu_verified", "schema_version": 1, "source_sha256": hashes,
        "upstream_source_sha256": upstream, "vae_source": lock["models"]["vae"],
        "torch_version": torch.__version__, "onnx_version": onnx.__version__, "onnxruntime_version": ort.__version__,
        "opset": 17, "input_shape": [1, 16, 1, 64, 64], "output_shape": [1, 3, 1, 512, 512],
        "precision": "fp32", "threads": args.threads, "export_seconds": export_seconds,
        "nearest_exact_lowering": "fixed_2x_asymmetric_floor" if args.lower_exact_2x_nearest else "upstream_exporter",
        "output_normalization": normalization,
        "before_output_normalization_artifact": ({"file": original_path.name,
            "bytes": original_path.stat().st_size, "sha256": sha256(original_path)} if original_path else None),
        "records": records, "artifact": {"file": model_path.name, "bytes": model_path.stat().st_size,
                                          "sha256": sha256(model_path)}, "device_executed": False,
        "limits": ["Fixed 512/T=1 CPU conversion experiment; not a complete generation package.",
                   "No MNN conversion or Android runtime acceptance is implied."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "records": records, "bytes": report["artifact"]["bytes"]}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
