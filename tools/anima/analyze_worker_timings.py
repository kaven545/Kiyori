"""离线汇总既有 AnimaTiming 日志；不连接设备，也不授予性能或 NPU 验收。"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
from pathlib import Path
import re


PHASES = ("准备", "校验模型", "检查 NPU 运行时", "分词", "准备采样", "文本编码",
          "条件适配", "NPU 去噪", "图像解码", "保存图像")
MODELS = ("anima-turbo11-mt6991-hostqk-512-r1", "anima-base10-turbolora02-mt6991-hostqk-512-r1",
          "anima-turbo11-mt6991-hostqk-512-r2", "anima-base10-turbolora02-mt6991-hostqk-512-r2")
MAX_BYTES = 32 * 1024 * 1024
MAX_MS = 24 * 60 * 60 * 1000
PREFIX = re.compile(r"^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} I/AnimaTiming: (.+)$")
PHASE = re.compile(r"phase=(.+) elapsed_ms=(0|[1-9][0-9]{0,8})")
TOTAL = re.compile(r"worker_elapsed_ms=(0|[1-9][0-9]{0,8}) published=(true|false) cancelled=(true|false)")


def distribution(values: list[int]) -> dict:
    """Nearest-rank percentiles; small samples are retained with their actual count."""
    ordered = sorted(values)
    if not ordered:
        return {"samples": 0, "min_ms": None, "p50_ms": None, "p95_ms": None, "max_ms": None}
    return {"samples": len(ordered), "min_ms": ordered[0], "p50_ms": ordered[math.ceil(.5 * len(ordered)) - 1],
            "p95_ms": ordered[math.ceil(.95 * len(ordered)) - 1], "max_ms": ordered[-1]}


def analyze(raw: bytes) -> dict:
    if not 0 < len(raw) <= MAX_BYTES:
        raise ValueError("timing input must contain 1 byte..32 MiB of UTF-8 log data")
    text = raw.decode("utf-8-sig", errors="strict")
    runs, incomplete, current = [], [], []
    timing_lines = 0
    for number, line in enumerate(text.splitlines(), 1):
        match = PREFIX.fullmatch(line)
        if match is None:
            # Other application logs may contain private data: never copy them into the report.
            if "I/AnimaTiming:" in line:
                raise ValueError(f"unsupported or malformed timing log prefix at line {number}")
            continue
        timing_lines += 1
        message = match.group(1)
        phase, total = PHASE.fullmatch(message), TOTAL.fullmatch(message)
        if phase is not None:
            name, elapsed = phase.group(1), int(phase.group(2))
            if name not in PHASES or elapsed > MAX_MS:
                raise ValueError(f"unknown phase or excessive duration at line {number}")
            if name == PHASES[0] and current:
                incomplete.append({"reason": "missing_terminal_before_next_run", "phases": current})
                current = []
            expected_index = len(current)
            if expected_index >= len(PHASES) or name != PHASES[expected_index]:
                raise ValueError(f"missing, duplicate or reordered phase at line {number}")
            current.append({"phase": name, "elapsed_ms": elapsed})
        elif total is not None:
            elapsed, published, cancelled = int(total.group(1)), total.group(2) == "true", total.group(3) == "true"
            if (not current or elapsed > MAX_MS or sum(p["elapsed_ms"] for p in current) != elapsed or
                    (published and len(current) != len(PHASES))):
                raise ValueError(f"inconsistent worker total or publication state at line {number}")
            runs.append({"elapsed_ms": elapsed, "published": published, "cancelled": cancelled, "phases": current})
            current = []
        else:
            raise ValueError(f"malformed timing message at line {number}")
        if len(runs) + len(incomplete) + bool(current) > 1000:
            raise ValueError("timing input exceeds 1000 runs")
    if not timing_lines:
        raise ValueError("no supported AnimaTiming lines found")
    if current:
        incomplete.append({"reason": "missing_terminal_at_end_of_input", "phases": current})
    successful = [run for run in runs if run["published"] and not run["cancelled"]]
    return {"schema_version": 1, "status": "offline_worker_timing_log_analyzed",
        "input_bytes": len(raw), "input_sha256": hashlib.sha256(raw).hexdigest(), "timing_lines": timing_lines,
        "completed_runs": len(runs), "published_runs": sum(run["published"] for run in runs),
        "uncancelled_published_runs": len(successful),
        "cancelled_runs": sum(run["cancelled"] for run in runs), "incomplete_runs": incomplete, "runs": runs,
        "published_worker_wall_time": distribution([run["elapsed_ms"] for run in successful]),
        "published_phase_wall_time": {name: distribution([run["phases"][i]["elapsed_ms"] for run in successful])
                                      for i, name in enumerate(PHASES)},
        "percentile_method": "nearest_rank", "device_execution_verified": False, "performance_accepted": False,
        "limits": ["Input is an exported Kiyori application log, not an authenticated device execution trace.",
                   "Only complete published non-cancelled runs enter percentiles; all failed/censored runs remain visible.",
                   "cancelled records the observed cancellation flag; cancellation may race a completed atomic publication.",
                   "Worker wall time excludes main-process queue/bind/foreground-service startup; model verification is included.",
                   "Denoising includes host math, DLA reads/restores and execution, not isolated NPU kernel time.",
                   "Logs contain no peak memory, device/firmware identity, thermal or physical NPU execution proof.",
                   "Small samples and unobserved pre-worker failures do not establish a success rate or performance target."]}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--log", type=Path, required=True)
    parser.add_argument("--model-id", choices=MODELS, required=True)
    parser.add_argument("--steps", type=int, choices=(8, 12), required=True)
    parser.add_argument("--cpu-threads", type=int, choices=range(1, 9), required=True)
    parser.add_argument("--run-kind", choices=("cold", "warm", "continuous"), required=True)
    parser.add_argument("--report", type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists() or not 0 < args.log.stat().st_size <= MAX_BYTES:
        raise ValueError("requires a new report path and bounded input log")
    with args.log.open("rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    report = analyze(raw)
    # These fields are operator declarations: the timing messages do not independently bind a model or recipe.
    report["operator_declared_configuration"] = {"model_id": args.model_id, "steps": args.steps,
        "cpu_threads": args.cpu_threads, "run_kind": args.run_kind}
    report["configuration_verified_from_log"] = False
    report["limits"].append("Use a separate export per configuration; declared model/steps/threads are not verified by these messages.")
    with args.report.open("x", encoding="utf-8", newline="\n") as stream:
        stream.write(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    print(json.dumps({"status": report["status"], "completed_runs": report["completed_runs"],
        "published_runs": report["published_runs"], "incomplete_runs": len(report["incomplete_runs"])}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
