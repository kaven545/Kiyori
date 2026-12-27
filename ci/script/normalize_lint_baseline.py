#!/usr/bin/env python3
"""Normalize environment-specific paths in the Android lint baseline."""

from __future__ import annotations

import argparse
from collections import Counter
from dataclasses import dataclass
import hashlib
import re
from xml.etree import ElementTree
from pathlib import Path


DEFAULT_BASELINE = Path('apps/android/lint-baseline.xml')
HOME_VERSION_CATALOG_PATH = re.compile(
    r'file="\$HOME/[^\"]*/gradle/libs\.versions\.toml"'
)
ISSUE_BLOCK = re.compile(
    r"^    <issue\r?\n.*?^    </issue>\r?\n(?:\r?\n)?",
    re.MULTILINE | re.DOTALL,
)
NORMALIZED_VERSION_CATALOG_PATH = 'file="../gradle/libs.versions.toml"'
EXPECTED_SHA256 = "22364ca95ca4e553a35ad06553fbb2fa8dd4234e303284beba7444ca1bc9d145"


def normalize(text: str) -> str:
    return HOME_VERSION_CATALOG_PATH.sub(NORMALIZED_VERSION_CATALOG_PATH, text)


def parse_issues(text: str) -> ElementTree.Element:
    if "<!DOCTYPE" in text or "<!ENTITY" in text:
        raise ValueError("unexpected Lint XML declaration")
    root = ElementTree.fromstring(text)
    if root.tag != "issues" or not root.get("format") or not root.get("by") or not len(root):
        raise ValueError("missing Lint report identity or empty report")
    for issue in root:
        if issue.tag != "issue" or not issue.get("id") or not issue.get("message"):
            raise ValueError("invalid Lint diagnostic")
        locations = issue.findall("location")
        if not locations or any(not entry.get("file", "").strip() for entry in locations):
            raise ValueError("missing Lint location")
    return root


def coordinates(issue: ElementTree.Element) -> tuple[tuple[str, str], ...]:
    return tuple((loc.get("line", ""), loc.get("column", "")) for loc in issue.findall("location"))


def _issue_signature(issue: ElementTree.Element) -> tuple[str, str, tuple[str, ...]]:
    locations = tuple(
        location.attrib.get("file", "").replace("\\", "/")
        for location in issue.findall("location")
    )
    return (
        issue.attrib.get("id", ""),
        issue.attrib.get("message", ""),
        locations,
    )


def _verified_issue_blocks(
    text: str,
    root: ElementTree.Element,
) -> tuple[str, list[tuple[ElementTree.Element, str]], str]:
    matches = list(ISSUE_BLOCK.finditer(text))
    parsed_issues = root.findall("issue")
    if len(matches) != len(parsed_issues):
        raise ValueError(
            "lint baseline does not use the expected generated issue block format"
        )

    blocks: list[tuple[ElementTree.Element, str]] = []
    for parsed_issue, match in zip(parsed_issues, matches, strict=True):
        block = match.group(0)
        block_issue = ElementTree.fromstring(block.strip())
        if _issue_signature(block_issue) != _issue_signature(parsed_issue):
            raise ValueError("lint baseline issue block order does not match parsed XML")
        blocks.append((parsed_issue, block))

    prefix = text[: matches[0].start()] if matches else text
    suffix = text[matches[-1].end() :] if matches else ""
    if prefix + "".join(block for _, block in blocks) + suffix != text:
        raise ValueError("unrecognized content between baseline records")
    return prefix, blocks, suffix


@dataclass(frozen=True)
class Review:
    retained: int
    removed: tuple[int, ...]  # One-based indices in the trusted, ordered XML.


def validate_prune(reviewed: str, proposed: str, full: str | None) -> Review:
    """Only unchanged blocks from the trusted tree may survive, in original order."""
    old = parse_issues(reviewed)
    prefix, blocks, suffix = _verified_issue_blocks(reviewed, old)
    parse_issues(proposed)
    if normalize(proposed) != proposed or not proposed.startswith(prefix):
        raise ValueError("changed baseline header or noncanonical path")
    cursor = len(prefix)
    removed = []
    for index, (_, block) in enumerate(blocks, 1):
        if proposed.startswith(block, cursor):
            cursor += len(block)
        else:
            removed.append(index)
    if proposed[cursor:] != suffix:
        raise ValueError("baseline is not an ordered subset of the reviewed XML")
    if removed:
        if not full:
            raise ValueError("pruning requires an independent full candidate baseline")
        current = parse_issues(normalize(full))
        if current.attrib != old.attrib:
            raise ValueError("baseline generator or scope changed, review required")
        known = Counter(map(_issue_signature, old))
        live = Counter(map(_issue_signature, current))
        if live - known:
            raise ValueError("unmapped current diagnostics, review migrations first")
        for index in removed:
            issue = old[index - 1]
            key = _issue_signature(issue)
            if live[key] or known[key] != 1 or not all(line for line, _ in coordinates(issue)):
                raise ValueError(f"live or ambiguous baseline record {index}")
    return Review(len(blocks) - len(removed), tuple(removed))


