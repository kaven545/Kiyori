"""使用指定 ComfyUI 自有 Python/依赖，在 CPU 上独立核对完整 DiT 前向。"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time

from anima_toolchain import ContractError, HERE, sha256
from model_recipe import add_recipe_arguments, load_recipe


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--comfy-root", type=Path, required=True)
    add_recipe_arguments(parser)
    parser.add_argument("--reference", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("upstream verification output already exists")
    expected_report = json.loads((args.reference / "report.json").read_text(encoding="utf-8"))
    fixture_path = args.reference / "reference.pt"
    if sha256(fixture_path) != expected_report["artifacts"]["reference.pt"]["sha256"]:
        raise ContractError("reference fixture hash mismatch")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    if sources != expected_report["sources"]:
        raise ContractError("upstream and own reference must use identical verified sources")
    for name, expected in lock["dit_reference"]["files"].items():
        if sha256(args.comfy_root / name) != expected:
            raise ContractError(f"ComfyUI DiT reference source mismatch: {name}")
    args.output.mkdir(parents=True)
    sys.path.insert(0, str(args.comfy_root.resolve()))
    sys.argv = ["anima-upstream-verification", "--cpu", "--use-pytorch-cross-attention"]
    import comfy.options
    comfy.options.enable_args_parsing()
    import torch
    from torch import nn
    import comfy.ops
    from comfy.ldm.cosmos.predict2 import Block, MiniTrainDIT
    from block_reference import load_block, load_tensors
    from dit_reference import OUTER_NAMES, finite_stats

    torch.set_num_threads(expected_report["threads"])
    torch.use_deterministic_algorithms(True)
    fixture = torch.load(fixture_path, map_location="cpu", weights_only=True)
    operations = comfy.ops.disable_weight_init
    model = MiniTrainDIT(max_img_h=240, max_img_w=240, max_frames=128,
        in_channels=16, out_channels=16, patch_spatial=2, patch_temporal=1,
        model_channels=2048, num_blocks=0, num_heads=16, crossattn_emb_channels=1024,
        pos_emb_cls="rope3d", use_adaln_lora=True, adaln_lora_dim=256,
        rope_h_extrapolation_ratio=4., rope_w_extrapolation_ratio=4.,
        # RoPE 的 non-persistent arange buffers 必须真实构建；仅逐 block 使用 meta 权重。
        rope_enable_fps_modulation=False, device="cpu", dtype=torch.float32, operations=operations)
    outer = load_tensors(recipe.path, base, args.lora, pairs, list(OUTER_NAMES))
    model.load_state_dict({name.removeprefix("net."): value for name, value in outer.items()}, strict=True, assign=True)
    del outer
    block_stats = {}
    class StreamingBlock(nn.Module):
        def __init__(self, index: int) -> None:
            super().__init__()
            self.index = index

        def forward(self, *inputs, **kwargs):
            block = Block(x_dim=2048, context_dim=1024, num_heads=16, use_adaln_lora=True,
                          adaln_lora_dim=256, device="meta", dtype=torch.float32, operations=operations)
            block.load_state_dict(load_block(recipe.path, base, args.lora, pairs, self.index), strict=True, assign=True)
            output = block(*inputs, **kwargs)
            block_stats[str(self.index)] = finite_stats(output)
            print(json.dumps({"upstream_block": self.index, **block_stats[str(self.index)]}), flush=True)
            return output
    model.blocks = nn.ModuleList(StreamingBlock(index) for index in range(28))
    model.eval()
    started = time.perf_counter()
    with torch.inference_mode():
        actual = model(fixture["latent"].unsqueeze(2), torch.tensor([fixture["timestep"]]), fixture["context"]).squeeze(2)
    elapsed = time.perf_counter() - started
    finite_stats(actual)
    expected = fixture["prediction"]
    if actual.shape != expected.shape:
        raise ContractError("upstream prediction shape mismatch")
    error = actual.double() - expected.double()
    relative_rmse = float((error.square().sum() / expected.double().square().sum()).sqrt())
    max_error = float(error.abs().max())
    report = {"schema_version": 1, "sources": sources, "torch_version": torch.__version__,
        "python": sys.executable, "device": "cpu", "blocks_executed": len(block_stats),
        "upstream_reference": lock["dit_reference"],
        "upstream_files": {name: sha256(args.comfy_root / name) for name in lock["dit_reference"]["files"]},
        "verification_source_sha256": sha256(Path(__file__)), "reference_report_sha256": sha256(args.reference / "report.json"),
        "relative_rmse": relative_rmse, "max_absolute_error": max_error,
        "relative_rmse_limit": .00001, "host_seconds": elapsed, "block_activations": block_stats,
        "passed": relative_rmse <= .00001 and len(block_stats) == 28,
        "limits": ["Same safetensors loader and FP32 LoRA merge, independent upstream forward/math.",
            "Synthetic conditions and a single timestep; not image quality or NPU validation."]}
    (args.output / "comparison.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8", newline="\n")
    if not report["passed"]:
        raise ContractError(f"upstream parity failed: relative RMSE {relative_rmse}")
    print(json.dumps({"passed": True, "relative_rmse": relative_rmse, "max_absolute_error": max_error}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
