# VoltNav Natural bench on the voice corpus (CPU): latency P50/P95/P99, RTF, peak RSS.
#   python -I bench.py <model dir> <voice> <out dir> <tag> <threads> <lm,flow,mimi precision e.g. int8,int8,fp32>
import json, os, resource, sys, time
import numpy as np, soundfile as sf
here = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, here); sys.path.insert(0, os.path.join(here, ".."))
from runtime import Natural
from corpus import PHRASES
d, voice, out, tag, threads, prec = sys.argv[1:7]
prec = dict(zip(("lm_step", "flow", "mimi_decoder"), prec.split(",")))
seed = int(os.environ.get("SEED", "0")); t = time.time(); tts = Natural(d, voice, threads=int(threads), precision=prec, seed=seed); load = time.time() - t
os.makedirs(f"{out}/{tag}", exist_ok=True)
rows = []
for pid, text, _ in PHRASES:
    t = time.time(); first = None; chunks = []
    for c in tts.stream(text):
        if first is None: first = time.time() - t
        chunks.append(c)
    total = time.time() - t
    a = np.concatenate(chunks); sf.write(f"{out}/{tag}/{pid}.wav", a, 24000)
    rows.append((pid, first * 1000, total * 1000, a.size / 24000))
warm = rows[1:]
pc = lambda v, q: round(float(np.percentile(v, q)))
f = [r[1] for r in warm]; tt = [r[2] for r in warm]; rtf = [r[2] / 1000 / r[3] for r in warm]
res = dict(tag=tag, threads=int(threads), precision=prec, load_s=round(load, 2), cold_first_ms=round(rows[0][1]),
           first_p50=pc(f, 50), first_p95=pc(f, 95), first_p99=pc(f, 99), total_p50=pc(tt, 50), total_p95=pc(tt, 95),
           total_max=round(max(tt)), rtf_p50=round(float(np.median(rtf)), 2), rtf_max=round(max(rtf), 2),
           peak_rss_mb=round(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024))
print(json.dumps(res)); json.dump(dict(summary=res, rows=rows), open(f"{out}/{tag}.json", "w"), indent=1)
