# VoltNav Natural: reference inference loop on ONNX Runtime (the Kotlin port mirrors it).
#
#   python -I runtime.py <model dir> <voice.safetensors> <out.wav> "Texte à dire." [int8]
#
# Only numpy, onnxruntime, safetensors and tokenizers: no PyTorch, no Pocket TTS package.
import json
import re
import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from safetensors.numpy import load_file


class Natural:
    def __init__(self, model_dir, voice_path, int8=False, threads=2, seed=0, precision=None):
        d = Path(model_dir)
        self.meta = json.loads((d / "model.json").read_text())
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = threads
        opts.inter_op_num_threads = 1
        suffix = ".int8.onnx" if int8 else ".onnx"

        def load(name):
            if precision and name in precision:
                path = d / (name + (".int8.onnx" if precision[name] == "int8" else ".onnx"))
            else:
                path = d / (name + suffix)
            if not path.exists():
                path = d / (name + ".onnx")
            return ort.InferenceSession(str(path), opts, providers=["CPUExecutionProvider"])

        self.text = load("text_embed")
        self.lm = load("lm_step")
        self.flow = load("flow")
        self.mimi = load("mimi_decoder")
        from tokenizers import Tokenizer
        self.tok = Tokenizer.from_file(str(d / "tokenizer.json"))
        voice = load_file(str(voice_path))
        self.voice = []
        for i in range(self.meta["lm_layers"]):
            cache = voice[f"transformer.layers.{i}.self_attn/cache"]
            end = int(voice[f"transformer.layers.{i}.self_attn/offset"][0])
            self.voice += [np.ascontiguousarray(cache[0, :, :end]), np.ascontiguousarray(cache[1, :, :end])]
        self.rng = np.random.default_rng(seed)

    def prepare(self, text):
        m = self.meta
        text = text.strip()
        text = " ".join(text.translate(str.maketrans(m["replace_characters"])).split())
        text = re.sub(r"([.!?\u2026])\s*[,;:]", r"\1", text)
        text = text.replace("\n", " ").replace("\r", " ").replace("  ", " ")
        if m["remove_semicolons"]:
            text = text.replace(";", ",")
        frames_after_eos = 3 if len(text.split()) <= 4 else 1
        if not text[0].isupper():
            text = text[0].upper() + text[1:]
        core = text.rstrip("\"'”’)]» ")
        closers = text[len(core):].strip()
        if core and core[-1] not in ".!?…":
            text = core.rstrip(",;:-–— ") + "." + closers if core[-1] in ",;:-–—" else text + "."
        return text, frames_after_eos + 2

    def stream(self, text, stop=lambda: False):
        """Yields float32 audio chunks (one per latent frame, 80 ms)."""
        m = self.meta
        text, frames_after_eos = self.prepare(text)
        ids = np.array([self.tok.encode(text).ids], dtype=np.int64)
        pasts = list(self.voice)
        nl = m["lm_layers"]
        names = [f"past_{kv}{i}" for i in range(nl) for kv in "kv"]

        def lm_step(cond, latent):
            feeds = {"cond": cond, "latent": latent, **dict(zip(names, pasts))}
            out = self.lm.run(None, feeds)
            for j in range(2 * nl):
                pasts[j] = np.concatenate([pasts[j], out[2 + j]], axis=1)
            return out[0], out[1]

        emb = self.text.run(None, {"token_ids": ids})[0]
        lm_step(emb, np.zeros((1, 0, m["latent_dim"]), np.float32))
        max_gen = int(np.ceil((ids.shape[1] / m["tokens_per_second"] + m["gen_seconds_padding"]) * 12.5))
        empty = np.zeros((1, 0, m["d_model"]), np.float32)
        latent = np.full((1, 1, m["latent_dim"]), np.nan, np.float32)
        std = np.float32(m["temperature"] ** 0.5)
        mn = m["mimi_layers"]
        mnames = [f"past_{kv}{i}" for i in range(mn) for kv in "kv"]
        mpasts = [np.zeros((1, 0, m["mimi_kv_heads"], m["mimi_head_dim"]), np.float32) for _ in range(2 * mn)]
        states = [np.zeros(s["shape"], np.float32) for s in m["conv_states"]]
        snames = [f"state{i}" for i in range(len(states))]
        offset = 0
        fade = np.linspace(0, 1, m["sample_rate"] // 200, dtype=np.float32)
        eos_step = None
        steps = m["lsd_steps"]
        for step in range(max_gen):
            if stop():
                return
            hidden, eos = lm_step(empty, latent)
            if eos[0, 0] > m["eos_threshold"] and eos_step is None and step >= m["min_frames_before_eos"]:
                eos_step = step
            if eos_step is not None and step >= eos_step + frames_after_eos:
                return
            x = (self.rng.standard_normal((1, m["latent_dim"])) * std).astype(np.float32)
            for i in range(steps):
                s = np.full((1, 1), i / steps, np.float32)
                t = np.full((1, 1), (i + 1) / steps, np.float32)
                x = x + self.flow.run(None, {"hidden": hidden, "s": s, "t": t, "x": x})[0] / steps
            latent = x[:, None, :]
            feeds = {"latent": latent, "offset": np.array(offset, np.int64),
                     **dict(zip(mnames, mpasts)), **dict(zip(snames, states))}
            out = self.mimi.run(None, feeds)
            audio = out[0][0, 0]
            for j in range(2 * mn):
                # Keep the attention window only: older keys are masked anyway.
                mpasts[j] = np.concatenate([mpasts[j], out[1 + j]], axis=1)[:, -m["mimi_context"]:]
            states = out[1 + 2 * mn:]
            offset += m["mimi_steps_per_latent"]
            if fade is not None:
                audio = audio.copy()
                audio[: fade.size] *= fade
                fade = None
            yield audio


def main():
    model_dir, voice, wav, text = sys.argv[1:5]
    int8 = len(sys.argv) > 5 and sys.argv[5] == "int8"
    tts = Natural(model_dir, voice, int8=int8)
    t0 = time.time()
    first = None
    chunks = []
    for c in tts.stream(text):
        if first is None:
            first = time.time() - t0
        chunks.append(c)
    total = time.time() - t0
    audio = np.concatenate(chunks)
    import soundfile as sf
    sf.write(wav, audio, tts.meta["sample_rate"])
    print(json.dumps(dict(first_ms=round(first * 1000), total_ms=round(total * 1000),
                          audio_s=round(audio.size / tts.meta["sample_rate"], 2))))


if __name__ == "__main__":
    main()
