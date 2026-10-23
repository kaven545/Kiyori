from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import torch

from anima_toolchain import ContractError, sha256
from compare_generation import compare_pair, load_decoded


class CompareGenerationTest(unittest.TestCase):
    def test_pair_rejects_different_sources_noise_context_and_sigmas(self) -> None:
        origin = {"sources": {"base": "locked"}, "steps": 8, "precision": "fp32"}
        fixture = {key: torch.zeros(2) for key in ("noise", "context", "sigmas")}
        for key in fixture:
            altered = dict(fixture, **{key: torch.ones(2)})
            with patch("compare_generation.load_sampling_trajectory", side_effect=[(origin, fixture), (origin, altered)]):
                with self.assertRaises(ContractError):
                    compare_pair(Path("r"), Path("rd"), Path("c"), Path("cd"), {})
        candidate = dict(origin, sources={"base": "different"})
        with patch("compare_generation.load_sampling_trajectory", side_effect=[(origin, fixture), (candidate, fixture)]):
            with self.assertRaises(ContractError):
                compare_pair(Path("r"), Path("rd"), Path("c"), Path("cd"), {})
        for precision, flag in (("w8_only_host_simulation", True), ("fp32_tanh_ablation", False), ("fp32", True)):
            with patch("compare_generation.load_sampling_trajectory", return_value=(dict(origin, precision=precision), fixture)):
                with self.assertRaises(ContractError):
                    compare_pair(Path("r"), Path("rd"), Path("c"), Path("cd"), {}, reference_tanh_fp32=flag)

    def test_float_pixel_comparison_has_known_error_and_no_quality_approval(self) -> None:
        origin = {"sources": {}, "steps": 8, "precision": "fp32"}
        fixture = {key: torch.zeros(2) for key in ("noise", "context", "sigmas", "model_latent")}
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in ("r", "rd", "c", "cd"):
                (root / name).mkdir()
                (root / name / "report.json").write_text("{}", encoding="utf-8")
            with patch("compare_generation.load_sampling_trajectory", return_value=(origin, fixture)), patch(
                    "compare_generation.load_decoded", side_effect=[torch.zeros(1, 3), torch.full((1, 3), .1)]):
                result = compare_pair(root / "r", root / "rd", root / "c", root / "cd", {})
            self.assertAlmostEqual(result["normalized_float_rgb"]["rmse"], .1, places=6)
            self.assertAlmostEqual(result["normalized_float_rgb"]["psnr_db"], 20., places=5)
            self.assertFalse(result["quality_accepted"])
            self.assertEqual(result["experiment"], "fp32")

    def test_decoder_binding_hash_and_shape_are_verified(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            sampling = root / "sampling"
            decoded = root / "decoded"
            sampling.mkdir()
            decoded.mkdir()
            (sampling / "report.json").write_text("{}", encoding="utf-8")
            fixture = {"noise": torch.zeros(1, 16, 2, 2), "vae_latent": torch.zeros(1, 16, 1, 2, 2)}
            tensor = decoded / "decoded.pt"
            torch.save({"vae_latent": fixture["vae_latent"], "raw_decoded": torch.zeros(1, 3, 1, 16, 16)}, tensor)
            png = decoded / "image.png"
            png.write_bytes(b"fixture bytes are hashed; pixels are compared from raw_decoded")
            origin = {"precision": "fp32", "sources": {}, "steps": 8}
            lock = {"models": {"vae": {"sha256": "locked"}}}
            report = {"status": "upstream_host_image_decoded", "sampling_report_sha256": sha256(sampling / "report.json"),
                "sources": {}, "vae_source": lock["models"]["vae"], "device": "cpu", "precision": "fp32",
                "sampler_comparison": {"sigmas_exact": True, "steps_replayed": 8,
                    "sampler_max_absolute_error": 0., "latent_transform_max_absolute_error": 0.},
                "artifacts": {p.name: {"size": p.stat().st_size, "sha256": sha256(p)} for p in (tensor, png)}}
            def write():
                (decoded / "report.json").write_text(json.dumps(report), encoding="utf-8")
            write()
            actual = load_decoded(decoded, sampling, origin, fixture, lock)
            torch.testing.assert_close(actual, torch.full_like(actual, .5), atol=0, rtol=0)
            # 缺少旧字段只允许历史 FP32 报告，不允许借此把消融精度解释为 FP32。
            with self.assertRaises(ContractError):
                load_decoded(decoded, sampling, dict(origin, precision="w8_only_host_simulation"), fixture, lock)
            report["sampling_report_sha256"] = "wrong"
            write()
            with self.assertRaises(ContractError):
                load_decoded(decoded, sampling, origin, fixture, lock)
            report["sampling_report_sha256"] = sha256(sampling / "report.json")
            write()
            png.write_bytes(b"corrupted")
            with self.assertRaises(ContractError):
                load_decoded(decoded, sampling, origin, fixture, lock)


if __name__ == "__main__":
    unittest.main()
