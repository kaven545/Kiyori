"""Rebuild the static icon inventory and WebChat colors from the Android design owner.

This inventories references, not visible controls: conditional UI, downloaded favicons,
user avatars and plugin-provided names cannot be enumerated from a checkout.
"""
from __future__ import annotations

import argparse
import collections
import csv
import io
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[2]
OWNER = Path('apps/android/src/main/java/com/kiyori/design/theme/KiyoriIconColors.kt')
REPORT = Path('docs/TODO/icon_color_refinement/icon_inventory.csv')
WEB = Path('apps/web-chat/src/ui/features/chat/util/iconPalette.ts')
CSS = Path('apps/web-chat/src/ui/features/chat/util/styles/icon-palette.css')
MATERIAL = re.compile(r'Icons\.(?:AutoMirrored\.)?(?:Default|Filled|Outlined|Rounded|Sharp|TwoTone)\.(\w+)')


def palette_data():
    text = (ROOT / OWNER).read_text(encoding='utf-8')
    colors = {m[0]: m[1:] for m in re.findall(
        r'    (\w+)\(Color\(0xFF([A-F0-9]{6})\), Color\(0xFF([A-F0-9]{6})\), '
        r'Color\(0xFF([A-F0-9]{6})\), Color\(0xFF([A-F0-9]{6})\)\)', text)}
    roles = {}
    for literals, role in re.findall(r'((?:\s*"\w+",?)+)\s*-> KiyoriIconRole\.(\w+)', text):
        for name in re.findall(r'"(\w+)"', literals):
            if name in roles:
                raise ValueError(f'Duplicate icon identity: {name}')
            roles[name] = role
    if not colors or not roles:
        raise ValueError('Cannot read the canonical Kotlin icon palette')
    return colors, roles


def tracked_files(directory: Path, include_new: bool = True):
    args = ['git', '-C', str(directory), 'ls-files', '-z', '--cached']
    if include_new:
        args.extend(['--others', '--exclude-standard'])
    return sorted(set(subprocess.check_output(args).decode('utf-8').split('\0')) - {''})


def inventory(roles):
    files = [(ROOT / p, p) for p in tracked_files(ROOT)]
    # The terminal is a separately owned runtime, recorded but never modified by this tool.
    terminal = ROOT / 'libraries/terminal'
    if (terminal / '.git').exists():
        files += [(terminal / p, 'libraries/terminal/' + p) for p in tracked_files(terminal, False)]
    rows = []
    missing = set()
    for path, relative in files:
        native = '/src/main/' in relative and '/assets/templates/' not in relative
        web = relative.startswith('apps/web-chat/src/')
        if not path.is_file() or not (native or web):
            continue
        if path.suffix.lower() in {'.png', '.webp', '.jpg', '.svg', '.ico', '.xml'} and (
            '/res/drawable' in relative or '/res/mipmap' in relative or
            re.search(r'(?:icon|logo|favicon)', path.name, re.I)
        ):
            rows.append(['asset', path.name, relative, 1, 'RESOURCE_OR_SYSTEM', 'resource colors / consumer tint'])
        if path.suffix not in {'.kt', '.java', '.xml', '.tsx'}:
            continue
        text = path.read_text(encoding='utf-8')
        if web and path.name == 'XmlCanvasSummaryComponents.tsx':
            # The dynamic StructuredIcon component selects one of these authored SVG glyphs.
            paths = re.search(r'const ICON_PATHS:.*?= \{(.*?)\n\};', text, re.S)
            if paths:
                for match in re.finditer(r"^  ('[\w-]+'|\w+):", paths[1], re.M):
                    name = match[1].strip("'")
                    line = text.count('\n', 0, paths.start(1) + match.start()) + 1
                    rows.append(['web_path', name, relative, line, 'WEB_COMPONENT',
                                 'functional identity / inherited result state'])
        for line_number, line in enumerate(text.splitlines(), 1):
            if line.lstrip().startswith(('import ', '//', '*', '<!--')):
                continue
            if path.suffix in {'.kt', '.java'}:
                for match in MATERIAL.finditer(line):
                    # A repeated argument to the color resolver is not a second UI reference.
                    if re.search(r'kiyoriIcon(?:Color|Colors)\(\s*$', line[:match.start()]):
                        continue
                    name = match[1]
                    role = roles.get(name)
                    if role is None and not relative.startswith('libraries/terminal/'):
                        missing.add(name)
                    rows.append(['material', name, relative, line_number, role or 'MODULE_OWNED',
                                 'identity on neutral surfaces; explicit state/content tint preserved'])
                for match in re.finditer(r'R\.(drawable|mipmap)\.(\w+)', line):
                    rows.append(['resource_reference', match[1] + '/' + match[2], relative, line_number,
                                 'RESOURCE_OR_SYSTEM', 'consumer tint / original content'])
                for match in re.finditer(r'KiyoriActionIcons\.(\w+)', line):
                    rows.append(['action_reference', match[1], relative, line_number,
                                 'SHARED_ACTION', 'KiyoriActionIcons glyph / shared functional palette'])
            elif path.suffix == '.xml':
                for match in re.finditer(r'@(?:android:)?(?:drawable|mipmap)/[\w.]+', line):
                    rows.append(['xml_reference', match[0], relative, line_number, 'RESOURCE_OR_SYSTEM',
                                 'system monochrome / resource colors'])
            elif web:
                for match in re.finditer(r'export function (\w*Icon)\(', line):
                    rows.append(['web_definition', match[1], relative, line_number, 'WEB_COMPONENT',
                                 'data-icon-role or inherited state color'])
                for match in re.finditer(r'<(\w*Icon)\b', line):
                    rows.append(['web_reference', match[1], relative, line_number, 'WEB_COMPONENT',
                                 'data-icon-role or inherited state color'])
    if missing:
        raise ValueError('Unclassified Material glyphs: ' + ', '.join(sorted(missing)))
    return sorted(rows, key=lambda row: (row[0], row[1], row[2], row[3]))


