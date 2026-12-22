import re,glob,statistics as st,math
def parse(f):
    s=open(f).read(); d={}
    sc=s.split('SCREEN',1)[1] if 'SCREEN' in s else ''
    kl=s.split('KEEP_LEADER',1)[1] if 'KEEP_LEADER' in s else ''
    for name in ['shown_first','relevant_durable','top1_settled','top5_settled']:
        m=re.search(name+r' n (\d+) p50 (\d+) p95 (\d+)',sc.split('KEEP_LEADER')[0]); 
        if m: d[name+'_p95']=int(m.group(3))
    m=re.search(r'total_s (\d+)',s); d['blank_s']=int(m.group(1))
    m=re.search(r'cpu_s (\d+)',s); d['cpu_s']=int(m.group(1))
    m=re.search(r'final first row right (\d+) \(without: (\d+)\)',s); d['top1_right']=int(m.group(2)); d['kl_top1_right']=int(m.group(1))
    m=re.search(r'top1_settled n \d+ p50 \d+ p95 (\d+)',kl); d['kl_top1_settled_p95']=int(m.group(1))
    m=re.search(r'  300 ms  relevant_durable ([\d.]+) %',sc); d['durable_by300']=float(m.group(1))
    return d
for cfg in ['k150_S0','k150_S35','k300_S0','k300_S3']:
    runs=[parse(f) for f in sorted(glob.glob(f'/tmp/exp51/r[123]_{cfg}.out')) if 'KEEP_LEADER' in open(f).read()]
    print(f'== {cfg} (n={len(runs)})')
    for k in runs[0]:
        v=[r[k] for r in runs]; m=st.mean(v)
        ci = 4.303*st.stdev(v)/math.sqrt(len(v)) if len(v)==3 else (12.71*st.stdev(v)/math.sqrt(2) if len(v)==2 else float('nan'))
        print(f'  {k:22s} {m:8.1f} ± {ci:6.1f}   {v}')
