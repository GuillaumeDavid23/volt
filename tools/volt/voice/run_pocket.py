# Pocket TTS (Kyutai) bench on CPU: python run_pocket.py <french|french_24l> <tag> <threads> <q|n>
# Needs: pip install pocket-tts soundfile (torch CPU). Writes $VOICE_OUT-style wav files for asr.py.
import sys, os, time, json
import torch, soundfile as sf, numpy as np
sys.path.insert(0, '/home/user/volt/tools/volt/voice'); from corpus import PHRASES
from pocket_tts import TTSModel
from pocket_tts.main import get_default_voice_for_language
lang, tag, threads, quant = sys.argv[1], sys.argv[2], int(sys.argv[3]), sys.argv[4] == 'q'
torch.set_num_threads(threads)
t0 = time.time(); m = TTSModel.load_model(language=lang, quantize=quant); load = time.time() - t0
voice = m.get_state_for_audio_prompt(get_default_voice_for_language(lang, None, None))
sr = m.config.mimi.sample_rate
out = f'/tmp/voice/out/{tag}'; os.makedirs(out, exist_ok=True)
rows = []
for pid, text, names in PHRASES:
    t = time.time(); first = None; chunks = []
    for c in m.generate_audio_stream(model_state=voice, text_to_generate=text):
        if first is None: first = time.time() - t
        chunks.append(c.detach().cpu().numpy().reshape(-1))
    total = time.time() - t
    a = np.concatenate(chunks); sf.write(f'{out}/{pid}.wav', a, sr)
    rows.append((pid, round(first*1000), round(total*1000), round(len(a)/sr, 2)))
f = sorted(r[1] for r in rows[1:]); tt = sorted(r[2] for r in rows[1:]); rtf = sorted(r[2]/1000/r[3] for r in rows[1:])
res = dict(tag=tag, lang=lang, threads=threads, quant=quant, load_s=round(load,1), warm_first_ms=rows[0][1],
           first_p50=f[len(f)//2], first_max=f[-1], total_p50=tt[len(tt)//2], total_max=tt[-1], rtf_p50=round(rtf[len(rtf)//2],2))
print(json.dumps(res)); json.dump(dict(summary=res, rows=rows), open(f'/tmp/ptbench/{tag}.json','w'))
