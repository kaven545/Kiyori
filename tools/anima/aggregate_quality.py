"""重新核验显式完成的矩阵图像对；不继承父批次成功或旧校准重合结论。"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path

import torch

from adapter_reference import load_verified_context
from anima_toolchain import ContractError, HERE, sha256
from calibrate_dit import validate_calibration
from compare_generation import compare_pair
from quality_matrix import calibration_coverage, matrix
from quantized_sampling import verified_calibration_overlap
from sampling_reference import load_sampling_trajectory


def read_report(path: Path) -> dict:
    if not 0 < path.stat().st_size <= 2 * 1024 ** 2:
        raise ContractError('quality report must be bounded')
    value = json.loads(path.read_text(encoding='utf-8'))
    if not isinstance(value, dict):
        raise ContractError('quality report must be an object')
    return value


def select_cases(manifest: dict, base: Path) -> list[dict]:
    entries = manifest.get('cases')
    if manifest.get('schema_version') != 1 or not isinstance(entries, list) or not 1 <= len(entries) <= 36:
        raise ContractError('aggregate requires 1..36 explicit cases')
    selected, seen = [], set()
    for entry in entries:
        if not isinstance(entry, dict) or set(entry) != {'index', 'directory', 'adapter', 'conditions'}:
            raise ContractError('each case requires an index and three explicit input directories')
        index = entry['index']
        if type(index) is not int or index not in range(36) or index in seen:
            raise ContractError('duplicate or invalid matrix case')
        seen.add(index)
        resolved = {'index': index}
        for key in ('directory', 'adapter', 'conditions'):
            value = entry[key]
            if not isinstance(value, str) or not value or '\0' in value:
                raise ContractError('invalid quality input directory')
            resolved[key] = (base / value).resolve()
        selected.append(resolved)
    return sorted(selected, key=lambda entry: entry['index'])


def same_pair(recorded: dict, recomputed: dict) -> bool:
    # 不同 CPU reduction 线程数可能影响最后几位；不以字典完全相等误拒绝真实旧报告。
    # 该界限只核验已记录的误差数值，不是模型画质或量化误差的放宽阈值。
    if set(recorded) != set(recomputed):
        return False
    for key, expected in recomputed.items():
        actual = recorded[key]
        if isinstance(expected, dict):
            if not isinstance(actual, dict) or not same_pair(actual, expected):
                return False
        elif type(expected) is float:
            if type(actual) not in (int, float) or not math.isfinite(actual) or not math.isclose(
                    actual, expected, rel_tol=1e-12, abs_tol=1e-12):
                return False
        elif type(actual) is not type(expected) or actual != expected:
            return False
    return True


def verify_case(entry: dict, calibration_root: Path, calibration: dict, calibration_references: list[Path],
                lock: dict, prompts: list[str], inputs: dict) -> dict:
    case = matrix(prompts)[entry['index']]
    directory, adapter, conditions = (entry[key] for key in ('directory', 'adapter', 'conditions'))

    def bind(path: Path) -> None:
        digest = sha256(path)
        key = str(path)
        if key in inputs and inputs[key] != digest:
            raise ContractError('quality input changed during aggregation')
        inputs[key] = digest

    for relative in ('reference/report.json', 'reference/trajectory.pt', 'candidate/report.json',
                     'candidate/trajectory.pt', 'reference-decoded/report.json', 'reference-decoded/decoded.pt',
                     'reference-decoded/image.png', 'candidate-decoded/report.json', 'candidate-decoded/decoded.pt',
                     'candidate-decoded/image.png', 'comparison.json'):
        bind(directory / relative)
    bind(adapter / 'report.json')
    bind(conditions / 'report.json')
    origin, fixture = load_sampling_trajectory(directory / 'reference', lock)
    candidate = read_report(directory / 'candidate/report.json')
    if (origin['steps'] != 8 or origin['seed'] != case['seed'] or candidate['seed'] != case['seed'] or
            tuple(fixture['noise'].shape) != (1, 16, 64, 64) or
            candidate.get('precision') != 'w8a16_host_simulation' or candidate.get('experiment', 'w8a16') != 'w8a16' or
            candidate.get('partition_profile') != 'fp32_host_qk_v1' or
            candidate.get('calibration_report_sha256') != sha256(calibration_root / 'report.json') or
            calibration.get('status') != 'host_calibration_frozen' or calibration.get('sources') != origin['sources']):
        raise ContractError('case seed, shape, recipe, precision or calibration identity mismatch')
    validate_calibration(calibration, origin['sources'], list(fixture['noise'].shape), 'fp32_host_qk_v1')
    expected_noise = torch.randn(1, 16, 64, 64, generator=torch.Generator().manual_seed(case['seed']))
    if not torch.equal(expected_noise, fixture['noise']):
        raise ContractError('matrix seed does not reproduce actual initial noise')
    condition_index = origin['context_origin']['index']
    context, provenance = load_verified_context(adapter, condition_index, origin['sources'])
    condition_report = read_report(conditions / 'report.json')
    records = condition_report.get('conditions', [])
    if (condition_report.get('status') != 'upstream_conditions_exported' or
            condition_report.get('sources') != origin['sources'] or
            condition_report.get('text_encoder') != lock['models']['text_encoder'] or
            condition_report.get('text_reference') != lock['text_reference'] or
            provenance != origin['context_origin'] or not torch.equal(context, fixture['context']) or
            provenance['condition_report_sha256'] != sha256(conditions / 'report.json') or
            not 0 <= condition_index < len(records)):
        raise ContractError('matrix text condition provenance mismatch')
    record = records[condition_index]
    if record.get('index') != condition_index or record.get('prompt') != prompts[case['prompt_index']]:
        raise ContractError('case index does not match the actual exported prompt')
    filename = record['file']
    if not isinstance(filename, str) or Path(filename).name != filename:
        raise ContractError('invalid condition fixture name')
    bind(conditions / filename)
    if inputs[str(conditions / filename)] != record['sha256']:
        raise ContractError('condition fixture hash mismatch')
    adapter_report = read_report(adapter / 'report.json')
    bind(adapter / adapter_report['comparisons'][condition_index]['file'])
    recomputed = compare_pair(directory / 'reference', directory / 'reference-decoded',
                              directory / 'candidate', directory / 'candidate-decoded', lock)
    recorded = read_report(directory / 'comparison.json')
    if (recorded.get('status') != 'paired_host_generation_compared' or
            not isinstance(recorded.get('pairs'), list) or len(recorded['pairs']) != 1 or
            not same_pair(recorded['pairs'][0], recomputed)):
        raise ContractError('recorded paired comparison does not match the actual tensors')
    overlap, original_hashes = verified_calibration_overlap(directory / 'reference', origin, fixture,
                                                            calibration, lock, calibration_references)
    for name, digest in original_hashes.items():
        if name in inputs and inputs[name] != digest:
            raise ContractError('calibration input changed during aggregation')
        inputs[name] = digest
    # 旧布尔值只保留为历史记录；覆盖率始终使用原校准轨迹的实际 tensor 判定。
    legacy = recomputed['reference_was_calibration_input']
    recomputed['reference_was_calibration_input'] = overlap['detected']
    return {**case, 'directory': str(directory), 'comparison_sha256': sha256(directory / 'comparison.json'),
            'legacy_overlap_value': legacy, 'calibration_overlap': overlap, 'pair': recomputed}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--calibration', type=Path, required=True)
    parser.add_argument('--calibration-reference', type=Path, action='append', required=True)
    parser.add_argument('--report', type=Path, required=True)
    args = parser.parse_args()
    if args.report.exists():
        raise ContractError('aggregate requires a new report path')
    torch.set_num_threads(1)
    manifest_path = args.manifest.resolve()
    calibration_root = args.calibration.resolve()
    inputs = {str(path): sha256(path) for path in (manifest_path, calibration_root / 'report.json')}
    sources = {path.name: sha256(path) for path in HERE.iterdir()
               if path.is_file() and path.suffix in ('.py', '.json', '.h', '.cpp')}
    lock = read_report(HERE / 'source_lock.json')
    prompts = json.loads((HERE / 'quality_prompts.json').read_text(encoding='utf-8'))
    calibration = read_report(calibration_root / 'report.json')
    entries = select_cases(read_report(manifest_path), manifest_path.parent)
    completed = []
    identity = None
    for entry in entries:
        item = verify_case(entry, calibration_root, calibration,
                           [path.resolve() for path in args.calibration_reference], lock, prompts, inputs)
        candidate = read_report(entry['directory'] / 'candidate/report.json')
        if identity is None:
            identity = candidate['sources']
        elif candidate['sources'] != identity:
            raise ContractError('aggregate cannot mix model recipes')
        completed.append(item)
        print(json.dumps({'case_verified': item['index'], 'completed': len(completed)}), flush=True)
    if (any(sha256(Path(name)) != digest for name, digest in inputs.items()) or
            any(sha256(HERE / name) != digest for name, digest in sources.items())):
        raise ContractError('quality source or input changed; no aggregate proof')
    covered = {item['index'] for item in completed}
    report = {'schema_version': 1, 'status': 'paired_host_quality_aggregate_verified',
        'planned_cases': 36, 'completed_cases': len(completed), 'matrix_complete': len(completed) == 36,
        'missing_cases': sorted(set(range(36)) - covered), 'prompt_indices': sorted({item['prompt_index'] for item in completed}),
        'sources': identity, 'source_sha256': sources, 'input_sha256': inputs, 'cases': completed,
        **calibration_coverage(completed), 'manual_review_verified': False,
        'quality_accepted': False, 'device_executed': False,
        'limits': ['Only explicitly listed complete pairs are counted; parent batches are not marked successful.',
                   'Actual tensor/input binding and recomputed metrics do not authenticate original execution.',
                   'Manual image review, semantic quality, Neuron execution and device performance are separate evidence.']}
    args.report.parent.mkdir(parents=True, exist_ok=True)
    with args.report.open('x', encoding='utf-8', newline='\n') as stream:
        stream.write(json.dumps(report, indent=2, allow_nan=False) + '\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
