import csv, math, collections, json
import numpy as np
from sklearn.linear_model import LogisticRegression
from sklearn.metrics import roc_auc_score
def dist(a,b,c,e):
    k=math.pi/180; return 6371000*math.hypot((e-b)*k*math.cos((a+c)/2*k),(c-a)*k)
def wil(k,n,z=1.96):
    if n<=0: return (0,0)
    p=k/n; den=1+z*z/n; mid=(p+z*z/(2*n))/den; h=z*math.sqrt(max(0,p*(1-p)/n+z*z/(4*n*n)))/den; return (round(mid-h,2),round(mid+h,2))
R=[x for x in csv.DictReader(open('feat_all.tsv'),delimiter='\t') if x['has_truth']=='1']
# pins & truth
pins={}; ent=collections.defaultdict(list)
for f in ('/home/user/pd/acc/c6/corpus6.tsv','/home/user/pd/c7/corpus7.tsv'):
    for s in csv.DictReader(open(f),delimiter='\t'): pins[s['id']]=(float(s['lat']),float(s['lon']),s['dept'],s.get('stratum',''))
for f in ('/home/user/pd/acc/c6/corpus6_entrances.tsv','/home/user/pd/c7t/corpus7_entrances.tsv'):
    for r in csv.DictReader(open(f),delimiter='\t'):
        if r['lat'] and r['kind'] in ('client','client?'): ent[r['id']].append((float(r['lat']),float(r['lon'])))
def X(r):
    d=int(r['dist_pin'])
    return [d<50, 50<=d<100, d>=100, int(r['road_between']), int(r['restricted']), r['dir']=='sortie',
            min(int(r['n_ent']),10)/10, math.log1p(int(r['lot_area']))/12, int(r['lot_d'])==0]
names=['d<50','d50-100','d>=100','road_between','restricted','exit_only','n_ent','log_area','lot_contains_pin']
y=np.array([int(r['ok']) for r in R]); Xa=np.array([X(r) for r in R],dtype=float)
lots=collections.Counter((r['site'],r['lot']) for r in R); w=np.array([1/lots[(r['site'],r['lot'])] for r in R])
deps=sorted({r['dept'] for r in R})
# deterministic rule D
def ruleD(r):
    if r['restricted']=='1' or r['dir']=='sortie' or r['road_between']=='1': return 0.0
    d=int(r['dist_pin']); return 3 if d<50 else 2 if d<100 else 1
# LODO logistic
pl=np.zeros(len(R)); pd_=np.zeros(len(R))
for dpt in deps:
    tr=np.array([r['dept']!=dpt for r in R]); te=~tr
    m=LogisticRegression(max_iter=1000).fit(Xa[tr],y[tr],sample_weight=w[tr]); pl[te]=m.predict_proba(Xa[te])[:,1]
    # D calibrated on train: rate per D-level
    lev=np.array([ruleD(r) for r in R])
    for L in set(lev):
        sel=tr&(lev==L); rate=(y[sel]*w[sel]).sum()/w[sel].sum() if w[sel].sum() else 0
        pd_[te&(lev==L)]=rate if L>0 else 0
out={}
for name,p in (('D',pd_),('logit',pl)):
    auc=roc_auc_score(y,p,sample_weight=w); brier=float(np.average((p-y)**2,weights=w))
    tab=[]
    for lo,hi in ((0,.2),(.2,.4),(.4,.6),(.6,.7),(.7,.8),(.8,.9),(.9,1.01)):
        s=(p>=lo)&(p<hi)
        if s.sum(): tab.append((f"{lo}-{hi}",int(s.sum()),round(float(w[s].sum()),1),round(float((y[s]*w[s]).sum()/w[s].sum()),2),round(float(p[s].mean()),2)))
    out[name]=dict(auc=round(auc,3),brier=round(brier,3),bins=tab)
    print(name,'AUC',round(auc,3),'Brier',round(brier,3))
    for t in tab: print('   bin',t[0],'n',t[1],'lots(eff)',t[2],'observed',t[3],'predicted',t[4])
# site-level selective precision
sites=sorted({r['site'] for r in R})
allsites=[s for s in ent if s in pins]
def pin_ok(s): return min(dist(pins[s][0],pins[s][1],*e) for e in ent[s])<=30
print('sites with truth & candidates',len(sites),'| all sites with client truth',len(allsites),'pin ok',sum(pin_ok(s) for s in allsites))
for name,p in (('D',pd_),('logit',pl)):
    for t in (0.6,0.7,0.8,0.9):
        best={}
        for r,pp in zip(R,p):
            if pp>=t and (r['site'] not in best or pp>best[r['site']][0]): best[r['site']]=(pp,r)
        changed=len(best); good=sum(int(r['ok']) for _,r in best.values())
        gains=sum(1 for s,(_,r) in best.items() if r['ok']=='1' and not pin_ok(s)); losses=sum(1 for s,(_,r) in best.items() if r['ok']=='0' and pin_ok(s))
        print(f"{name} t={t}: sites changed {changed}, right {good} {wil(good,changed)}, gains vs pin {gains}, losses {losses}, net {gains-losses}")
m=LogisticRegression(max_iter=1000).fit(Xa,y,sample_weight=w); print(dict(zip(names,np.round(m.coef_[0],2))))
json.dump(out,open('calib_q3i.json','w'),indent=1)
