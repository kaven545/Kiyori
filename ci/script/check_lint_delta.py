#!/usr/bin/env python3
"""Compare trusted, unfiltered Android Lint evidence without applying a baseline."""
from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from dataclasses import dataclass
from hashlib import sha256
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
from xml.etree import ElementTree

from normalize_lint_baseline import DEFAULT_BASELINE, coordinates, normalize, parse_issues, validate_prune


SEVERITY = {"Information": 0, "Informational": 0, "Warning": 1, "Error": 2, "Fatal": 3}
ENVIRONMENT = ("toolchain", "rules", "dependencies", "policy")
XML_ENVIRONMENT = ("format", "by", "client", "name", "version", "type", "variant", "dependencies", "module")


@dataclass(frozen=True)
class Finding:
    key: tuple
    severity: int
    positions: tuple[tuple[str, str], ...]


@dataclass(frozen=True)
class Report:
    scope: str
    environment: tuple[str | None, ...]
    findings: tuple[Finding, ...]
    full_baseline_sha256: str | None = None


@dataclass(frozen=True)
class Delta:
    added: tuple[Finding, ...]
    escalated: tuple[Finding, ...]


class UnresolvedIdentity(ValueError):
    """The input needs a site review before a delta can be accepted."""


def digest(value: str) -> str:
    if not isinstance(value, str) or not re.fullmatch("[0-9a-f]{64}", value):
        raise ValueError("missing or malformed evidence digest")
    return value


def relative_path(raw: str, root: str) -> str:
    path = raw.replace("\\", "/")
    if root:
        root = root.replace("\\", "/")
        if not re.match(r"^(?:/|[A-Za-z]:/)", root) or ".." in root.split("/"):
            raise ValueError("expected an absolute checkout root")
        path = path.removeprefix(root.rstrip("/") + "/")
    path = PurePosixPath(path).as_posix()
    if not path or path.startswith(("/", "$")) or ":" in path or ".." in path.split("/") or path == ".":
        raise ValueError("Lint location must resolve inside its declared checkout")
    return path


def parse_report(xml: bytes, metadata: dict, revision: str) -> Report:
    # The trusted collector binds one symbol/resource and local structure to
    # each occurrence in XML order. Never infer identity from a line number.
    if metadata.get("revision") != revision or type(metadata.get("schema")) is not int or metadata["schema"] != 1:
        raise ValueError("wrong revision or evidence version")
    if not all(metadata.get(flag) is True for flag in ("complete", "unfiltered", "offline")):
        raise ValueError("incomplete, filtered or non-offline Lint run")
    if sha256(xml).hexdigest() != metadata["report_sha256"]:
        raise ValueError("report checksum mismatch")
    scope = metadata["scope"]
    if not re.fullmatch(r"(?::[\w.-]+)+@[\w.-]+", scope):
        raise ValueError("expected module@variant")
    root = parse_issues(xml.decode("utf-8"))
    module, variant = scope.split("@")
    if root.get("type", "report") != "report" or root.get("dependencies", "true") != "true":
        raise ValueError("expected an unfiltered report including dependencies")
    if root.get("variant", variant) != variant or root.get("module", module) not in {module, module[1:]}:
        raise ValueError("XML scope contradicts collector metadata")
    environment = tuple(digest(metadata[k]) for k in ENVIRONMENT) + tuple(root.get(k) for k in XML_ENVIRONMENT)
    anchors = metadata["anchors"]
    if not isinstance(anchors, list) or len(anchors) != len(root):
        raise ValueError("expected one identity per diagnostic")
    findings = []
    for issue, anchor in zip(root, anchors, strict=True):
        rule = issue.attrib["id"]
        if not re.fullmatch(r"[\w.-]+", rule) or rule in {"LintError", "LintBaseline", "LintBaselineFixed"}:
            raise ValueError("unusable Lint diagnostic")
        paths = tuple(relative_path(loc.attrib["file"], metadata.get("root", "")) for loc in issue.findall("location"))
        positions = coordinates(issue)
        for location in issue.findall("location"):
            if "column" in location.attrib and "line" not in location.attrib:
                raise ValueError("column without line")
            for field in ("line", "column"):
                if field in location.attrib and not re.fullmatch("[1-9][0-9]*", location.attrib[field]):
                    raise ValueError("expected a positive coordinate")
        context = tuple(sha256(issue.get(field, "").encode()).hexdigest()
                        for field in ("message", "errorLine1", "errorLine2"))
        key = (scope, rule, paths, digest(anchor["owner"]), digest(anchor["structure"]), context)
        findings.append(Finding(key, SEVERITY[issue.attrib["severity"]], positions))
    full = digest(metadata["full_baseline_sha256"]) if "full_baseline_sha256" in metadata else None
    return Report(scope, environment, tuple(findings), full)


