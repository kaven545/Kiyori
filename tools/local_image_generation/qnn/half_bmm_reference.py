"""宿主显式注意力的FP32矩阵累加、FP16输入输出；不模拟HTP累加器。"""
import torch
from torch.utils._python_dispatch import TorchDispatchMode


class HalfBmmWithFp32Accumulator(TorchDispatchMode):
    """保留每次BMM后的half舍入/溢出，避免CPU软件half BMM的高昂耗时。"""
    def __init__(self):
        super().__init__()
        self.calls = 0

    def __torch_dispatch__(self, func, types, args=(), kwargs=None):
        kwargs = kwargs or {}
        # inference_mode直接分派matmul，不一定分解为bmm；两种入口必须同时覆盖。
        if (func in (torch.ops.aten.bmm.default, torch.ops.aten.matmul.default) and len(args) == 2 and not kwargs and
                all(value.device.type == "cpu" and value.dtype == torch.float16 for value in args)):
            self.calls += 1
            return func(args[0].float(), args[1].float()).half()
        return func(*args, **kwargs)
