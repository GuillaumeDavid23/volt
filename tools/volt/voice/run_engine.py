import sys, time, json, resource, os, wave
import numpy as np, sherpa_onnx as so
sys.path.insert(0, os.path.dirname(__file__)); from corpus import PHRASES
M = os.environ.get("VOICE_MODELS", "/tmp/voice/models")
name, threads, outdir = sys.argv[1], int(sys.argv[2]), sys.argv[3]
os.makedirs(outdir, exist_ok=True)
ENGINES = {
 "piper-siwis-medium": ("vits", "vits-piper-fr_FR-siwis-medium", "fr_FR-siwis-medium.onnx", 0),
 "piper-siwis-low": ("vits", "vits-piper-fr_FR-siwis-low", "fr_FR-siwis-low.onnx", 0),
 "piper-upmc-medium-jessica": ("vits", "vits-piper-fr_FR-upmc-medium", "fr_FR-upmc-medium.onnx", 0),
 "piper-upmc-medium-pierre": ("vits", "vits-piper-fr_FR-upmc-medium", "fr_FR-upmc-medium.onnx", 1),
 "piper-gilles-low": ("vits", "vits-piper-fr_FR-gilles-low", "fr_FR-gilles-low.onnx", 0),
 "kokoro-fp32-siwis": ("kokoro", "kokoro-multi-lang-v1_0", "model.onnx", 30),
 "kokoro-int8-siwis": ("kokoro", "kokoro-int8-multi-lang-v1_0", "model.int8.onnx", 30),
}
# Optional "id<TAB>text" file: same phrases after SpeechNormalizer, to measure its effect.
TEXTS = dict(l.split('\t', 1) for l in open(os.environ["CORPUS_TEXTS"], encoding="utf-8").read().splitlines()) \
    if os.environ.get("CORPUS_TEXTS") else {}
kind, d, model, sid = ENGINES[name]; d = f"{M}/{d}"
mc = so.OfflineTtsModelConfig(num_threads=threads, provider="cpu")
if kind == "vits":
    mc.vits = so.OfflineTtsVitsModelConfig(model=f"{d}/{model}", tokens=f"{d}/tokens.txt", data_dir=f"{d}/espeak-ng-data")
else:
    mc.kokoro = so.OfflineTtsKokoroModelConfig(model=f"{d}/{model}", voices=f"{d}/voices.bin", tokens=f"{d}/tokens.txt",
        data_dir=f"{d}/espeak-ng-data", dict_dir=f"{d}/dict", lexicon=f"{d}/lexicon-us-en.txt", lang="fr")
t0 = time.perf_counter(); tts = so.OfflineTts(so.OfflineTtsConfig(model=mc, max_num_sentences=1)); load = time.perf_counter() - t0
tts.generate("Bonjour.", sid=sid)  # warm-up
rows = []
for pid, text, _ in PHRASES:
    text = TEXTS.get(pid, text)
    t0 = time.perf_counter(); a = tts.generate(text, sid=sid, speed=1.0); gen = time.perf_counter() - t0
    s = np.asarray(a.samples, dtype=np.float32); dur = len(s) / a.sample_rate
    with wave.open(f"{outdir}/{pid}.wav", "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(a.sample_rate)
        w.writeframes((np.clip(s, -1, 1) * 32767).astype(np.int16).tobytes())
    rows.append(dict(id=pid, gen_s=gen, audio_s=dur, rtf=gen / dur))
model_mb = sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(d) for f in fs) / 1e6
print(json.dumps(dict(engine=name, threads=threads, load_s=load, sr=a.sample_rate, pack_mb=model_mb,
    onnx_mb=os.path.getsize(f"{d}/{model}") / 1e6, peak_rss_mb=resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024, rows=rows)))