def prune_stale_issues(
    baseline_text: str,
    current_text: str,
) -> tuple[str, int, int, int]:
    """Keep only reviewed baseline issues that are still reported now."""

    baseline_root = parse_issues(normalize(baseline_text))
    current_root = parse_issues(normalize(current_text))
    prefix, reviewed_blocks, suffix = _verified_issue_blocks(
        normalize(baseline_text),
        baseline_root,
    )
    current = Counter(map(_issue_signature, current_root))
    # Reserve exact occurrences first. A moved earlier duplicate must not steal
    # the only surviving location from a later block. This is a review draft.
    def site(issue):
        return _issue_signature(issue), coordinates(issue), issue.get("errorLine1"), issue.get("errorLine2")

    exact = Counter(map(site, current_root))
    keep = set()
    for index, (issue, _) in enumerate(reviewed_blocks):
        key = site(issue)
        if exact[key] > 0:
            exact[key] -= 1
            current[_issue_signature(issue)] -= 1
            keep.add(index)
    for index, (issue, _) in enumerate(reviewed_blocks):
        signature = _issue_signature(issue)
        if index not in keep and current[signature] > 0:
            current[signature] -= 1
            keep.add(index)

    retained_blocks = [block for index, (_, block) in enumerate(reviewed_blocks) if index in keep]
    stale = len(reviewed_blocks) - len(keep)
    current_only = sum(current.values())
    return (
        prefix + "".join(retained_blocks) + suffix,
        stale,
        current_only,
        len(retained_blocks),
    )


def _write_lf(path: Path, text: str) -> None:
    with path.open("w", encoding="utf-8", newline="\n") as stream:
        stream.write(text)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true")
    parser.add_argument(
        "--prune-against",
        type=Path,
        help="full temporary baseline generated from the current source tree",
    )
    parser.add_argument(
        "--output",
        type=Path,
        help="write the normalized intersection to a different baseline path",
    )
    parser.add_argument("path", nargs="?", type=Path, default=DEFAULT_BASELINE)
    args = parser.parse_args()

    if args.prune_against is not None and not args.check:
        if args.output is None or args.output.resolve() in {
            args.path.resolve(), args.prune_against.resolve(), DEFAULT_BASELINE.resolve()
        }:
            parser.error("pruning needs a separate temporary --output")
        if args.output.exists() or args.output.is_symlink():
            parser.error("prune output must be a new file")

    original = args.path.read_text(encoding="utf-8")
    normalized = normalize(original)
    candidate = normalized
    if args.prune_against is not None:
        current = args.prune_against.read_text(encoding="utf-8")
        candidate, stale, current_only, retained = prune_stale_issues(
            normalized,
            current,
        )
        print(
            "Lint baseline intersection: "
            f"retained={retained}, stale={stale}, current-only={current_only}"
        )
        if stale == 0:
            candidate = normalized
        if args.check and current_only:
            print("Unreviewed current Lint diagnostics require review")
            return 1

    target = args.output or args.path

    if args.check:
        if args.output is not None:
            parser.error("--output cannot be combined with --check")
        if original != candidate:
            if original != normalized:
                reason = "environment-specific paths found"
            else:
                reason = "stale records found"
            print(
                f"{args.path}: {reason}; "
                "run ci/script/normalize_lint_baseline.py"
            )
            return 1
        actual_sha256 = hashlib.sha256(candidate.encode("utf-8")).hexdigest()
        if actual_sha256 != EXPECTED_SHA256:
            print(
                f"{args.path}: checksum changed from {EXPECTED_SHA256} "
                f"to {actual_sha256}; review the baseline diff and update its recorded checksum"
            )
            return 1
        print(f"Lint baseline paths are normalized: {target}")
        return 0

    if args.prune_against is not None:
        with target.open("x", encoding="utf-8", newline="\n") as stream:
            stream.write(candidate)
        print(f"Lint baseline review draft: {target}")
    elif args.output is not None or original != candidate:
        _write_lf(target, candidate)
        print(f"Normalized lint baseline: {target}")
    else:
        print(f"Lint baseline paths already normalized: {target}")
    actual_sha256 = hashlib.sha256(candidate.encode("utf-8")).hexdigest()
    print(f"Lint baseline SHA-256: {actual_sha256}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
