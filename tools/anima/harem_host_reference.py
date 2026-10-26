"""Harem五画布的独立张量参考；完整去噪/NPU执行仍另行验收。"""

from __future__ import annotations

from fractions import Fraction
import math
import struct

from harem_containers import Npug, require


def continuous_sigmas(steps: int) -> list[float]:
    require(type(steps) is int and steps in (6, 8, 10, 12), "HAREM_HOST_AMOD_STEPS_MISMATCH")
    # 独立有理数推导：3*(1-i/n)/(1+2*(1-i/n))，一次舍入到FP32。
    return [struct.unpack("<f", struct.pack("<f", float(Fraction(3 * (steps - i), 3 * steps - 2 * i))))[0]
            for i in range(steps)] + [0.]


def auxiliary_contract(graph: Npug) -> dict:
    auxiliary = graph.inputs[2]
    operand = graph.operands[auxiliary]
    require(operand.shape == (1, 1, 256) and operand.storage == 1 and operand.quantization == 1
            and operand.zero_point == 0 and math.isfinite(operand.scale) and operand.scale > 0,
            "HAREM_AUXILIARY_BOUNDARY_MISMATCH")
    consumers = [operation for operation in graph.operations if auxiliary in operation.inputs]
    require(len(consumers) == 112, "HAREM_AUXILIARY_CONSUMER_COUNT_MISMATCH")
    for operation in consumers:
        require(operation.code == 0 and len(operation.inputs) == 3 and operation.inputs[1] == auxiliary
                and len(operation.outputs) == 1, "HAREM_AUXILIARY_ADD_MISMATCH")
        left, result = graph.operands[operation.inputs[0]], graph.operands[operation.outputs[0]]
        require(left.storage == result.storage == 1 and left.quantization == result.quantization == 1
                and left.zero_point == result.zero_point == 0 and left.scale == result.scale,
                "HAREM_AUXILIARY_ADD_QUANTIZATION_MISMATCH")
    return {"elements": 256, "dtype": "int16", "zero_point": 0, "scale": operand.scale,
            "binding": "explicit_all_zero", "live_add_consumers": len(consumers), "input_removed": False}


def quantize(value, scale: float):
    import torch

    inverse = torch.tensor(1., dtype=torch.float32) / torch.tensor(scale, dtype=torch.float32)
    bounded = (value * inverse).clamp(-32768, 32767)
    # double仅用于精确表达FP32值的整数舍入；禁止FP32加0.5把略低于中点的值误进位。
    return (bounded.sign().double() * torch.floor(bounded.abs().double() + .5)).to(torch.int16)


def input_patches(latent):
    import torch
    _, _, height, width = latent.shape
    # reshape/permute参考与C++的逐像素索引实现独立；mask作为第17通道参与重排。
    masked = torch.cat((latent, torch.zeros(1, 1, height, width)), dim=1)
    return masked.reshape(1, 17, height // 2, 2, width // 2, 2).permute(0, 2, 4, 1, 3, 5).reshape(4032, 68)


def expected(latent, context, prediction, decoded, scales: list[float]) -> dict:
    import torch
    from sampling_reference import euler_flow_step, model_to_vae_latent

    _, _, height, width = latent.shape
    patch = input_patches(latent)
    velocity = (prediction.float() * scales[2]).reshape(height // 2, width // 2, 2, 2, 16)
    velocity = velocity.permute(4, 0, 2, 1, 3).reshape(1, 16, height, width).contiguous()
    vae = model_to_vae_latent(latent).squeeze(2).permute(0, 2, 3, 1).contiguous()
    pixels = ((decoded.float() * scales[4]).clamp(-1, 1) + 1) * 127.5
    outputs = {"patch.i16": quantize(patch, scales[0]), "condition.i16": quantize(context, scales[1]),
               "auxiliary.i16": torch.zeros(256, dtype=torch.int16), "velocity.f32": velocity,
               "vae.i16": quantize(vae, scales[3]), "rgb.u8": torch.floor(pixels.double() + .5).to(torch.uint8)}
    for steps in (6, 8, 10, 12):
        sigmas = continuous_sigmas(steps)
        current = latent.clone()
        for sigma, sigma_next in zip(sigmas, sigmas[1:]):
            current = euler_flow_step(current, velocity, sigma, sigma_next)
        outputs[f"sigmas{steps}.f32"] = torch.tensor(sigmas)
        outputs[f"euler{steps}.f32"] = current
    return outputs
