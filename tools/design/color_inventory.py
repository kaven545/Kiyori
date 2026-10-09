"""Inventory explicit runtime color literals and icon resources without rewriting them.

The ownership column routes review; it is not proof of a contrast defect or an
allowlist. Images, web content, runtime preferences and computed colors remain
outside the static literal count. Run with --write to rebuild the CSV reports.
"""
from __future__ import annotations

import argparse
import collections
import csv
import hashlib
import io
from pathlib import Path
import re

from icon_inventory import ROOT, tracked_files

REPORT_DIR = Path('docs/TODO/icon_color_refinement')
COLOR = re.compile(
    r'\bColor\(0x[0-9a-fA-F]{6,8}\)|(?<![\w])#[0-9a-fA-F]{8}\b|'
    r'(?<![\w])#[0-9a-fA-F]{6}\b|(?<![\w])#[0-9a-fA-F]{3,4}\b|'
    r'\b(?:rgba?|hsla?)\([^\n()]*\)|\bColor\.(?:White|Black|Red|Green|Blue|Yellow|Cyan|Magenta|Gray|LightGray|DarkGray|Transparent)\b'
)
TEXT_TYPES = {'.kt', '.java', '.xml', '.css', '.ts', '.tsx', '.html', '.js', '.cpp', '.h', '.svg'}


def ownership(path: str) -> str:
    if path.startswith('libraries/terminal/'):
        return 'terminal_owner'
    if '/assets/templates/' in path or '/assets/web-chat/' in path:
        return 'bundled_content'
    if '/design/theme/' in path or '/ui/theme/' in path or 'chatTheme' in path or 'iconPalette' in path:
        return 'theme_owner'
    if '/res/' in path:
        return 'android_resource'
    if '/player/' in path or any(x in path for x in ('ImagePreview', 'ImageViewer', 'FloatingPlayer', 'ComputerScreen', 'VirtualDisplay', 'screenocr')):
        return 'media_overlay'
    if any(x in path for x in ('CodeBlock', 'EditorTheme', 'Graph', 'Rainbow', 'Particles', 'LiquidGlass', 'WaterGlass', 'ColorPicker')):
        return 'specialized_content'
    if 'BrowserReaderScreen' in path:
        return 'reader_fixed_paper'
    if '/assets/' in path:
        return 'bundled_content'
    return 'component_review'


def csv_text(header, rows):
    result = io.StringIO(newline='')
    writer = csv.writer(result, lineterminator='\n')
    writer.writerow(header)
    writer.writerows(rows)
    return result.getvalue()


def reports():
    files = [(ROOT / p, p) for p in tracked_files(ROOT)]
    terminal = ROOT / 'libraries/terminal'
    if (terminal / '.git').exists():
        files += [(terminal / p, 'libraries/terminal/' + p) for p in tracked_files(terminal, False)]
    runtime = [(p, rel) for p, rel in files if p.is_file() and (
        '/src/main/' in rel or rel.startswith('apps/web-chat/src/'))]
    text_files = [(p, rel, p.read_text(encoding='utf-8', errors='replace'))
                  for p, rel in runtime if p.suffix in TEXT_TYPES]
    colors = []
    references = collections.Counter()
    for p, rel, text in text_files:
        for name in re.findall(r'(?:R\.(?:drawable|mipmap)\.|@(?:drawable|mipmap)/)(\w+)', text):
            # Parent and terminal own separate Android resource namespaces.
            references[(rel.startswith('libraries/terminal/'), name)] += 1
        for number, line in enumerate(text.splitlines(), 1):
            if line.lstrip().startswith(('//', '*', '<!--')):
                continue
            for match in COLOR.finditer(line):
                colors.append([rel, number, match[0], ownership(rel)])
    assets = []
    for p, rel in runtime:
        if not re.search(r'/res/(?:drawable|mipmap)[^/]*/', rel):
            continue
        assets.append([rel, p.stem, references[(rel.startswith('libraries/terminal/'), p.stem)],
                       hashlib.sha256(p.read_bytes()).hexdigest(), ownership(rel)])
    return {
        REPORT_DIR / 'color_inventory.csv': csv_text(['path', 'line', 'literal', 'review_owner'], colors),
        REPORT_DIR / 'resource_inventory.csv': csv_text(['path', 'resource', 'static_references', 'sha256', 'review_owner'], assets),
    }, colors, assets


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write', action='store_true')
    args = parser.parse_args()
    outputs, colors, assets = reports()
    stale = []
    for rel, text in outputs.items():
        path = ROOT / rel
        if args.write:
            path.write_text(text, encoding='utf-8', newline='\n')
        elif not path.exists() or path.read_bytes() != text.encode('utf-8'):
            stale.append(rel.as_posix())
    print('Color literals:', len(colors), 'Files:', len({r[0] for r in colors}))
    print('Review owners:', dict(collections.Counter(r[3] for r in colors)))
    print('Resources:', len(assets), 'No static references:', sum(r[2] == 0 for r in assets))
    print('Zero references does not prove unused: dynamic/system resource loading requires review.')
    if stale:
        raise SystemExit('Stale inventory; run with --write: ' + ', '.join(stale))


if __name__ == '__main__':
    main()
