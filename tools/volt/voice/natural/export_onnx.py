# VoltNav Natural: export a Pocket TTS language model to ONNX graphs for Android.
#
#   python -I export_onnx.py <out dir> [language=french] [revision]
#
# Weights come from the official repository kyutai/pocket-tts-without-voice-cloning
# (CC BY 4.0). The Mimi encoder is never exported: VoltNav ships no voice cloning,
# only the precomputed voice states published by Kyutai (estelle.safetensors).
#
# Graphs (all float32, batch 1):
#   text_embed.onnx  token_ids[1,T] int64 -> emb[1,T,D]
#   lm_step.onnx     cond[1,C,D], latent[1,L,32] (NaN = BOS), past_k{i}/past_v{i}[1,P,H,Dh]
#                    -> hidden[1,D], eos_logit[1,1], new_k{i}/new_v{i}[1,C+L,H,Dh]
#                    The runtime appends new_k/new_v to its own cache (past-KV pattern,
#                    no in-graph scatter): RoPE offset and causal mask come from P.
#   flow.onnx        hidden[1,D], s[1,1], t[1,1], x[1,32] -> v[1,32]   (one LSD step)
#   mimi_decoder.onnx latent[1,F,32] (normalized), offset[] int64, past_k{i}/past_v{i}[1,P,8,64],
#                    conv states -> audio[1,1,F*1920], new_k{i}/new_v{i}, new conv states
import json
import sys
from pathlib import Path

import torch
import torch.nn.functional as F
from torch import nn

from pocket_tts.models.tts_model import TTSModel
from pocket_tts.modules.conv import StreamingConv1d, StreamingConvTranspose1d
from pocket_tts.modules.rope import apply_rope
from pocket_tts.modules.seanet import SEANetResnetBlock
from pocket_tts.modules.stateful_module import init_states

OPSET = 18


def attend(attn, x, past_k, past_v, offset, context):
    """StreamingMultiheadAttention with an explicit past: returns (out, k_new, v_new)."""
    b, t, _ = x.shape
    d = attn.dim_per_head
    projected = attn.in_proj(x)
    q = projected[..., : attn.attn_dim].view(b, t, attn.num_heads, d)
    kv = projected[..., attn.attn_dim :].view(b, t, 2, attn.num_kv_heads, d)
    k, v = torch.unbind(kv, dim=2)
    q, k = apply_rope(q, k, offset=offset, max_period=attn.rope.max_period)
    keys = torch.cat([past_k, k], dim=1).transpose(1, 2)
    values = torch.cat([past_v, v], dim=1).transpose(1, 2)
    p = past_k.shape[1]
    pos_q = torch.arange(t, dtype=torch.long) + p
    pos_k = torch.arange(p + t, dtype=torch.long)
    delta = pos_q[:, None] - pos_k[None, :]
    mask = delta >= 0
    if context is not None:
        # The runtime keeps a window of past keys; positions are relative to it,
        # so the context test stays exact as long as the window holds >= context keys.
        mask = mask & (delta < context)
    out = F.scaled_dot_product_attention(q.transpose(1, 2), keys, values, mask[None, None])
    out = attn.out_proj(out.transpose(1, 2).reshape(b, t, -1))
    return out, k, v


def run_layers(layers, x, pasts, offset, context):
    news = []
    for i, layer in enumerate(layers):
        h = layer.norm1(x)
        upd, k, v = attend(layer.self_attn, h, pasts[2 * i], pasts[2 * i + 1], offset, context)
        x = x + layer.layer_scale_1(upd)
        x = layer._ff_block(x)
        news += [k, v]
    return x, news


class TextEmbed(nn.Module):
    def __init__(self, cond):
        super().__init__()
        self.cond = cond

    def forward(self, token_ids):
        return self.cond(token_ids)


class LmStep(nn.Module):
    def __init__(self, flow_lm):
        super().__init__()
        self.lm = flow_lm

    def forward(self, cond, latent, *pasts):
        lm = self.lm
        latent = torch.where(torch.isnan(latent), lm.bos_emb, latent)
        x = torch.cat([cond, lm.input_linear(latent)], dim=1)
        offset = pasts[0].shape[1]
        x, news = run_layers(lm.transformer.layers, x, pasts, offset, None)
        last = lm.out_norm(x)[:, -1]
        return (last, lm.out_eos(last), *news)


