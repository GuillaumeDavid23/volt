import sys, glob, os, json, re, unicodedata
import numpy as np, soundfile as sf
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
import jiwer
sys.path.insert(0, os.path.dirname(__file__)); from corpus import PHRASES
m = WhisperModel('medium', device='cpu', compute_type='int8', cpu_threads=4)
def norm(t):
    t = t.lower().replace('’', "'")
    t = re.sub(r"[^\w\s'-]", ' ', t)
    return ' '.join(t.split())
def strip(t): return ''.join(c for c in unicodedata.normalize('NFD', t) if unicodedata.category(c) != 'Mn')
out = {}
for eng in sys.argv[1:]:
    res = []
    for pid, text, names in PHRASES:
        a, sr = sf.read(os.environ.get('VOICE_OUT', '/tmp/voice/out') + f'/{eng}/{pid}.wav', dtype='float32')
        a = resample_poly(a, 16000, sr) if sr != 16000 else a
        segs, _ = m.transcribe(a, language='fr', beam_size=5, condition_on_previous_text=False)
        hyp = ' '.join(s.text for s in segs).strip()
        h = strip(norm(hyp)).replace('-', ' ')
        hits = [n for n in names if strip(n).replace('-', ' ') in h]
        res.append(dict(id=pid, ref=text, hyp=hyp, wer=jiwer.wer(strip(norm(text)).replace('-', ' '), h), names=names, hits=hits))
    out[eng] = res
    tot = sum(len(r['names']) for r in res); hit = sum(len(r['hits']) for r in res)
    print(eng, 'WER moyen', round(sum(r['wer'] for r in res) / len(res), 3), 'noms', f'{hit}/{tot}', flush=True)
json.dump(out, open(os.environ.get('ASR_OUT','/tmp/voice/out/asr.json'), 'w'), ensure_ascii=False, indent=1)
