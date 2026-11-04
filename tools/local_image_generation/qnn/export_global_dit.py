"""从已数值验证的全局 block 模板装配完整两段 Anima DiT；不调用 SDK，不声称设备已执行。"""
from __future__ import annotations

import argparse
import copy
import json
import math
from pathlib import Path
import time

from export_global_block import ANIMA
import onnx
from onnx import TensorProto, helper, numpy_helper
import torch
from torch.nn import functional as F
from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, sha256
from block_reference import load_block, load_tensors
from dit_reference import OUTER_NAMES
from model_recipe import add_recipe_arguments, load_recipe
from fp16_math import PRECISION, RESIDUAL_SCALE, stable_layer_norm, stable_rms_norm


class Outer(torch.nn.Module):
    def __init__(self, weights, height, width):
        super().__init__()
        self.height, self.width = height, width
        for name, value in weights.items():
            self.register_buffer(name.removeprefix("net.").replace(".", "__"), value)
        self.register_buffer("frequency", (-math.log(10000) * torch.arange(1024, dtype=torch.float32) / 1024).exp().reshape(1, 1, 1024))

    def weight(self, name):
        return getattr(self, name.replace(".", "__"))

    def time(self, timestamp):
        angle = timestamp.reshape(1, 1, 1) * self.frequency
        sample = torch.cat((angle.cos(), angle.sin()), -1)
        shared = F.linear(F.silu(F.linear(sample, self.weight("t_embedder.1.linear_1.weight"))), self.weight("t_embedder.1.linear_2.weight"))
        return sample, shared