class FlowStep(nn.Module):
    def __init__(self, flow_net):
        super().__init__()
        self.net = flow_net

    def forward(self, hidden, s, t, x):
        return self.net(hidden, s, t, x)


def conv_states(mimi):
    """Names of the decoder-side streaming conv states, in a fixed order."""
    st = init_states(mimi, batch_size=1, sequence_length=1)
    names = []
    for mn in sorted(st):
        if mn.startswith(("decoder.", "upsample.")):
            for key in sorted(st[mn]):
                if key in ("previous", "partial"):
                    names.append((mn, key, list(st[mn][key].shape)))
    return names


class MimiDecode(nn.Module):
    def __init__(self, mimi, emb_std, emb_mean, layout):
        super().__init__()
        self.mimi = mimi
        self.register_buffer("emb_std", emb_std.clone())
        self.register_buffer("emb_mean", emb_mean.clone())
        self.layout = layout
        self.index = {(mn, key): i for i, (mn, key, _) in enumerate(layout)}
        self.names = {m: n for n, m in mimi.named_modules()}

    def _conv(self, mod, x, states, out):
        i = self.index[(self.names[mod], "previous")]
        prev = states[i]
        x = torch.cat([prev, x], dim=-1) if prev.shape[-1] else x
        y = mod.conv(x)
        out[i] = x[..., -prev.shape[-1]:] if prev.shape[-1] else prev
        return y

    def _convtr(self, mod, x, states, out):
        i = self.index[(self.names[mod], "partial")]
        partial = states[i]
        y = mod.convtr(x)
        pt = partial.shape[-1]
        head = y[..., :pt] + partial
        tail = y[..., -pt:]
        if mod.convtr.bias is not None:
            tail = tail - mod.convtr.bias[:, None]
        out[i] = tail
        return torch.cat([head, y[..., pt:-pt]], dim=-1)

    def forward(self, latent, offset, *rest):
        mimi = self.mimi
        n_layers = len(mimi.decoder_transformer.transformer.layers)
        pasts, states = rest[: 2 * n_layers], rest[2 * n_layers :]
        out = [None] * len(states)
        x = latent * self.emb_std + self.emb_mean
        x = mimi.quantizer(x.transpose(-1, -2))
        x = self._convtr(mimi.upsample.convtr, x, states, out)
        tr = mimi.decoder_transformer
        z = x.transpose(1, 2)
        if tr.input_proj is not None:
            z = tr.input_proj(z)
        z, news = run_layers(tr.transformer.layers, z, pasts, offset, tr.transformer.context)
        z = tr.output_projs[0](z).transpose(1, 2)
        for layer in mimi.decoder.model:
            if isinstance(layer, StreamingConv1d):
                z = self._conv(layer, z, states, out)
            elif isinstance(layer, StreamingConvTranspose1d):
                z = self._convtr(layer, z, states, out)
            elif isinstance(layer, SEANetResnetBlock):
                v = z
                for sub in layer.block:
                    v = self._conv(sub, v, states, out) if isinstance(sub, StreamingConv1d) else sub(v)
                z = z + v
            else:
                z = layer(z)
        return (z, *news, *out)


def export(module, args, path, inputs, outputs, axes):
    torch.onnx.export(module, args, str(path), input_names=inputs, output_names=outputs,
                      dynamic_axes=axes, opset_version=OPSET, dynamo=False)
    print("exported", path.name, round(path.stat().st_size / 1e6, 1), "MB")


