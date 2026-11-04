"""真实权重全28层FP32/FP16对照；复现旧导出溢出，不执行QNN或证明手机画质。"""
import argparse
import json
from pathlib import Path
import time
import torch
from torch.nn import functional as F
import export_global_block
import block_reference
from export_global_block import GlobalBlock, ANIMA
from export_global_dit import Start, Finish
from fp16_math import PRECISION, RESIDUAL_SCALE
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, sha256
from block_reference import AnimaBlockReference, load_block, load_tensors
from dit_reference import OUTER_NAMES, prepare_dit_inputs, finish_dit
from model_recipe import add_recipe_arguments, load_recipe


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--fixture", type=Path, required=True, help="Existing host trajectory, only its context is used")
    parser.add_argument("--width", type=int, default=1920)
    parser.add_argument("--height", type=int, default=1080)
    parser.add_argument("--timestamp", type=float, default=1.)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires new output and pinned project Torch")
    torch.set_num_threads(8)
    args.output.mkdir(parents=True)
    recipe = load_recipe(args, json.loads((ANIMA / "source_lock.json").read_text(encoding="utf-8")), distilled=True)
    context = torch.load(args.fixture, map_location="cpu", weights_only=True)["context"]
    weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    latent = torch.randn((1, 16, args.height // 8, args.width // 8), generator=torch.Generator().manual_seed(42))
    padded = F.pad(latent, (0, latent.shape[-1] % 2, 0, latent.shape[-2] % 2), mode="circular")
    grid_h, grid_w = padded.shape[-2] // 2, padded.shape[-1] // 2
    # 同一全局SDPA的宿主优化实现减少三套28层对照耗时；query分块与SDPA另由独立回归核对。
    export_global_block.global_attention = lambda q, k, v, chunk: F.scaled_dot_product_attention(q, k, v)
    block_reference.attention_math = F.scaled_dot_product_attention
    started = time.perf_counter()
    records, outputs = {}, {}
    with torch.inference_mode():
        for mode in ("reference_fp32", "legacy_fp16", "stable_fp32", "stable_fp16"):
            dtype = torch.float16 if mode.endswith("fp16") else torch.float32
            stable = mode.startswith("stable")
            outer = {name: value.to(dtype) for name, value in weights.items()}
            if stable:
                hidden, emb, adaln = Start(outer, args.height, args.width).to(dtype)(latent.to(dtype), torch.tensor([args.timestamp], dtype=dtype))
            else:
                hidden, emb, _, adaln, _, _ = prepare_dit_inputs(weights, padded, args.timestamp, context)
                hidden, emb, adaln = (v.to(dtype) for v in (hidden, emb, adaln))
            rows = []
            for index in range(28):
                values = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, index)
                module = (GlobalBlock(values, grid_h, grid_w, 128) if stable else AnimaBlockReference(values)).to(dtype).eval()
                if stable:
                    hidden = module(hidden, emb, context.to(dtype), adaln)
                else:
                    from dit_reference import image_rope
                    cosine, sine = (v.to(dtype) for v in image_rope(grid_h, grid_w))
                    hidden = module(hidden, emb, context.to(dtype), adaln, cosine, sine)
                finite = bool(torch.isfinite(hidden).all())
                rows.append({"block": index, "finite": finite,
                    "absmax": float(hidden.abs().max()) if finite else None})
                print(json.dumps({"mode": mode, **rows[-1]}), flush=True)
                del module, values
                if not finite:
                    if mode != "legacy_fp16":
                        raise ContractError("nonfinite repaired/reference full DiT")
                    break
            if rows[-1]["finite"]:
                result = Finish(outer, args.height, args.width).to(dtype)(hidden, emb, adaln) if stable else finish_dit(outer, hidden, emb, adaln, grid_h, grid_w)[:, :, :args.height // 8, :args.width // 8]
                if not bool(torch.isfinite(result).all()):
                    raise ContractError("nonfinite final prediction")
                outputs[mode] = result.float()
            records[mode] = rows
            (args.output / "progress.json").write_text(json.dumps(records, indent=2) + "\n", encoding="utf-8")
        reference = outputs["reference_fp32"]
        errors = {}
        for mode in ("stable_fp32", "stable_fp16"):
            actual = outputs[mode]
            error = float((actual.double() - reference).square().mean().sqrt() / reference.double().square().mean().sqrt())
            errors[mode] = {"relative_rmse": error, "max_abs_error": float((actual - reference).abs().max())}
            if error > (1e-4 if mode == "stable_fp32" else .05):
                raise ContractError("full DiT numerical comparison exceeds declared host tolerance")
        report = {"precision_contract": PRECISION, "sources": recipe.sources, "width": args.width, "height": args.height,
            "timestamp": args.timestamp, "fixture_sha256": sha256(args.fixture), "blocks": records, "errors": errors,
            "legacy_nonfinite_reproduced": "legacy_fp16" not in outputs, "seconds": time.perf_counter() - started,
            "residual_scale": RESIDUAL_SCALE, "qnn_executed": False, "device_executed": False,
            "source_sha256": {p.name: sha256(p) for p in (Path(__file__), Path(__file__).with_name("fp16_math.py"),
                Path(__file__).with_name("export_global_block.py"), Path(__file__).with_name("export_global_dit.py"))}}
        (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        torch.save(outputs, args.output / "predictions.pt")
        print(json.dumps({"errors": errors, "seconds": report["seconds"]}), flush=True)


if __name__ == "__main__":
    main()
