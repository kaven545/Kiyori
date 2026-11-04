"""为已编译第一层五分区导出实际轨迹输入及 CPU 数值参考，不执行设备。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import shutil
import sys

import torch

from anima_toolchain import REFERENCE_TORCH_VERSION, ContractError, HERE, sha256
from block_reference import AnimaBlockReference, finite_stats, load_block, load_tensors
from calibrate_dit import restore_ranges, validate_calibration
from dit_reference import OUTER_NAMES, prepare_dit_inputs
from export_calibrated_dit import artifact, write_outer_weights
from model_recipe import add_recipe_arguments, load_recipe
from neuron_graph import write_tensor_storage
from quantized_sampling import verified_calibration_overlap
from sampling_reference import load_sampling_trajectory
from split_attention import BRANCHES, PROFILE, SplitAttentionBlockPlan
from verify_calibrated_dit import check_artifact, check_native, read_json


def write_fp32(path: Path, value: torch.Tensor, shape: list[int]) -> dict:
    if (sys.byteorder != 'little' or value.dtype != torch.float32 or value.device.type != 'cpu' or list(value.shape) != shape or
            not 0 < value.numel() <= 64 * 1024 * 1024):
        raise ContractError('fixture must exactly match the bounded CPU FP32 graph boundary')
    finite_stats(value)
    with path.open('xb') as stream:
        write_tensor_storage(stream, value)
    if path.stat().st_size != value.numel() * 4:
        raise ContractError('raw graph fixture byte extent mismatch')
    return {**artifact(path), 'shape': shape, 'dtype': 'FP32', 'byte_order': 'little'}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    add_recipe_arguments(parser)
    parser.add_argument('--compiled', type=Path, required=True)
    parser.add_argument('--calibration', type=Path, required=True)
    parser.add_argument('--reference', type=Path, required=True)
    parser.add_argument('--calibration-reference', type=Path, action='append', required=True)
    parser.add_argument('--step', type=int, default=0)
    parser.add_argument('--threads', type=int, default=2)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists() or torch.__version__ != REFERENCE_TORCH_VERSION or not 1 <= args.threads <= 8:
        raise ContractError('requires pinned CPU Torch, 1..8 threads and a new output')
    tracked = ('export_graph_fixtures.py', 'export_calibrated_dit.py', 'verify_calibrated_dit.py',
               'calibrate_dit.py', 'dit_reference.py', 'block_reference.py', 'neuron_graph.py', 'hybrid_block.py',
               'split_attention.py', 'sampling_reference.py', 'quantized_sampling.py', 'sampling_overlap.py',
               'model_recipe.py', 'turbo_source.py', 'anima_toolchain.py', 'source_lock.json')
    fingerprints = {name: sha256(HERE / name) for name in tracked}
    lock = read_json(HERE / 'source_lock.json')
    recipe = load_recipe(args, lock, distilled=True)
    inputs = {}
    def bind(path: Path):
        key, digest = str(path.resolve()), sha256(path)
        if key in inputs and inputs[key] != digest:
            raise ContractError('fixture input changed during export')
        inputs[key] = digest
    for path in (args.reference / 'report.json', args.reference / 'trajectory.pt', args.calibration / 'report.json',
                 args.compiled / 'report.json', args.compiled / 'block-00/report.json'):
        bind(path)
    origin, fixture = load_sampling_trajectory(args.reference, lock)
    calibration = read_json(args.calibration / 'report.json')
    validate_calibration(calibration, recipe.sources, list(fixture['noise'].shape), PROFILE)
    compiled, block = read_json(args.compiled / 'report.json'), read_json(args.compiled / 'block-00/report.json')
    if (origin['sources'] != recipe.sources or not 0 <= args.step < origin['steps'] or
            list(fixture['noise'].shape) != [1, 16, 64, 64] or compiled.get('status') != 'calibrated_dit_aot_compiled' or
            compiled.get('sources') != recipe.sources or compiled.get('target') != lock['target'] or
            compiled.get('partition_profile') != PROFILE or compiled.get('branch_count') != 140 or
            compiled.get('contract_sha256') != calibration['contract_sha256'] or compiled.get('blocks', [])[0] != block or
            set(block.get('branches', {})) != set(BRANCHES)):
        raise ContractError('fixture reference, step, model or compiled first-block identity mismatch')
    for row, name, maximum in ((compiled['calibration'], 'calibration.json', 16 * 1024 ** 2),
                               (compiled['source_lock'], 'source-lock.json', 1024 ** 2)):
        path = check_artifact(args.compiled, args.compiled, row, name, maximum)
        bind(path)
    if ((args.compiled / 'calibration.json').read_bytes() != (args.calibration / 'report.json').read_bytes() or
            (args.compiled / 'source-lock.json').read_bytes() != (HERE / 'source_lock.json').read_bytes()):
        raise ContractError('compiled calibration or source lock differs')
    overlap, originals = verified_calibration_overlap(args.reference, origin, fixture, calibration, lock,
                                                      args.calibration_reference)
    for name, digest in originals.items():
        key = str(Path(name).resolve())
        if key in inputs and inputs[key] != digest:
            raise ContractError('calibration input changed')
        inputs[key] = digest
    torch.set_num_threads(args.threads)
    torch.use_deterministic_algorithms(True)
    args.output.mkdir(parents=True)
    with torch.inference_mode():
        outer = load_tensors(recipe.path, recipe.header, args.lora, recipe.pairs, list(OUTER_NAMES))
        outer_row = write_outer_weights(outer, args.output / 'outer-weights.bin')
        if outer_row != compiled['outer_weights']:
            raise ContractError('regenerated outer weights differ from compiled bundle')
        boundary = prepare_dit_inputs(outer, fixture['step_latents'][args.step], float(fixture['sigmas'][args.step]), fixture['context'])
        module = AnimaBlockReference(load_block(recipe.path, recipe.header, args.lora, recipe.pairs, 0),
                                     gelu_approximate='tanh').eval()
        plan = SplitAttentionBlockPlan(module, boundary)
        quantization = plan.quantize(restore_ranges(calibration['blocks']['0'], plan), calibration['headroom'])
        host = args.output / 'host-weights.bin'
        host_tensors = plan.write_host_weights(host)
        if ({**artifact(host), 'tensors': host_tensors} != block['host_weights'] or
                plan.boundary_report() != block['boundary'] or quantization != block['linear_quantization']):
            raise ContractError('regenerated host weights, boundaries or quantization differ')
        fixtures = {}
        plan.evaluate(boundary, boundary_fixtures=fixtures)
        branches = {}
        for name, graph in plan.graphs.items():
            source = args.compiled / 'block-00' / name
            directory = args.output / name
            directory.mkdir()
            graph.write(directory)
            row = block['branches'][name]
            for record in row['artifacts']:
                original = check_artifact(args.compiled, source, record, record['file'], 128 * 1024 ** 2)
                bind(original)
                if artifact(directory / record['file']) != record:
                    raise ContractError('regenerated graph or constants differ from the compiled input')
            native = read_json(source / 'native.json')
            bind(source / 'native.json')
            dla_row = row['compilation']['artifact']
            dla = check_artifact(args.compiled, source, dla_row, 'block.dla', 256 * 1024 ** 2)
            bind(dla)
            check_native(native, len(graph.operations), compiled['fp16_relaxation_requested_for_branches'], dla.stat().st_size)
            if native != row['compilation']['native']:
                raise ContractError('compiled native report differs')
            shutil.copyfile(dla, directory / 'block.dla')
            if artifact(directory / 'block.dla') != dla_row:
                raise ContractError('copied DLA differs')
            values = fixtures[name]
            if len(values['inputs']) != len(graph.inputs) or len(graph.outputs) != 1:
                raise ContractError('fixture input/output count mismatch')
            tensor_rows = [write_fp32(directory / f'input-{index}.bin', value, graph.operands[operand]['shape'])
                           for index, (value, operand) in enumerate(zip(values['inputs'], graph.inputs))]
            expected = write_fp32(directory / 'expected.bin', values['output'], graph.operands[graph.outputs[0]]['shape'])
            branches[name] = {'dla': artifact(directory / 'block.dla'), 'inputs': tensor_rows, 'expected': expected,
                              'native': native}
            print(json.dumps({'branch_fixture_completed': name}), flush=True)
    if (any(sha256(Path(name)) != digest for name, digest in inputs.items()) or
            fingerprints != {name: sha256(HERE / name) for name in tracked}):
        raise ContractError('fixture source or input changed; no success report')
    artifacts = {path.relative_to(args.output).as_posix(): artifact(path) for path in args.output.rglob('*') if path.is_file()}
    report = {'schema_version': 1, 'status': 'compiled_first_block_cpu_fixtures_exported', 'block_index': 0,
        'step_index': args.step, 'seed': origin['seed'], 'sources': recipe.sources, 'source_sha256': fingerprints,
        'input_sha256': inputs, 'branches': branches, 'artifacts': artifacts, 'calibration_overlap': overlap,
        'compiler_fp16_relaxation': compiled['fp16_relaxation_requested_for_branches'], 'device_executed': False,
        'numerical_accepted': False, 'quality_accepted': False,
        'limits': ['Only first block at one reference-trajectory step; not full-model or all-step coverage.',
            'Branch inputs follow sequential CPU W8A16 simulation plus FP32 host math, not hardware-produced intermediates.',
            'CPU non-FC arithmetic does not reproduce compiler FP16 relaxation or integer accumulator rounding.',
            'Explicit standalone diagnostic inputs; no device operation or application namespace validation.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8', newline='\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