class Start(Outer):
    def forward(self, sample, timestamp):
        # 与上游非 tracing 推理相同的 circular patch padding；只移除补齐的 latent 边界，
        # 不先生成 1088 图片再裁剪到 1080。VAE 接收的仍是恰好 135 行 latent。
        if self.height % 16:
            sample = torch.cat((sample, sample[:, :, :1]), dim=2)
        if self.width % 16:
            sample = torch.cat((sample, sample[:, :, :, :1]), dim=3)
        height, width = sample.shape[-2:]
        padded = torch.cat((sample, torch.zeros_like(sample[:, :1])), dim=1)
        patches = padded.reshape(1, 17, height // 2, 2, width // 2, 2).permute(0, 2, 4, 1, 3, 5).reshape(1, height * width // 4, 68)
        hidden = F.linear(patches, self.weight("x_embedder.proj.1.weight") / RESIDUAL_SCALE)
        embedding, adaln = self.time(timestamp)
        embedding = stable_rms_norm(embedding, self.weight("t_embedding_norm.weight"))
        return hidden, embedding, adaln


class Shared(Outer):
    def forward(self, timestamp):
        return self.time(timestamp)[1]


class Finish(Outer):
    def forward(self, hidden, emb, adaln):
        modulation = F.linear(F.linear(F.silu(emb), self.weight("final_layer.adaln_modulation.1.weight")), self.weight("final_layer.adaln_modulation.2.weight"))
        shift, scale = (modulation + adaln[:, :, :4096]).chunk(2, -1)
        tokens = F.linear(stable_layer_norm(hidden) * (1 + scale) + shift, self.weight("final_layer.linear.weight"))
        grid_h, grid_w = (self.height + 15) // 16, (self.width + 15) // 16
        latent = tokens.reshape(1, grid_h, grid_w, 2, 2, 16).permute(0, 5, 1, 3, 2, 4).reshape(1, 16, grid_h * 2, grid_w * 2)
        return latent[:, :, :self.height // 8, :self.width // 8]


def rename(graph, mapping):
    for node in graph.node:
        for field in (node.input, node.output):
            for i, name in enumerate(field):
                field[i] = mapping.get(name, name)
    for item in [*graph.input, *graph.output, *graph.value_info, *graph.initializer]:
        item.name = mapping.get(item.name, item.name)


def tensor(name, shape):
    return helper.make_tensor_value_info(name, TensorProto.FLOAT, shape)


def export_outer(module, inputs, names, outputs, path):
    with torch.inference_mode():
        torch.onnx.export(module.eval(), inputs, str(path), input_names=names, output_names=outputs,
            dynamo=False, opset_version=17, do_constant_folding=False)
    return onnx.load(str(path)).graph


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument("--template", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--part", type=int, choices=(1, 2), required=True)
    parser.add_argument("--segment", type=int, choices=range(7), help="Explicit two-layer graph within one half (0..6)")
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION:
        raise ContractError("requires a new output and pinned project Torch")
    torch.set_num_threads(8)
    lock = json.loads((ANIMA / "source_lock.json").read_text(encoding="utf-8"))
    recipe = load_recipe(args, lock, distilled=True)
    record = json.loads((args.template / "report.json").read_text(encoding="utf-8"))
    template_path = args.template / "block.onnx"
    declared = next(row for row in record["artifacts"] if row["file"] == "block.onnx")
    if (not record.get("named_weight_template") or record.get("precision_contract") != PRECISION or record["sources"] != recipe.sources or
            record["source_sha256"].get("export_global_block.py") != sha256(Path(__file__).with_name("export_global_block.py")) or
            record["source_sha256"].get("fp16_math.py") != sha256(Path(__file__).with_name("fp16_math.py")) or
            declared["sha256"] != sha256(template_path)):
        raise ContractError("template identity/recipe does not match")
    height, width, tokens = record["height"], record["width"], record["global_tokens"]
    template = onnx.load(str(template_path)).graph
    args.output.mkdir(parents=True)
    started = time.perf_counter()
    weights = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
    timestamp = torch.tensor([.5])
    hidden = torch.zeros(1, tokens, 2048)
    emb, adaln = torch.zeros(1, 1, 2048), torch.zeros(1, 1, 6144)
    first = args.part == 1 and args.segment in (None, 0)
    last = args.part == 2 and args.segment in (None, 6)
    graph_name = f"unet_part{args.part}" + (f"_g{args.segment:02d}" if args.segment is not None else "")
    if first:
        graph = export_outer(Start(weights, height, width), (torch.zeros(1, 16, height // 8, width // 8), timestamp),
            ["sample", "timestamp"], ["initial_hidden", "emb", "adaln"], args.output / "outer.onnx")
        graph_inputs = [tensor("sample", [1, 16, height // 8, width // 8]), tensor("timestamp", [1]), tensor("encoder_hidden_states", [1, 512, 1024])]
        previous, context = "initial_hidden", "encoder_hidden_states"
    else:
        graph = export_outer(Shared(weights, height, width), (timestamp,), ["timestamp"], ["adaln"], args.output / "shared.onnx")
        graph_inputs = [tensor("hidden", [1, tokens, 2048]), tensor("emb", [1, 1, 2048]), tensor("timestamp", [1]), tensor("context", [1, 512, 1024])]
        previous, context = "hidden", "context"
    nodes, initializers = list(graph.node), list(graph.initializer)
    covered = []
    begin = (args.part - 1) * 14 + (args.segment * 2 if args.segment is not None else 0)
    end = begin + (2 if args.segment is not None else 14)
    for index in range(begin, end):
        block = copy.deepcopy(template)
        values = load_block(recipe.path, recipe.header, args.lora, recipe.pairs, index)
        names = {name.replace(".", "__"): value for name, value in values.items()}
        replaced = set()
        for item in block.initializer:
            if item.name in names:
                original_name = item.name
                value = names[original_name]
                if list(item.dims) != list(value.shape):
                    raise ContractError("block initializer shape mismatch")
                item.CopyFrom(numpy_helper.from_array(value.numpy(), name=original_name))
                replaced.add(original_name)
        if replaced != set(names):
            raise ContractError("full block weight coverage is not exact")
        block = onnx.compose.add_prefix_graph(block, f"b{index}/", inplace=True)
        rename(block, {f"b{index}/hidden": previous, f"b{index}/emb": "emb", f"b{index}/adaln": "adaln", f"b{index}/context": context})
        previous = f"b{index}/out_hidden"
        nodes.extend(block.node); initializers.extend(block.initializer)
        covered.append(index)
        del block, values, names
        print(f"assembled block {index}", flush=True)
    if not last:
        hidden_output = "out_hidden" if args.segment is not None else "hidden"
        nodes.append(helper.make_node("Identity", [previous], [hidden_output]))
        graph_outputs = [tensor(hidden_output, [1, tokens, 2048])]
        if first:
            graph_outputs.append(tensor("emb", [1, 1, 2048]))
    else:
        final = export_outer(Finish(weights, height, width), (hidden, emb, adaln), ["last_hidden", "emb", "adaln"], ["out_sample"], args.output / "finish.onnx")
        final = onnx.compose.add_prefix_graph(final, "finish/", inplace=True)
        rename(final, {"finish/last_hidden": previous, "finish/emb": "emb", "finish/adaln": "adaln", "finish/out_sample": "out_sample"})
        nodes.extend(final.node); initializers.extend(final.initializer)
        graph_outputs = [tensor("out_sample", [1, 16, height // 8, width // 8])]
    combined = helper.make_graph(nodes, graph_name, graph_inputs, graph_outputs, initializer=initializers)
    model = helper.make_model(combined, opset_imports=[helper.make_opsetid("", 17)], producer_name="Kiyori audited global Anima export", ir_version=9)
    path = args.output / f"{graph_name}.onnx"
    onnx.save_model(model, str(path), save_as_external_data=True, all_tensors_to_one_file=True, location=f"{graph_name}.data", size_threshold=1024)
    onnx.checker.check_model(str(path))
    report = {"schema": 1, "sources": recipe.sources, "template_report_sha256": sha256(args.template / "report.json"),
        "width": width, "height": height, "global_tokens": tokens, "blocks": covered, "query_chunk": record["query_chunk"],
        "keys_per_query": tokens, "part": args.part, "segment": args.segment, "graph_name": graph_name, "seconds": time.perf_counter() - started,
        "source_sha256": sha256(Path(__file__)), "precision_contract": PRECISION,
        "math_sha256": sha256(Path(__file__).with_name("fp16_math.py")), "qnn_compiled": False, "device_executed": False,
        "artifacts": [{"file": p.name, "bytes": p.stat().st_size, "sha256": sha256(p)} for p in sorted(args.output.iterdir())]}
    (args.output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"part": args.part, "seconds": report["seconds"], "blocks": covered}), flush=True)


if __name__ == "__main__":
    main()
