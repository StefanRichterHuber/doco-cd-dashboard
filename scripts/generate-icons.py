#!/usr/bin/env python3
"""Writes src/main/resources/web/app/icons.ts: the Font Awesome Free icons the UI uses, bundled instead of a CDN.

Usage (from the project root):
  ./mvnw -q dependency:get -Dartifact=org.mvnpm.at.fortawesome:fontawesome-free:7.3.1
  python3 scripts/generate-icons.py

Add a name to ICONS to use it as <wa-icon name="...">. Icons come from the solid style unless SOURCES names
another file ("style/file").
"""
import os
import re
import sys
import zipfile

VERSION = '7.3.1'
ICONS = [
    'rocket', 'user', 'right-from-bracket', 'gauge', 'clock-rotate-left', 'code-branch', 'server', 'plug',
    'circle-check', 'circle-xmark', 'triangle-exclamation', 'circle-question', 'circle-info', 'clock', 'play',
    'stop', 'rotate', 'rotate-right', 'trash', 'arrows-up-down', 'cube', 'cubes', 'layer-group', 'calendar-days',
    'chart-line', 'chart-column', 'box-archive', 'hourglass-half', 'circle-pause', 'ellipsis-vertical', 'xmark', 'bars',
    'check', 'magnifying-glass', 'link', 'arrow-up-right-from-square', 'code-compare', 'bolt', 'lock',
    'window-maximize', 'compress', 'spinner', 'circle-minus', 'tag', 'tags', 'chevron-down', 'chevron-right', 'copy',
    'eye', 'eye-slash', 'heart-pulse', 'satellite-dish', 'network-wired', 'globe', 'code-commit', 'bell',
    'circle-exclamation', 'circle-dot', 'plus', 'comment',
]
SOURCES = {'gauge': 'solid/gauge-high', 'copy': 'regular/copy'}

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
jar = os.path.expanduser(
    f'~/.m2/repository/org/mvnpm/at/fortawesome/fontawesome-free/{VERSION}/fontawesome-free-{VERSION}.jar')
if not os.path.exists(jar):
    sys.exit(f'{jar} is missing; fetch it with: ./mvnw -q dependency:get '
             f'-Dartifact=org.mvnpm.at.fortawesome:fontawesome-free:{VERSION}')

prefix = f'META-INF/resources/_static/at/fortawesome/fontawesome-free/{VERSION}/svgs/'
lines = [
    '// Icons used with <wa-icon name="...">, served from the bundle instead of a CDN.',
    f'// Font Awesome Free {VERSION} by @fontawesome - https://fontawesome.com - License: CC BY 4.0 (icons).',
    '// Regenerate with scripts/generate-icons.py (see docs/development.md).',
    '',
    'export const ICONS: Record<string, string> = {',
]
with zipfile.ZipFile(jar) as z:
    for name in ICONS:
        svg = z.read(prefix + SOURCES.get(name, 'solid/' + name) + '.svg').decode()
        svg = re.sub(r'<!--.*?-->', '', svg, flags=re.S).strip()
        if 'fill=' not in svg:
            svg = svg.replace('<path ', '<path fill="currentColor" ')
        lines.append(f"  '{name}': '{svg}',")
lines.append('};')

with open(os.path.join(root, 'src/main/resources/web/app/icons.ts'), 'w') as fh:
    fh.write('\n'.join(lines) + '\n')
print(f'{len(ICONS)} icons written')
