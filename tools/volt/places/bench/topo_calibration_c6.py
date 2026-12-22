import csv, collections, math, pickle, sys, json, time
sys.path.insert(0, '/home/user/volt/tools/volt/places'); sys.path.insert(0, '/home/user/volt/tools/volt/places/bench')
from voltplaces import access as A
import topo_entrances as T
def dist(a,b,c,e):
    k=math.pi/180; return 6371000*math.hypot((e-b)*k*math.cos((a+c)/2*k),(c-a)*k)
c6='/home/user/pd/acc/c6'
sites={r['id']:r for r in csv.DictReader(open(f'{c6}/corpus6.tsv'),delimiter='\t')}
ver={r['id']:r for r in csv.DictReader(open(f'{c6}/corpus6_verified.tsv'),delimiter='\t')}
ent=collections.defaultdict(list)
for r in csv.DictReader(open(f'{c6}/corpus6_entrances.tsv'),delimiter='\t'):
    if r['lat']: ent[r['id']].append((r['kind'],float(r['lat']),float(r['lon'])))
pkl, deps = sys.argv[1], sys.argv[2].split(',')
t0=time.time(); osm=pickle.load(open(pkl,'rb')); idx=A.Index(osm); topo=T.Topo(idx, osm['roads']); del osm; print('index',round(time.time()-t0),'s')
rows=[]
for sid,s in sites.items():
    if s['dept'] not in deps: continue
    la,lo=float(s['lat']),float(s['lon'])
    cl=[e for e in ent[sid] if e[0] in ('client','client?')]
    pks=idx.parkings_near(la,lo)[:2]
    cands=[]
    for d,i in pks:
        for c in topo.entrances(i):
            c['lot_d']=round(d); cands.append(c)
    for c in cands:
        c['d']=None if not cl else round(min(dist(c['lat'],c['lon'],e[1],e[2]) for e in cl),1)
    rows.append(dict(id=sid,stratum=s['stratum'],truth=ver[sid]['entrances'].split(':')[0],conf_truth=ver[sid]['confidence'],
                     n_lots=len(pks),cands=cands,pin_d=None if not cl else round(min(dist(la,lo,e[1],e[2]) for e in cl),1)))
json.dump(rows,open(sys.argv[3],'w')); print(len(rows),'sites',round(time.time()-t0),'s')