def main():
    out = Path(sys.argv[1])
    language = sys.argv[2] if len(sys.argv) > 2 else "french"
    out.mkdir(parents=True, exist_ok=True)
    model = TTSModel.load_model(language=language)
    model.eval()
    assert not model.has_voice_cloning, "expected the weights without voice cloning"
    lm = model.flow_lm
    layers = lm.transformer.layers
    att = layers[0].self_attn
    h, dh, d = att.num_kv_heads, att.dim_per_head, lm.dim

    with torch.no_grad():
        export(TextEmbed(lm.conditioner), (torch.tensor([[5, 6, 7]]),), out / "text_embed.onnx",
               ["token_ids"], ["emb"], {"token_ids": {1: "T"}, "emb": {1: "T"}})

        names_in, names_out, axes = [], [], {"cond": {1: "C"}, "latent": {1: "L"}}
        for i in range(len(layers)):
            for kv in "kv":
                names_in.append(f"past_{kv}{i}")
                names_out.append(f"new_{kv}{i}")
                axes[f"past_{kv}{i}"] = {1: "P"}
                axes[f"new_{kv}{i}"] = {1: "N"}
        pasts = [torch.randn(1, 4, h, dh) for _ in range(2 * len(layers))]
        export(LmStep(lm), (torch.randn(1, 2, d), torch.full((1, 1, lm.ldim), float("nan")), *pasts),
               out / "lm_step.onnx", ["cond", "latent", *names_in], ["hidden", "eos_logit", *names_out], axes)

        export(FlowStep(lm.flow_net), (torch.randn(1, lm.dim), torch.zeros(1, 1), torch.ones(1, 1),
                                       torch.randn(1, lm.ldim)),
               out / "flow.onnx", ["hidden", "s", "t", "x"], ["v"], {})

        mimi = model.mimi
        layout = conv_states(mimi)
        mt = mimi.decoder_transformer.transformer
        ma = mt.layers[0].self_attn
        m_in, m_out, m_axes = [], [], {"latent": {1: "F"}, "audio": {2: "S"}}
        for i in range(len(mt.layers)):
            for kv in "kv":
                m_in.append(f"past_{kv}{i}")
                m_out.append(f"new_{kv}{i}")
                m_axes[f"past_{kv}{i}"] = {1: "P"}
                m_axes[f"new_{kv}{i}"] = {1: "N"}
        s_in = [f"state{i}" for i in range(len(layout))]
        s_out = [f"new_state{i}" for i in range(len(layout))]
        mpasts = [torch.randn(1, 3, ma.num_kv_heads, ma.dim_per_head) for _ in range(2 * len(mt.layers))]
        states = [torch.zeros(shape) for _, _, shape in layout]
        export(MimiDecode(mimi, lm.emb_std, lm.emb_mean, layout),
               (torch.randn(1, 1, lm.ldim), torch.tensor(3, dtype=torch.long), *mpasts, *states),
               out / "mimi_decoder.onnx", ["latent", "offset", *m_in, *s_in], ["audio", *m_out, *s_out], m_axes)

    meta = dict(
        language=language, d_model=d, kv_heads=h, head_dim=dh, lm_layers=len(layers), latent_dim=lm.ldim,
        mimi_layers=len(mt.layers), mimi_kv_heads=ma.num_kv_heads, mimi_head_dim=ma.dim_per_head,
        mimi_context=mt.context, samples_per_frame=int(mimi.sample_rate / mimi.frame_rate),
        mimi_steps_per_latent=int(mimi.encoder_frame_rate / mimi.frame_rate), sample_rate=mimi.sample_rate,
        conv_states=[dict(module=mn, key=key, shape=shape) for mn, key, shape in layout],
        temperature=model.temp, lsd_steps=model.sampler_decode_steps, eos_threshold=model.eos_threshold,
        min_frames_before_eos=model._MIN_FRAMES_BEFORE_EOS, tokens_per_second=model._TOKENS_PER_SECOND_ESTIMATE,
        gen_seconds_padding=model._GEN_SECONDS_PADDING, replace_characters=model.replace_characters,
        remove_semicolons=model.remove_semicolons, pad_with_spaces_for_short_inputs=model.pad_with_spaces_for_short_inputs,
    )
    (out / "model.json").write_text(json.dumps(meta, indent=1, ensure_ascii=False))
    print(json.dumps({k: v for k, v in meta.items() if k != "conv_states"}, ensure_ascii=False))


if __name__ == "__main__":
    main()
