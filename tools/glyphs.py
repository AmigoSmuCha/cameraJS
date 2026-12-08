"""Reads BlockFont.java: the regular (g) and thin (t) glyph tables."""
import re
def load(path):
    s = open(path, encoding='utf-8').read()
    G, T = {}, {}
    for m in re.finditer(r"\b([gt])\('((?:\\\\|\\u[0-9a-fA-F]{4}|\\'|[^'\\]))',\s*((?:\"[^\"]*\"(?:,\s*)?)+)\);", s):
        kind, ch = m.group(1), m.group(2)
        if ch.startswith('\\u'): ch = chr(int(ch[2:], 16))
        elif ch == "\\\\": ch = '\\'
        elif ch == "\\'": ch = "'"
        rows = re.findall(r'"([^"]*)"', m.group(3))
        assert len(rows) == 5 and len(set(map(len, rows))) == 1, (ch, rows)
        (G if kind == 'g' else T)[ch] = rows
    return G, T
