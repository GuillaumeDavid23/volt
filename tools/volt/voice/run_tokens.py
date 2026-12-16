# sherpa-onnx 2.x, Piper model, phonemes from an external espeak-ng process (tokens field).
import sys, os, time, wave, subprocess, numpy as np, sherpa_onnx as so
sys.path.insert(0, os.path.dirname(__file__)); from corpus import PHRASES
d = os.environ.get("VOICE_MODELS", "/tmp/voice/models") + "/vits-piper-fr_FR-siwis-medium"; outdir = os.environ.get("VOICE_OUT", "/tmp/voice/out") + "/piper-siwis-medium-ext"; os.makedirs(outdir, exist_ok=True)
tok = {l.rsplit(' ', 1)[0] for l in open(f"{d}/tokens.txt", encoding='utf-8').read().split('\n') if l}
mc = so.OfflineTtsModelConfig(num_threads=2, provider="cpu")
mc.vits = so.OfflineTtsVitsModelConfig(model=f"{d}/fr_FR-siwis-medium.onnx", tokens=f"{d}/tokens.txt")
tts = so.OfflineTts(so.OfflineTtsConfig(model=mc))
mode = sys.argv[1] if len(sys.argv) > 1 else 'tokens'
for pid, text, _ in PHRASES:
    ipa = subprocess.run(['espeak-ng', '-q', '--ipa', '-v', 'fr-fr', text], capture_output=True, text=True).stdout.strip()
    g = so.GenerationConfig(); g.sid = 0
    if mode == 'tokens': g.tokens = [[c for c in ipa if c in tok]]
    else: g.phoneme_codepoints = [[ord(c) for c in ipa if c in tok]]
    t0 = time.perf_counter(); a = tts.generate(text, g); s = np.asarray(a.samples, dtype=np.float32)
    print(pid, round(len(s) / max(a.sample_rate, 1), 2), round(time.perf_counter() - t0, 3))
    with wave.open(f"{outdir}/{pid}.wav", "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(a.sample_rate); w.writeframes((np.clip(s, -1, 1) * 32767).astype(np.int16).tobytes())
