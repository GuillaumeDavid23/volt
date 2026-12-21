"""Pre-labels physical_group/status_verified of the motorway corpus after Maps filled the sides.
Usage: motorway_prelabel.py CORPUS_MAPS.tsv OUT.tsv. Certain = shared fuel id / SIRET / IRVE id; probable = brand or
name + same side (Maps) + < 250 m, to confirm on orthophotography. Never distance alone."""
import csv, math, re, sys, unicodedata
from collections import defaultdict, Counter
src=sys.argv[1]; dst=sys.argv[2]
lines=open(src,encoding="utf-8").read().splitlines()
hdr=[l for l in lines if l.startswith("#")]
rows=list(csv.DictReader([l for l in lines if not l.startswith("#")],delimiter="\t"))
cols=list(rows[0].keys())
def fold(s): return re.sub(r"[^a-z0-9 ]"," ",unicodedata.normalize("NFKD",s or "").encode("ascii","ignore").decode().lower()).split()
def d(a,b): return math.hypot((float(a["lat"])-float(b["lat"]))*111320,(float(a["lon"])-float(b["lon"]))*111320*math.cos(math.radians(float(a["lat"]))))
def fam(r):
    c=r["cat"]
    if c=="mobility.fuel": return "fuel"
    if c in("mobility.charging","mobility.ev_charging"): return "charge"
    if c=="mobility.service_area": return "aire"
    return "food"
def side(r):
    s=r["side_verified"]
    return s.split(":")[0].strip() if s.startswith("A") else s.split(" ")[0]
STOP={"station","service","relais","aire","de","du","la","le","des","sas","sarl","total","totalenergies","energies","marketing","france"}
bad_areas=set()
for r in rows:
    if r["access_verified"].startswith("non vérifié : lieu probablemen"): bad_areas.add(r["area"])
by=defaultdict(list)
for i,r in enumerate(rows): by[(r["area"],fam(r))].append(i)
parent=list(range(len(rows))); why={}
def f(i):
    while parent[i]!=i: i=parent[i]
    return i
for (a,fm),idx in by.items():
    if a in bad_areas: continue
    for x in range(len(idx)):
        for y in range(x+1,len(idx)):
            i,j=idx[x],idx[y]; p,q=rows[i],rows[j]
            same_side = side(p)==side(q) or "deux" in (side(p),side(q))
            if not same_side or side(p)=="inconnu" or side(q)=="inconnu": continue
            dist=d(p,q)
            ev=None
            if p["fuel_id"] and set(p["fuel_id"].split(","))&set(q["fuel_id"].split(",")): ev="certain:fuel_id"
            elif p["siret"] and set(p["siret"].split(","))&set(q["siret"].split(",")): ev="certain:siret"
            elif p["kind"]=="irve" and q["kind"]=="irve" and p["id"]==q["id"]: ev="certain:irve"
            elif dist<250:
                bp=(p["brand"] or "").lower(); bq=(q["brand"] or "").lower()
                np_=set(fold(p["name"]))-STOP; nq=set(fold(q["name"]))-STOP
                if fm=="fuel" and (not p["fuel_id"] or not q["fuel_id"]) and (bp and bp==bq or np_&nq):
                    ev="probable:enseigne+sens+%dm"%dist
                elif fm=="charge" and p["kind"]!=q["kind"] and (p["irve_operator"] or q["irve_operator"]) and (set(fold(p["irve_operator"] or q["irve_operator"]))-STOP)&(np_|nq):
                    ev="probable:operateur+sens+%dm"%dist
                elif fm=="food" and np_ and np_==nq:
                    ev="probable:nom+sens+%dm"%dist
            if ev:
                parent[f(i)]=f(j); why.setdefault(f(j),[]).append(ev)
groups=defaultdict(list)
for i in range(len(rows)): groups[f(i)].append(i)
gid={}
for n,(root,m) in enumerate(sorted(groups.items(), key=lambda t:(rows[t[1][0]]["area"],t[1][0]))):
    for i in m: gid[i]=f"{rows[m[0]]['area']}-G{n+1:03d}"
out=open(dst,"w",encoding="utf-8")
out.write("\n".join(hdr)+"\n# physical_group/status_verified : pré-étiquetage Places du 21/12 (label.py) à partir des identifiants (certain) ou enseigne/nom + même sens Maps + < 250 m (probable, à confirmer sur orthophoto). Pas de fusion sur la distance seule.\n")
out.write("\t".join(cols)+"\n")
stats=Counter()
for i,r in enumerate(rows):
    if r["area"] in bad_areas:
        r["physical_group"]=""; r["status_verified"]="hors corpus (pas une aire)"
    else:
        r["physical_group"]=gid[i]
        g=groups[f(i)]
        evs=why.get(f(i),[])
        lvl="seul" if len(g)==1 else ("certain" if all(e.startswith("certain") for e in evs) else "probable")
        st=[]
        if len(g)>1: st.append(f"groupe {lvl} ({'; '.join(sorted(set(evs)))})")
        if fam(r)=="fuel" and not r["fuel_id"] and "Sirene" not in r["sources"] and "carburants" not in r["sources"]:
            st.append("enseigne sans source officielle : à vérifier (ancienne enseigne ?)")
        r["status_verified"]=" ; ".join(st) or "aucun indice"
        stats[lvl]+=1
    out.write("\t".join((r.get(c) or "").replace("\t"," ") for c in cols)+"\n")
multi=[g for g in groups.values() if len(g)>1 and rows[g[0]]["area"] not in bad_areas]
print(stats, "groups>1:",len(multi), Counter(len(g) for g in multi), "fam", Counter(fam(rows[g[0]]) for g in multi))
print("certain groups", sum(1 for g in multi if all(e.startswith("certain") for e in why.get(f(g[0]),[]))))
print("noofficial fuel", sum(1 for r in rows if "ancienne" in r["status_verified"]))
