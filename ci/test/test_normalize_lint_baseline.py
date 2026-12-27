from __future__ import annotations

from hashlib import sha256
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
from xml.etree import ElementTree


REPO_ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(REPO_ROOT / "ci" / "script"))

from normalize_lint_baseline import main, normalize, prune_stale_issues, validate_prune  # noqa: E402


def baseline(*issues: str) -> str:
    body = "".join(issues)
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<issues format="6" by="lint test">\n\n'
        f"{body}"
        "</issues>\n"
    )


def issue(issue_id: str, message: str, file: str, line: int) -> str:
    return (
        "    <issue\n"
        f'        id="{issue_id}"\n'
        f'        message="{message}">\n'
        "        <location\n"
        f'            file="{file}"\n'
        f'            line="{line}"\n'
        '            column="1"/>\n'
        "    </issue>\n\n"
    )


class NormalizeLintBaselineTest(unittest.TestCase):
    def test_environment_specific_version_catalog_path_is_normalized(self) -> None:
        source = '<location file="$HOME/runner/gradle/libs.versions.toml"/>'

        self.assertEqual(
            normalize(source),
            '<location file="../gradle/libs.versions.toml"/>',
        )

    def test_prune_keeps_only_reviewed_issues_still_reported(self) -> None:
        reviewed = baseline(
            issue("StillPresent", "same problem", "src/main/A.kt", 10),
            issue("Fixed", "old problem", "src/main/B.kt", 20),
        )
        current = baseline(
            issue("StillPresent", "same problem", "src/main/A.kt", 35),
            issue("NewProblem", "new problem", "src/main/C.kt", 40),
        )

        output, stale, current_only, retained = prune_stale_issues(reviewed, current)
        root = ElementTree.fromstring(output)
        output_issues = root.findall("issue")

        self.assertEqual((stale, current_only, retained), (1, 1, 1))
        self.assertEqual([item.attrib["id"] for item in output_issues], ["StillPresent"])
        self.assertEqual(output_issues[0].find("location").attrib["line"], "10")

    def test_prune_preserves_duplicate_counts_without_absorbing_more(self) -> None:
        reviewed = baseline(issue("Duplicate", "same", "src/main/A.kt", 10))
        current = baseline(
            issue("Duplicate", "same", "src/main/A.kt", 20),
            issue("Duplicate", "same", "src/main/A.kt", 30),
        )

        output, stale, current_only, retained = prune_stale_issues(reviewed, current)
        root = ElementTree.fromstring(output)

        self.assertEqual((stale, current_only, retained), (0, 1, 1))
        self.assertEqual(root.find("issue/location").attrib["line"], "10")

    def test_duplicate_prefers_exact_surviving_location_and_needs_manual_review(self):
        first = issue("Duplicate", "same", "src/A.kt", 10)
        second = issue("Duplicate", "same", "src/A.kt", 30)
        reviewed = baseline(first, second)
        live = baseline(second)
        self.assertEqual(prune_stale_issues(reviewed, live), (live, 1, 0, 1))
        with self.assertRaisesRegex(ValueError, "ambiguous"):
            validate_prune(reviewed, live, live)

    def test_ordered_prune_preserves_header_footer_and_every_location(self):
        first = issue("First", "a", "src/A.kt", 10)
        second = issue("Second", "b", "src/B.kt", 20).replace(
            "    </issue>", '        <location file="src/C.kt" line="42" column="2"/>\n    </issue>'
        )
        reviewed = baseline(first, second)
        live = baseline(second)
        review = validate_prune(reviewed, live, live)
        self.assertEqual((review.retained, review.removed), (1, (1,)))
        for proposed in (
            baseline(), baseline(second, first), baseline(first, second, second),
            live.replace('line="42"', 'line="43"'), live.replace("src/C.kt", "src/D.kt"),
            live.replace('by="lint test"', 'by="other"'), live + "\n",
        ):
            with self.subTest(proposed=proposed), self.assertRaises(ValueError):
                validate_prune(reviewed, proposed, live)
        for full in (None, reviewed, baseline(), live.replace("lint test", "lint changed"),
                     baseline(second, first.replace("src/A.kt", "src/D.kt"))):
            with self.subTest(full=full), self.assertRaises(ValueError):
                validate_prune(reviewed, live, full)

    def test_original_check_is_read_only_and_current_only_is_rejected(self):
        with tempfile.TemporaryDirectory() as folder:
            reviewed = Path(folder) / "reviewed.xml"
            current = Path(folder) / "current.xml"
            first = issue("Reviewed", "same", "src/A.kt", 1)
            original = baseline(first).encode()
            reviewed.write_bytes(original)
            current.write_bytes(baseline(first, issue("New", "new", "src/B.kt", 2)).encode())
            with patch("normalize_lint_baseline.DEFAULT_BASELINE", reviewed), \
                    patch("normalize_lint_baseline.EXPECTED_SHA256", sha256(original).hexdigest()):
                with patch.object(sys, "argv", ["normalize", "--check"]):
                    self.assertEqual(main(), 0)
                with patch.object(sys, "argv", ["normalize", "--check", "--prune-against", str(current)]):
                    self.assertEqual(main(), 1)
            self.assertEqual(reviewed.read_bytes(), original)

    def test_prune_never_overwrites_input_or_existing_output(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "reviewed.xml"
            full = Path(folder) / "current.xml"
            draft = Path(folder) / "draft.xml"
            content = baseline(issue("Reviewed", "same", "src/A.kt", 1))
            path.write_text(content, encoding="utf-8")
            full.write_text(content, encoding="utf-8")
            args = ["normalize", str(path), "--prune-against", str(full)]
            with patch.object(sys, "argv", [*args, "--output", str(draft)]):
                self.assertEqual(main(), 0)
            for extra in ([], ["--output", str(path)], ["--output", str(full)], ["--output", str(draft)]):
                with patch.object(sys, "argv", args + extra), self.assertRaises(SystemExit):
                    main()
            for output in (path, full, draft):
                self.assertEqual(output.read_text(encoding="utf-8"), content)


if __name__ == "__main__":
    unittest.main()
