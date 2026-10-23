"""使用 ComfyUI 自有 Python，离线导出真实 Anima 文本条件作为独立参考。"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import sys
import time

from anima_toolchain import ContractError, HERE, read_safetensors, sha256, verify_file
from model_recipe import add_recipe_arguments, load_recipe


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--comfy-root", type=Path, required=True)
    parser.add_argument("--text-encoder", type=Path, required=True)
    add_recipe_arguments(parser)
    parser.add_argument("--prompts", type=Path, default=HERE / "text_prompts.json")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("condition output already exists")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock)
    sources, base, pairs = recipe.sources, recipe.header, recipe.pairs
    verify_file(args.text_encoder, lock["models"]["text_encoder"])
    for name, expected in lock["text_reference"]["files"].items():
        if sha256(args.comfy_root / name) != expected:
            raise ContractError(f"ComfyUI text reference source mismatch: {name}")
    prompts = json.loads(args.prompts.read_text(encoding="utf-8"))
    if not isinstance(prompts, list) or not 1 <= len(prompts) <= 32 or any(not isinstance(p, str) for p in prompts):
        raise ContractError("prompt file requires a list of 1..32 strings")
    args.output.mkdir(parents=True)
    # 所有 tokenizer 文件来自已核对的本地路径，禁止依赖缺失时联网补取。
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["TRANSFORMERS_OFFLINE"] = "1"
    sys.path.insert(0, str(args.comfy_root.resolve()))
    sys.argv = ["anima-text-reference", "--cpu", "--use-pytorch-cross-attention"]
    import comfy.options
    comfy.options.enable_args_parsing()
    import torch
    import comfy.ops
    from comfy.text_encoders.anima import AnimaTokenizer, Qwen3_06BModel
    from comfy.ldm.anima.model import LLMAdapter
    from block_reference import finite_stats, load_tensors

    torch.set_num_threads(8)
    torch.use_deterministic_algorithms(True)
    operations = comfy.ops.disable_weight_init
    tokenizer = AnimaTokenizer()
    encoder = Qwen3_06BModel(device="meta", dtype=torch.float32,
        model_options={"custom_operations": operations})
    encoder_source = read_safetensors(args.text_encoder)
    encoder.transformer.load_state_dict(load_tensors(args.text_encoder, encoder_source, None, [],
        list(encoder_source["tensors"])), strict=True, assign=True)
    encoder.eval()
    adapter = LLMAdapter(device="meta", dtype=torch.float32, operations=operations)
    prefix = "net.llm_adapter."
    names = [name for name in base["tensors"] if name.startswith(prefix)]
    if len(names) != 118:
        raise ContractError("expected 118 official adapter tensors")
    adapter.load_state_dict({name.removeprefix(prefix): value for name, value in
        load_tensors(recipe.path, base, args.lora, pairs, names).items()}, strict=True, assign=True)
    adapter.eval()
    conditions = []
    with torch.inference_mode():
        for index, prompt in enumerate(prompts):
            tokens = tokenizer.tokenize_with_weights(prompt)
            qwen, t5 = tokens["qwen3_06b"], tokens["t5xxl"]
            if len(qwen) != 1 or len(t5) != 1 or any(not isinstance(v[0], int) for seq in (qwen[0], t5[0]) for v in seq):
                raise ContractError("reference accepts single-section token IDs, without textual inversion")
            if not 1 <= len(qwen[0]) <= 512 or not 1 <= len(t5[0]) <= 512:
                raise ContractError("reference token lengths must be 1..512; no automatic truncation")
            if any(weight != 1.0 for _, weight in qwen[0]):
                raise ContractError("Anima Qwen token weights must be 1")
            started = time.perf_counter()
            hidden = encoder.encode_token_weights(qwen)[0].float()
            ids = torch.tensor([[item[0] for item in t5[0]]], dtype=torch.int64)
            weights = torch.tensor([[item[1] for item in t5[0]]], dtype=torch.float32).unsqueeze(-1)
            output = adapter(hidden, ids)
            context = torch.nn.functional.pad(output * weights, (0, 0, 0, 512 - output.shape[1]))
            filename = f"condition-{index:02d}.pt"
            target = args.output / filename
            torch.save({"qwen_hidden": hidden, "t5_ids": ids, "t5_weights": weights,
                        "adapter_output": output, "context": context}, target)
            record = {"index": index, "prompt": prompt, "file": filename, "sha256": sha256(target),
                "size": target.stat().st_size, "qwen_token_ids": [item[0] for item in qwen[0]],
                "t5_token_ids": ids.flatten().tolist(), "t5_weights": weights.flatten().tolist(),
                "qwen_hidden": finite_stats(hidden), "context": finite_stats(context),
                "host_seconds": time.perf_counter() - started}
            conditions.append(record)
            print(json.dumps({"condition": index, "qwen_tokens": len(qwen[0]), "t5_tokens": len(t5[0]),
                              "context_absmax": record["context"]["absmax"]}), flush=True)
    report = {"schema_version": 1, "status": "upstream_conditions_exported", "sources": sources,
        "text_encoder": lock["models"]["text_encoder"], "text_reference": lock["text_reference"],
        "source_sha256": sha256(Path(__file__)), "prompts_sha256": sha256(args.prompts),
        "python": sys.executable, "torch_version": torch.__version__, "device": "cpu",
        "conditions": conditions, "device_executed": False,
        "limits": ["ComfyUI CPU FP32 Qwen and adapter reference, not an Android encoder implementation.",
                   "Unmasked adapter context follows upstream Anima; Qwen uses its upstream attention mask."]}
    (args.output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"output": str(args.output), "conditions": len(conditions)}), flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
