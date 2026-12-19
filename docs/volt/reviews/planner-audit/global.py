import json,sys,collections,re
def load(p):
    return {(r['scenario'],r['route'],r['vehicle'],r['soc'],r['season']):r for r in json.load(open(p))['results']}
A=load(sys.argv[1]); B=load(sys.argv[2])
def raises(r): return sum(1 for l in r.get('engineLog',[]) if l.startswith('route check short'))
def builds(r): return sum(1 for l in r.get('engineLog',[]) if l.startswith('check on') or l.startswith('detours on') and False)
def status(r): return r['status'] if r['status']=='ok' else re.search(r'\((\w+)\)',r['reason']).group(1) if '(' in r['reason'] else 'X'
agg=collections.defaultdict(lambda: collections.Counter())
rows=[]
for k in A:
    a,b=A[k],B[k]
    sc=k[0]
    c=agg[sc]
    c['n']+=1
    c['ok_a']+= a['status']=='ok'; c['ok_b']+= b['status']=='ok'
    c['raised_a']+= raises(a)>0; c['raised_b']+= raises(b)>0
    if a['status']=='ok' and b['status']=='ok':
        c['both']+=1
        dt=(b['totalS']-a['totalS'])/60; c['dt']+=dt
        c['better']+= dt< -1; c['worse']+= dt>1
        c['arr_high_a']+= a['arrivalPct']>=20; c['arr_high_b']+= b['arrivalPct']>=20
        c['stops_a']+=len(a['stops']); c['stops_b']+=len(b['stops'])
        rows.append((dt,k,len(a['stops']),len(b['stops']),a['arrivalPct'],b['arrivalPct']))
print(f"{'dest':12} {'n':>3} {'ok act':>6} {'ok corr':>7} {'relevé act':>10} {'relevé corr':>11} {'arr≥20 act':>10} {'arr≥20 corr':>11} {'Δ min moy':>9} {'mieux':>5} {'pire':>4}")
tot=collections.Counter()
for sc,c in agg.items():
    for kk,v in c.items(): tot[kk]+=v
    print(f"{sc:12} {c['n']:3} {c['ok_a']:6} {c['ok_b']:7} {c['raised_a']:10} {c['raised_b']:11} {c['arr_high_a']:10} {c['arr_high_b']:11} {c['dt']/max(c['both'],1):9.1f} {c['better']:5} {c['worse']:4}")
c=tot
print(f"{'TOTAL':12} {c['n']:3} {c['ok_a']:6} {c['ok_b']:7} {c['raised_a']:10} {c['raised_b']:11} {c['arr_high_a']:10} {c['arr_high_b']:11} {c['dt']/max(c['both'],1):9.1f} {c['better']:5} {c['worse']:4}")
rows.sort()
print("plus gros gains:"); [print(" ",f"{r[0]:.0f} min",r[1],f"{r[2]}→{r[3]} arrêts",f"{r[4]:.0f}→{r[5]:.0f} %") for r in rows[:8]]
print("pires:"); [print(" ",f"{r[0]:.0f} min",r[1],f"{r[2]}→{r[3]} arrêts",f"{r[4]:.0f}→{r[5]:.0f} %") for r in rows[-6:]]
fa=collections.Counter(status(A[k]) for k in A if A[k]['status']!='ok'); fb=collections.Counter(status(B[k]) for k in B if B[k]['status']!='ok')
print("échecs actuel:",dict(fa)); print("échecs corrigé:",dict(fb))
# high arrivals (>=20) in ok results where trip needed charging
for name,X in (("actuel",A),("corrigé",B)):
    hi=[(k,r['arrivalPct']) for k,r in X.items() if r['status']=='ok' and r['stops'] and r['arrivalPct']>=20]
    print(name,"arrivées ≥ 20 % avec recharge:",len(hi), sorted(hi,key=lambda x:-x[1])[:6])
