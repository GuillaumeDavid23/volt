#!/usr/bin/env python3
"""Strict exact-address score of a volt_search_bench run (docs/volt/reviews/RECHERCHE_ADRESSES_ALPHA5.md).

Usage: strict_score.py sample.tsv bench.out

A query counts only when the first result is within the bench radius (100 m) AND its label carries the exact house
number with its suffix (bis, ter, a, b...) and the same street (60 % of the folded words in common, since the map and
the BAN may spell a street differently: « Rue » / « Avenue »). The bench's own « top1 » is the distance alone.
"""
import re
import sys
import unicodedata

REP = {'bis': 'b', 'ter': 't', 'quater': 'q'}


def fold(s):
    s = unicodedata.normalize('NFKD', s.replace('\u2019', "'"))
    s = ''.join(c for c in s if not unicodedata.combining(c)).lower()
    return re.sub(r'\s+', ' ', re.sub(r"[-'.,]", ' ', s)).strip()


def number_key(n):
    n = fold(n).replace(' ', '')
    for k, v in REP.items():
        n = n.replace(k, v)
    return n


def parse(label):
    m = re.match(r'^\s*(\d+\s*(?:bis|ter|quater|[a-zA-Z])?)\b[,\s]+(.*)$', label)
    return (number_key(m.group(1)), fold(m.group(2).split(',')[0])) if m else (None, None)


def same_street(a, b):
    wa, wb = set(a.split()), set(b.split())
    return len(wa & wb) / len(wa | wb) >= 0.6


def main(sample, bench):
    expected = {}
    with open(sample, encoding='utf-8') as f:
        for line in f:
            if not line.startswith('#'):
                p = line.rstrip('\n').split('\t')
                num, street, _, _ = p[9].split('|')
                expected[p[0]] = (number_key(num), fold(street), p[2])
    strict = top5 = near = 0
    misses = []
    with open(bench, encoding='utf-8') as f:
        for line in f:
            p = line.rstrip('\n').split('\t')
            if len(p) < 6 or p[0] not in expected:
                continue
            num, street, query = expected[p[0]]
            results = [r.strip() for r in p[5].split('|')]

            def exact(label):
                n, s = parse(label)
                return n == num and s is not None and same_street(s, street)

            near += p[3] == '1'
            if p[3] == '1' and results and exact(results[0]):
                strict += 1
            else:
                misses.append((p[0], query, p[3], results[0] if results else '-'))
            top5 += p[3] not in ('-', '') and any(exact(r) for r in results[:5])
    n = len(expected)
    print(f'n={n} strict_top1={strict} ({strict / n:.1%}) strict_top5={top5} ({top5 / n:.1%}) '
          f'within_radius_top1={near} ({near / n:.1%})')
    for m in misses:
        print('MISS', *m, sep=' | ')


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