def read_report(path: Path, revision: str) -> Report:
    xml = path.read_bytes()
    repeat = path.with_suffix(".repeat.xml")
    if repeat.samefile(path) or repeat.read_bytes() != xml:
        raise ValueError("missing independent repeat or unstable Lint output")
    metadata = json.loads(path.with_suffix(".json").read_text(encoding="utf-8"))
    return parse_report(xml, metadata, revision)


def compare_reports(base: list[Report], candidate: list[Report], scope: list[str]) -> Delta:
    if not scope or len(set(scope)) != len(scope):
        raise ValueError("trusted scope is missing or repeated")
    before, after = defaultdict(list), defaultdict(list)
    environments = []
    for reports, groups in ((base, before), (candidate, after)):
        if sorted(report.scope for report in reports) != sorted(scope):
            raise ValueError("reports do not cover the trusted scope exactly")
        environments.append({report.scope: report.environment for report in reports})
        for report in reports:
            for item in report.findings:
                groups[item.key].append(item)
    if environments[0] != environments[1]:
        raise ValueError("Lint generator, toolchain, rules, dependencies or policy changed")

    added, escalated = [], []
    for key in dict.fromkeys((*after, *before)):
        old, entries = before[key], after[key]
        repeated = len(entries) > 1 or len(old) > 1
        if repeated:
            if any(not item.positions[0][0] for item in (*old, *entries)):
                raise UnresolvedIdentity("repeated anchor without primary line")
        elif old and entries:
            # A directory diagnostic may have no coordinates on either side.
            # A stable symbol permits line drift, not lost locations or new columns.
            for (line, column), (new_line, new_column) in zip(old[0].positions, entries[0].positions, strict=True):
                if bool(line) != bool(new_line) or column != new_column:
                    raise UnresolvedIdentity("coordinate evidence changed")

        # Preserve same-severity occurrences before spending a higher severity
        # on a downgrade. Only unmatched entries can count as escalations.
        available = defaultdict(Counter)
        for item in old:
            available[item.positions if repeated else ()][item.severity] += 1
        unmatched = []
        for item in sorted(entries, key=lambda item: -item.severity):
            copies = available[item.positions if repeated else ()]
            match = min((level for level in copies if copies[level] and level >= item.severity), default=None)
            if match is None:
                unmatched.append(item)
            else:
                copies[match] -= 1
        for item in unmatched:
            copies = available[item.positions if repeated else ()]
            match = next((level for level in copies if copies[level]), None)
            if match is None:
                added.append(item)
            else:
                copies[match] -= 1
                escalated.append(item)
    return Delta(tuple(added), tuple(escalated))


def check_full_baseline(raw: bytes, expected: str, reports: list[Report]) -> str:
    """Bind the full snapshot to this run and check overlap with unfiltered app diagnostics."""
    if sha256(raw).hexdigest() != digest(expected):
        raise ValueError("full candidate baseline digest mismatch")
    app = [report for report in reports if report.scope.split("@")[0] == ":app"]
    if not app or any(report.full_baseline_sha256 != expected for report in app):
        raise ValueError("full baseline not bound to the candidate app reports")
    text = raw.decode("utf-8")
    root = parse_issues(normalize(text))
    if root.get("type") != "baseline" or root.get("dependencies", "true") != "true":
        raise ValueError("expected the full candidate baseline")
    # The app baseline is module-relative. A report can be checkout-relative.
    prefix = DEFAULT_BASELINE.parent.as_posix() + "/"
    baseline = Counter(
        (issue.attrib["id"], tuple(relative_path(loc.attrib["file"], "") for loc in issue.findall("location")),
         sha256(issue.attrib["message"].encode()).hexdigest())
        for issue in root
    )
    for report in app:
        generator = dict(zip(XML_ENVIRONMENT, report.environment[len(ENVIRONMENT):], strict=True))
        for field in ("format", "by", "client", "name", "version"):
            if generator[field] is not None and generator[field] != root.get(field):
                raise ValueError("full baseline and candidate generator disagree")
        if root.get("variant", "all") not in {"all", report.scope.split("@")[1]}:
            raise ValueError("full baseline does not cover candidate variant")
        live = Counter(
            (item.key[1], tuple(path.removeprefix(prefix) for path in item.key[2]), item.key[5][0])
            for item in report.findings
        )
        if live - baseline:
            raise UnresolvedIdentity("full baseline omits current diagnostics")
    return text


