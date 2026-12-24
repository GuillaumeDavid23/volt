# Signed lateral offset (m, + = right of travel) of every planned stop vs the base route, against its real detour.
import json,sys,re,math,glob,os
res=sys.argv[1]; routes=sys.argv[2]
d=json.load(open(res))['results']
def load(fid):
    j=json.load(open(os.path.join(routes,fid+'.json')))
    return j.get('profile')
seen={}
for r in d:
    base=load(f"{r['scenario']}-{r['route']}")
    if not base: continue
    stops={}
    for l in r.get('engineLog',[]):
        for m in re.finditer(r"km(\d+) d([\d.]+) (\d+)kW [^\[]*\[([^|]+)\|([^|]*)\|([-\d.]+),([-\d.]+)\]",l):
            stops[m.group(4)]=(float(m.group(1)),float(m.group(2)),m.group(5),float(m.group(6)),float(m.group(7)))
        if l.startswith('detours on'):
            for m in re.finditer(r"(\S+) est([-\d.]+) real([-\d.]+)",l):
                sid=m.group(1)
                if sid in stops and (r['scenario'],r['route'],sid) not in seen:
                    seen[(r['scenario'],r['route'],sid)]=(stops[sid],float(m.group(2)),float(m.group(3)),base)
out=[]
for (sc,rt,sid),(st,est,real,base) in seen.items():
    lat,lon=st[3],st[4]
    best=None
    coslat=math.cos(math.radians(lat))
    for i in range(len(base)-1):
        a=base[i];b=base[i+1]
        ax,ay=(a[1]-lon)*111320*coslat,(a[0]-lat)*110540
        bx,by=(b[1]-lon)*111320*coslat,(b[0]-lat)*110540
        dx,dy=bx-ax,by-ay; L2=dx*dx+dy*dy
        if L2==0: continue
        t=max(0,min(1,-(ax*dx+ay*dy)/L2)); px,py=ax+t*dx,ay+t*dy
        dist=math.hypot(px,py)
        if best is None or dist<best[0]:
            cross=dx*(-ay)-dy*(-ax)  # point relative to a, sign
            seglen=math.sqrt(L2); dts=(b[3]-a[3]) if b[3] is not None and a[3] is not None else None
            v=(seglen/dts*3.6) if dts else None
            best=(dist, -1 if cross>0 else 1, v)
    out.append((real-est,sc,rt,sid,st[2][:34],est,real,best[0]*best[1],best[2]))
out.sort(reverse=True)
if len(sys.argv)>3:
    c={}
    for o in out:
        flag=(o[8] or 0)>=90 and -150<o[7]<0; bad=o[0]>15
        c[(flag,bad)]=c.get((flag,bad),0)+1
    print("aire d'en face suspectée & détour réel >15 km:",c.get((True,True),0),"| suspectée & ok:",c.get((True,False),0),"| non suspectée & >15 km:",c.get((False,True),0),"| non suspectée & ok:",c.get((False,False),0))
    sys.exit()
print(f"{'excess':>7} {'scenario':8} {'route':6} {'name':34} {'est':>5} {'real':>6} {'side_m':>7} {'kmh':>5}")
for o in out:
    print(f"{o[0]:7.1f} {o[1][:8]:8} {o[2][:6]:6} {o[4]:34} {o[5]:5.1f} {o[6]:6.1f} {o[7]:7.0f} {o[8] or 0:5.0f}")
