from __future__ import annotations

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from analyze_worker_timings import MAX_MS, MODELS, PHASES, analyze, distribution, main


def line(message):
    return "2026-10-23 16:00:00.000 I/AnimaTiming: " + message + "\n"


def run(durations, *, published=True, cancelled=False):
    return "".join(line(f"phase={phase} elapsed_ms={elapsed}") for phase, elapsed in zip(PHASES, durations)) + line(
        f"worker_elapsed_ms={sum(durations)} published={str(published).lower()} cancelled={str(cancelled).lower()}")


class AnalyzeWorkerTimingsTest(unittest.TestCase):
    def test_complete_samples_use_nearest_rank_and_exclude_cancelled_runs(self):
        raw = (run([1] * 10) + run([2] * 10) + run([3] * 3, published=False, cancelled=True)).encode()
        report = analyze(raw)
        self.assertEqual(report["completed_runs"], 3)
        self.assertEqual(report["published_runs"], 2)
        self.assertEqual(report["cancelled_runs"], 1)
        self.assertEqual(report["published_worker_wall_time"],
            {"samples": 2, "min_ms": 10, "p50_ms": 10, "p95_ms": 20, "max_ms": 20})
        self.assertFalse(report["device_execution_verified"])
        self.assertFalse(report["performance_accepted"])

    def test_failed_and_censored_runs_are_visible_without_becoming_successes(self):
        partial = line("phase=准备 elapsed_ms=1")
        report = analyze((partial + run([2] * 2, published=False) + partial).encode())
        self.assertEqual(report["completed_runs"], 1)
        self.assertEqual(report["published_runs"], 0)
        self.assertEqual(len(report["incomplete_runs"]), 2)
        self.assertIsNone(report["published_worker_wall_time"]["p95_ms"])

    def test_inconsistent_total_or_publication_and_reordered_phases_are_rejected(self):
        valid = run([1] * 10)
        cases = [valid.replace("worker_elapsed_ms=10", "worker_elapsed_ms=11"),
                 run([1], published=True), line("phase=分词 elapsed_ms=1"),
                 line("phase=准备 elapsed_ms=1") + line("phase=准备采样 elapsed_ms=1"),
                 line("worker_elapsed_ms=0 published=false cancelled=false")]
        for raw in cases:
            with self.subTest(raw=raw), self.assertRaises(ValueError):
                analyze(raw.encode())

    def test_cancellation_can_race_atomic_publication_without_invalidating_the_log(self):
        result = analyze(run([1] * 10, published=True, cancelled=True).encode())
        self.assertEqual(result["published_runs"], 1)
        self.assertEqual(result["uncancelled_published_runs"], 0)
        self.assertEqual(result["cancelled_runs"], 1)
        self.assertEqual(result["published_worker_wall_time"]["samples"], 0)

    def test_unknown_malformed_and_unbounded_messages_are_rejected(self):
        for message in ("phase=unknown elapsed_ms=0", "phase=准备 elapsed_ms=-1",
                        f"phase=准备 elapsed_ms={MAX_MS + 1}", "phase=准备 elapsed_ms=01",
                        "phase=准备 elapsed_ms=1 private=data", "worker_elapsed_ms=1 published=yes cancelled=false"):
            with self.subTest(message=message), self.assertRaises(ValueError):
                analyze(line(message).encode())
        for raw in (b"", b"\xff", b"no timings", b"broken I/AnimaTiming: phase=prepare elapsed_ms=1"):
            with self.subTest(raw=raw), self.assertRaises(ValueError):
                analyze(raw)

    def test_other_application_messages_never_enter_output(self):
        raw = ("2026-10-23 16:00:00.000 I/OtherTag: PRIVATE_PROMPT_EXAMPLE\n" + run([0] * 10)).encode()
        result = analyze(raw)
        self.assertNotIn("PRIVATE_PROMPT_EXAMPLE", str(result))
        self.assertEqual(result["published_runs"], 1)
        self.assertEqual(result["published_worker_wall_time"]["p95_ms"], 0)

    def test_run_limit_and_duration_boundary_do_not_silently_drop_samples(self):
        sample = run([0] * 10)
        self.assertEqual(analyze((sample * 1000).encode())["completed_runs"], 1000)
        with self.assertRaises(ValueError):
            analyze((sample * 1001).encode())
        partial = line(f"phase=准备 elapsed_ms={MAX_MS}")
        self.assertEqual(len(analyze(partial.encode())["incomplete_runs"]), 1)
        with self.assertRaises(ValueError):
            analyze((sample * 1000 + partial).encode())

    def test_quantiles_keep_small_sample_counts_and_exact_nearest_rank_definition(self):
        self.assertEqual(distribution(list(range(1, 21)))["p95_ms"], 19)
        self.assertEqual(distribution([7])["samples"], 1)
        self.assertEqual(distribution([7])["p95_ms"], 7)
        self.assertEqual(distribution([])["samples"], 0)

    def test_cli_marks_configuration_as_declared_and_preserves_existing_report(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = Path(directory) / "input.log", Path(directory) / "report.json"
            source.write_text(run([1] * 10), encoding="utf-8")
            arguments = ["analyze_worker_timings.py", "--log", str(source), "--model-id", MODELS[2],
                "--steps", "8", "--cpu-threads", "4", "--run-kind", "warm", "--report", str(target)]
            with patch("sys.argv", arguments), patch("builtins.print"):
                self.assertEqual(main(), 0)
            original = target.read_bytes()
            report = json.loads(original)
            self.assertFalse(report["configuration_verified_from_log"])
            self.assertEqual(report["operator_declared_configuration"]["model_id"], MODELS[2])
            with patch("sys.argv", arguments), self.assertRaises(ValueError):
                main()
            self.assertEqual(target.read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
