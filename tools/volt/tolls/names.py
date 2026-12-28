"""Station names and official stations list (data.gouv.fr)."""

import sys
import os.path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from work import WORK
import csv
import re
import unicodedata
from geo import to_wgs
from collections import OrderedDict

AB = [
    (r"\bst\b", "saint"),
    (r"\bste\b", "sainte"),
    (r"\bs/", "sur "),
    (r"-s-", "-sur-"),
    (r"\bs\.", "sur "),
    (r"\bs\b(?= ?/)", "sur"),
]


def norm(s):
    s = s.replace("\ufffd", "e").lower()
    s = unicodedata.normalize("NFD", s.replace("œ", "oe"))
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = s.replace("’", "'").replace("s/le-", "sur le ").replace("s/", "sur ").replace("/", " ")
    s = re.sub(r"[^a-z0-9]+", " ", s)
    s = re.sub(r"\bst\b", "saint", s)
    s = re.sub(r"\bste\b", "sainte", s)
    return re.sub(r"\s+", " ", s).strip()


DROP = r"\b(peage|gare|gares|barriere|bpv|echangeur|ech|systeme|entree|sortie|sens|principale|annexe|bretelles?|limite|concession|conc|lim|en|de|du|des|d|l|la|le|les|et|a|au|aux|sur|sous|depuis|\(.*\))\b"


def key(s):
    return re.sub(r"\s+", " ", re.sub(DROP, " ", norm(s))).strip()


def route(c):
    m = re.match(r"^\d{2}A9(\d{3})", c)
    if m:
        return "A%d" % int(m[1])
    m = re.match(r"^([AN])(\d{4})", c)
    return m[1] + str(int(m[2]))


def gates():
    raw = open(WORK + "/dl/gares2025.csv", "rb").read().decode("utf-8-sig", errors="replace")
    G = OrderedDict()
    for r in csv.DictReader(raw.splitlines(), delimiter=";"):
        la, lo = to_wgs(float(r["x"].replace(",", ".")), float(r["y"].replace(",", ".")))
        n = r["nomGare"].strip()
        base = re.sub(r"(?i)\b(Entrée|Entree|Sortie|Sens \d|S\d)\b|\s[ES]$", "", n)
        base = re.sub(r"\s+", " ", base).strip(" -")
        k = (route(r["route"]), base)
        G.setdefault(k, []).append((round(la, 6), round(lo, 6), r["typeGare"], n))
    return G


if __name__ == "__main__":
    G = gates()
    print(len(G))
    print([k for k in G if k[0] in ("A8", "A43", "A13")])
