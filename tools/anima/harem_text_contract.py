"""Harem ATXW v1 的固定文本身份与名称映射，不依赖深度学习运行时。"""

from __future__ import annotations

from harem_containers import Atxw, ContainerError


TEXT_SOURCE = {
    "repository": "ledi123456789/anima-npu-dimensity9400",
    "revision": "118a106b5891a0d9a099ac3cbcadc2c618dc4d7a",
    "path": "models/miaomiao8/text.bin",
    "size": 1461438080,
    "sha256": "685e2d45d750068310a36a15de8c7b32b44312c1dc89dcaf1737bb321044e59e",
    "storage": "little_endian_fp16",
}


def tensor_contract() -> dict[str, tuple[str, tuple[int, ...]]]:
    """返回容器名 -> 数学名称/形状；不按出现顺序猜测张量用途。"""
    result = {"q.embed": ("model.embed_tokens.weight", (151936, 1024)),
              "q.norm": ("model.norm.weight", (1024,)),
              "a.embed": ("embed.weight", (32128, 1024)),
              "a.out": ("out_proj.weight", (1024, 1024)),
              "a.outb": ("out_proj.bias", (1024,)), "a.norm": ("norm.weight", (1024,))}
    qwen = {
        "in_norm": ("input_layernorm.weight", (1024,)),
        "post_norm": ("post_attention_layernorm.weight", (1024,)),
        "qn": ("self_attn.q_norm.weight", (128,)), "kn": ("self_attn.k_norm.weight", (128,)),
        "gate": ("mlp.gate_proj.weight", (3072, 1024)), "up": ("mlp.up_proj.weight", (3072, 1024)),
        "down": ("mlp.down_proj.weight", (1024, 3072)),
    }
    for short, rows, columns in (("q", 2048, 1024), ("k", 1024, 1024),
                                 ("v", 1024, 1024), ("o", 1024, 2048)):
        qwen[short] = (f"self_attn.{short}_proj.weight", (rows, columns))
    for index in range(28):
        for short, (name, shape) in qwen.items():
            result[f"q.{index}.{short}"] = (f"model.layers.{index}.{name}", shape)
    adapter = {"n_self": ("norm_self_attn.weight", (1024,)),
               "n_cross": ("norm_cross_attn.weight", (1024,)), "n_mlp": ("norm_mlp.weight", (1024,)),
               "fc1": ("mlp.0.weight", (4096, 1024)), "fc1b": ("mlp.0.bias", (4096,)),
               "fc2": ("mlp.2.weight", (1024, 4096)), "fc2b": ("mlp.2.bias", (1024,))}
    for short, name in (("sa", "self_attn"), ("ca", "cross_attn")):
        for value in ("q", "k", "v", "o"):
            adapter[f"{short}_{value}"] = (f"{name}.{value}_proj.weight", (1024, 1024))
        for value in ("q", "k"):
            adapter[f"{short}_{value}n"] = (f"{name}.{value}_norm.weight", (64,))
    for index in range(6):
        for short, (name, shape) in adapter.items():
            result[f"a.{index}.{short}"] = (f"blocks.{index}.{name}", shape)
    return result


def validate_index(index: Atxw) -> None:
    expected = tensor_contract()
    actual = {tensor.name: tensor.shape for tensor in index.tensors}
    if (not index.complete_file or index.total_bytes != TEXT_SOURCE["size"] or index.payload_offset != 10880 or
            len(index.tensors) != len(expected) or actual != {name: shape for name, (_, shape) in expected.items()}):
        raise ContainerError("HAREM_TEXT_TENSOR_CONTRACT_MISMATCH")
