# VoltNav Natural : publication des poids (préparée, non publiée)

Publication **autorisée par Guillaume le 16/12** (après audit) et **faite le 16/12** depuis son PC : pré-release `voltnav-natural-fr6-1`, fichiers servis revérifiés depuis le cloud (`sha256sum -c` OK). Licences et échanges avec Kyutai : `licenses/VOLTNAV_NATURAL.md`. Le dépôt `GuillaumeDavid23/volt` est **public** : une release GitHub y est une diffusion publique des graphes ONNX (œuvre dérivée CC BY 4.0 de Kyutai, redistribution permise avec attribution).

## Ce que l'app attend

`NaturalPacks.FRENCH_INT8` télécharge depuis `https://github.com/GuillaumeDavid23/volt/releases/download/voltnav-natural-fr6-1/` :

| Fichier | Octets | SHA-256 |
|---|---|---|
| `model.json` | 2 008 | `0b9f237f25593fa89789fc81e8ab0d39dc5a4da4c5e542fd067eb64b794f850e` |
| `text_embed.int8.onnx` | 4 097 483 | `9e1700f44762bd91990dcaf44bab50f4d709e8b61f0b25078cbcbd9aa6fccd31` |
| `lm_step.int8.onnx` | 75 855 051 | `ad95ab699a7442d35b0e560d628205cad8b2663434c52a117684ba2226822c04` |
| `flow.int8.onnx` | 9 956 455 | `e448fb600bc4e03f56bf3d1008dcc145b1037cfd90387675d3056c0d36ab995c` |
| `mimi_decoder.int8.onnx` | 22 443 166 | `a063cedc1519178a46ceb5ab221e91fb846b0d265c785b0cd771340faa01eb77` |

Le tokeniseur et la voix Estelle viennent de Hugging Face (dépôt Kyutai, révisions épinglées), pas de la release. Chaque fichier est contrôlé (taille et SHA-256) avant usage ; un fichier différent est refusé.

Les fichiers, `SHA256SUMS` et `ATTRIBUTION.txt` sont prêts dans les fichiers du projet : `voltnav-natural/fr6-int8/`. Ils se régénèrent à l'identique avec `tools/volt/voice/natural/` (export déterministe).

## Essayer sans rien publier

Copier les 5 fichiers du tableau sur le téléphone (câble USB, dossier Téléchargements), puis Paramètres › Voix de navigation › **VoltNav Natural (expérimental)** › *Importer les fichiers du modèle depuis le téléphone…* et les sélectionner. Les contrôles sont les mêmes que pour le téléchargement. Seuls le tokeniseur et la voix (7,8 Mo) sont alors téléchargés chez Hugging Face.

## Publier, depuis le PC de Guillaume

**Autorisée par Guillaume le 16/12 à 11 h 23**, après l'audit des licences, des droits et des empreintes (`reviews/GLOBAL_REVIEW_NATURAL.md`). Les releases ne peuvent pas être créées depuis le cloud (refus 403 vérifié).

1. Obtenir les 5 fichiers dans un dossier, au choix :
   - les télécharger depuis les fichiers du projet (`voltnav-natural/fr6-int8/`) ;
   - ou les régénérer avec `tools/volt/voice/natural/README.md` (versions épinglées ; l'export est identique octet pour octet).
2. Lancer, depuis le dépôt à jour de la branche de la PR #14 :

```bash
git fetch origin claude/project-thread-jlj440
git checkout origin/claude/project-thread-jlj440 -- tools/volt/voice/natural/release
tools/volt/voice/natural/release/publish.sh <dossier des 5 fichiers>
```

Le script refuse tout fichier dont l'empreinte diffère de `SHA256SUMS`, refuse de remplacer une release existante, crée la pré-release `voltnav-natural-fr6-1` (cible `main`) avec les notes `RELEASE_NOTES.md` (crédits Kyutai CC BY 4.0, conversion ONNX et int8 par VoltNav, CC0 d'Estelle, tableau des SHA-256), joint `SHA256SUMS` et `ATTRIBUTION.txt`, puis retélécharge les fichiers publiés et revérifie leurs empreintes.

Après publication : Paramètres › Voix de navigation › Voix VoltNav Natural › *Télécharger*, qui doit finir sur « Voix installée ».

## Points à trancher avant une diffusion large

- Crédit Kyutai (CC BY 4.0) affiché dans le laboratoire Natural et dans l'écran des licences (`data/copyright.html`). Audit fichier par fichier : `reviews/GLOBAL_REVIEW_NATURAL.md`.
- Voix Estelle : CC0 selon le README de `kyutai/tts-voices` ; relecture juridique conseillée avant la version payante.
- Hébergement : une release GitHub publique convient pour l'alpha ; pour la version payante, un hébergement propre (même contrôle d'empreinte) peut la remplacer en changeant `NaturalPacks.RELEASE`.
