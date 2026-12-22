#!/usr/bin/env python3
"""Reference address search on a VoltNav address pack (docs/volt/ADDRESS_PACK_FORMAT.md). The C++ engine
(libs/search/volt/addresses.*) follows the same steps; this script measures them on a bench file.

  search_ban_pack.py <pack.sqlite> <bench.tsv>   # bench columns: id kind query user_lat user_lon - lat lon radius_m

Steps: fold the query like the pack, take the house number (and bis/ter/a…) and a postcode out, look up streets with
FTS5 (every word as a prefix, then any word if nothing matches), score each street on the words it explains (street
words, then commune or postcode; a misspelt word of 5+ letters counts with one edit), and give the house number's
position, or the street if the number is unknown, flagged as such.
"""
import math
import re
import sqlite3
import sys

sys.path.insert(0, __import__("os").path.dirname(__file__))
from build_ban_pack import NUMBER, fold  # noqa: E402

REP_WORDS = {"bis", "ter", "quater"}
STOP = {"de", "du", "des", "la", "le", "les", "l", "d", "a", "au", "aux", "et", "en"}


def parse(query):
    words = fold(query).split()
    number = rep = postcode = None
    rest = []
    i = 0
    while i < len(words):
        w = words[i]
        if postcode is None and re.fullmatch(r"\d{5}", w):
            postcode = w
        elif number is None and re.fullmatch(r"\d{1,5}", w):
            number = int(w)
            if i + 1 < len(words) and (words[i + 1] in REP_WORDS or re.fullmatch(r"[a-h]", words[i + 1])):
                rep = words[i + 1]
                i += 1
        elif number is None and re.fullmatch(r"\d{1,5}(bis|ter|quater|[a-h])", w):
            m = re.fullmatch(r"(\d{1,5})(\D+)", w)
            number, rep = int(m.group(1)), m.group(2)
        else:
            rest.append(w)
        i += 1
    return number, rep, postcode, rest


def edit1(a, b):
    if abs(len(a) - len(b)) > 1:
        return False
    if len(a) == len(b):
        diff = [i for i in range(len(a)) if a[i] != b[i]]
        return len(diff) <= 1 or (len(diff) == 2 and diff[1] == diff[0] + 1 and a[diff[0]] == b[diff[1]]
                                   and a[diff[1]] == b[diff[0]])
    if len(a) > len(b):
        a, b = b, a
    return any(b[:i] + b[i + 1:] == a for i in range(len(b)))


def word_match(q, words, last):
    for w in words:
        if w == q or (last and len(q) >= 2 and w.startswith(q)):
            return 1.0
    if len(q) >= 5 and any(len(w) >= 4 and edit1(q, w) for w in words):
        return 0.8
    return 0.0


class Pack:
    def __init__(self, path):
        self.db = sqlite3.connect(path, uri=path.startswith("file:"))
        self.reps = {i: r for i, r in self.db.execute("SELECT id, rep FROM rep")}

    def candidates(self, rest):
        if not rest:
            return []
        terms = [w for w in rest if w not in STOP] or rest
        q_all = " AND ".join(f'"{w}"*' for w in terms)
        ids = [r[0] for r in self.db.execute("SELECT rowid FROM fts WHERE fts MATCH ? LIMIT 400", (q_all,))]
        if len(ids) < 5:
            q_any = " OR ".join(f'"{w}"*' for w in terms if len(w) >= 2)
            if q_any:
                ids += [r[0] for r in self.db.execute(
                    "SELECT rowid FROM fts WHERE fts MATCH ? ORDER BY rank LIMIT 400", (q_any,))]
        return list(dict.fromkeys(ids))

    def search(self, query, user=None, limit=5):
        number, rep, postcode, rest = parse(query)
        out = []
        for sid in self.candidates(rest):
            name, ld, city, old, cp, lat, lon, nums = self.db.execute(
                "SELECT name, lieu_dit, city, old_city, postcode, lat, lon, nums FROM street WHERE id=?",
                (sid,)).fetchone()
            name_w = fold(" ".join(x for x in (name, ld) if x)).split()
            city_w = fold(" ".join(x for x in (city, old) if x)).split()
            score = 0.0
            explained_name = set()
            for i, q in enumerate(rest):
                last = i == len(rest) - 1
                m_name = word_match(q, name_w, last)
                m_city = word_match(q, city_w, last)
                if q in STOP:
                    score += 0.2 * max(m_name, m_city)
                    continue
                score += max(m_name, 0.9 * m_city)
                if m_name >= m_city and m_name > 0:
                    explained_name.add(q)
            # Street words the query does not mention cost a little: « Rue du Haut » is not « Rue du Haut Gabet ».
            # Lieu-dit names (buildings, hamlets) match but are never required.
            street_w = fold(name).split()
            missing = [w for w in street_w if w not in STOP and not any(w.startswith(q) for q in rest)]
            score -= 0.15 * len(missing)
            if postcode and cp and postcode in cp.split():
                score += 1.0
            point, exact = (lat / 1e6, lon / 1e6), False
            if number is not None:
                best = None
                for k in range(0, len(nums), NUMBER.size):
                    n, rep_id, pos, la, lo = NUMBER.unpack_from(nums, k)
                    if n != number:
                        continue
                    r = fold(self.reps.get(rep_id, "")) if rep_id else None
                    rank = (0 if r == rep else 1, pos)
                    if best is None or rank < best[0]:
                        best = (rank, la / 1e6, lo / 1e6)
                if best:
                    point, exact = (best[1], best[2]), True
                    score += 0.5
            dist = haversine(user, point) if user else 0.0
            out.append((-score, dist, sid, name, city, point, exact))
        out.sort(key=lambda t: (round(t[0], 3), t[1]))
        return out[:limit]


def haversine(a, b):
    la1, lo1, la2, lo2 = map(math.radians, (*a, *b))
    h = math.sin((la2 - la1) / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin((lo2 - lo1) / 2) ** 2
    return 2 * 6371000 * math.asin(math.sqrt(h))


def main():
    pack = Pack(sys.argv[1])
    total = top1 = top5 = exact1 = 0
    misses = []
    for line in open(sys.argv[2], encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        c = line.rstrip("\n").split("\t")
        q, user, want, radius = c[2], (float(c[3]), float(c[4])), (float(c[6]), float(c[7])), float(c[8])
        res = pack.search(q, user)
        total += 1
        hits = [haversine(r[5], want) <= radius for r in res]
        top1 += bool(hits[:1] and hits[0])
        top5 += any(hits)
        exact1 += bool(res and res[0][6])
        if not (hits[:1] and hits[0]):
            misses.append((c[0], q, [(r[3], r[4], round(haversine(r[5], want))) for r in res[:2]]))
    print(f"{total} queries: top 1 {top1 / total:.1%}, top 5 {top5 / total:.1%}, number found first {exact1 / total:.1%}")
    for m in misses[:40]:
        print("MISS", *m)


if __name__ == "__main__":
    main()
