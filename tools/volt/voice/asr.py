import sys, glob, os, json, re, unicodedata
import numpy as np, soundfile as sf
from scipy.signal import resample_poly
from faster_whisper import WhisperModel
import jiwer
from num2words import num2words
sys.path.insert(0, os.path.dirname(__file__)); from corpus import PHRASES
m = WhisperModel('medium', device='cpu', compute_type='int8', cpu_threads=4)
def words(m):
    return num2words(int(m.group(0)), lang='fr')
def norm(t):
    # Whisper writes "300 m", "18%": spell numbers and units so they compare with the spelled reference.
    t = t.lower().replace('’', "'").replace('œ', 'oe')
    t = re.sub(r"(\d)\s?%", r"\1 pour cent", t)
    t = re.sub(r"(\d)\s?km\b", r"\1 kilomètres", t)
    t = re.sub(r"(\d)\s?m\b", r"\1 mètres", t)
    t = re.sub(r"\b([a-z])(\d+)\b", r"\1 \2", t)
    t = re.sub(r"\d+", words, t)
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
        hits = [n for n in names if strip(norm(n)).replace('-', ' ') in h]
        res.append(dict(id=pid, ref=text, hyp=hyp, wer=jiwer.wer(strip(norm(text)).replace('-', ' '), h), names=names, hits=hits))
    out[eng] = res
    tot = sum(len(r['names']) for r in res); hit = sum(len(r['hits']) for r in res)
    print(eng, 'WER moyen', round(sum(r['wer'] for r in res) / len(res), 3), 'noms', f'{hit}/{tot}', flush=True)
json.dump(out, open(os.environ.get('ASR_OUT','/tmp/voice/out/asr.json'), 'w'), ensure_ascii=False, indent=1)
