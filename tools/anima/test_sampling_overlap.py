import copy
import unittest

from sampling_overlap import classify_overlap


def fixtures():
    reference = {"seed": 42, "context_origin": {"context_sha256": "1" * 64},
                 "artifacts": {"trajectory.pt": {"sha256": "2" * 64}}}
    trajectories = [{"seed": 42, "context_origin": {"context_sha256": "1" * 64},
                     "report_sha256": "3" * 64, "fixture_sha256": "4" * 64}]
    return reference, trajectories


class SamplingOverlapTest(unittest.TestCase):
    def test_new_report_and_fixture_cannot_disguise_same_seed_context(self):
        reference, trajectories = fixtures()
        result = classify_overlap(reference, "5" * 64, trajectories)
        self.assertIs(result["detected"], True)
        self.assertEqual(result["matches"][0]["reasons"], ["identical_seed_and_serialized_context"])

    def test_different_metadata_without_actual_tensor_checks_stays_unresolved(self):
        reference, trajectories = fixtures()
        reference["seed"] = 19
        reference["context_origin"]["context_sha256"] = "6" * 64
        self.assertIsNone(classify_overlap(reference, "5" * 64, trajectories)["detected"])

    def test_tensor_checks_detect_seed_alias_or_reserialized_context(self):
        reference, trajectories = fixtures()
        reference["seed"] = 42 + 2**32
        reference["context_origin"]["context_sha256"] = "6" * 64
        result = classify_overlap(reference, "5" * 64, trajectories, [True])
        self.assertIs(result["detected"], True)
        self.assertEqual(result["matches"][0]["reasons"], ["identical_noise_and_context_tensors"])

    def test_only_complete_actual_comparison_can_exclude_overlap(self):
        reference, trajectories = fixtures()
        reference["seed"] = 19
        trajectories += [dict(trajectories[0], seed=43)]
        result = classify_overlap(reference, "5" * 64, trajectories, [False, False])
        self.assertIs(result["detected"], False)
        self.assertTrue(result["all_calibration_inputs_compared"])
        for values in ([], [False], [False, 0], [False, False, False]):
            with self.subTest(values=values), self.assertRaises(ValueError):
                classify_overlap(reference, "5" * 64, trajectories, values)

    def test_contradictory_evidence_or_malformed_identity_is_rejected(self):
        reference, trajectories = fixtures()
        with self.assertRaises(ValueError):
            classify_overlap(reference, "5" * 64, trajectories, [False])
        for mutate in (lambda r, t: r.update(seed=True),
                       lambda r, t: t[0].update(fixture_sha256="invalid"),
                       lambda r, t: t[0].update(seed=False)):
            r, t = copy.deepcopy(reference), copy.deepcopy(trajectories)
            mutate(r, t)
            with self.assertRaises(ValueError):
                classify_overlap(r, "5" * 64, t)
        with self.assertRaises(ValueError):
            classify_overlap(reference, "5" * 64, [])


if __name__ == "__main__":
    unittest.main()
