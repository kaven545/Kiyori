"""Verify the APK audit follows the coroutine that owns the chat submission."""

from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "script"))
try:
    import check_message_processing_dex as dex
finally:
    del sys.path[0]


class MessageProcessingDexTest(unittest.TestCase):
    def audit(self, *jobs, registers=64):
        owner = dex.DELEGATE_CLASS
        packages = [
            f"M d 1 1 29411 {owner} java.lang.Object executeSendUserMessageTurn(long)",
        ]
        for suffix in ("collectAssistantResponseStream$2", "executeSendUserMessageTurn$1", *jobs):
            packages.append(f"M d 1 1 318 {owner}${suffix} java.lang.Object invokeSuspend(java.lang.Object)")

        def analyze(_tool, args, _apk):
            if args[1] == "packages":
                return "\n".join(packages)
            return f".registers {registers}\n"

        with patch.object(dex, "_run_apkanalyzer", side_effect=analyze):
            return dex.audit(Path(__file__), Path(__file__))

    def test_submit_job_is_unique_and_retains_its_register_limit(self):
        job = "submitUserMessage$sendJob$3"
        result = self.audit(job, job + "$1")
        self.assertEqual(result["violations"], [])
        self.assertEqual(result["continuations"][0]["class"], f"{dex.DELEGATE_CLASS}${job}")
        self.assertEqual(len(self.audit(job, registers=65)["violations"]), 1)

    def test_stale_nested_or_ambiguous_job_cannot_pass(self):
        for jobs in (
            ("sendUserMessage$sendJob$1",),
            ("submitUserMessage$sendJob$1$1",),
            ("submitUserMessage$sendJob$1", "submitUserMessage$sendJob$2"),
        ):
            with self.subTest(jobs=jobs), self.assertRaisesRegex(RuntimeError, "expected one"):
                self.audit(*jobs)
