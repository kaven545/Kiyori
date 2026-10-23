"""固定 2x nearest-exact 的等价 ONNX 表达；不提供未知倍率的近似。"""

from __future__ import annotations


def register_exact_2x(torch) -> None:
    if torch.__version__ != "2.9.1+cu130":
        raise ValueError("nearest-exact lowering requires pinned reference torch")
    from torch.onnx import symbolic_helper

    def symbolic(graph, value, output_size, scale_h=None, scale_w=None):
        if scale_w is None:
            factors = symbolic_helper._parse_arg(scale_h, "fs")
            if len(factors) != 2:
                raise ValueError("nearest-exact requires two explicit scales")
            height_scale, width_scale = factors
        else:
            height_scale = symbolic_helper._parse_arg(scale_h, "f")
            width_scale = symbolic_helper._parse_arg(scale_w, "f")
        dimensions = symbolic_helper._get_tensor_sizes(value)
        sizes = None if symbolic_helper._is_none(output_size) else symbolic_helper._parse_arg(output_size, "is")
        if (height_scale != 2.0 or width_scale != 2.0 or dimensions is None or len(dimensions) != 4
                or any(type(size) is not int or size <= 0 for size in dimensions)
                or (sizes is not None and sizes != [dimensions[2] * 2, dimensions[3] * 2])):
            raise ValueError("only statically verified 2x nearest-exact is supported")
        # 对整数 i，floor((i+.5)/2) == floor(i/2)：固定 2x 时采样索引完全相同，
        # 无浮点加权；其他倍率/尺寸不在此合同内，不能无声使用本表达。
        roi = graph.op("Constant", value_t=torch.tensor([], dtype=torch.float32))
        scales = graph.op("Constant", value_t=torch.tensor([1., 1., 2., 2.], dtype=torch.float32))
        return graph.op("Resize", value, roi, scales, mode_s="nearest",
                        coordinate_transformation_mode_s="asymmetric", nearest_mode_s="floor")

    torch.onnx.register_custom_op_symbolic("aten::_upsample_nearest_exact2d", symbolic, 17)
