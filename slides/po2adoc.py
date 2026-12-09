#!/usr/bin/env python3
"""Apply a PO translation to an AsciiDoc template: po2adoc.py TEMPLATE PO OUTPUT

Replacement for `po2txt -t`, which substitutes translations with plain
str.replace() and therefore corrupts text when one unit is a substring of
another (e.g. "== Массивы" inside "== Массивы объектов -- это массивы ссылок").

Units are split exactly as `txt2po` does it: a unit is a run of non-blank lines.
Every unit is translated as a whole; blank lines are kept as they are.
Fuzzy and untranslated entries fall back to the source text.
"""
import re
import sys
from collections import defaultdict

ESCAPES = {'n': '\n', 't': '\t', 'r': '\r', '"': '"', '\\': '\\'}


def unquote(s):
    return re.sub(r'\\(.)', lambda m: ESCAPES.get(m.group(1), '\\' + m.group(1)), s.strip()[1:-1])


def read_po(path):
    """Return {msgid: [msgstr, ...]} in file order (one item per msgctxt variant)."""
    result = defaultdict(list)
    text = open(path, encoding='utf-8').read().replace('\r\n', '\n')
    for block in re.split(r'\n\s*\n', text):
        fields, current, fuzzy = {}, None, False
        for line in block.split('\n'):
            if line.startswith('#,') and 'fuzzy' in line:
                fuzzy = True
            elif line.startswith('#'):
                continue
            elif m := re.match(r'(msgctxt|msgid|msgstr)\s+(".*")$', line):
                current = m.group(1)
                fields[current] = unquote(m.group(2))
            elif line.startswith('"') and current:
                fields[current] += unquote(line)
        msgid, msgstr = fields.get('msgid'), fields.get('msgstr')
        if msgid and msgstr and not fuzzy:
            result[msgid].append(msgstr)
    return result


def main(template, po, output):
    translations = read_po(po)
    used = defaultdict(int)
    lines = open(template, encoding='utf-8', newline='').read().splitlines(keepends=True)
    out, block = [], []

    def flush():
        if not block:
            return
        source = '\n'.join(line.rstrip('\r\n') for line in block)
        variants = translations.get(source)
        if variants:
            target = variants[min(used[source], len(variants) - 1)]
            used[source] += 1
            nl = '\r\n' if block[0].endswith('\r\n') else '\n'
            eol = block[-1][len(block[-1].rstrip('\r\n')):]
            out.append(target.replace('\n', nl) + eol)
        else:
            out.append(''.join(block))
        block.clear()

    for line in lines:
        if line.strip():
            block.append(line)
        else:
            flush()
            out.append(line)
    flush()
    with open(output, 'w', encoding='utf-8', newline='') as f:
        f.write(''.join(out))


if __name__ == '__main__':
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
