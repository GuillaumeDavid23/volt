"""Generic detection of aberrant destination pins, measured on the Maps access corpora 1-5 (development set).
Usage: pin_anomalies.py CONFIDENCE.tsv PACKS_DIR VERIFIED_DIR(with v.tsv, v2..v5.tsv from Maps corpus*_verified.tsv)
Not active in any pack: a candidate rule to measure on the pre-registered corpus 6 first."""
import csv, sqlite3, re, math, sys
CONF, PACKS, VER = sys.argv[1:4]
from collections import Counter, defaultdict
conf={r["sid"]:r for r in csv.DictReader((l for l in open(CONF) if not l.startswith("#")),delimiter="\t")}
lab={}
for i in ["","2","3","4","5"]:
    for r in csv.DictReader(open(f"{VER}/v{i}.tsv"),delimiter="\t"):
        k=r["entrances"].split(":")[0]
        lab[r["id"]]=("bad" if k in("pin_faux","non_identifie","pas_client") else "ok", i or "1")
place={}
fuel_pts=[]
for z in ("FR-80","FR-62"):
    db=sqlite3.connect(f"{PACKS}/places-{z}.sqlite")
    for sid,name,cat,lat,lon,src,brand in db.execute("select sid,name,cat,lat,lon,sources,brand from place"):
        place[sid]=(name,cat,lat,lon,src,brand)
        if "carburants" in (src or ""): fuel_pts.append((lat,lon))
LEGAL=re.compile(r"\b(sas|sarl|sa|eurl|marketing|raffinage|direction|bureaux?|siege|holding|logistique|entrepots?|e-commerce)\b",re.I)
grid=defaultdict(list)
for la,lo in fuel_pts: grid[(int(la/0.01),int(lo/0.01))].append((la,lo))
def near_fuel(la,lo):
    best=1e9
    for dy in(-1,0,1):
        for dx in(-1,0,1):
            for a,b in grid[(int(la/0.01)+dy,int(lo/0.01)+dx)]:
                best=min(best,math.hypot((a-la)*111320,(b-lo)*111320*math.cos(math.radians(la))))
    return best
def feats(sid):
    r=conf[sid]; name,cat,la,lo,src,brand=place[sid]; f=set()
    if r["pin_check"]: f.add("pin_check:"+r["pin_check"])
    if any(x in r["pin_on_road"] for x in("carriageway","roundabout","median")): f.add("on_road")
    if int(r["spread_m"])>150: f.add("spread150")
    if r["n_pos"]=="1": f.add("single")
    if r["n_pos"]=="1" and ("BrightQuery" in src or src=="Sirene"): f.add("single_weak")
    if LEGAL.search(name or ""): f.add("legal_name")
    if r["pin"] in("adresse","rue","commune"): f.add("pin_"+r["pin"])
    if r["pin"]=="douteuse": f.add("douteuse")
    if cat=="mobility.fuel" and "carburants" not in src and near_fuel(la,lo)>300: f.add("fuel_no_registry_300m")
    return f
rows=[(s,l) for s,l in lab.items() if s in conf]
print("labelled", len(lab), "in q3g", len(rows), Counter(l[0] for s,l in rows))
F=Counter(); Fb=Counter(); Fo=Counter(); Fall=Counter()
for s,(l,c) in rows:
    for x in feats(s):
        (Fb if l=="bad" else Fo)[x]+=1
for s in conf:
    for x in feats(s): Fall[x]+=1
nb=sum(1 for s,l in rows if l[0]=="bad"); no=len(rows)-nb
print(f"{'feature':28} {'bad':>6} {'ok':>6} {'all%':>6}")
for x in sorted(set(Fb)|set(Fo), key=lambda x:-Fb[x]):
    print(f"{x:28} {Fb[x]:>3}/{nb} {Fo[x]:>3}/{no} {100*Fall[x]/len(conf):5.1f}")
def flag(f):
    return bool({"fuel_no_registry_300m","pin_check:open_land","pin_commune"}&f) or ("legal_name" in f and "single" in f)
tp=sum(1 for s,(l,c) in rows if l=="bad" and flag(feats(s))); fp=sum(1 for s,(l,c) in rows if l=="ok" and flag(feats(s)))
allf=sum(1 for s in conf if flag(feats(s)))
print("combined: bad caught", tp, "/", nb, " ok flagged", fp, "/", no, " flagged overall", allf, f"{100*allf/len(conf):.1f}%")
for i in ["1","2","3","4","5"]:
    b=[s for s,(l,c) in rows if c==i and l=="bad"]; o=[s for s,(l,c) in rows if c==i and l=="ok"]
    print(" corpus",i,"bad",sum(flag(feats(s)) for s in b),"/",len(b),"ok flagged",sum(flag(feats(s)) for s in o),"/",len(o))
print("ok flagged examples:")
for s,(l,c) in rows:
    if l=="ok" and flag(feats(s)): print(" ",s,place[s][0],place[s][1],sorted(feats(s)))
