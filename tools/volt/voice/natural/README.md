# VoltNav Natural : export et banc (PC)

Scripts VoltNav (Apache 2.0) qui convertissent le modèle Pocket TTS français 6 couches de Kyutai en graphes ONNX et le font tourner avec ONNX Runtime seul. Aucun code tiers n'est exécuté en dehors des bibliothèques citées ; aucun encodeur Mimi n'est exporté (pas de clonage vocal).

```bash
python3 -m venv ptenv && . ptenv/bin/activate
pip install --index-url https://download.pytorch.org/whl/cpu torch==2.15.0
pip install pocket-tts==4.0.1 "tokenizers<1" onnx==1.23.2 onnxruntime==1.32.0 soundfile
python -I export_onnx.py out/fr6 french      # 4 graphes fp32 + model.json (poids sans clonage, Kyutai)
python -I quantize.py out/fr6                # *.int8.onnx (quantification dynamique, MatMul / Gather)
python -I parity.py out/fr6 <estelle.safetensors> [.int8.onnx]   # écart avec les modules PyTorch d'origine
python -I runtime.py out/fr6 <estelle.safetensors> sortie.wav "Prenez la sortie vers Lille." int8
python -I bench.py out/fr6 <estelle.safetensors> out/bench int8 2 int8,int8,int8   # corpus ../corpus.py
VOICE_OUT=out/bench ASR_OUT=out/bench/asr.json python -I ../asr.py int8          # WER (Whisper medium)
```

- `export_onnx.py` : `text_embed`, `lm_step` (cache clés/valeurs explicite, motif « past »), `flow` (une étape LSD), `mimi_decoder` (fenêtre d'attention de 250 et états des convolutions en entrées/sorties). Avec ces versions, deux exports successifs donnent des fichiers identiques octet pour octet (empreintes dans `docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md`).
- `runtime.py` : boucle de référence numpy + ONNX Runtime, que le portage Kotlin (`android/libs/ev/.../voice/natural/`) reproduit.
- La voix `estelle.safetensors` se télécharge depuis `kyutai/pocket-tts-without-voice-cloning` (révision `0fc18535…`), voir `NaturalPacks.kt`.
