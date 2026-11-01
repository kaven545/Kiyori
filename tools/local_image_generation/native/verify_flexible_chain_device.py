"""在已授权独立scratch连续执行文本、DiT或VAE并核对独立FP32夹具；不安装应用。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import uuid

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / 'qnn'))
from audit_flexible_graphs import audit, load, owned_file
from audit_flexible_text_graphs import audit_text
from compile_windows import digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('token-job', 'support-job', 'base', 'vae', 'sdk', 'native-build', 'hmx-build',
                 'adb', 'owner-record', 'runtime-probe', 'output'):
        parser.add_argument('--' + name, required=True, type=Path)
    parser.add_argument('--fixture', action='append', type=Path, default=[])
    for name in ('text-job', 'text-encoder', 'conditions'):
        parser.add_argument('--' + name, type=Path)
    parser.add_argument('--allow-device-execution', action='store_true')
    parser.add_argument('--runtime-preparer-revision', help='Explicit full Git revision for an older audited runtime preparation')
    args = parser.parse_args()
    text_mode = args.text_job is not None
    if (not args.allow_device_execution or args.output.exists() or
            (text_mode and (not args.text_encoder or not args.conditions or args.fixture)) or
            (not text_mode and (args.text_encoder or args.conditions or not 1 <= len(args.fixture) <= 8))):
        raise ValueError('requires explicit device scope, new output and either text conditions or 1..8 image fixtures')
    source_hash = digest(Path(__file__))
    proof = (audit_text(args.text_job.resolve(), args.support_job.resolve(), args.base, args.text_encoder, True)
             if text_mode else audit(args.token_job.resolve(), args.support_job.resolve(), args.base, args.vae, True))
    native, hmx, sdk = (load(args.native_build / 'report.json'), load(args.hmx_build / 'report.json'),
                        load(args.sdk / 'source-audit.json'))
    if (native['status'] != 'flexible_native_probe_compiled' or
            native['sdk_audit_sha256'] != digest(args.sdk / 'source-audit.json') or
            # native构建捕获QAIC stub/skel的DSP报告，不是外层CLI构建报告。
            native['hmx_report_sha256'] != digest(args.hmx_build / 'dsp-report.json') or
            any(digest(HERE / name) != checksum for name, checksum in native['source_sha256'].items()) or
            hmx['status'] != 'hmx_attention_probe_compiled' or
            any(digest(HERE.parent / 'qnn/native_attention_probe' / name) != checksum
                for name, checksum in hmx['source_sha256'].items())):
        raise ValueError('native, SDK or HMX build identity changed')
    payload = {}
    for row in proof['graphs']:
        root = args.text_job if text_mode else args.token_job if row['family'] == 'token' else args.support_job
        payload['model/' + row['key'] + '.bin'] = (owned_file(root, row['context']), row['context_sha256'])
    if text_mode:
        for name, record in proof['embeddings'].items():
            payload['model/' + name] = (owned_file(args.text_job, name), record['sha256'])
    for name in (('kiyori_flexible_pipeline_probe',) if text_mode else
                 ('kiyori_flexible_pipeline_probe', 'libkiyori_attention_client.so')):
        payload[('bin/' if name.endswith('probe') else 'lib/') + name] = (args.native_build / name, native['artifacts'][name]['sha256'])
    if not text_mode:
        payload['lib/libkiyori_hmx_skel.so'] = (args.hmx_build / 'libkiyori_hmx_skel.so',
                                               hmx['artifacts']['libkiyori_hmx_skel.so']['sha256'])
    # Windows选择性SDK不包含Android库；复用同一官方归档已审计的独立探针payload，不改活动编译SDK。
    runtime = load(args.runtime_probe / 'manifest.json')
    preparer_sha = digest(HERE.parent / 'qnn/device_attention_probe.py')
    if args.runtime_preparer_revision:
        if not re.fullmatch('[0-9a-f]{40}', args.runtime_preparer_revision):
            raise ValueError('runtime preparer revision must be a full commit SHA')
        source = subprocess.check_output(['git', '-C', str(HERE.parents[2]), 'show',
            args.runtime_preparer_revision + ':tools/local_image_generation/qnn/device_attention_probe.py'])
        preparer_sha = hashlib.sha256(source).hexdigest()
    if (runtime['sdk_archive_sha256'] != sdk['archive_sha256'] or
            runtime['source_sha256'] != preparer_sha or
            runtime['target'] != 'SM8850/v81'):
        raise ValueError('Android runtime source does not match the pinned SDK')
    for name in ('libQnnHtp.so', 'libQnnSystem.so', 'libQnnHtpV81Stub.so', 'libQnnHtpV81Skel.so'):
        relative = 'lib/' + name
        record = runtime['files'][relative]
        path = owned_file(args.runtime_probe / 'payload', relative)
        if path.stat().st_size != record['bytes']:
            raise ValueError('Android runtime bytes changed')
        payload[relative] = (path, record['sha256'])
    fixtures = []
    condition_report_sha = None
    if text_mode:
        import torch
        root = HERE.parents[2]
        origin = load(args.conditions / 'report.json')
        lock = load(root / 'tools/anima/source_lock.json')
        if (origin['status'] != 'upstream_conditions_exported' or origin['sources'] != proof['sources'] or
                origin['text_encoder'] != proof['text_encoder'] or origin['text_reference'] != lock['text_reference'] or
                origin['source_sha256'] != digest(root / 'tools/anima/export_text_conditions.py') or
                len(origin['conditions']) < 3):
            raise ValueError('independent upstream text fixture identity changed')
        condition_report_sha = digest(args.conditions / 'report.json')
        for row in origin['conditions']:
            path = owned_file(args.conditions, row['file'])
            if digest(path) != row['sha256']:
                raise ValueError('text reference fixture bytes changed')
            value = torch.load(path, weights_only=True)
            if (value['t5_ids'].reshape(-1).tolist() != row['t5_token_ids'] or
                    value['t5_weights'].reshape(-1).tolist() != row['t5_weights']):
                raise ValueError('text IDs/weights differ from the independent tensor fixture')
            expected = value['context'].numpy().astype('<f4').reshape(-1)
            if expected.size != 512 * 1024 or not np.isfinite(expected).all():
                raise ValueError('text reference shape/finite mismatch')
            fixtures.append((path, dict(mode='text', qwen_ids=row['qwen_token_ids'], target_ids=row['t5_token_ids'],
                                       target_weights=row['t5_weights'], expected=expected, fixture_sha256=row['sha256'])))
    for index, path in enumerate(args.fixture):
        report = load(path / 'report.json')
        if (report['status'] != 'flexible_chain_host_reference_completed' or report['mode'] not in ('dit', 'vae') or
                report['source_sha256']['export_flexible_chain_reference.py'] !=
                digest(HERE.parent / 'qnn/export_flexible_chain_reference.py') or
                not all(8 <= v <= 2048 and v % 8 == 0 for v in (report['width'], report['height'])) or
                (report['mode'] == 'dit' and report['origin']['sources'] != proof['sources']) or
                (report['mode'] == 'vae' and report['origin']['vae_source'] != proof['vae_source'])):
            raise ValueError('independent fixture identity or canvas mismatch')
        for name, record in report['artifacts'].items():
            candidate = owned_file(path, name)
            if candidate.stat().st_size != record['bytes'] or digest(candidate) != record['sha256']:
                raise ValueError('fixture bytes changed')
        count = 16 * (report['width'] // 8) * (report['height'] // 8)
        expected = 3 * report['width'] * report['height'] if report['mode'] == 'vae' else count
        if report['artifacts']['latent.raw']['bytes'] != count * 4 or report['artifacts']['reference.raw']['bytes'] != expected * 4:
            raise ValueError('fixture shape/byte binding mismatch')
        for name in (('latent.raw', 'context.raw') if report['mode'] == 'dit' else ('latent.raw',)):
            if name == 'context.raw' and report['artifacts'][name]['bytes'] != 512 * 1024 * 4:
                raise ValueError('text context byte count mismatch')
            payload[f'fixtures/{index}-' + name] = (path / name, report['artifacts'][name]['sha256'])
        fixtures.append((path, report))
    for path, checksum in payload.values():
        if path.is_symlink() or not path.is_file() or digest(path) != checksum:
            raise ValueError('payload identity changed before device writes')
    owner = load(args.owner_record)
    base = owner['path']
    if not re.fullmatch(r'/data/local/tmp/kiyori-anima-probe-[0-9a-f]{32}', base):
        raise ValueError('requires the existing explicitly owned device scratch')
    adb = [str(args.adb.resolve()), '-s', owner['serial']]
    def host(command, timeout=120):
        return subprocess.check_output([str(value) for value in command], stderr=subprocess.STDOUT, timeout=timeout)
    def phone(*command, timeout=120):
        return host([*adb, 'shell', *command], timeout=timeout)
    for property_name, expected in (('ro.product.model', b'BRT-AN00'), ('ro.soc.model', b'SM8850'),
                                    ('ro.build.version.sdk', b'37'), ('ro.product.cpu.abi', b'arm64-v8a')):
        if phone('getprop', property_name).strip() != expected:
            raise ValueError('connected device identity mismatch')
    if phone('realpath', base).decode().strip() != base:
        raise ValueError('owned device scratch was replaced or is a symlink')
    phone('test', '-x', '/system/bin/timeout')
    available = int(phone('df', '-k', base).decode().splitlines()[-1].split()[3]) * 1024
    if available < sum(path.stat().st_size for path, _ in payload.values()) + 2 * 1024**3:
        raise ValueError('phone needs payload size plus 2GiB free storage')
    tag = 'chain-' + uuid.uuid4().hex
    remote = base + '/' + tag
    args.output.mkdir(parents=True)
    (args.output / 'owned-run.json').write_text(json.dumps(dict(path=remote, serial=owner['serial'])) + '\n', encoding='utf8')
    phone('mkdir', remote)
    for name in ('model', 'bin', 'lib', 'fixtures', 'results'):
        phone('mkdir', remote + '/' + name)
    for index, (name, (path, checksum)) in enumerate(payload.items()):
        host([*adb, 'push', path, remote + '/' + name], timeout=600)
        if phone('sha256sum', remote + '/' + name).decode().split()[0] != checksum:
            raise ValueError('device payload hash mismatch: ' + name)
        if index % 10 == 0:
            print(json.dumps(dict(stage='transfer', completed=index + 1, total=len(payload))), flush=True)
    phone('chmod', '700', remote + '/bin/kiyori_flexible_pipeline_probe')
    results = []
    for index, (fixture, reference) in enumerate(fixtures):
        specification = (dict(mode='text', qwen_ids=reference['qwen_ids'], target_ids=reference['target_ids'],
                              target_weights=reference['target_weights']) if text_mode else
                         dict(mode=reference['mode'], width=reference['width'], height=reference['height'],
                              timestamp=reference['timestamp'], latent=remote + f'/fixtures/{index}-latent.raw'))
        if reference['mode'] == 'dit':
            specification['context'] = remote + f'/fixtures/{index}-context.raw'
        spec = args.output / f'{index}.json'
        spec.write_text(json.dumps(specification), encoding='utf8')
        host([*adb, 'push', spec, remote + f'/fixtures/{index}.json'])
        script = args.output / f'run-{index}.sh'
        script.write_text(f'''#!/system/bin/sh
set -eu
cd {remote}
export LD_LIBRARY_PATH="$PWD/lib:/system/lib64:/vendor/lib64"
export ADSP_LIBRARY_PATH="$PWD/lib;/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/system/lib/rfsa/adsp"
test ! -e results/{index}.raw
cat /proc/meminfo > results/{index}-memory-before.txt
dumpsys battery > results/{index}-battery-before.txt
/system/bin/timeout -s TERM 1200 /system/bin/time -v ./bin/kiyori_flexible_pipeline_probe ./lib ./model ./fixtures/{index}.json ./results/{index}.raw > results/{index}.log 2> results/{index}.time
cat /proc/meminfo > results/{index}-memory-after.txt
dumpsys battery > results/{index}-battery-after.txt
''', encoding='utf8', newline='\n')
        host([*adb, 'push', script, remote + f'/run-{index}.sh'])
        print(json.dumps(dict(stage='execute', case=index, mode=reference['mode'],
                              width=reference.get('width'), height=reference.get('height'))), flush=True)
        status = subprocess.run([*adb, 'shell', 'sh', remote + f'/run-{index}.sh'], capture_output=True, timeout=1290)
        (args.output / f'{index}-adb.log').write_bytes(status.stdout + status.stderr)
        host([*adb, 'pull', remote + '/results', args.output / f'results-{index}'], timeout=180)
        status.check_returncode()
        result_dir = args.output / f'results-{index}'
        log = (result_dir / f'{index}.log').read_text(encoding='utf8')
        if not log.rstrip().endswith('complete') or len(re.findall(r'pipeline_us (\d+)', log)) != 1:
            raise ValueError('missing legal full-chain completion')
        actual = np.fromfile(result_dir / f'{index}.raw', '<f4')
        expected = reference['expected'] if text_mode else np.fromfile(fixture / 'reference.raw', '<f4')
        if actual.shape != expected.shape or not np.isfinite(actual).all() or not np.isfinite(expected).all():
            raise ValueError('full-chain shape or finite mismatch')
        error = actual.astype('f8') - expected.astype('f8')
        relative = float(np.sqrt(np.mean(error**2)) / max(1e-30, np.sqrt(np.mean(expected.astype('f8')**2))))
        if relative > .03:
            raise ValueError('full-chain relative RMSE exceeds 0.03: ' + str(relative))
        padding = actual.reshape(512, 1024)[len(reference['target_ids']):] if text_mode else None
        if text_mode and padding.size and np.any(padding != 0):
            raise ValueError('text padding must be exactly zero')
        results.append(dict(mode=reference['mode'], width=reference.get('width'), height=reference.get('height'),
                            relative_rmse=relative, max_abs_error=float(np.abs(error).max()),
                            pipeline_microseconds=int(re.findall(r'pipeline_us (\d+)', log)[0]),
                            fixture_report_sha256=condition_report_sha if text_mode else digest(fixture / 'report.json'),
                            output_sha256=digest(result_dir / f'{index}.raw')))
        print(json.dumps(results[-1]), flush=True)
    if digest(Path(__file__)) != source_hash:
        raise ValueError('device verifier changed during execution')
    report = dict(status='flexible_text_recipe_device_verified' if text_mode else 'flexible_full_chain_device_verified',
                  native_report_sha256=digest(args.native_build / 'report.json'),
                  hmx_report_sha256=digest(args.hmx_build / 'report.json'), graph_count=36 if text_mode else 136, records=results,
                  android_runtime_manifest_sha256=digest(args.runtime_probe / 'manifest.json'),
                  runtime_preparer_revision=args.runtime_preparer_revision, runtime_preparer_sha256=preparer_sha,
                  verifier_sha256=source_hash, device_executed=True, production_worker_connected=False,
                  limits=['Independent scratch CLI, full DiT or full VAE only; not prompt-to-image sampling or application import.',
                          'time -v gives host process RSS; /proc/meminfo snapshots do not establish total accelerator peak memory.',
                          'Small canvas numerical agreement does not establish 2048 quality, performance or repeated-generation stability.'])
    if not text_mode:
        report.update(sources=proof['sources'], vae_source=proof['vae_source'],
                      contexts={row['key']: row['context_sha256'] for row in proof['graphs']},
                      attention_sha256=hmx['artifacts']['libkiyori_hmx_skel.so']['sha256'])
    if text_mode:
        if digest(args.conditions / 'report.json') != condition_report_sha:
            raise ValueError('accepted text conditions changed during execution')
        report.update(sources=proof['sources'], text_encoder=proof['text_encoder'],
                      contexts={row['key']: row['context_sha256'] for row in proof['graphs']},
                      embeddings={name: row['sha256'] for name, row in proof['embeddings'].items()},
                      limits=['Independent scratch text CLI with upstream English, weighted, Chinese and empty conditions; '
                              'not production tokenization or prompt-to-image sampling.'])
    (args.output / 'report.json').write_text(json.dumps(report, indent=2, allow_nan=False) + '\n', encoding='utf8')
    print(json.dumps(report), flush=True)


if __name__ == '__main__':
    main()
