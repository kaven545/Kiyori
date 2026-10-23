from __future__ import annotations

import unittest
import json
from pathlib import Path
import tempfile

import torch

from anima_toolchain import ContractError, sha256
from sampling_reference import LATENT_MEAN, LATENT_STD, euler_flow_step, load_sampling_trajectory, model_to_vae_latent, simple_flow_sigmas
from model_recipe import turbo_sources


class SamplingReferenceTest(unittest.TestCase):
    def test_scheduler_uses_discrete_table_and_includes_exact_endpoints(self) -> None:
        sigmas = simple_flow_sigmas(8)
        expected = torch.tensor([1., 21 / 22, .9, 5 / 6, .75, 9 / 14, .5, .3, 0.])
        torch.testing.assert_close(sigmas, expected, atol=1e-7, rtol=1e-7)
        # 12 步的第二个 t 是 0.917，不能用连续网格的 11/12 替代。
        value = simple_flow_sigmas(12)[1]
        self.assertAlmostEqual(float(value), 3 * .917 / (1 + 2 * .917), places=6)
        self.assertEqual(float(sigmas[0]), 1.)
        self.assertEqual(float(sigmas[-1]), 0.)
        self.assertTrue(bool((sigmas[:-1] > sigmas[1:]).all()))

    def test_euler_sign_and_final_zero_step_follow_flow_velocity(self) -> None:
        initial = torch.full((1, 16, 2, 4), 3.)
        velocity = torch.full_like(initial, 2.)
        actual = initial
        sigmas = simple_flow_sigmas(8)
        for sigma, next_sigma in zip(sigmas[:-1], sigmas[1:]):
            actual = euler_flow_step(actual, velocity, float(sigma), float(next_sigma))
        torch.testing.assert_close(actual, torch.ones_like(actual), atol=5e-7, rtol=0)
        # 时间步为零是终点，不允许再调用速度模型或除以零。
        with self.assertRaises(ContractError):
            euler_flow_step(initial, velocity, 0., 0.)

    def test_channel_scaling_and_single_frame_dimension(self) -> None:
        latent = torch.ones(1, 16, 2, 4)
        actual = model_to_vae_latent(latent)
        self.assertEqual(actual.shape, (1, 16, 1, 2, 4))
        # 常量分别转为 FP32 后再相加，避免把 Python double 求和误当作 FP32 的逐位参考。
        expected = torch.tensor(LATENT_MEAN) + torch.tensor(LATENT_STD)
        torch.testing.assert_close(actual[0, :, 0, 0, 0], expected, atol=0, rtol=0)
        zero = model_to_vae_latent(torch.zeros_like(latent))
        torch.testing.assert_close(zero[0, :, 0, 0, 0], torch.tensor(LATENT_MEAN), atol=0, rtol=0)

    def test_invalid_scheduler_latent_velocity_and_nan_are_rejected(self) -> None:
        for steps, shift in ((0, 3.), (1001, 3.), (8, 0.), (8, float("nan")), (True, 3.)):
            with self.assertRaises(ContractError):
                simple_flow_sigmas(steps, shift)
        latent = torch.ones(1, 16, 2, 4)
        for sigma, next_sigma in ((.5, .5), (.5, .6), (1.1, 0.), (1., float("nan"))):
            with self.assertRaises(ContractError):
                euler_flow_step(latent, latent, sigma, next_sigma)
        with self.assertRaises(ContractError):
            euler_flow_step(latent, torch.ones(1, 16, 2, 2), 1., 0.)
        with self.assertRaises(ContractError):
            model_to_vae_latent(torch.full_like(latent, float("inf")))
        with self.assertRaises(ContractError):
            model_to_vae_latent(torch.ones(1, 16, 3, 4))

    def test_trajectory_consumer_rejects_corruption_and_wrong_recipe(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            latent = torch.zeros(1, 16, 2, 4)
            fixture = root / "trajectory.pt"
            torch.save({"noise": latent, "step_latents": [latent] * 8, "predictions": [latent] * 8,
                "context": torch.zeros(1, 512, 1024), "sigmas": simple_flow_sigmas(8),
                "model_latent": latent, "vae_latent": model_to_vae_latent(latent)}, fixture)
            lock = {"models": {"base": {"sha256": "base"}, "turbo_lora": {"sha256": "lora"}}}
            report = {"status": "host_sampling_completed", "steps": 8, "cfg": 1., "shift": 3., "multiplier": 1.,
                "sampler": "euler", "scheduler": "simple", "precision": "fp32", "threads": 8, "sources": lock["models"],
                "artifacts": {fixture.name: {"size": fixture.stat().st_size, "sha256": sha256(fixture)}}}
            def write():
                (root / "report.json").write_text(json.dumps(report), encoding="utf-8")
            write()
            _, actual = load_sampling_trajectory(root, lock)
            torch.testing.assert_close(actual["noise"], latent, atol=0, rtol=0)
            # 同一消费链接受显式完整 Turbo，但绝不能把 Base 的 LoRA 身份拼接过去。
            original_sources = report["sources"]
            lock["models"]["turbo"] = {"sha256": "complete-turbo"}
            report["sources"] = turbo_sources(lock)
            write()
            load_sampling_trajectory(root, lock)
            report["sources"]["turbo_lora"] = lock["models"]["turbo_lora"]
            write()
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock)
            report["sources"] = original_sources
            report.update(status="host_quantized_sampling_completed", precision="w8a16_host_simulation",
                          fixed_calibration=True, gelu="tanh", calibration_report_sha256="a" * 64)
            write()
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock)
            load_sampling_trajectory(root, lock, allow_hybrid_simulation=True)
            for experiment, precision in (("tanh-fp32", "fp32_tanh_ablation"),
                                           ("w8-only", "w8_only_host_simulation"),
                                           ("a16-only", "a16_only_host_simulation")):
                report.update(status="host_ablation_sampling_completed", experiment=experiment, precision=precision)
                write()
                with self.assertRaises(ContractError):
                    load_sampling_trajectory(root, lock, allow_hybrid_simulation=True)
                load_sampling_trajectory(root, lock, allow_ablation=True)
                report["precision"] = "fp32"
                write()
                with self.assertRaises(ContractError):
                    load_sampling_trajectory(root, lock, allow_ablation=True)
            report.update(status="host_quantized_sampling_completed", precision="w8a16_host_simulation")
            report["fixed_calibration"] = False
            write()
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock, allow_hybrid_simulation=True)
            report.update(status="host_sampling_completed", precision="fp32")
            report["cfg"] = 4.
            write()
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock)
            report["cfg"] = 1.
            write()
            changed = torch.load(fixture, weights_only=True)
            changed["step_latents"][1] = torch.ones_like(latent)
            torch.save(changed, fixture)
            report["artifacts"][fixture.name] = {"size": fixture.stat().st_size, "sha256": sha256(fixture)}
            write()
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock)
            fixture.write_bytes(b"corrupt")
            with self.assertRaises(ContractError):
                load_sampling_trajectory(root, lock)


if __name__ == "__main__":
    unittest.main()