def git_object(repository: Path, kind: str, revision: str) -> bytes:
    return subprocess.run(
        ["git", "--no-replace-objects", "-C", str(repository), "cat-file", kind, revision],
        capture_output=True, check=True,
    ).stdout


def reviewed_trees(repository: Path, base: str, candidate: str) -> tuple[str, str]:
    if not all(re.fullmatch("[a-f0-9]{40}", sha) for sha in (base, candidate)):
        raise ValueError("expected exact commit IDs supplied by the trusted event")
    header = git_object(repository, "commit", candidate).split(b"\n\n", 1)[0]
    parents = re.findall(rb"(?m)^parent ([a-f0-9]{40})$", header)
    if len(parents) != 2 or parents[0] != base.encode():
        raise ValueError("candidate must be a merge with the trusted base as first parent")
    name = DEFAULT_BASELINE.as_posix()
    reviewed = git_object(repository, "blob", f"{base}:{name}")
    # Read the old digest as data. Never import the candidate's normalizer or
    # trust a new digest committed together with an expanded baseline.
    normalizer = git_object(repository, "blob", f"{base}:ci/script/normalize_lint_baseline.py")
    expected = re.findall(rb'(?m)^EXPECTED_SHA256 = "([a-f0-9]{64})"$', normalizer)
    if expected != [sha256(reviewed).hexdigest().encode()]:
        raise ValueError("trusted baseline checksum mismatch")
    proposed = git_object(repository, "blob", f"{candidate}:{name}")
    return reviewed.decode("utf-8"), proposed.decode("utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", type=Path, default=Path.cwd())
    parser.add_argument("--base", required=True)
    parser.add_argument("--candidate", required=True)
    parser.add_argument("--scope", action="append", required=True)
    parser.add_argument("--base-report", type=Path, action="append", required=True)
    parser.add_argument("--candidate-report", type=Path, action="append", required=True)
    parser.add_argument("--full-baseline", type=Path)
    parser.add_argument("--full-baseline-sha256")
    args = parser.parse_args()
    try:
        reviewed, proposed = reviewed_trees(args.repository, args.base, args.candidate)
        candidate = [read_report(p, args.candidate) for p in args.candidate_report]
        delta = compare_reports([read_report(p, args.base) for p in args.base_report], candidate, args.scope)
        if (args.full_baseline is None) != (args.full_baseline_sha256 is None):
            raise ValueError("missing full baseline or digest")
        full = None
        if args.full_baseline:
            full = check_full_baseline(args.full_baseline.read_bytes(), args.full_baseline_sha256, candidate)
        review = validate_prune(reviewed, proposed, full)
    except (OSError, ValueError, TypeError, KeyError, AttributeError, ElementTree.ParseError,
            subprocess.CalledProcessError) as failure:
        # Malformed reports can include private source in values and parser diagnostics.
        print(f"Lint comparison rejected ({type(failure).__name__}). Check trusted inputs and report coverage.")
        return 2
    print(f"retained={review.retained} removed={len(review.removed)} "
          f"added={len(delta.added)} escalated={len(delta.escalated)}")
    for state, items in (("added", delta.added), ("escalated", delta.escalated)):
        for item in items:
            print(state, item.key[0], item.key[1], item.key[3][:12], item.positions)
    return int(bool(delta.added or delta.escalated))


if __name__ == "__main__":
    raise SystemExit(main())
