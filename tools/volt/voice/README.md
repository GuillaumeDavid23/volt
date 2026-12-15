# Banc de mesure VoltNav Voice

Scripts utilisés pour `docs/volt/VOICE.md`. Ils tournent sur un PC (pas sur le téléphone).

```bash
python3 -m venv v1 && v1/bin/pip install sherpa-onnx==1.13.8 numpy   # 1.x : espeak-ng intégré
pip install sherpa-onnx==2.0.4 faster-whisper jiwer soundfile scipy   # 2.x, transcription
# Modèles : https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models
#   vits-piper-fr_FR-siwis-medium, vits-piper-fr_FR-upmc-medium, kokoro-multi-lang-v1_0 ...
VOICE_MODELS=~/voice/models v1/bin/python run_engine.py piper-siwis-medium 2 out/piper-siwis-medium
VOICE_OUT=out python3 asr.py piper-siwis-medium          # WER et noms reconnus (Whisper medium)
python3 run_tokens.py tokens               # Sherpa 2.x + phonèmes d'un espeak-ng externe
```

- `corpus.py` : 22 phrases (navigation, noms de rues et de villes, annonces VE).
- `run_engine.py` : latence par phrase, RTF, mémoire de pointe, taille des modèles.
- `asr.py` : indicateur indirect d'intelligibilité, pas une écoute humaine.
- `CORPUS_TEXTS=phr-norm.txt` : remplace les phrases par leur version passée dans `SpeechNormalizer` (format `id<TAB>texte`), pour mesurer l'effet des respellings.
- `blind_test.py` : prépare une écoute à l'aveugle (numéros aléatoires, feuille de notes, clé à part).
