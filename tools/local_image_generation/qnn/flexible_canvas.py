"""2048内原生画布的宿主研究合同与资源下界；不声明生产QNN支持。"""
from __future__ import annotations

from dataclasses import asdict, dataclass


KEY_CAPACITIES = (256, 512, 1024, 2048, 4096, 8192, 16384)


@dataclass(frozen=True)
class Canvas:
    width: int
    height: int

    def __post_init__(self):
        if any(type(v) is not int or not 8 <= v <= 2048 or v % 8 for v in (self.width, self.height)):
            raise ValueError("width/height must be 8-aligned integers in [8,2048]")

    @property
    def grid(self):
        return (self.height + 15) // 16, (self.width + 15) // 16

    @property
    def tokens(self):
        height, width = self.grid
        return height * width

    @property
    def key_capacity(self):
        return next(n for n in KEY_CAPACITIES if n >= self.tokens)


def plan(canvas: Canvas, *, query_tile: int = 128, token_tile: int = 512,
         steps: int = 8, rpc_microseconds: float | None = None) -> dict:
    """报告明确的候选调度成本，不能把张量字节数当作进程峰值或设备耗时。"""
    if (type(query_tile) is not int or not 1 <= query_tile <= 512 or
            type(token_tile) is not int or not 1 <= token_tile <= 1024 or
            type(steps) is not int or not 1 <= steps <= 100):
        raise ValueError("invalid tile size or steps")
    if rpc_microseconds is not None:
        import math
        if not math.isfinite(rpc_microseconds) or rpc_microseconds < 0:
            raise ValueError("RPC time must be measured, finite and nonnegative")
    n, cap, d, heads = canvas.tokens, canvas.key_capacity, 2048, 16
    query_calls = (n + query_tile - 1) // query_tile
    token_calls = (n + token_tile - 1) // token_tile
    # 候选每层两次token局部图（QKV、cross/MLP）及query注意力图；
    # 不含时间调制、文本KV准备、VAE、同步与载入，因此调用数也不是完整推理计数。
    calls = 28 * steps * (2 * token_calls + query_calls)
    useful_pairs = n * n
    executed_pairs = query_calls * query_tile * cap
    return {
        "canvas": asdict(canvas), "grid": list(canvas.grid), "tokens": n, "key_capacity": cap,
        "query_tile": query_tile, "token_tile": token_tile, "steps": steps,
        "self_attention_pair_overhead": executed_pairs / useful_pairs,
        "max_capacity_pair_overhead": 16384 ** 2 / useful_pairs,
        "tensor_payload_bytes": {
            "one_hidden_fp32": n * d * 4,
            "hidden_ping_pong_fp32": 2 * n * d * 4,
            "self_qkv_fp32": 3 * n * d * 4,
            "attention_kv_capacity_fp32": 2 * cap * d * 4,
            "one_score_tile_fp16": heads * query_tile * cap * 2,
            "full_dit_scores_fp16": heads * n * n * 2,
            # VAE的latent网格不是DiT的2x2 patch网格。
            "full_vae_scores_fp16": (canvas.width // 8 * (canvas.height // 8)) ** 2 * 2,
            "output_rgb_u8": canvas.width * canvas.height * 3,
        },
        "candidate_dit_graph_calls": calls,
        "rpc_only_seconds": None if rpc_microseconds is None else calls * rpc_microseconds / 1e6,
        "device_executed": False,
        "limits": ["Payloads overlap in lifetime; do not sum them as a peak memory estimate.",
                   "Excludes graph weights, compiler workspace, backend copies, driver/DSP memory and VAE features.",
                   "Graph-call estimate is a candidate schedule, not production or device timing."],
    }
