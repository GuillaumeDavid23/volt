import json,sys
def load(p):
    d=json.load(open(p))['results']
    return {(r['scenario'],r['route'],r['vehicle'],r['soc'],r['season']):r for r in d}
def raises(r):
    return sum(1 for l in r.get('engineLog',[]) if l.startswith('route check short'))
def fmt(r):
    if r is None: return '-'
    if r['status']!='ok': return 'X '+r['reason'].split('(')[-1].rstrip(')')[:18]+f" r{raises(r)}"
    return f"{len(r['stops'])}st {r['arrivalPct']:.0f}% {r['totalS']/3600:.2f}h ch{r['chargeS']/60:.0f}m r{raises(r)}"
a=load(sys.argv[1]); b=load(sys.argv[2])
filt=sys.argv[3:] 
for k in sorted(a, key=lambda k:(k[0],k[1],k[2],k[4],k[3])):
    if filt and k[0] not in filt: continue
    print(f"{k[0][:8]:8} {k[1][:5]:5} {k[2][-8:]:8} {k[4][:3]} {k[3]:3}  {fmt(a[k]):34} | {fmt(b.get(k))}")
