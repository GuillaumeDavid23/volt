"""Distance from the BAN entrance position of the place address vs the pin to the client accesses verified by Maps
(corpora 1-5, development set). Exploratory; paths are those of the 21/12 cloud session."""
import csv, gzip, sqlite3, re, math, unicodedata
from collections import defaultdict, Counter
def fold(s): return " ".join(re.sub(r"[^a-z0-9 ]"," ",unicodedata.normalize("NFKD",s or "").encode("ascii","ignore").decode().lower()).split())
def d(a,b,c,e): return math.hypot((c-a)*111320,(e-b)*111320*math.cos(math.radians(a)))
ban={}; tp=Counter()
for dep in ("80","62"):
    for r in csv.DictReader(gzip.open(f"/home/user/pd/ban/adresses-{dep}.csv.gz","rt"),delimiter=";"):
        tp[r["type_position"]]+=1
        ban[(r["code_insee"],fold(r["numero"]+(r["rep"] or "")),fold(r["nom_voie"]))]=(float(r["lat"]),float(r["lon"]),r["type_position"])
print("BAN types", tp.most_common())
acc=defaultdict(list); corpus={}
for i,c in [("","1"),("2","2"),("3","3"),("4","4"),("5","5")]:
    for r in csv.DictReader(open(f"/home/user/mw/ac/e{i}.tsv"),delimiter="\t"):
        corpus[r["id"]]=c
        if r["lat"] and r["kind"] in ("client","client?","urbain"): acc[r["id"]].append((float(r["lat"]),float(r["lon"])))
res=defaultdict(list); nomatch=Counter()
for sid,c in corpus.items():
    if sid not in acc: continue
    z=sid[3:8]; db=sqlite3.connect(f"/home/user/pd/q3g/alpha/out/places-{z}.sqlite")
    row=db.execute("select address,citycode,lat,lon,cat from place where sid=?",(sid,)).fetchone()
    if not row: continue
    addr,cc,la,lo,cat=row
    m=re.match(r"\s*(\d+)\s*(bis|ter|[a-z])?\s+(.*?),",(addr or "")+",",re.I)
    fam="grande_surface" if cat in("food.supermarket","food.hypermarket","shop.diy","shop.furniture","shop.garden") else ("carburant_recharge" if cat.startswith("mobility.") else "autre")
    pin=min(d(la,lo,a,b) for a,b in acc[sid])
    if not m: nomatch["sans numero"]+=1; res[(c=="1",fam,"pin_only")].append(pin); continue
    key=(cc,fold(m.group(1)+(m.group(2) or "")),fold(m.group(3)))
    b=ban.get(key)
    if not b: nomatch["absente BAN"]+=1; res[(c=="1",fam,"pin_only")].append(pin); continue
    be=min(d(b[0],b[1],a,bb) for a,bb in acc[sid])
    res[(c=="1",fam,b[2])].append((pin,be))
print("non apparies", nomatch)
def summ(xs):
    n=len(xs); better=sum(1 for p,e in xs if e<p-5); worse=sum(1 for p,e in xs if e>p+5)
    med=lambda v: sorted(v)[len(v)//2]
    w30p=sum(1 for p,e in xs if p<=30); w30e=sum(1 for p,e in xs if e<=30)
    return f"n={n} BAN plus proche {better} / plus loin {worse} ; med pin {med([p for p,e in xs]):.0f} m, med BAN {med([e for p,e in xs]):.0f} m ; <=30 m pin {w30p} BAN {w30e}"
for k in sorted(res):
    if k[2]=="pin_only": print(k, "sans adresse BAN", len(res[k])); continue
    print(k, summ(res[k]))
out=open("/mnt/project-files/places/destinations/ban-entree-c1-c5.tsv","w")
out.write("# Position BAN de type « entrée » de l'adresse du lieu (BAN du 21/12, Licence Ouverte), appariée commune + numéro + voie sur l'adresse q3g. Sites C1-C5 avec accès relevé.\nid\tlat\tlon\tfamille\n")
n=0
for sid,c in corpus.items():
    z=sid[3:8]; db=sqlite3.connect(f"/home/user/pd/q3g/alpha/out/places-{z}.sqlite")
    row=db.execute("select address,citycode,cat from place where sid=?",(sid,)).fetchone()
    if not row: continue
    addr,cc,cat=row
    m=re.match(r"\s*(\d+)\s*(bis|ter|[a-z])?\s+(.*?),",(addr or "")+",",re.I)
    if not m: continue
    b=ban.get((cc,fold(m.group(1)+(m.group(2) or "")),fold(m.group(3))))
    if not b or b[2]!="entrée": continue
    fam="grande_surface" if cat in("food.supermarket","food.hypermarket","shop.diy","shop.furniture","shop.garden") else ("carburant_recharge" if cat.startswith("mobility.") else "autre")
    out.write(f"{sid}\t{b[0]:.7f}\t{b[1]:.7f}\t{fam}\n"); n+=1
print("written", n)
