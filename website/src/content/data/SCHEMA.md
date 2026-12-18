# Données des pages (src/content/data)

Fichiers JSON lus au build par `src/lib/content.ts`. Un fichier absent ou d'une autre forme ne casse pas le build :
la page affiche « contenu en préparation ». Rien n'est inventé côté site.

| Fichier | Forme attendue | Page |
| --- | --- | --- |
| `features.json` | `{ meta: { reference, statusLegend, offlineLegend }, features: [{ id, area, title, summary, detail, status, default, offline, evidence }] }` | /fonctionnalites |
| `energy-factors.json` | `{ meta: { engine, status, source }, factors: [{ id, title, taken, simple, technical, evidence }] }` | / (énergie), /fonctionnalites#energie |
| `faq.json` | `[{ q, a, category }]` | /assistance (+ JSON-LD FAQPage) |
| `compat.json` | `{ updated, reference, obdProfiles: [{ id, name, alsoFor, level, realCar, reads, evidence }], adapters: [{ name, level, detail, evidence }], notes: [] }` | /compatibilite (OBD2, boîtiers) |
| `vehicles.json` | **généré** par `tools/vehicles/build-vehicles.mjs` depuis le catalogue de l'app : `{ meta, rows: [{ id, make, model, aliases, years, open, energy, obd, obdPlatform, versions }] }` | /compatibilite (recherche) |
| `versions.json` | `[{ version, date, status, highlights: [], limits: [] }]` | /versions |

Valeurs reconnues :

- `status` : `teste-reel` (« Essayé en conditions réelles »), `test-prive`, `experimental`, `developpement`, `envisage`.
- `area` : navigation, recharge, energie, obd2, recherche, vehicule, trafic, voix, hors-ligne, android-auto,
  confidentialite (libellés dans `AREA_LABEL`). Une valeur inconnue est affichée telle quelle.
- `offline` : `true`, `false`, `"partiel"` ou `null` ; `default: "off"` affiche « Éteint par défaut ».
- `taken` : `true`, `"partiel"`, `false`. La page d'accueil montre les 6 premiers facteurs pris en compte.
- `level` (compat, OBD2) : `tested`, `simulated`, `theoretical`, `unsupported` (libellés `LEVEL_LABEL` et `ADAPTER_LABEL`).
- `energy` (vehicles) : `detailed` (paramètres publiés), `partly` (en partie estimés), `catalogue` (fiche OpenEV, valeurs génériques), `manual` (hors catalogue, à saisir). Ne pas modifier `vehicles.json` à la main : relancer le script (mode d'emploi en tête du fichier).
- `category` (FAQ) : application, vehicule, energie, recharge, hors-ligne, android-auto, confidentialite, securite, support. Le premier paragraphe de `a` est la réponse courte, affichée en gras.

`evidence` n'est jamais affiché : il sert à la relecture.
