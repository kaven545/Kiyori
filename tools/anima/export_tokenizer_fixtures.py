"""导出锁定双 tokenizer JSON 与 ComfyUI 真实语料对照，完全离线。"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import shutil
import sys

from anima_toolchain import ContractError, HERE, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--comfy-root", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError("tokenizer fixture output must be new")
    lock = json.loads((HERE / "source_lock.json").read_text(encoding="utf-8"))
    upstream = lock["text_reference"]["files"]
    if any(sha256(args.comfy_root / name) != value for name, value in upstream.items()):
        raise ContractError("upstream text/tokenizer source mismatch")
    own_hash = sha256(Path(__file__))
    os.environ["HF_HUB_OFFLINE"] = "1"
    os.environ["TRANSFORMERS_OFFLINE"] = "1"
    sys.path.insert(0, str(args.comfy_root.resolve()))
    sys.argv = ["anima-tokenizer-fixtures", "--cpu", "--use-pytorch-cross-attention"]
    import comfy.options
    comfy.options.enable_args_parsing()
    import numpy as np
    import tokenizers
    from transformers import Qwen2TokenizerFast
    from comfy.text_encoders.anima import AnimaTokenizer
    if tokenizers.__version__ != "0.22.2":
        raise ContractError("requires reference tokenizers 0.22.2")
    args.output.mkdir(parents=True)
    qwen_source = args.output / "qwen-source"
    qwen_source.mkdir()
    for filename in ("vocab.json", "merges.txt", "tokenizer_config.json"):
        path = args.comfy_root / "comfy/text_encoders/qwen25_tokenizer" / filename
        shutil.copyfile(path, qwen_source / filename)
    fast = Qwen2TokenizerFast.from_pretrained(str(qwen_source), local_files_only=True)
    fast.backend_tokenizer.save(str(args.output / "qwen-tokenizer.json"))
    shutil.copyfile(args.comfy_root / "comfy/text_encoders/t5_tokenizer/tokenizer.json", args.output / "t5-tokenizer.json")
    prompts = ["1girl, blonde hair, blue eyes, white dress, flower garden, masterpiece",
        "anime girl holding a transparent umbrella, rainy street, warm streetlights",
        "动漫女孩撑着透明雨伞，雨夜街道，温暖的路灯", "一只猫，窗边，午后阳光", "a", "猫", "🙂 café 日本語 한글",
        "red hair, (blue eyes:1.2), white dress", "((flowers))", "((a:2):3)", r"literal \(parentheses\)",
        "a (unclosed", "unmatched) text", "(weight:bad)", "(negative:-0.5)", "(zero:0)",
        "a\tb\nc", "a\u200bb", "ＡＢＣ ① ㍍ ﬁ", "e\u0301 café", "a\u00a0b", "   leading and trailing   ",
        "1girl BREAK 1boy", "foo embedding:style", "embedding:style", "English中文mixed123_+-/\\", "<extra_id_0> sketch",
        "a " * 250, "x\r\ny", "(red: 1.25 )", "a (b (c)) d"]
    rejected = [("", "ANIMA_PROMPT_INVALID"), (" \n\t", "ANIMA_PROMPT_INVALID"),
        ("a\0b", "ANIMA_PROMPT_INVALID"), ("(a:NaN)", "ANIMA_PROMPT_WEIGHT_INVALID"),
        ("a " * 256, "ANIMA_PROMPT_TOKEN_LIMIT"), ("a " * 600, "ANIMA_PROMPT_TOKEN_LIMIT"),
        ("(" * 33 + "a" + ")" * 33, "ANIMA_PROMPT_NESTING_LIMIT")]
    tokenizer = AnimaTokenizer()
    records = []
    for index, prompt in enumerate(prompts):
        values = tokenizer.tokenize_with_weights(prompt)
        qwen, t5 = values["qwen3_06b"], values["t5xxl"]
        if len(qwen) != 1 or len(t5) != 1 or any(not 1 <= len(group[0]) <= 512 for group in (qwen, t5)):
            raise ContractError(f"valid corpus index {index} exceeds fixed single-section contract: {len(qwen)=}, {len(t5)=}")
        records.append({"index": index, "qwenIds": [item[0] for item in qwen[0]],
            "t5Ids": [item[0] for item in t5[0]], "t5Weights": [float(np.float32(item[1])) for item in t5[0]]})
    for prompt, error in rejected:
        records.append({"index": len(prompts), "error": error})
        prompts.append(prompt)
    (args.output / "prompts.json").write_text(json.dumps(prompts, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    artifacts = {name: {"bytes": (args.output / name).stat().st_size, "sha256": sha256(args.output / name)}
        for name in ("qwen-tokenizer.json", "t5-tokenizer.json", "prompts.json")}
    if own_hash != sha256(Path(__file__)) or any(sha256(args.comfy_root / name) != value for name, value in upstream.items()):
        raise ContractError("tokenizer fixture source changed during export")
    report = {"status": "upstream_tokenizer_fixtures_exported", "schema_version": 1, "source_sha256": own_hash,
        "upstream_source_sha256": upstream, "tokenizers_version": tokenizers.__version__, "records": records,
        "artifacts": artifacts, "device_executed": False,
        "limits": ["Locked local ComfyUI tokenizer reference; not an Android execution test.",
                   "Corpus includes weights, Unicode, whitespace, long input and explicit rejected contracts."]}
    (args.output / "report.json").write_text(json.dumps(report, indent=2, allow_nan=False) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"status": report["status"], "cases": len(records), "valid": len(records) - len(rejected)}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
