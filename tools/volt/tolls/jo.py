"""Tables of a decree of the Journal officiel (XML of legifrance)."""

import re
import html
import sys


def tables(path):
    s = open(path, encoding="utf-8").read()
    out = []
    pos = 0
    for m in re.finditer(r"<table.*?</table>", s, re.S):
        before = html.unescape(re.sub(r"<[^>]+>", " ", s[pos : m.start()]))
        pos = m.end()
        rows = []
        for r in re.findall(r"<tr.*?</tr>", m[0], re.S):
            row = []
            for a, c in re.findall(r"<t[dh]([^>]*)>(.*?)</t[dh]>", r, re.S):
                sp = re.search(r'colspan="?(\d+)', a)
                t = re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", c))).strip()
                row += [t] + [""] * ((int(sp[1]) if sp else 1) - 1)
            rows.append(row)
        out.append((re.sub(r"\s+", " ", before).strip()[-300:], rows))
    return out


if __name__ == "__main__":
    for i, (b, r) in enumerate(tables(sys.argv[1])):
        print(f"### {i}", b[-230:])
        for x in r:
            print("  ", "|".join(x))
