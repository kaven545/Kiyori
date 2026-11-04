"""按导出器的显式query分块重放FP16全DiT，防止融合SDPA掩盖QK乘法溢出。"""
import argparse
from contextlib import nullcontext
import json
from pathlib import Path
import time
import torch
from torch.nn import functional as F
from export_global_block import ANIMA, GlobalBlock
from export_global_dit import Start, Finish
import block_reference
from block_reference import AnimaBlockReference, load_block, load_tensors
from dit_reference import OUTER_NAMES, prepare_dit_inputs, finish_dit
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, sha256
from fp16_math import PRECISION
from model_recipe import add_recipe_arguments, load_recipe
from half_bmm_reference import HalfBmmWithFp32Accumulator


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--fixture", type=Path, required=True)
    parser.add_argument("--reference", type=Path, help="Completed same-input FP32 verification directory")
    parser.add_argument("--timestamp", type=float, default=1.)
    parser.add_argument("--native-half-bmm", action="store_true", help="Use slow CPU half BMM instead of explicit FP32 accumulation with half outputs")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires new output and pinned project Torch")
    torch.set_num_threads(8)
    args.output.mkdir(parents=True)
    recipe = load_recipe(args, json.loads((ANIMA / "source_lock.json").read_text(encoding="utf-8")), distilled=True)
    context = torch.load(args.fixture, map_location="cpu", weights_only=True)["context"]
    weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    latent = torch.randn((1, 16, 135, 240), generator=torch.Generator().manual_seed(42))
    padded = F.pad(latent, (0, 0, 0, 1), mode="circular")
    records, outputs = {}, {}
    started = time.perf_counter()
    accumulator = None if args.native_half_bmm else HalfBmmWithFp32Accumulator()
    if args.reference:
        previous = json.loads((args.reference / "report.json").read_text(encoding="utf-8"))
        if (previous["sources"] != recipe.sources or previous["timestamp"] != args.timestamp or
                (previous["width"], previous["height"]) != (1920, 1080) or
                previous["fixture_sha256"] != sha256(args.fixture)):
            raise ContractError("cached reference input identity mismatch")
        outputs["reference_fp32"] = torch.load(args.reference / "predictions.pt", weights_only=True)["reference_fp32"]
    # 只有独立FP32基线使用数学等价SDPA优化；FP16被测路径保持真实128-query显式乘法。
    block_reference.attention_math = F.scaled_dot_product_attention
    # CPU half BMM在本机每次需数秒；默认明确使用FP32累加再half舍入。
    # 所有Q/K预缩放、BMM输出、softmax和图间张量仍是half，不使用融合SDPA隐藏溢出。
    # 这仅验证声明的宿主累加规则，不能代替HTP的数值执行。
    with torch.inference_mode(), (accumulator if accumulator is not None else nullcontext()):
        for mode in ("reference_fp32", "explicit_fp16"):
            if mode in outputs:
                continue
            half = mode == "explicit_fp16"
            dtype = torch.float16 if half else torch.float32
            outer = {name: value.to(dtype) for name, value in weights.items()}
            if half:
                hidden, emb, adaln = Start(outer, 1080, 1920).to(dtype)(latent.to(dtype), torch.tensor([args.timestamp], dtype=dtype))
            else:
                hidden, emb, _, adaln, cosine, sine = prepare_dit_inputs(weights, padded, args.timestamp, context)
            rows = []
            for index in range(28):
                values = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, index)
                module = (GlobalBlock(values, 68, 120, 128) if half else AnimaBlockReference(values)).to(dtype).eval()
                hidden = module(hidden, emb, context.to(dtype), adaln) if half else module(hidden, emb, context, adaln, cosine, sine)
                if not bool(torch.isfinite(hidden).all()):
                    raise ContractError(f"nonfinite {mode} block {index}")
                rows.append({"block": index, "finite": True, "absmax": float(hidden.abs().max())})
                print(json.dumps({"mode": mode, **rows[-1]}), flush=True)
                (args.output / "progress.json").write_text(json.dumps({**records, mode: rows}, indent=2) + "\n", encoding="utf-8")
                del module, values
            result = Finish(outer, 1080, 1920).to(dtype)(hidden, emb, adaln) if half else finish_dit(weights, hidden, emb, adaln, 68, 120)[:, :, :135]
            if not bool(torch.isfinite(result).all()):
                raise ContractError("nonfinite prediction")
            outputs[mode] = result.float()
            records[mode] = rows
        reference, actual = outputs["reference_fp32"], outputs["explicit_fp16"]
        if accumulator is not None and accumulator.calls == 0:
            raise ContractError("declared FP32 accumulation path did not execute")
        error = float((actual.double() - reference).square().mean().sqrt() / reference.double().square().mean().sqrt())
        if error > .05:
            raise ContractError(f"explicit FP16 relative RMSE exceeds host tolerance: {error}")
        report = {"precision_contract": PRECISION, "sources": recipe.sources, "width": 1920, "height": 1080,
            "timestamp": args.timestamp, "fixture_sha256": sha256(args.fixture), "blocks": records,
            "relative_rmse": error, "max_abs_error": float((actual - reference).abs().max()),
            "explicit_query_chunk": 128, "fp16_fused_sdpa": False,
            "bmm_accumulator": "native_cpu_half" if accumulator is None else "fp32_with_fp16_output_rounding",
            "fp32_accumulator_bmm_calls": 0 if accumulator is None else accumulator.calls,
            "reference_report_sha256": sha256(args.reference / "report.json") if args.reference else None,
            "seconds": time.perf_counter() - started, "qnn_executed": False, "device_executed": False,
            "source_sha256": {p.name: sha256(p) for p in (Path(__file__), Path(__file__).with_name("fp16_math.py"),
                Path(__file__).with_name("export_global_block.py"), Path(__file__).with_name("export_global_dit.py"),
                Path(__file__).with_name("half_bmm_reference.py"))}}
        (args.output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        torch.save(outputs, args.output / "predictions.pt")
        print(json.dumps({"relative_rmse": error, "seconds": report["seconds"]}), flush=True)


if __name__ == "__main__":
    main()
