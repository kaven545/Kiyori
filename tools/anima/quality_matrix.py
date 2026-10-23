"""执行固定 12 提示词×3 seed 的成对宿主质量实验；覆盖率和语义验收分开记录。"""
from __future__ import annotations

import argparse
import itertools
import json
from pathlib import Path
import subprocess
import sys

from anima_toolchain import ContractError, HERE, sha256
from model_recipe import add_recipe_arguments

SEEDS = (7, 19, 42)


def matrix(prompts: list[str]) -> list[dict]:
    if (not isinstance(prompts, list) or len(prompts) != 12 or
            any(not isinstance(p, str) or not p.strip() or len(p.encode('utf-8')) > 16384 or '\0' in p for p in prompts) or
            len(set(prompts)) != 12):
        raise ContractError('quality matrix requires twelve distinct bounded nonempty prompts')
    return [{'index': index, 'prompt_index': prompt, 'seed': seed, 'steps': 8}
            for index, (prompt, seed) in enumerate(itertools.product(range(12), SEEDS))]


def calibration_coverage(completed: list[dict]) -> dict:
    coverage = {'calibration_overlap_cases': [], 'calibration_excluded_cases': [], 'calibration_unresolved_cases': []}
    seen = set()
    for case in completed:
        index = case['index']
        state = case['pair']['reference_was_calibration_input']
        if type(index) is not int or index not in range(36) or index in seen or (state is not None and type(state) is not bool):
            raise ContractError('invalid or duplicate case calibration coverage')
        seen.add(index)
        key = 'calibration_unresolved_cases' if state is None else 'calibration_overlap_cases' if state else 'calibration_excluded_cases'
        coverage[key].append(index)
    return coverage


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument('--reference-python', type=Path, required=True)
    parser.add_argument('--comfy-root', type=Path, required=True)
    parser.add_argument('--text-encoder', type=Path, required=True)
    parser.add_argument('--vae', type=Path, required=True)
    parser.add_argument('--calibration', type=Path, required=True)
    parser.add_argument('--calibration-reference', type=Path, action='append',
                        help='All original calibration trajectories, for actual input overlap checks')
    parser.add_argument('--case', type=int, action='append', help='Explicit subset of case indices 0..35; no automatic quality approval')
    parser.add_argument('--threads', type=int, default=8)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    prompts_path = HERE / 'quality_prompts.json'
    prompts = json.loads(prompts_path.read_text(encoding='utf-8'))
    cases = matrix(prompts)
    selected = list(range(36)) if args.case is None else args.case
    if (args.output.exists() or not 1 <= args.threads <= 8 or not selected or
            len(set(selected)) != len(selected) or any(index not in range(36) for index in selected) or
            not args.reference_python.is_absolute() or not args.reference_python.is_file()):
        raise ContractError('requires a new output, explicit reference Python, 1..8 threads and unique valid cases')
    recipe = ['--turbo', str(args.turbo)] if args.turbo else ['--base', str(args.base)]
    if args.lora is not None:
        recipe += ['--lora', str(args.lora)]
    # 各阶段本身核对锁定模型、来源、精度与成对输入；包装层不放宽断言或复用未完成目录。
    sources = {path.name: sha256(path) for path in HERE.iterdir()
               if path.is_file() and path.suffix in ('.py', '.json', '.h', '.cpp')}
    calibration = sha256(args.calibration / 'report.json')
    args.output.mkdir(parents=True)

    def run(python: Path | str, tool: str, arguments: list[str], log: Path) -> None:
        command = [str(python), '-B', str(HERE / tool), *arguments]
        with log.open('xb') as stream:
            result = subprocess.run(command, stdout=stream, stderr=subprocess.STDOUT)
        if result.returncode:
            raise ContractError(f'quality stage failed ({tool}); inspect {log}')

    conditions, adapter = args.output / 'conditions', args.output / 'adapter'
    run(args.reference_python, 'export_text_conditions.py', recipe + [
        '--comfy-root', str(args.comfy_root), '--text-encoder', str(args.text_encoder),
        '--prompts', str(prompts_path), '--output', str(conditions)], args.output / 'conditions.log')
    run(sys.executable, 'adapter_reference.py', recipe + ['--conditions', str(conditions), '--output', str(adapter)],
        args.output / 'adapter.log')
    completed = []
    for index in selected:
        case = cases[index]
        directory = args.output / f'case-{index:02d}'
        directory.mkdir()
        reference, candidate = directory / 'reference', directory / 'candidate'
        run(sys.executable, 'sampling_reference.py', recipe + [
            '--conditions', str(adapter), '--condition-index', str(case['prompt_index']),
            '--seed', str(case['seed']), '--steps', str(case['steps']), '--threads', str(args.threads),
            '--output', str(reference)], directory / 'reference.log')
        calibration_references = [part for path in (args.calibration_reference or [])
                                  for part in ('--calibration-reference', str(path))]
        run(sys.executable, 'quantized_sampling.py', recipe + calibration_references + ['--partition', 'fp32_host_qk_v1',
            '--calibration', str(args.calibration), '--reference', str(reference), '--threads', str(args.threads),
            '--output', str(candidate)], directory / 'candidate.log')
        for name, sampling in [('reference', reference), ('candidate', candidate)]:
            run(args.reference_python, 'decode_reference.py', ['--comfy-root', str(args.comfy_root),
                '--vae', str(args.vae), '--sampling', str(sampling), '--output', str(directory / (name + '-decoded'))] +
                (['--allow-hybrid-simulation'] if name == 'candidate' else []), directory / (name + '-decode.log'))
        comparison = directory / 'comparison.json'
        run(sys.executable, 'compare_generation.py', ['--reference-sampling', str(reference),
            '--reference-decoded', str(directory / 'reference-decoded'), '--candidate-sampling', str(candidate),
            '--candidate-decoded', str(directory / 'candidate-decoded'), '--report', str(comparison)], directory / 'compare.log')
        if (any(sha256(HERE / name) != digest for name, digest in sources.items()) or
                sha256(args.calibration / 'report.json') != calibration):
            raise ContractError('quality inputs changed during execution; no final matrix proof')
        completed.append({**case, 'comparison_sha256': sha256(comparison),
                          'pair': json.loads(comparison.read_text(encoding='utf-8'))['pairs'][0]})
        (args.output / 'progress.json').write_text(json.dumps(completed, indent=2) + '\n', encoding='utf-8', newline='\n')
        print(json.dumps({'case_completed': index, 'completed': len(completed), 'selected': len(selected)}), flush=True)
    report = {'schema_version': 1, 'status': 'paired_host_quality_subset_completed',
        'planned_cases': 36, 'completed_cases': len(completed), 'matrix_complete': len(completed) == 36,
        'selected_cases': selected, 'prompts_sha256': sha256(prompts_path), 'source_sha256': sources,
        'calibration_sha256': calibration, 'cases': completed, 'quality_accepted': False, 'device_executed': False,
        **calibration_coverage(completed),
        'limits': ['Fixed 512px/8-step CPU arithmetic simulation; not Neuron or phone output.',
                   'English and Chinese scenes include subjects, relations, hands, landscapes and flat colors.',
                   'Pixel errors do not judge prompt fidelity or visual quality; human review is still required.',
                   'A subset is not the full 36-case matrix; 12-step and device performance remain separate checks.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
