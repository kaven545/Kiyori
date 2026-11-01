"""将136个图像图、36个自有文本图打成单包；生产导入与出图验收必须另行完成。"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import zipfile

from audit_flexible_graphs import audit, jobs, load, owned_file
from audit_flexible_text_graphs import audit_text
from build_flexible_text_graphs import jobs as text_jobs
from compile_windows import digest
from package_model import COMPONENT_ARCHIVE_SHA256, COMPONENTS, NOTICES, checked


PROFILE = 'kiyori.anima.flexible.v1'
ATTENTION_ABI = 'kiyori.hmx.attention.v1'


def manifest(graphs, components, hmx):
    expected = {f'b{index:02d}-{kind}' for index in range(28) for kind in ('qkv', 'post')}
    expected.update(job['key'] for job in jobs())
    expected.update(job['key'] for job in text_jobs())
    if len(graphs) != 172 or {row['key'] for row in graphs} != expected:
        raise ValueError('requires exactly 172 distinct graph bindings')
    if set(components) != {key + '.bin' for key in expected} | {'tokenizer.json', 'tokenizer_t5.json', 'token_emb.bin', 'adapter_emb.bin'}:
        raise ValueError('exact graph and text component set is required')
    if any(len(value) != 64 or any(c not in '0123456789abcdef' for c in value) for value in components.values()):
        raise ValueError('invalid component SHA-256')
    if any(row['file'] != row['key'] + '.bin' or components.get(row['file']) != row['sha256'] for row in graphs):
        raise ValueError('graph/component hash binding mismatch')
    return dict(schema=1, profile=PROFILE, soc='SM8850', htp_arch='v81', sdk_version='2.51.0.260929',
                canvas=dict(min_width=8, min_height=8, max_width=2048, max_height=2048, alignment=8),
                latent_channels=16, latent_downscale=8, patch_size=2, token_tile=512, vae_core=32,
                blocks=28, maximum_dit_tokens=16384, maximum_vae_tokens=65536,
                attention=dict(abi=ATTENTION_ABI, noncausal=True, global_keys=True,
                               dsp_sha256=hmx['artifacts']['libkiyori_hmx_skel.so']['sha256']),
                precision=dict(io='FP32', internal='FP16', hidden_residual_scale=128, vae_working='FP16'),
                sampling=dict(scheduler='flow_match_euler', shift=3, eta=0),
                text=dict(qwen_layers=28, adapter_layers=6, sequence_length=512, embedding_dtype='BF16',
                          qwen_embedding='token_emb.bin', adapter_embedding='adapter_emb.bin'),
                components=components, graphs=graphs)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('token-job', 'support-job', 'text-job', 'text-encoder', 'base', 'vae', 'components', 'licenses',
                 'lora-licenses', 'hmx-build', 'text-proof', 'image-proof', 'output'):
        parser.add_argument('--' + name, type=Path, required=True)
    args = parser.parse_args()
    if args.output.exists():
        raise ValueError('package output must be a new directory')
    token_job, support_job = args.token_job.resolve(), args.support_job.resolve()
    proof = audit(token_job, support_job, args.base, args.vae, require_compiled=True)
    text_job = args.text_job.resolve()
    text_graphs = audit_text(text_job, support_job, args.base, args.text_encoder, require_compiled=True)
    if text_graphs['sources'] != proof['sources']:
        raise ValueError('image and text source recipes differ')
    hmx = load(args.hmx_build / 'report.json')
    kernel = Path(__file__).with_name('native_attention_probe')
    if (hmx['status'] != 'hmx_attention_probe_compiled' or hmx['soc_model'] != 87 or hmx['dsp_arch'] != 81 or
            any(digest(kernel / name) != checksum for name, checksum in hmx['source_sha256'].items())):
        raise ValueError('requires the matching source-verified HMX kernel build')
    checked(args.hmx_build / 'libkiyori_hmx_skel.so', hmx['artifacts']['libkiyori_hmx_skel.so']['sha256'])
    image = load(args.image_proof)
    if (image.get('status') != 'flexible_full_chain_device_verified' or image.get('device_executed') is not True or
            image.get('sources') != proof['sources'] or image.get('vae_source') != proof['vae_source'] or
            image.get('contexts') != {row['key']: row['context_sha256'] for row in proof['graphs']} or
            image.get('attention_sha256') != hmx['artifacts']['libkiyori_hmx_skel.so']['sha256'] or
            not {'dit', 'vae'} <= {row['mode'] for row in image.get('records', [])} or
            any(not 0 <= row['relative_rmse'] <= .03 for row in image['records'])):
        raise ValueError('full DiT and VAE device parity with these exact contexts is required')
    payload, components, graph_bindings = {}, {}, []
    all_graphs = proof['graphs'] + text_graphs['graphs']
    for row in all_graphs:
        root = token_job if row['family'] == 'token' else text_job if row['family'] == 'text' else support_job
        name = row['key'] + '.bin'
        payload[name] = checked(owned_file(root, row['context']), row['context_sha256'])
        components[name] = row['context_sha256']
        metadata = row['key'] + '-metadata.json'
        payload[metadata] = checked(owned_file(root, row['metadata']), row['metadata_sha256'])
        graph_bindings.append(dict(key=row['key'], graph=row['graph'], file=name, sha256=row['context_sha256'],
                                   metadata=metadata, metadata_sha256=row['metadata_sha256'],
                                   inputs=row['inputs'], outputs=row['outputs']))
    original = load(args.components / 'source-audit.json')
    if original['archive_sha256'] != COMPONENT_ARCHIVE_SHA256:
        raise ValueError('locked text-component archive mismatch')
    # 旧clip已证实不能达到本轮数值门槛；自有文本图也必须有完整手机对照，不能以离线通过替代。
    text = load(args.text_proof)
    if (text.get('status') != 'flexible_text_recipe_device_verified' or text.get('device_executed') is not True or
            text.get('sources') != proof['sources'] or text.get('text_encoder') != text_graphs['text_encoder'] or
            text.get('contexts') != {row['key']: row['context_sha256'] for row in text_graphs['graphs']} or
            text.get('embeddings') != {key: row['sha256'] for key, row in text_graphs['embeddings'].items()} or
            len(text.get('records', [])) < 3 or
            any(not 0 <= row['relative_rmse'] <= .03 for row in text['records'])):
        raise ValueError('the complete owned text chain requires actual device parity with this Base+Turbo recipe')
    for name, expected in COMPONENTS.items():
        if name not in ('tokenizer.json', 'tokenizer_t5.json'):
            continue
        payload[name] = checked(args.components / name, expected)
        components[name] = expected
    for name, row in text_graphs['embeddings'].items():
        payload[name] = checked(owned_file(text_job, name), row['sha256'])
        components[name] = row['sha256']
    for name, (owner, source, expected) in NOTICES.items():
        payload[name] = checked((args.licenses if owner == 'base' else args.lora_licenses) / source, expected)
    metadata = manifest(graph_bindings, components, hmx)
    provenance = dict(sources=proof['sources'], vae_source=proof['vae_source'],
                      text_component_archive_sha256=COMPONENT_ARCHIVE_SHA256,
                      text_recipe_proof_sha256=digest(args.text_proof),
                      image_chain_proof_sha256=digest(args.image_proof),
                      dit_weight_owners=proof['dit_weight_owners'], vae_weight_owners=proof['vae_weight_owners'],
                      qwen_weight_owners=text_graphs['qwen_weight_owners'], adapter_weight_owners=text_graphs['adapter_weight_owners'],
                      excluded_vae_tensors=proof['excluded_tensors']['unused_vae'],
                      graph_reports=[{key: row[key] for key in ('key', 'cpu_report_sha256', 'compiled_report_sha256',
                                                               'context_sha256', 'metadata_sha256')} for row in all_graphs],
                      attention_source_sha256=hmx['source_sha256'], packager_sha256=digest(Path(__file__)),
                      native_canvas=True, image_upscale=False, post_crop=False,
                      production_import_verified=False, quality_status='verification_pending')
    generated = {'anima-flexible.json': json.dumps(metadata, indent=2, allow_nan=False),
                 'sources.json': json.dumps(provenance, indent=2, allow_nan=False),
                 'README.md': '# Anima Base v1 + Turbo LoRA v0.2 · 统一画布模型\n\n'
                 '同一套权重支持宽高各8–2048、8像素对齐的横图、竖图和方图；包括1024×768。\n\n'
                 '172个内部执行图属于同一模型入口。DiT与VAE中间注意力访问整幅画布的有效位置，'
                 '不以成品裁剪或放大实现目标尺寸。\n\n'
                 '仅供SM8850 / HTP v81 / QAIRT 2.51及支持kiyori.anima.flexible.v1的Kiyori运行时使用。'
                 '模型包不携带可执行SDK、DSP库或驱动；所需注意力运行时由应用提供，并按摘要绑定。\n\n'
                 '离线编译、元数据和权重覆盖已核验；应用内生产导入、完整出图、画质、总内存与耗时仍待真机验收。'
                 '本包不能由旧固定画布运行时执行。\n\n'
                 '模型权利由原作者依据所附Anima、Turbo LoRA及NVIDIA许可授予；这不是重新训练的新权重。'
                 'Qwen、适配器、BF16 embedding与VAE由锁定官方权重重新制作，'
                 '分词器来自固定原始QNN归档；来源见sources.json。'}
    bytes_needed = sum(path.stat().st_size for path in payload.values())
    if shutil.disk_usage(args.output.parent).free < bytes_needed + 20 * 1024**3:
        raise ValueError('requires archive size plus 20GiB protected disk space')
    args.output.mkdir(parents=True)
    for name, content in generated.items():
        path = args.output / name
        path.write_text(content + '\n', encoding='utf8', newline='\n')
        payload[name] = path
    if len(payload) > 512 or any(Path(name).name != name for name in payload):
        raise ValueError('flat model importer entry bound violated')
    inventory = {name: dict(bytes=path.stat().st_size, sha256=digest(path)) for name, path in payload.items()}
    archive = args.output / 'Anima-Base-v1-Turbo-flexible-2048-SM8850.zip'
    pending = archive.with_suffix('.zip.part')
    with zipfile.ZipFile(pending, 'x', compression=zipfile.ZIP_STORED, allowZip64=True) as bundle:
        for name, path in sorted(payload.items()):
            bundle.write(path, name)
    with zipfile.ZipFile(pending) as bundle:
        if len(bundle.infolist()) != len(inventory) or set(bundle.namelist()) != set(inventory):
            raise ValueError('archive inventory mismatch')
        for name, record in inventory.items():
            if bundle.getinfo(name).file_size != record['bytes']:
                raise ValueError('archive size mismatch: ' + name)
            with bundle.open(name) as stream:
                if hashlib.file_digest(stream, 'sha256').hexdigest() != record['sha256']:
                    raise ValueError('archive hash mismatch: ' + name)
    pending.rename(archive)
    result = dict(status='flexible_model_offline_packaged', profile=PROFILE, graph_count=172, files=inventory,
                  artifact=dict(file=archive.name, bytes=archive.stat().st_size, sha256=digest(archive)),
                  device_executed=False, production_import_verified=False, complete_model_accepted=False)
    (args.output / 'report.json').write_text(json.dumps(result, indent=2) + '\n', encoding='utf8')
    print(json.dumps({key: result[key] for key in ('status', 'profile', 'graph_count', 'artifact')}), flush=True)


if __name__ == '__main__':
    main()
