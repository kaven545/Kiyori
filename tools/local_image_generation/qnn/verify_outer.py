"""以独立既有 FP32 数学参考核对 QNN 原生画布外层及非整 patch 边界。"""
import argparse
import json
from pathlib import Path

from export_global_dit import ANIMA, Start, Finish
import torch
from torch.nn import functional as F
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, sha256
from block_reference import load_tensors
from dit_reference import OUTER_NAMES, prepare_dit_inputs, finish_dit
from model_recipe import add_recipe_arguments, load_recipe
from fp16_math import RESIDUAL_SCALE


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires new output and pinned reference Torch")
    torch.set_num_threads(8)
    lock = json.loads((ANIMA / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    generator = torch.Generator().manual_seed(123)
    results = []
    with torch.inference_mode():
        for width, height in ((1024, 1024), (1920, 1080), (2048, 2048), (1080, 1920)):
            latent = torch.randn((1, 16, height // 8, width // 8), generator=generator)
            padded = F.pad(latent, (0, latent.shape[-1] % 2, 0, latent.shape[-2] % 2), mode="circular")
            expected, emb, _, adaln, _, _ = prepare_dit_inputs(weights, padded, .317, torch.zeros(1, 512, 1024))
            actual, actual_emb, actual_adaln = Start(weights, height, width)(latent, torch.tensor([.317]))
            for a, e in ((actual * RESIDUAL_SCALE, expected), (actual_emb, emb), (actual_adaln, adaln)):
                torch.testing.assert_close(a, e, atol=1e-5, rtol=1e-5)
            expected_output = finish_dit(weights, expected, emb, adaln, padded.shape[-2] // 2, padded.shape[-1] // 2)[:, :, :height // 8, :width // 8]
            actual_output = Finish(weights, height, width)(actual, actual_emb, actual_adaln)
            torch.testing.assert_close(actual_output, expected_output, atol=1e-5, rtol=1e-5)
            if actual_output.shape != latent.shape:
                raise ContractError("native velocity lost the target latent shape")
            results.append({"width": width, "height": height, "tokens": expected.shape[1], "max_error": float((actual_output - expected_output).abs().max())})
    report = {"sources": recipe.sources, "source_sha256": sha256(Path(__file__)), "cases": results, "device_executed": False}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(results))


if __name__ == "__main__":
    main()
