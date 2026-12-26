import osmium, random, math, sys
# Validation set distinct from the tuning sets (seed 2026, other towns, Abbeville area wider than urb).
CITIES={'abbeville':(50.105,1.833,8,2,12),'boulogne':(50.726,1.614,4,1.5,6),'calais':(50.951,1.858,4,1.5,6),
        'stquentin':(49.847,3.287,4,1.5,6),'bethune':(50.530,2.640,4,1.5,6),'beauvais':(49.430,2.081,4,1.5,6),
        'stomer':(50.750,2.252,4,1.5,6)}
OK={'residential','tertiary','secondary','primary','unclassified','living_street'}
pts={c:[] for c in CITIES}
def d(a,b): return 6371*math.hypot(math.radians(b[0]-a[0]), math.radians(b[1]-a[1])*math.cos(math.radians(a[0])))
class H(osmium.SimpleHandler):
    def way(self,w):
        if w.tags.get('highway') not in OK: return
        for i,n in enumerate(w.nodes):
            if i%4 or not n.location.valid(): continue
            p=(n.lat,n.lon)
            for c,cc in CITIES.items():
                if d(p,cc[:2])<cc[2]: pts[c].append(p)
H().apply_file(sys.argv[1], locations=True)
random.seed(2026)
print('#id\tcategory\tvehicle\tlat1\tlon1\tlat2\tlon2\tnote')
for c,P in pts.items():
    n = 40 if c=='abbeville' else 20; k=0; tries=0; lo,hi=CITIES[c][3:]
    while k<n and tries<20000 and P:
        tries+=1; a,b=random.choice(P),random.choice(P)
        if lo<=d(a,b)<=hi:
            k+=1; print(f'val-{c}-{k:02d}\turban\tcar\t{a[0]:.6f}\t{a[1]:.6f}\t{b[0]:.6f}\t{b[1]:.6f}\t{c}')
    print(c,len(P),k,file=sys.stderr)
