import csv, json, math, sys, os
def segd(p,a,b):
    k=math.pi/180; c=math.cos(p[0]*k)
    ax,ay=(a[1]-p[1])*c*k*6371000,(a[0]-p[0])*k*6371000; bx,by=(b[1]-p[1])*c*k*6371000,(b[0]-p[0])*k*6371000
    dx,dy=bx-ax,by-ay; n=dx*dx+dy*dy; t=0 if n==0 else max(0,min(1,-(ax*dx+ay*dy)/n)); return math.hypot(ax+t*dx,ay+t*dy)
cache={}
def feats(path):
    if path not in cache:
        cache[path]=json.load(open(path))['features'] if os.path.exists(path) else None
    return cache[path]
rows=[]
for f in sys.argv[2:]:
    for r in csv.DictReader(open(f),delimiter='\t'):
        sid=r['site'].replace(':','_')
        path=f"wfs7/{sid}.json" if r['corpus']=='C7' else f"/home/user/pd/acc/wfs/{sid}.troncon_de_route.json"
        F=feats(path); p=(float(r['lat']),float(r['lon']))
        best=None
        if F:
            for x in F:
                g=x['geometry']
                for ln in ([g['coordinates']] if g['type']=='LineString' else g['coordinates']):
                    for a,b in zip(ln,ln[1:]):
                        d=segd(p,(a[1],a[0]),(b[1],b[0]))
                        if best is None or d<best[0]: best=(d,x['properties'])
        if best is None: r.update(bd_d='',bd_access='',bd_nature='')
        else: r.update(bd_d=round(best[0]),bd_access=best[1].get('acces_vehicule_leger') or '',bd_nature=best[1].get('nature') or '')
        rows.append(r)
w=csv.DictWriter(open(sys.argv[1],'w',newline=''),fieldnames=list(rows[0]),delimiter='\t'); w.writeheader(); w.writerows(rows)
print(len(rows))
