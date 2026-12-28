# Garder le site à jour

Le site lit ses faits dans des fichiers de données. Vous changez un fichier, vous reconstruisez, les pages suivent.
La CI refuse un site qui contredit ses sources.

## Les sources

| Ce que dit le site | Fichier | Qui l'écrit |
|---|---|---|
| Version en cours, canal, niveau de validation | `src/content/data/release.json` | `tools/release/update-release.mjs`, d'après `docs/volt/releases/RELEASES.json` |
| Journal des versions | `src/content/data/versions.json` | à la main, à chaque version distribuée |
| Fonctions et leur état | `src/content/data/features.json` | à la main |
| Catalogue des voitures | `src/content/data/vehicles*.json` | `npm run vehicles`, d'après le catalogue Android (voir `CATALOGUE.md`) |
| Cartes et tailles | `src/content/data/maps.json` | `node tools/maps/build-maps.mjs`, d'après `data/volt-france/countries.json` |
| Captures de l'application | `src/assets/app/` et `src/content/data/screenshots.json` | à la main, une ligne par image |
| Résultats du simulateur | `src/data/demo/demo.json` | `tools/demo-pipeline` (voir `DEMO_PIPELINE.md`) |
| Guidage rejoué de l'accueil | `src/data/replay/` | `node tools/replay/build-replay.mjs` |

## Ce qui compte comme une version

Six états existent, et le site les nomme (`release.json`, `validationLevels`) : écrit, intégré, vu sur émulateur,
essayé sur téléphone, essayé en voiture, distribué. Un commit ou une compilation réussie ne change rien au site.
Seule une ligne `state: current` du registre `RELEASES.json`, sur la ligne de distribution, devient la version annoncée.

## À chaque version distribuée

1. Inscrivez la version dans `docs/volt/releases/RELEASES.json` (procédure `docs/volt/RELEASES.md`).
2. Lancez `node tools/release/update-release.mjs --name "Alpha 6.2" --date 2027-01-05 --validation emulateur`.
   Le script reprend le numéro de build et le commit du registre. Le nom, la date et le niveau de validation restent
   des choix humains : relisez aussi `validationLabel`.
3. Ajoutez la version en tête de `versions.json`, avec ses limites connues.
4. Mettez à jour les fiches de `features.json` dont l'état a changé.
5. Si le catalogue des voitures ou des cartes a changé : `npm run vehicles`, `node tools/maps/build-maps.mjs`.
6. `npm run check:data`, puis `npm run build` et `npm test`.

## Captures

Chaque image de `src/assets/app/` a sa ligne dans `screenshots.json` : version, support (émulateur, téléphone, voiture,
rendu sur ordinateur), date, légende. Les pages affichent cette légende. Pour remplacer les captures d'une version :
créez un dossier (`src/assets/app/62/`), un jeu dans `sets`, déplacez les imports des composants, puis supprimez
l'ancien dossier. `check:data` échoue si une image n'est pas déclarée ou si une ligne pointe sur un fichier absent.

Une capture d'émulateur reste une capture d'émulateur dans sa légende. Un rendu calculé sur ordinateur ne s'appelle
jamais « capture ».

## Ce que la CI vérifie

`.github/workflows/website.yaml` lance `npm run check:data` avant le build. Il échoue si :

- `release.json` n'annonce pas le build courant du registre ;
- `versions.json` ne commence pas par la version annoncée ;
- `maps.json` n'a pas la version de cartes de `release.json` ;
- une image d'application n'est pas dans le registre des captures.

Le workflow se déclenche aussi quand `RELEASES.json`, le catalogue Android ou le catalogue des cartes change. Une
version livrée sans mise à jour du site fait donc échouer la CI de la branche, ce qui rappelle l'étape 2.

Rien n'est publié par la CI. La mise en ligne reste manuelle (`docs/DEPLOIEMENT.md`, `docs/v5/MISE_EN_LIGNE.md`).
