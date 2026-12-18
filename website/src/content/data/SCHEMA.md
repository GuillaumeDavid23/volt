# Données des pages (src/content/data)

Fichiers JSON lus au build par `src/lib/content.ts`. Un fichier absent ou d'une autre forme ne casse pas le build :
la page affiche « contenu en préparation ». Rien n'est inventé côté site.

| Fichier | Forme attendue | Page |
| --- | --- | --- |
| `features.json` | `{ meta: { reference, statusLegend, offlineLegend }, features: [{ id, area, title, summary, detail, status, default, offline, evidence }] }` | /fonctionnalites |
| `energy-factors.json` | `{ meta: { engine, status, source }, factors: [{ id, title, taken, simple, technical, evidence }] }` | / (énergie), /fonctionnalites#energie |
| `faq.json` | `[{ q, a, category }]` | /assistance (+ JSON-LD FAQPage) |
| `compat.json` | `{ updated, levels, vehicles: [...], adapters: [...], catalogue, notes: [] }` | /compatibilite |
| `versions.json` | `[{ version, date, status, highlights: [], limits: [] }]` | /versions |

Valeurs reconnues :

- `status` : `teste-reel` (« Essayé en conditions réelles »), `test-prive`, `experimental`, `developpement`, `envisage`.
- `area` : navigation, recharge, energie, obd2, recherche, vehicule, trafic, voix, hors-ligne, android-auto,
  confidentialite (libellés dans `AREA_LABEL`). Une valeur inconnue est affichée telle quelle.
- `offline` : `true`, `false`, `"partiel"` ou `null` ; `default: "off"` affiche « Éteint par défaut ».
- `taken` : `true`, `"partiel"`, `false`. La page d'accueil montre les 6 premiers facteurs pris en compte.
- `category` (FAQ) : libellés dans `FAQ_CATEGORY_LABEL`, groupes dans l'ordre d'apparition.
- `level` (compat) : `tested`, `simulated`, `theoretical`, `unsupported`.

`evidence` n'est jamais affiché : il sert à la relecture.
