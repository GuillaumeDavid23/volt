#!/usr/bin/env python3
# Study tool (22/12): input /mnt/project-files/places/alertes-trajet/arrets_*.tsv and a motorway-only OSM extract
# covering every department of the axes; writes groups.json, runs/<group>.tsv and jobs.txt.
# Two carriageways near each stop group, and a start 2.5 km upstream on each (like /home/user/mw/mw.py).
import osmium, csv, math, collections, json, sys
R=list(csv.DictReader(open('/mnt/project-files/places/alertes-trajet/arrets_A16_A1_A26.tsv'),delimiter='\t'))
groups=collections.defaultdict(list)
for i,r in enumerate(R): r['row']=i; groups[r['group']].append(r)
LAT0=50.0
def xy(lat,lon): return lon*111320*math.cos(math.radians(LAT0)), lat*111320
class H(osmium.SimpleHandler):
    def __init__(s): super().__init__(); s.ways={}
    def way(s,w):
        try: pts=[(n.ref,n.location.lat,n.location.lon) for n in w.nodes]
        except osmium.InvalidLocationError: return
        ow=w.tags.get('oneway','yes')
        s.ways[w.id]={'id':w.id,'pts':pts if ow!='-1' else pts[::-1],'ref':w.tags.get('ref','')}
h=H(); h.apply_file('/home/user/nav/osm/mw_all.pbf',locations=True,idx='flex_mem')
ways=list(h.ways.values()); print('motorway ways',len(ways))
pred=collections.defaultdict(list)
for w in ways: pred[w['pts'][-1][0]].append(w)
def seg_dist(p,a,b):
    vx,vy=b[0]-a[0],b[1]-a[1]; wx,wy=p[0]-a[0],p[1]-a[1]; L=vx*vx+vy*vy
    t=0 if L==0 else max(0,min(1,(wx*vx+wy*vy)/L)); return math.hypot(wx-t*vx,wy-t*vy),t
def upstream(w,k,t,dist):
    pts=w['pts']; a=xy(*pts[k][1:]); b=xy(*pts[k+1][1:]); cur=(a[0]+t*(b[0]-a[0]),a[1]+t*(b[1]-a[1]))
    i=k; left=dist; ww=w; seen=set()
    while True:
        p=xy(*ww['pts'][i][1:]); d=math.dist(cur,p)
        if d>=left:
            f=left/d; q=(cur[0]+f*(p[0]-cur[0]),cur[1]+f*(p[1]-cur[1]))
            return q[1]/111320, q[0]/(111320*math.cos(math.radians(LAT0)))
        left-=d; cur=p
        if i>0: i-=1; continue
        c=[x for x in pred.get(ww['pts'][0][0],[]) if x['id'] not in seen]
        if not c:  # the motorway starts here: keep the start if it is far enough upstream
            return (cur[1]/111320, cur[0]/(111320*math.cos(math.radians(LAT0)))) if dist-left>=1000 else None
        ww=c[0]; seen.add(ww['id']); i=len(ww['pts'])-1
succ=collections.defaultdict(list)
for w in ways: succ[w['pts'][0][0]].append(w)
def downstream(w,k,t,dist):
    pts=w['pts']; a=xy(*pts[k][1:]); b=xy(*pts[k+1][1:]); cur=(a[0]+t*(b[0]-a[0]),a[1]+t*(b[1]-a[1]))
    i=k+1; left=dist; ww=w; seen=set()
    while True:
        p=xy(*ww['pts'][i][1:]); d=math.dist(cur,p)
        if d>=left:
            f=left/d; q=(cur[0]+f*(p[0]-cur[0]),cur[1]+f*(p[1]-cur[1]))
            return q[1]/111320, q[0]/(111320*math.cos(math.radians(LAT0)))
        left-=d; cur=p
        if i<len(ww['pts'])-1: i+=1; continue
        c=[x for x in succ.get(ww['pts'][-1][0],[]) if x['id'] not in seen]
        if not c:  # the motorway ends here
            return (cur[1]/111320, cur[0]/(111320*math.cos(math.radians(LAT0)))) if dist-left>=1000 else None
        ww=c[0]; seen.add(ww['id']); i=1
G=collections.defaultdict(list)
for w in ways:
    for k in range(len(w['pts'])-1):
        p=xy(*w['pts'][k][1:]); G[(int(p[0]//500),int(p[1]//500))].append((w,k))
out={}; jobs=[]
for g,rs in groups.items():
    lat=sorted(float(r['lat']) for r in rs)[len(rs)//2]; lon=sorted(float(r['lon']) for r in rs)[len(rs)//2]
    C=xy(lat,lon); best={}
    for dx in (-2,-1,0,1,2):
        for dy in (-2,-1,0,1,2):
            for w,k in G.get((int(C[0]//500)+dx,int(C[1]//500)+dy),[]):
                A=xy(*w['pts'][k][1:]); B=xy(*w['pts'][k+1][1:]); d,t=seg_dist(C,A,B)
                if d>800: continue
                brg=math.degrees(math.atan2(B[0]-A[0],B[1]-A[1]))%360
                key=next((kb for kb in best if abs((brg-kb+180)%360-180)<60),None)
                if key is None or d<best[key][0]:
                    if key is not None: del best[key]
                    best[brg]=(d,w,k,t)
    cw=[]
    for brg,(d,w,k,t) in sorted(best.items(), key=lambda x:x[1][0])[:2]:
        s=upstream(w,k,t,2500)
        cw.append({'bearing':round(brg),'dist_m':round(d),'ref':w['ref'],'start':s,'end':downstream(w,k,t,2500)})
    out[g]={'centre':(lat,lon),'carriageways':cw,'rows':[r['row'] for r in rs]}
    with open(f'runs/{g}.tsv','w') as f:
        f.write('id\tcategory\tdept\tkind\trank\tconfidence\tlat\tlon\n')
        for r in rs: f.write(f"row{r['row']}\t{r['kind']}\t00\tpin\t0\t1\t{r['lat']}\t{r['lon']}\n")
    for j,c in enumerate(cw):
        if c['start']: jobs.append(f"{g} {j} {c['start'][0]:.7f},{c['start'][1]:.7f}")
json.dump(out,open('groups.json','w'),indent=1); open('jobs.txt','w').write('\n'.join(jobs)+'\n')
print('groups',len(out),'jobs',len(jobs),'groups with 2 carriageways',sum(len(v['carriageways'])==2 for v in out.values()),'with none',sum(not v['carriageways'] for v in out.values()))
