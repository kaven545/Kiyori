"""Isolated Lint report and Git object fixtures. No Gradle or checkout required."""
from hashlib import sha256
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ci/script"))
import check_lint_delta as lint  # noqa: E402


BASE = "a" * 40
CANDIDATE = "b" * 40
SCOPE = ":app@debug"


def issue(line=10, severity="Warning", secondary="src/B.kt", message="diagnostic"):
    return (
        f'<issue id="Rule" severity="{severity}" message="{message}" errorLine1="local">'
        f'<location file="src/A.kt" line="{line}" column="4"/>'
        f'<location file="{secondary}" line="21" column="2"/></issue>'
    )


def fixture(*issues, **changes):
    xml = ('<issues format="6" by="lint test">' + "".join(issues) + "</issues>").encode()
    metadata = {
        "revision": BASE, "schema": 1, "scope": SCOPE, "report_sha256": sha256(xml).hexdigest(),
        "complete": True, "offline": True, "unfiltered": True,
        **{field: "1" * 64 for field in lint.ENVIRONMENT},
        "anchors": [{"owner": "2" * 64, "structure": "3" * 64} for _ in issues],
        **changes,
    }
    return xml, metadata


def report(*issues, **changes):
    xml, metadata = fixture(*issues, **changes)
    return lint.parse_report(xml, metadata, BASE)


