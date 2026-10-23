"""校准重合的保守元数据判断；排除重合必须有全部原轨迹的实际输入对照。"""
from __future__ import annotations

import re


def classify_overlap(reference: dict, report_sha256: str, trajectories: list[dict],
                     input_matches: list[bool] | None = None) -> dict:
    digest = re.compile(r"[0-9a-f]{64}")
    def checked_hash(value):
        if not isinstance(value, str) or digest.fullmatch(value) is None:
            raise ValueError("overlap classification requires valid SHA-256 identities")
        return value
    checked_hash(report_sha256)
    fixture = checked_hash(reference["artifacts"]["trajectory.pt"]["sha256"])
    context = checked_hash(reference["context_origin"]["context_sha256"])
    seed = reference["seed"]
    if type(seed) is not int or not trajectories:
        raise ValueError("overlap classification requires a seed and calibration trajectories")
    if input_matches is not None and (len(input_matches) != len(trajectories) or
                                      any(type(value) is not bool for value in input_matches)):
        raise ValueError("actual input comparisons must cover every calibration trajectory")
    matches = []
    for index, item in enumerate(trajectories):
        known_report = checked_hash(item["report_sha256"])
        known_fixture = checked_hash(item["fixture_sha256"])
        known_context = checked_hash(item["context_origin"]["context_sha256"])
        if type(item["seed"]) is not int:
            raise ValueError("calibration seed must be an integer")
        reasons = []
        if report_sha256 == known_report:
            reasons.append("identical_report")
        if fixture == known_fixture:
            reasons.append("identical_fixture")
        if seed == item["seed"] and context == known_context:
            reasons.append("identical_seed_and_serialized_context")
        if input_matches is not None and input_matches[index]:
            reasons.append("identical_noise_and_context_tensors")
        if input_matches is not None and reasons and not input_matches[index]:
            raise ValueError("metadata overlap conflicts with actual input tensors")
        if reasons:
            matches.append({"trajectory_index": index, "reasons": reasons})
    # A different report, seed, or serialized .pt file is not proof of different tensor inputs.
    # Returning null is deliberate: legacy metadata must not silently certify held-out coverage.
    detected = True if matches else False if input_matches is not None else None
    return {"rule": "noise_context_identity_v1", "detected": detected, "matches": matches,
            "all_calibration_inputs_compared": input_matches is not None,
            "status": "overlap_confirmed" if detected is True else
                      "overlap_excluded_by_tensor_comparison" if detected is False else "unresolved"}