def outputs():
    colors, roles = palette_data()
    rows = inventory(roles)
    csv_file = io.StringIO(newline='')
    writer = csv.writer(csv_file, lineterminator='\n')
    writer.writerow(['kind', 'icon', 'path', 'line', 'identity_role', 'policy'])
    writer.writerows(rows)
    ts = '// Generated by tools/design/icon_inventory.py from KiyoriIconColors.kt.\n'
    ts += '// Do not maintain a second color table in WebChat.\n'
    ts += 'export const kiyoriIconPalette = {\n'
    for role, (light, _, dark, _) in colors.items():
        ts += f"  {role.lower()}: ['#{light}', '#{dark}'],\n"
    ts += '} as const;\n\n'
    semantic = (ROOT / OWNER.parent / 'KiyoriSemanticColors.kt').read_text(encoding='utf-8')
    semantic_pairs = collections.defaultdict(list)
    for tone, foreground in re.findall(
        r'KiyoriSemanticTone\.(\w+) ->\s+KiyoriSemanticColors\(Color\(0xFF([A-F0-9]{6})\)', semantic
    ):
        semantic_pairs[tone].append(foreground)
    ts += 'export const kiyoriStatusPalette = {\n'
    for status, tone in [('info', 'BLUE'), ('success', 'GREEN'), ('warning', 'ORANGE'), ('error', 'RED')]:
        dark, light = semantic_pairs[tone]
        ts += f"  {status}: ['#{light}', '#{dark}'],\n"
    ts += '''} as const;

export function kiyoriIconThemeStyle(isLight: boolean): Record<string, string> {
  return Object.fromEntries([
    ...Object.entries(kiyoriIconPalette).map(([role, colors]) =>
      [`--kiyori-icon-${role}`, colors[isLight ? 0 : 1]]),
    ...Object.entries(kiyoriStatusPalette).map(([role, colors]) =>
      [`--kiyori-status-${role}`, colors[isLight ? 0 : 1]])
  ]);
}
'''
    css = '/* Generated from KiyoriIconColors.kt; only functional SVGs opt in. */\n'
    for role in colors:
        css += f'[data-icon-role="{role.lower()}"] {{ color: var(--kiyori-icon-{role.lower()}); }}\n'
    css += '''
/* Disabled controls retain their parent's state color rather than an enabled identity. */
button:disabled [data-icon-role],
[aria-disabled="true"] [data-icon-role] { color: inherit; }
'''
    return {REPORT: csv_file.getvalue(), WEB: ts, CSS: css}, rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--write', action='store_true', help='Rebuild inventory and derived WebChat palette')
    args = parser.parse_args()
    content, rows = outputs()
    stale = []
    for relative, text in content.items():
        path = ROOT / relative
        if args.write:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8', newline='\n')
        elif not path.exists() or path.read_bytes() != text.encode('utf-8'):
            stale.append(relative.as_posix())
    print('Inventory:', dict(collections.Counter(row[0] for row in rows)))
    print('Material glyphs:', len({row[1] for row in rows if row[0] == 'material'}))
    print('Source files:', len({row[2] for row in rows}))
    if stale:
        raise SystemExit('Stale outputs; run with --write: ' + ', '.join(stale))


if __name__ == '__main__':
    main()
