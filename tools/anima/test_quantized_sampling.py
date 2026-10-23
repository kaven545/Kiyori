"""原校准轨迹的身份与 tensor 对照接线；不加载大模型或执行采样。"""
from pathlib import Path
import unittest
from unittest.mock import patch

import torch

from anima_toolchain import ContractError
from quantized_sampling import verified_calibration_overlap


class QuantizedSamplingOverlapTest(unittest.TestCase):
    def setUp(self):
        self.reference = Path("reference")
        self.original = Path("original")
        self.origin = {"seed": 19, "sources": {"recipe": "test"},
            "context_origin": {"context_sha256": "6" * 64},
            "artifacts": {"trajectory.pt": {"sha256": "2" * 64}}}
        self.calibration = {"trajectories": [{"seed": 42, "context_origin": {"context_sha256": "1" * 64},
            "report_sha256": "3" * 64, "fixture_sha256": "4" * 64}]}
        self.known = {"sources": self.origin["sources"], "precision": "fp32",
                      "artifacts": {"trajectory.pt": {"sha256": "4" * 64}}}
        self.fixture = {"noise": torch.ones(2), "context": torch.ones(3)}

    def digest(self, path):
        return {self.reference / "report.json": "5" * 64, self.original / "report.json": "3" * 64,
                self.original / "trajectory.pt": "4" * 64}[path]

    def test_actual_noise_and_context_resolve_overlap_despite_different_metadata(self):
        for matches in (False, True):
            actual = {"noise": torch.ones(2) if matches else torch.zeros(2), "context": torch.ones(3)}
            with self.subTest(matches=matches), patch("quantized_sampling.sha256", side_effect=self.digest), \
                    patch("quantized_sampling.load_sampling_trajectory", return_value=(self.known, actual)):
                result, hashes = verified_calibration_overlap(self.reference, self.origin, self.fixture,
                    self.calibration, {}, [self.original])
            self.assertIs(result["detected"], matches)
            self.assertTrue(result["all_calibration_inputs_compared"])
            self.assertEqual(len(hashes), 2)

    def test_omitted_originals_cannot_assert_held_out_inputs(self):
        with patch("quantized_sampling.sha256", side_effect=self.digest):
            result, hashes = verified_calibration_overlap(self.reference, self.origin, self.fixture,
                self.calibration, {}, None)
        self.assertIsNone(result["detected"])
        self.assertEqual(hashes, {})

    def test_missing_duplicate_or_wrong_original_identity_is_rejected(self):
        with patch("quantized_sampling.sha256", side_effect=self.digest):
            for references in ([], [self.original, self.original]):
                with self.subTest(references=references), self.assertRaises(ContractError):
                    verified_calibration_overlap(self.reference, self.origin, self.fixture, self.calibration, {}, references)
            wrong = dict(self.known, precision="w8a16_host_simulation")
            with patch("quantized_sampling.load_sampling_trajectory", return_value=(wrong, self.fixture)), self.assertRaises(ContractError):
                verified_calibration_overlap(self.reference, self.origin, self.fixture, self.calibration, {}, [self.original])

    def test_original_change_during_loading_cannot_be_recorded_as_new_valid_identity(self):
        calls = 0
        def changed_digest(path):
            nonlocal calls
            if path == self.original / "report.json":
                calls += 1
                return ("3" if calls == 1 else "9") * 64
            return self.digest(path)
        with patch("quantized_sampling.sha256", side_effect=changed_digest), \
                patch("quantized_sampling.load_sampling_trajectory", return_value=(self.known, self.fixture)), self.assertRaises(ContractError):
            verified_calibration_overlap(self.reference, self.origin, self.fixture, self.calibration, {}, [self.original])


if __name__ == "__main__":
    unittest.main()
