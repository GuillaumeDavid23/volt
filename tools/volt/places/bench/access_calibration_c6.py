import csv, collections, math, pickle, sys, json
sys.path.insert(0, '/home/user/volt/tools/volt/places')
from voltplaces import access as A
def dist(a,b,c,e):
    k=math.pi/180; return 6371000*math.hypot((e-b)*k*math.cos((a+c)/2*k),(c-a)*k)
c6='/home/user/pd/acc/c6'
sites={r['id']:r for r in csv.DictReader(open(f'{c6}/corpus6.tsv'),delimiter='\t')}
ver={r['id']:r for r in csv.DictReader(open(f'{c6}/corpus6_verified.tsv'),delimiter='\t')}
ent=collections.defaultdict(list)
for r in csv.DictReader(open(f'{c6}/corpus6_entrances.tsv'),delimiter='\t'):
    if r['lat']: ent[r['id']].append((r['kind'],float(r['lat']),float(r['lon'])))
pkl, deps = sys.argv[1], sys.argv[2].split(',')
osm=pickle.load(open(pkl,'rb')); idx=A.Index(osm); del osm
rows=[]
for sid,s in sites.items():
    if s['dept'] not in deps: continue
    p={'lat':float(s['lat']),'lon':float(s['lon']),'street':''}
    cl=[e for e in ent[sid] if e[0] in ('client','client?')]
    truth=ver[sid]['entrances'].split(':')[0]
    for c in A.candidates(idx,p):
        dd=min((dist(c['lat'],c['lon'],e[1],e[2]) for e in cl),default=None)
        rows.append(dict(id=sid,stratum=s['stratum'],truth=truth,conf_truth=ver[sid]['confidence'],kind=c['kind'],conf=c['conf'],
                         contains='contains_place' in (c.get('note') or ''),d=None if dd is None else round(dd,1)))
json.dump(rows,open(sys.argv[3],'w'))
print(len(rows))
