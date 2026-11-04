"""导出 Anima 全局注意力 block，验证目标尺寸 QNN 编译的真实前提，不产出完整模型包。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys
import time

ANIMA = Path(__file__).resolve().parents[2] / "anima"
sys.path.insert(0, str(ANIMA))

import torch
from torch.nn import functional as F
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, sha256
from block_reference import AnimaBlockReference, load_block, rotate_split_half
from dit_reference import image_rope
from model_recipe import add_recipe_arguments, load_recipe
from fp16_math import PRECISION, RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm


def global_attention(query, key, value, chunk: int):
    """仅分割 query 的计算批次；每个 query 仍访问整幅图的全部 K/V，不能改成局部窗口。"""
    return torch.cat([
        ((query[:, :, start:start + chunk] * (query.shape[-1] ** -.5)) @ key.transpose(-1, -2)).softmax(-1) @ value
        for start in range(0, query.shape[2], chunk)
    ], dim=2)


class GlobalBlock(AnimaBlockReference):
    def __init__(self, weights, height: int, width: int, chunk: int):
        super().__init__(weights)
        self.chunk = chunk
        cosine, sine = image_rope(height, width)
        self.register_buffer("cosine", cosine)
        self.register_buffer("sine", sine)

    def attention(self, value, context, name, cosine=None, sine=None):
        batch, tokens, _ = value.shape
        q = self.linear(value, name + ".q_proj").reshape(batch, tokens, self.heads, self.head_dimension)
        k = self.linear(context, name + ".k_proj").reshape(batch, context.shape[1], self.heads, self.head_dimension)
        v = self.linear(context, name + ".v_proj").reshape(batch, context.shape[1], self.heads, self.head_dimension)
        q = stable_rms_norm(q, self.weight(name + ".q_norm.weight"))
        k = stable_rms_norm(k, self.weight(name + ".k_norm.weight"))
        if cosine is not None:
            q, k = rotate_split_half(q, cosine, sine), rotate_split_half(k, cosine, sine)
        result = global_attention(q.transpose(1, 2), k.transpose(1, 2), v.transpose(1, 2), self.chunk)
        return self.linear(result.transpose(1, 2).reshape(batch, tokens, self.dimension), name + ".output_proj")

    def forward(self, hidden, emb, context, adaln):
        # 所有图间hidden保持原残差/128；分支gate先换算单位，避免先乘出Inf再除。
        for name in ("self_attn", "cross_attn", "mlp"):
            shift, scale, gate = self.modulation(emb, adaln, name)
            value = stable_layer_norm(hidden) * (1 + scale) + shift
            if name == "mlp":
                branch = self.linear(F.gelu(self.linear(value, "mlp.layer1")), "mlp.layer2")
            else:
                branch = self.attention(value, value if name == "self_attn" else context, name,
                    self.cosine if name == "self_attn" else None,
                    self.sine if name == "self_attn" else None)
            hidden = hidden + (gate / RESIDUAL_SCALE) * branch
        return hidden


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--width", type=int, required=True)
    parser.add_argument("--height", type=int, required=True)
    parser.add_argument("--query-chunk", type=int, default=128)
    parser.add_argument("--block", type=int, default=0)
    parser.add_argument("--template", action="store_true", help="Preserve named weight initializers for audited full-model assembly")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if (args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION or not 0 <= args.block < 28 or
            not 1 <= args.query_chunk <= 512 or any(v < 128 or v > 2048 or v % 8 for v in (args.width, args.height))):
        raise ContractError("requires a new output, pinned Torch, valid block and 8-aligned target canvas")
    torch.set_num_threads(8)
    lock = json.loads((ANIMA / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    grid_h, grid_w = (args.height + 15) // 16, (args.width + 15) // 16
    tokens = grid_h * grid_w
    module = GlobalBlock(load_block(recipe.path, recipe.header, args.lora, recipe.pairs, args.block), grid_h, grid_w, args.query_chunk).eval()
    generator = torch.Generator().manual_seed(42)
    inputs = tuple(torch.randn(shape, generator=generator) for shape in
        ((1, tokens, 2048), (1, 1, 2048), (1, 512, 1024), (1, 1, 6144)))
    args.output.mkdir(parents=True)
    started = time.perf_counter()
    with torch.inference_mode():
        actual = module(*inputs)
    if not torch.isfinite(actual).all():
        raise ContractError("nonfinite global block result")
    torch.save({"inputs": inputs, "output": actual}, args.output / "reference.pt")
    with torch.inference_mode():
        torch.onnx.export(module, inputs, str(args.output / "block.onnx"), dynamo=False, opset_version=17,
            input_names=["hidden", "emb", "context", "adaln"], output_names=["out_hidden"], external_data=True,
            do_constant_folding=not args.template)
    import onnx
    graph = onnx.load(str(args.output / "block.onnx"))
    onnx.checker.check_model(graph)
    report = {"schema": 1, "sources": recipe.sources, "width": args.width, "height": args.height,
        "latent_shape": [1, 16, args.height // 8, args.width // 8], "patch_grid": [grid_h, grid_w],
        "global_tokens": tokens, "query_chunk": args.query_chunk, "keys_per_query": tokens,
        "block": args.block, "seconds": time.perf_counter() - started,
        "named_weight_template": args.template, "precision_contract": PRECISION,
        "source_sha256": {p.name: sha256(p) for p in (Path(__file__), Path(__file__).with_name("fp16_math.py"), ANIMA / "block_reference.py", ANIMA / "dit_reference.py", ANIMA / "source_lock.json")},
        "artifacts": [{"file": p.name, "bytes": p.stat().st_size, "sha256": sha256(p)} for p in sorted(args.output.iterdir())],
        "complete_model": False, "qnn_compiled": False, "device_executed": False,
        "limits": ["Single-block prerequisite, not an installable model or generation quality proof.",
            "1080 pixel height requires the full pipeline's explicit latent patch-padding/unpatch contract."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"global_tokens": tokens, "seconds": report["seconds"], "complete_model": False}))


if __name__ == "__main__":
    main()
