"""在宿主 mock 上构建并验证独立 Neuron 执行探针；不连接设备。"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import struct
import subprocess

from anima_toolchain import ContractError, HERE, NeuronHostCompiler, host_elf_dependencies, run_checked, sha256


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', type=Path, required=True)
    parser.add_argument('--wsl-distribution')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ContractError('execute probe verification requires a new output')
    lock = json.loads((HERE / 'source_lock.json').read_text(encoding='utf-8'))
    names = ('neuron_execute_probe.cpp', 'neuron_runtime.cpp', 'neuron_runtime.h', 'neuron_runtime_mock.cpp',
             'verify_execute_probe.py', 'anima_toolchain.py', 'source_lock.json')
    fingerprints = {name: sha256(HERE / name) for name in names}
    args.output.mkdir(parents=True)
    compiler = NeuronHostCompiler(args.sdk, args.output, args.wsl_distribution, lock)
    stage = args.output / 'src'
    stage.mkdir()
    for name in names[:4]:
        (stage / name).write_bytes((HERE / name).read_bytes())
        if sha256(stage / name) != fingerprints[name]:
            raise ContractError('probe source staging changed bytes')
    relative = 'v8_0_10/host/include/neuron/api/NeuronAdapter.h'
    header = stage / 'include/neuron/api/NeuronAdapter.h'
    header.parent.mkdir(parents=True)
    header.write_bytes((args.sdk / relative).read_bytes())
    if sha256(header) != lock['sdk']['files'][relative]:
        raise ContractError('staged SDK header differs from source lock')
    flags = ['g++', '-std=c++17', '-O2', '-Wall', '-Wextra', '-Werror', '-fno-fast-math', '-ffp-contract=off',
             '-I' + compiler.path(stage / 'include')]
    binary, mock = args.output / 'neuron_execute_probe', args.output / 'libanima_neuron_mock.so'
    build = compiler.prefix + flags + [compiler.path(stage / name) for name in ('neuron_runtime.cpp', 'neuron_execute_probe.cpp')]
    build += ['-ldl', '-o', compiler.path(binary)]
    mock_build = compiler.prefix + flags + ['-shared', '-fPIC', compiler.path(stage / 'neuron_runtime_mock.cpp'),
                                            '-o', compiler.path(mock)]
    run_checked(compiler.prefix + ['g++', '--version'], args.output / 'compiler.log')
    run_checked(build, args.output / 'build.log')
    run_checked(mock_build, args.output / 'mock-build.log')
    fixtures = args.output / 'fixtures'
    fixtures.mkdir()
    data = {'graph.bin': b'test', 'input.bin': struct.pack('<4f', 1, -2, 0, 4),
            'expected.bin': struct.pack('<4f', 2, -4, 0, 8), 'zeros.bin': bytes(16),
            'nan.bin': struct.pack('<4f', float('nan'), 0, 0, 0), 'empty.bin': b'',
            'unaligned.bin': b'123', 'five.bin': bytes(20), 'three.bin': bytes(12)}
    for name, value in data.items():
        (fixtures / name).write_bytes(value)
    records = []
    def execute(label: str, reference: str = 'expected.bin', inputs: tuple = ('input.bin',),
                library: str | None = None, graph: str = 'graph.bin', existing: Path | None = None, succeeds: bool = False):
        output = existing if existing is not None else args.output / label
        before = sha256(output / 'report.json') if existing is not None else None
        command = compiler.prefix + [compiler.path(binary), library or compiler.path(mock),
            compiler.path(fixtures / graph), compiler.path(output), compiler.path(fixtures / reference)]
        command += [compiler.path(fixtures / name) for name in inputs]
        result = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
        (args.output / (label + '.log')).write_bytes(result.stdout)
        if (result.returncode == 0) is not succeeds:
            raise ContractError('probe accepted invalid inputs or rejected a valid fixture: ' + label)
        if before is not None:
            if sha256(output / 'report.json') != before:
                raise ContractError('probe overwrote an existing report')
        elif not succeeds and (output / 'report.json').exists():
            raise ContractError('failed probe published a success report')
        records.append({'label': label, 'returncode': result.returncode, 'command': command})
        return output
    matching = execute('matching', succeeds=True)
    mismatch = execute('mismatch', reference='zeros.bin', succeeds=True)
    expected = data['expected.bin']
    for output in (matching, mismatch):
        report = json.loads((output / 'report.json').read_text(encoding='utf-8'))
        if (report['status'] != 'adapter_graph_compute_completed' or report['adapter_compute_completed'] is not True or
                report['hardware_execution_verified'] is not False or report['numerical_accepted'] is not False or
                report['application_context_verified'] is not False or (output / 'output.bin').read_bytes() != expected):
            raise ContractError('probe result or evidence boundary mismatch')
    good = json.loads((matching / 'report.json').read_text())
    bad = json.loads((mismatch / 'report.json').read_text())
    if good['rmse'] != 0 or good['relative_rmse'] != 0 or good['max_absolute_error'] != 0 or bad['max_absolute_error'] != 8:
        raise ContractError('probe numerical comparison mismatch')
    for label, options in (
            ('nonfinite-input', {'inputs': ('nan.bin',)}), ('nonfinite-reference', {'reference': 'nan.bin'}),
            ('empty-input', {'inputs': ('empty.bin',)}), ('unaligned-input', {'inputs': ('unaligned.bin',)}),
            ('padding-input', {'inputs': ('five.bin',)}), ('padding-output', {'reference': 'three.bin'}),
            ('empty-graph', {'graph': 'empty.bin'}), ('no-input', {'inputs': ()}),
            ('too-many-inputs', {'inputs': ('input.bin',) * 4}), ('relative-library', {'library': 'relative.so'}),
            ('missing-library', {'library': '/anima-probe/nonexistent.so'}), ('existing-output', {'existing': matching})):
        execute(label, **options)
    dependencies = host_elf_dependencies(binary.read_bytes())
    if any('neuron' in name.lower() for name in dependencies):
        raise ContractError('probe must load the explicit adapter dynamically')
    if (fingerprints != {name: sha256(HERE / name) for name in names} or
            any(sha256(stage / name) != fingerprints[name] for name in names[:4]) or
            sha256(header) != lock['sdk']['files'][relative]):
        raise ContractError('probe sources changed during verification')
    report = {'schema_version': 1, 'status': 'execute_probe_host_mock_verified', 'valid_cases': 2,
        'failures_rejected': 12, 'source_sha256': fingerprints, 'sdk_header_sha256': sha256(header),
        'binary_sha256': sha256(binary), 'mock_sha256': sha256(mock), 'elf_dependencies': dependencies,
        'commands': {'build': build, 'mock_build': mock_build, 'cases': records}, 'device_executed': False,
        'limits': ['Host mock only; numerical mismatch is recorded, never automatically approved.',
                   'Not actual DLA execution, Android linker or application permission evidence.']}
    (args.output / 'report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8', newline='\n')
    print(json.dumps({key: report[key] for key in ('status', 'valid_cases', 'failures_rejected', 'device_executed')}))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
