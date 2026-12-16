# Parity check: VoltNav ONNX graphs vs the reference Pocket TTS PyTorch modules.
#   python -I parity.py <model dir> <voice.safetensors>
import sys, copy, json
import numpy as np, torch, onnxruntime as ort
from pocket_tts.models.tts_model import TTSModel
from pocket_tts.modules.stateful_module import init_states, increment_steps
d, voice = sys.argv[1], sys.argv[2]
suffix = sys.argv[3] if len(sys.argv) > 3 else ".onnx"
model = TTSModel.load_model(language="french"); model.eval()
lm = model.flow_lm
S = lambda n: ort.InferenceSession(f"{d}/{n}{suffix}", providers=["CPUExecutionProvider"])
text, lmo, mimi = S("text_embed"), S("lm_step"), S("mimi_decoder")
state = model.get_state_for_audio_prompt(voice)
ids = model.flow_lm.conditioner.prepare("Prenez la sortie vers Lille.")
names = [f"past_{kv}{i}" for i in range(6) for kv in "kv"]
pasts = []
for i in range(6):
    st = state[f"flow_lm.transformer.layers.{i}.self_attn"] if f"flow_lm.transformer.layers.{i}.self_attn" in state else state[f"transformer.layers.{i}.self_attn"]
    e = int(st["offset"][0]); pasts += [st["cache"][0, :, :e].numpy(), st["cache"][1, :, :e].numpy()]
model._expand_kv_cache(state, 400)
res = {}
with torch.no_grad():
    emb_t = lm.conditioner(ids)
    emb_o = text.run(None, {"token_ids": ids.numpy()})[0]
    res["text_embed"] = float(np.abs(emb_o - emb_t.numpy()).max())
    seq = torch.empty(1, 0, 32)
    ref = lm.out_norm(lm.transformer(torch.cat([emb_t, lm.input_linear(seq)], 1), state))[:, -1]
    increment_steps(lm, state, increment=emb_t.shape[1])
    out = lmo.run(None, {"cond": emb_o, "latent": np.zeros((1, 0, 32), np.float32), **dict(zip(names, pasts))})
    res["lm_text_hidden"] = float(np.abs(out[0] - ref.numpy()).max())
    pasts = [np.concatenate([p, n], 1) for p, n in zip(pasts, out[2:])]
    lat = torch.full((1, 1, 32), float("nan")); diffs = []
    for step in range(5):
        x = torch.where(torch.isnan(lat), lm.bos_emb, lat)
        ref = lm.out_norm(lm.transformer(lm.input_linear(x), state))[:, -1]
        eos_ref = lm.out_eos(ref)
        increment_steps(lm, state, increment=1)
        out = lmo.run(None, {"cond": np.zeros((1, 0, 1024), np.float32), "latent": lat.numpy(), **dict(zip(names, pasts))})
        diffs.append(float(np.abs(out[0] - ref.numpy()).max())); diffs.append(float(abs(out[1] - eos_ref.numpy()).max()))
        pasts = [np.concatenate([p, n], 1) for p, n in zip(pasts, out[2:])]
        lat = torch.randn(1, 1, 32)
    res["lm_steps_max"] = max(diffs)
    # Mimi: 40 frames, longer than the 250-position window (16 per frame).
    ms = init_states(model.mimi, batch_size=1, sequence_length=1000)
    meta = json.load(open(f"{d}/model.json"))
    states = [np.zeros(s["shape"], np.float32) for s in meta["conv_states"]]
    mp = [np.zeros((1, 0, 8, 64), np.float32) for _ in range(4)]
    mn = [f"past_{kv}{i}" for i in range(2) for kv in "kv"]; sn = [f"state{i}" for i in range(len(states))]
    worst = 0.0; offset = 0
    for f in range(40):
        z = torch.randn(1, 1, 32)
        ref = model.mimi.decode_from_latent(z * lm.emb_std + lm.emb_mean, ms)
        increment_steps(model.mimi, ms, increment=16)
        out = mimi.run(None, {"latent": z.numpy(), "offset": np.array(offset, np.int64), **dict(zip(mn, mp)), **dict(zip(sn, states))})
        worst = max(worst, float(np.abs(out[0] - ref.numpy()).max()))
        mp = [np.concatenate([p, n], 1)[:, -250:] for p, n in zip(mp, out[1:5])]; states = out[5:]; offset += 16
    res["mimi_40_frames_max"] = worst
print(json.dumps(res))
