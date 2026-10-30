"""Anima HTP的显式数值合同：缩放残差表示及不溢出平方的归一化，不截断激活。"""
import torch

RESIDUAL_SCALE = 128.0
PRECISION = "fp16_scaled_residual_128_stable_norm_v1"


def stable_rms_norm(value, weight, epsilon_scale=1.0):
    # 先以每行最大绝对值归一化，再平方；含全零输入的epsilon项也在相同单位下计算。
    # 直接在FP16平方256以上的Q/K会变Inf；此式与原RMSNorm数学等价。
    magnitude = value.abs().amax(dim=-1, keepdim=True).clamp_min(1e-3)
    unit = value / magnitude
    # 先除magnitude再换残差单位，避免保存小于FP16正规数的epsilon_root常量。
    # clamp下界为1e-3，零行的epsilon平方=1/128²仍是正规数；非零行的unit方差提供下界。
    epsilon = (torch.full_like(magnitude, 1e-3) / magnitude) / epsilon_scale
    return unit * torch.rsqrt(unit.square().mean(-1, keepdim=True) + epsilon.square()) * weight


def stable_layer_norm(value, residual_scale=RESIDUAL_SCALE):
    centered = value - value.mean(-1, keepdim=True)
    # value保存原残差/residual_scale，epsilon也必须随单位变化；不能仍使用1e-6。
    return stable_rms_norm(centered, 1.0, residual_scale)