class LintDeltaTest(unittest.TestCase):
    def test_equal_total_replacement_and_severity_increase_are_not_offset(self):
        before = report(issue(), issue(message="resolved"), issue(message="removed"))
        after = report(issue(severity="Error"), issue(message="new"))
        delta = lint.compare_reports([before], [after], [SCOPE])
        self.assertEqual((len(delta.added), len(delta.escalated)), (1, 1))
        self.assertEqual(delta.added[0].positions, (("10", "4"), ("21", "2")))

    def test_unique_line_drift_requires_same_owner_structure_and_all_paths(self):
        before = report(issue())
        moved = report(issue(line=20))
        self.assertEqual(lint.compare_reports([before], [moved], [SCOPE]), lint.Delta((), ()))
        for changed in (
            report(issue(secondary="src/C.kt")), report(issue().replace("local", "other")),
            report(issue(), anchors=[{"owner": "4" * 64, "structure": "3" * 64}]),
            report(issue(), anchors=[{"owner": "2" * 64, "structure": "4" * 64}]),
        ):
            with self.subTest(changed=changed):
                self.assertEqual(len(lint.compare_reports([before], [changed], [SCOPE]).added), 1)

    def test_duplicate_identity_compares_per_site_and_multiplicity(self):
        before = report(issue(), issue(line=20))
        for changed in (report(issue(), issue(line=30)), report(issue(), issue()), report(issue(), issue(), issue(20))):
            with self.subTest(changed=changed):
                self.assertEqual(len(lint.compare_reports([before], [changed], [SCOPE]).added), 1)
        reduced = report(issue(line=20))
        self.assertEqual(lint.compare_reports([before], [reduced], [SCOPE]), lint.Delta((), ()))
        raised = report(issue(), issue(line=20, severity="Fatal"))
        self.assertEqual(len(lint.compare_reports([before], [raised], [SCOPE]).escalated), 1)

    def test_duplicate_same_site_preserves_unchanged_severity_first(self):
        before = report(issue(), issue(severity="Error"))
        for after in (report(issue(severity="Error"), issue(severity="Fatal")),
                      report(issue(severity="Fatal"), issue(severity="Error"))):
            delta = lint.compare_reports([before], [after], [SCOPE])
            self.assertEqual(delta.added, ())
            self.assertEqual([item.severity for item in delta.escalated], [lint.SEVERITY["Fatal"]])
        extra = report(issue(), issue(severity="Fatal"), issue(severity="Error"))
        delta = lint.compare_reports([before], [extra], [SCOPE])
        self.assertEqual([item.severity for item in delta.added], [lint.SEVERITY["Fatal"]])
        self.assertEqual(delta.escalated, ())

    def test_coordinate_absence_is_allowed_for_unique_directory_but_not_ambiguous_sites(self):
        directory = ('<issue id="Rule" severity="Warning" message="directory">'
                     '<location file="src/main/res/values-id"/></issue>')
        single = report(directory)
        self.assertEqual(lint.compare_reports([single], [single], [SCOPE]), lint.Delta((), ()))
        repeated = report(directory, directory)
        for before, after in ((single, repeated), (repeated, single), (repeated, repeated)):
            with self.assertRaises(lint.UnresolvedIdentity):
                lint.compare_reports([before], [after], [SCOPE])
        for changed in (issue().replace(' line="10" column="4"', ''), issue().replace(' column="2"', ''),
                        issue().replace('column="4"', 'column="5"')):
            with self.subTest(changed=changed), self.assertRaises(lint.UnresolvedIdentity):
                lint.compare_reports([report(issue())], [report(changed)], [SCOPE])
        for malformed in (issue(line=0), issue(line=""), issue().replace(' line="10"', ''),
                          issue().replace('column="2"', 'column="0"')):
            with self.assertRaises(ValueError):
                report(malformed)

    def test_xml_cannot_contradict_trusted_scope_or_mask_generator_drift(self):
        def annotated(attributes):
            xml, metadata = fixture(issue())
            xml = xml.replace(b"<issues ", b"<issues " + attributes + b" ")
            metadata["report_sha256"] = sha256(xml).hexdigest()
            return lint.parse_report(xml, metadata, BASE)

        for attrs in (b'variant="release"', b'module=":reader"', b'dependencies="false"', b'type="baseline"'):
            with self.subTest(attrs=attrs), self.assertRaises(ValueError):
                annotated(attrs)
        for field in ("client", "name", "version"):
            before = annotated(f'{field}="old"'.encode())
            after = annotated(f'{field}="new"'.encode())
            with self.assertRaises(ValueError):
                lint.compare_reports([before], [after], [SCOPE])
        for path, root in (("./$HOME/cache", ""), ("src/A.kt", "src"), ("../A.kt", "/checkout")):
            with self.assertRaises(ValueError):
                lint.relative_path(path, root)
        self.assertEqual(lint.relative_path("C:/checkout/src/A.kt", "C:/checkout"), "src/A.kt")

    def test_full_baseline_bound_to_app_report_rejects_stale_or_partial_snapshots(self):
        current = issue(message="survivor")
        raw = ('<issues format="6" by="lint test" type="baseline">' + current + '</issues>').encode()
        expected = sha256(raw).hexdigest()

        def bound(*issues, **changes):
            xml, metadata = fixture(*issues, revision=CANDIDATE, full_baseline_sha256=expected, **changes)
            return lint.parse_report(xml, metadata, CANDIDATE)

        rooted = current.replace('file="src/', 'file="apps/android/src/')
        self.assertEqual(lint.check_full_baseline(raw, expected, [bound(rooted)]), raw.decode())
        for reports in ([], [report(current)], [bound(current, scope=":reader@debug")],
                        [report(current, full_baseline_sha256="0" * 64)],
                        [bound(current, issue())], [bound(current, current)]):
            with self.subTest(reports=reports), self.assertRaises(ValueError):
                lint.check_full_baseline(raw, expected, reports)
        with self.assertRaises(ValueError):
            lint.check_full_baseline(raw + b" ", expected, [bound(current)])
        with self.assertRaises(ValueError):
            xml, metadata = fixture(current, revision=BASE, full_baseline_sha256=expected)
            lint.parse_report(xml, metadata, CANDIDATE)

    def test_missing_modules_changed_policy_filtered_and_empty_reports_fail_closed(self):
        before = report(issue())
        for field in lint.ENVIRONMENT:
            with self.subTest(field=field), self.assertRaises(ValueError):
                lint.compare_reports([before], [report(issue(), **{field: "a" * 64})], [SCOPE])
        for after in ([], [before, before], [report(issue(), scope=":reader@debug")]):
            with self.assertRaises(ValueError):
                lint.compare_reports([before], after, [SCOPE])
        for change in (
            {"complete": False}, {"unfiltered": False}, {"offline": False}, {"report_sha256": "0" * 64},
            {"anchors": []}, {"revision": CANDIDATE}, {"scope": "debug"}, {"schema": True},
        ):
            with self.subTest(change=change), self.assertRaises(ValueError):
                report(issue(), **change)
        for invalid in ("", issue(secondary="../B.kt"), issue().replace('id="Rule"', 'id="LintError"')):
            with self.assertRaises(ValueError):
                report(invalid)

    def test_repeat_is_a_separate_stable_capture(self):
        xml, metadata = fixture(issue())
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "report.xml"
            path.write_bytes(xml)
            path.with_suffix(".json").write_text(json.dumps(metadata), encoding="utf-8")
            repeat = path.with_suffix(".repeat.xml")
            repeat.write_bytes(xml + b"\n")
            with self.assertRaises(ValueError):
                lint.read_report(path, BASE)
            repeat.write_bytes(xml)
            self.assertEqual(lint.read_report(path, BASE), report(issue()))

    def test_candidate_cannot_expand_baseline_by_changing_its_own_checksum(self):
        header = f"parent {BASE}\nparent {'c' * 40}\n\nsubject\n".encode()
        item = '    <issue\n        id="A" message="m">\n        <location file="src/A.kt"/>\n    </issue>\n'
        old = ('<issues format="6" by="lint test">\n' + item + '</issues>\n').encode()
        new = old.replace(b"</issues>", item.encode() + b"</issues>")
        normalizer = f'EXPECTED_SHA256 = "{sha256(old).hexdigest()}"\n'.encode()
        with patch.object(lint, "git_object", side_effect=[header, old, normalizer, new]) as git:
            reviewed, proposed = lint.reviewed_trees(ROOT, BASE, CANDIDATE)
            self.assertEqual(git.call_args_list[2].args[2], f"{BASE}:ci/script/normalize_lint_baseline.py")
            with self.assertRaises(ValueError):
                lint.validate_prune(reviewed, proposed, None)
        with patch.object(lint, "git_object", return_value=header), self.assertRaises(ValueError):
            lint.reviewed_trees(ROOT, "d" * 40, CANDIDATE)
        with patch.object(lint, "git_object", side_effect=[header, new, normalizer]), self.assertRaises(ValueError):
            lint.reviewed_trees(ROOT, BASE, CANDIDATE)
