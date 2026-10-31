"""准备/核验独立手机单图探针；本工具本身不执行ADB或改变设备状态。"""
from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import shutil
import zipfile

import numpy as np

from compile_windows import digest
from prepare_sdk import ARCHIVE_BYTES, ARCHIVE_SHA256


def prepare(args):
    output = args.output.resolve()
    if output.exists() or args.sdk_archive.stat().st_size != ARCHIVE_BYTES or digest(args.sdk_archive) != ARCHIVE_SHA256:
        raise ValueError('new output and fixed official SDK archive required')
    if shutil.disk_usage(output.parent).free < 22 * 1024**3:
        raise ValueError('probe preparation requires 2GiB allowance plus 20GiB free headroom')
    contexts = [('dit', args.dit.resolve()), ('vae', args.vae.resolve())]
    reports = []
    for name, directory in contexts:
        report_path = directory / 'report.json'
        report = json.loads(report_path.read_text(encoding='utf-8'))
        binary = directory / 'host/context/anima_attention_tile.bin'
        if (report.get('device_executed') or report['context_sha256'] != digest(binary) or
                report['metadata_sha256'] != digest(directory / 'metadata.json')):
            raise ValueError('unverified offline probe context')
        meta = json.loads((directory / 'metadata.json').read_text(encoding='utf-8'))['info']
        if meta['socModel'] != 87 or meta['contextMetadata']['info']['dspArch'] != 81 or len(meta['graphs']) != 1:
            raise ValueError('probe target mismatch')
        graph = meta['graphs'][0]['info']
        inputs = {item['info']['name']: item['info'] for item in graph['graphInputs']}
        expected = {'query': [1, 16 if name == 'dit' else 1, 64, 128 if name == 'dit' else 384],
                    'key': [1, 16 if name == 'dit' else 1, 16384 if name == 'dit' else 4096, 128 if name == 'dit' else 384]}
        expected['value'] = expected['key']; expected['valid_keys'] = [1, 1, 1, expected['key'][2]]
        if (set(inputs) != set(expected) or any(inputs[key]['dimensions'] != shape for key, shape in expected.items()) or
                any(inputs[key]['dataType'] != ('QNN_DATATYPE_BOOL_8' if key == 'valid_keys' else 'QNN_DATATYPE_FLOAT_32') for key in inputs)):
            raise ValueError('probe requires declared FP32 IO and boolean mask')
        outputs = {item['info']['name']: item['info'] for item in graph['graphOutputs']}
        expected_outputs = {'out_attention': expected['query']}
        if name == 'vae':
            expected_outputs.update({key: [1, 1, 64, 1] for key in ('block_max', 'block_sum')})
        if (set(outputs) != set(expected_outputs) or any(outputs[key]['dimensions'] != shape or
                outputs[key]['dataType'] != 'QNN_DATATYPE_FLOAT_32' for key, shape in expected_outputs.items())):
            raise ValueError('actual probe output contract mismatch')
        reports.append((name, binary, expected, expected_outputs, digest(report_path)))
    output.mkdir()
    payload = output / 'payload'; payload.mkdir()
    for directory in ('bin', 'lib', 'context', 'inputs', 'results'):
        (payload / directory).mkdir()
    prefix = 'qairt/2.51.0.260929/'
    sdk_files = {'bin/aarch64-android/qnn-net-run': 'bin/qnn-net-run',
                 'lib/aarch64-android/libQnnHtp.so': 'lib/libQnnHtp.so',
                 'lib/aarch64-android/libQnnSystem.so': 'lib/libQnnSystem.so',
                 'lib/aarch64-android/libQnnHtpV81Stub.so': 'lib/libQnnHtpV81Stub.so',
                 'lib/hexagon-v81/unsigned/libQnnHtpV81Skel.so': 'lib/libQnnHtpV81Skel.so'}
    with zipfile.ZipFile(args.sdk_archive) as archive:
        for source, target in sdk_files.items():
            with archive.open(prefix + source) as reader, (payload / target).open('xb') as writer:
                shutil.copyfileobj(reader, writer)
    ndk = args.ndk.resolve()
    root = Path(__file__).resolve().parents[3]
    toolchains = json.loads((root / 'toolchains.json').read_text(encoding='utf-8'))
    if f'Pkg.Revision = {toolchains["android"]["ndk"]}' not in (ndk / 'source.properties').read_text(encoding='utf-8'):
        raise ValueError('fixed NDK revision required')
    shutil.copyfile(ndk / 'toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so',
                    payload / 'lib/libc++_shared.so')
    cases, commands = [], []
    for name, binary, shapes, output_shapes, report_sha in reports:
        shutil.copyfile(binary, payload / f'context/{name}.bin')
        cap, dimension, heads = shapes['key'][2], shapes['query'][3], shapes['query'][1]
        for label, valid_count, q_value, k_value in (('one', 1, .25, .5), ('tail', cap - 1, .25, .5), ('full', cap, 30., 30.)):
            case = f'{name}-{label}'
            folder = payload / 'inputs' / case; folder.mkdir()
            values = {'query': np.full(shapes['query'], q_value, dtype='<f4'),
                      'key': np.full(shapes['key'], k_value, dtype='<f4'),
                      'value': np.full(shapes['value'], .125, dtype='<f4'),
                      'valid_keys': (np.arange(cap) < valid_count).reshape(shapes['valid_keys']).astype(np.uint8)}
            values['key'][:, :, valid_count:] = 1000.; values['value'][:, :, valid_count:] = 1000.
            for key, value in values.items():
                value.tofile(folder / (key + '.raw'))
            input_list = payload / 'inputs' / (case + '.txt')
            input_list.write_text(' '.join(f'{key}:=inputs/{case}/{key}.raw' for key in values) + '\n', encoding='utf-8')
            expected = {'out_attention': {'shape': output_shapes['out_attention'], 'value': .125, 'atol': .005}}
            if name == 'vae':
                expected.update({'block_max': {'shape': output_shapes['block_max'],
                    'value': q_value * k_value * math.sqrt(dimension), 'atol': .02, 'rtol': .005},
                    'block_sum': {'shape': output_shapes['block_sum'], 'value': float(valid_count), 'atol': .02, 'rtol': .005}})
            cases.append({'case': case, 'context': name, 'expected': expected, 'offline_report_sha256': report_sha})
            commands.append(f'run_case {case} {name}')
    runner = '''#!/system/bin/sh
set -eu
cd "$(dirname "$0")"
case "$PWD" in /data/local/tmp/kiyori-anima-probe-*) ;; *) echo "Invalid probe root"; exit 2;; esac
test ! -e results/completed.txt
chmod 700 bin/qnn-net-run
export LD_LIBRARY_PATH="$PWD/lib"
export ADSP_LIBRARY_PATH="$PWD/lib;/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp"
mkdir -p results
grep '^MemAvailable:' /proc/meminfo > results/memory-before.txt
run_case() {
  case_id="$1"
  context_id="$2"
  ./bin/qnn-net-run --backend lib/libQnnHtp.so --retrieve_context "context/$context_id.bin" --input_list "inputs/$case_id.txt" --output_dir "results/$case_id" --use_native_input_files --use_native_output_files --profiling_level basic > "results/$case_id.log" 2>&1
  printf '%s 0\n' "$case_id" >> results/exit-status.txt
}
'''
    runner += '\n'.join(commands) + '\n'
    runner += "grep '^MemAvailable:' /proc/meminfo > results/memory-after.txt\nprintf 'completed\\n' > results/completed.txt\n"
    (payload / 'run.sh').write_text(runner, encoding='utf-8', newline='\n')
    manifest = {'schema': 1, 'target': 'SM8850/v81', 'cases': cases, 'sdk_archive_sha256': ARCHIVE_SHA256,
                'source_sha256': digest(Path(__file__)), 'device_executed': False,
                'files': {p.relative_to(payload).as_posix(): {'bytes': p.stat().st_size, 'sha256': digest(p)}
                          for p in payload.rglob('*') if p.is_file()},
                'limits': ['Explicit device authorization required before copying or running this isolated probe.',
                           'Single-operator RAW-IO tests; not full model memory, MEMHANDLE performance or generation quality.',
                           'No application installation, app data access, rooting, thermal changes or automatic remote deletion.']}
    (output / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')
    archive_path = output / 'anima-attention-device-probe.zip'
    with zipfile.ZipFile(archive_path, 'x', compression=zipfile.ZIP_DEFLATED, compresslevel=1) as archive:
        for file in sorted(payload.rglob('*')):
            if file.is_file():
                archive.write(file, file.relative_to(payload).as_posix())
    print(json.dumps({'status': 'device_probe_prepared_not_executed', 'zip_bytes': archive_path.stat().st_size,
                      'zip_sha256': digest(archive_path), 'unpacked_bytes': sum(row['bytes'] for row in manifest['files'].values()),
                      'cases': len(cases), 'device_executed': False}))


def verify_tensors(result: Path, cases):
    rows = []
    for case in cases:
        if case['case'] not in {f'{kind}-{label}' for kind in ('dit', 'vae') for label in ('one', 'tail', 'full')}:
            raise ValueError('unknown probe case')
        for name, reference in case['expected'].items():
            if name not in ('out_attention', 'block_max', 'block_sum'):
                raise ValueError('unknown output tensor')
            files = list((result / case['case']).rglob(name + '.raw'))
            if (len(files) != 1 or files[0].is_symlink() or not files[0].resolve().is_relative_to(result.resolve()) or
                    files[0].stat().st_size != math.prod(reference['shape']) * 4):
                raise ValueError('actual output missing, duplicated or wrong shape')
            actual = np.fromfile(files[0], dtype='<f4')
            if not actual.size or not np.isfinite(actual).all() or not np.allclose(actual, reference['value'],
                    atol=reference['atol'], rtol=reference.get('rtol', 0.)):
                raise ValueError('device output numerical mismatch: ' + case['case'] + '/' + name)
            rows.append({'case': case['case'], 'tensor': name, 'max_abs_error': float(np.max(np.abs(actual - reference['value']))),
                         'sha256': digest(files[0])})
    return rows


def verify(args):
    manifest = json.loads(args.manifest.read_text(encoding='utf-8'))
    result = args.results.resolve()
    if manifest['schema'] != 1 or (result / 'completed.txt').read_text(encoding='utf-8').strip() != 'completed':
        raise ValueError('incomplete device probe')
    statuses = (result / 'exit-status.txt').read_text(encoding='utf-8').splitlines()
    expected_statuses = [row['case'] + ' 0' for row in manifest['cases']]
    if statuses != expected_statuses:
        raise ValueError('missing or failed graph execution')
    rows = verify_tensors(result, manifest['cases'])
    report = {'status': 'device_attention_operator_verified', 'records': rows,
              'manifest_sha256': digest(args.manifest), 'device_executed': True,
              'limits': manifest['limits'][1:]}
    if args.output.exists():
        raise ValueError('verification report must not overwrite an existing file')
    args.output.write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf-8')
    print(json.dumps({'status': report['status'], 'tensors': len(rows)}))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    prepare_parser = commands.add_parser('prepare')
    for name in ('dit', 'vae', 'sdk-archive', 'ndk', 'output'):
        prepare_parser.add_argument('--' + name, type=Path, required=True)
    verify_parser = commands.add_parser('verify')
    for name in ('manifest', 'results', 'output'):
        verify_parser.add_argument('--' + name, type=Path, required=True)
    args = parser.parse_args()
    (prepare if args.command == 'prepare' else verify)(args)


if __name__ == '__main__':
    main()
