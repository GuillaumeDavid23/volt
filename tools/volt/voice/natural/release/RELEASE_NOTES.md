Modèles de la voix **VoltNav Natural** (expérimentale), français, 6 couches, int8. Ils ne font pas partie de l'APK : l'app les télécharge sur demande depuis Paramètres › Voix de navigation, vérifie la taille et l'empreinte SHA-256 de chaque fichier avant usage, puis fonctionne hors ligne. La voix système reste la voix par défaut.

## Crédits et licences

- **Modèle Pocket TTS de [Kyutai](https://kyutai.org)**, poids français sans clonage vocal (`kyutai/pocket-tts-without-voice-cloning`, `languages/french/model.safetensors`, SHA-256 `56366cfed6c25bfcd3bf4c61e66e06efaf52e78a5d06e1dcade1c588495bc699`, révision `0fc18535ef60b43603130f82832a2b6dbbe6b04b`), licence [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
- **Modifications par VoltNav** : conversion au format ONNX (4 graphes) et quantification int8 (`tools/volt/voice/natural/`). Ces fichiers restent sous CC BY 4.0, pas sous la licence Apache 2.0 du code VoltNav.
- **Voix « Estelle »** (état précalculé, téléchargé par l'app chez Kyutai) : enregistrement Kyutai publié en [CC0](https://creativecommons.org/publicdomain/zero/1.0/) (`kyutai/tts-voices`, `unmute-prod-website`).
- Politique d'usage de Kyutai : pas d'imitation ni de clonage d'une voix sans consentement, pas de présentation d'un audio généré comme un enregistrement réel.
- Aucune garantie.

## Fichiers (SHA-256)

| Fichier | Octets | SHA-256 |
|---|---|---|
| `model.json` | 2 008 | `0b9f237f25593fa89789fc81e8ab0d39dc5a4da4c5e542fd067eb64b794f850e` |
| `text_embed.int8.onnx` | 4 097 483 | `9e1700f44762bd91990dcaf44bab50f4d709e8b61f0b25078cbcbd9aa6fccd31` |
| `lm_step.int8.onnx` | 75 855 051 | `ad95ab699a7442d35b0e560d628205cad8b2663434c52a117684ba2226822c04` |
| `flow.int8.onnx` | 9 956 455 | `e448fb600bc4e03f56bf3d1008dcc145b1037cfd90387675d3056c0d36ab995c` |
| `mimi_decoder.int8.onnx` | 22 443 166 | `a063cedc1519178a46ceb5ab221e91fb846b0d265c785b0cd771340faa01eb77` |

Vérification : `sha256sum -c SHA256SUMS`. Audit des licences : `docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md`.
