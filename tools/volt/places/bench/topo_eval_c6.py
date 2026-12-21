import json,math,collections
def wil(k,n,z=1.96):
    if not n: return (0,0)
    p=k/n; den=1+z*z/n; mid=(p+z*z/(2*n))/den; h=z*math.sqrt(p*(1-p)/n+z*z/(4*n*n))/den; return (round(mid-h,2),round(mid+h,2))
rows=json.load(open('topo_8062.json'))+json.load(open('topo_w10.json'))
old={}
for r in json.load(open('calib_8062.json'))+json.load(open('calib_w10.json')):
    old.setdefault(r['id'],[]).append(r)
cl=[r for r in rows if r['pin_d'] is not None]; nc=[r for r in rows if r['pin_d'] is None]
print('sites',len(rows),'client truth',len(cl),'pin <=30 m',sum(r['pin_d']<=30 for r in cl))
def report(name, get):
    cov=orc=ncand=good=0
    for r in cl:
        c=get(r)
        if c: cov+=1; ncand+=len(c); g=sum(1 for x in c if x['d'] is not None and x['d']<=30); good+=g; orc+=g>0
    fp=sum(1 for r in nc if get(r)); po=sum(1 for r in cl if r['pin_d']<=30 or any(x['d']<=30 for x in get(r)))
    print(f"{name}: coverage {cov}/{len(cl)}, oracle {orc}/{len(cl)}, precision {good}/{ncand} {wil(good,ncand)}, pin-or-oracle {po}/{len(cl)}, non-client sites {fp}/{len(nc)}")
report('old parking/parking_entrance', lambda r:[x for x in old.get(r['id'],[]) if x['kind']!='road'])
report('topo all', lambda r:r['cands'])
report('topo unrestricted', lambda r:[x for x in r['cands'] if not x['restricted']])
report('topo unrestricted, lot contains place', lambda r:[x for x in r['cands'] if not x['restricted'] and x['lot_d']==0])
report('topo unrestricted, not exit-only', lambda r:[x for x in r['cands'] if not x['restricted'] and x['dir']!='sortie'])
print('cands per covered client site', sorted(len(r['cands']) for r in cl if r['cands']))
S=collections.defaultdict(lambda:[0,0,0])
for r in cl:
    c=[x for x in r['cands'] if not x['restricted']]
    S[r['stratum']][0]+=1; S[r['stratum']][1]+=r['pin_d']<=30; S[r['stratum']][2]+=r['pin_d']<=30 or any(x['d']<=30 for x in c)
print('stratum (n, pin, pin-or-topo-oracle)', {k:tuple(v) for k,v in S.items()})
