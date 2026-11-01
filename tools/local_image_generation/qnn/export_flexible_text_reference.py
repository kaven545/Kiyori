"""项目venv控制入口：用ComfyUI自有Python生成独立文本参考，不安装依赖或修改上游。"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid

from compile_windows import digest


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('base', 'lora', 'text-encoder', 'comfy-root', 'comfy-python', 'output'):
        parser.add_argument('--' + name, required=True, type=Path)
    args = parser.parse_args()
    if args.output.exists():
        raise ValueError('reference output must be new')
    root = Path(__file__).resolve().parents[3]
    source = root / 'tools/anima/export_text_conditions.py'
    # helper字节与仓库参考入口相同，摘要因此可与历史/当前参考明确区分。
    helper = args.output.parent / ('text-reference-helper-' + uuid.uuid4().hex)
    helper.mkdir()
    script = helper / 'export_text_conditions.py'
    script.write_bytes(source.read_bytes())
    checksum = digest(source)
    environment = dict(os.environ, PYTHONPATH=str(root / 'tools/anima'), HF_HUB_OFFLINE='1', TRANSFORMERS_OFFLINE='1')
    command = [args.comfy_python.resolve(), '-B', script.resolve(), '--comfy-root', args.comfy_root.resolve(),
               '--base', args.base.resolve(), '--lora', args.lora.resolve(), '--text-encoder', args.text_encoder.resolve(),
               '--output', args.output.resolve()]
    with (helper / 'execution.log').open('xb') as stream:
        subprocess.run([str(value) for value in command], cwd=helper, env=environment, stdout=stream,
                       stderr=subprocess.STDOUT, check=True, timeout=300)
    report = json.loads((args.output / 'report.json').read_text(encoding='utf8'))
    if digest(source) != checksum or report['source_sha256'] != checksum or report['status'] != 'upstream_conditions_exported':
        raise ValueError('text reference source changed')
    print(json.dumps(dict(status=report['status'], conditions=len(report['conditions']), source_sha256=checksum,
                          controller_python=sys.executable, reference_python=str(args.comfy_python.resolve()))), flush=True)


if __name__ == '__main__':
    main()
