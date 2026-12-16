# Rapport du chantier « Branding & Repository Cleanup »

Date : 15/12/2026, mis à jour après la contre-expertise ChatGPT (GO, 9,1/10). Branche : `claude/project-thread-wgxya8`, partie de `main` au commit `2ff1c07f`. Rapport destiné à une contre-expertise (ChatGPT) : chaque affirmation renvoie à un fichier ou à une vérification refaisable.

## 1. Audit de l'identité initiale

État de `main` avant ce chantier :

| Élément | Constat |
|---|---|
| `README.md` | README d'Organic Maps intact (216 lignes), précédé d'une seule ligne « Volt : ce dépôt est un fork… ». Logo, captures, badges de magasins, sponsors, dons, réseaux sociaux et bêta-tests renvoyaient tous à Organic Maps. Un visiteur voyait une copie d'Organic Maps. |
| Nom | « Volt » partout (app, docs, CI) ; « VoltNav » seulement dans les maquettes de la PR #2 et le nom du projet. |
| Logo, bannière | Aucun. Seul `qt/res/logo.png` (Organic Maps). |
| `CONTRIBUTING.md` (racine) | Lien symbolique vers `docs/CONTRIBUTING.md` d'Organic Maps : signalement par `bugs@organicmaps.app`, traductions, dons. |
| `CHANGELOG.md` | Absent. |
| Modèles d'issues | Ceux d'Organic Maps (« help us improve Organic Maps »), liens vers les discussions et traductions d'Organic Maps. |
| Modèle de PR, `release.yml` | Absents. |
| Release `v2026.12.15-debug` | Notes en français, honnêtes (APK jamais essayé), mais sans mise en forme ni attribution des données. |
| Description du dépôt | En français, « Volt : GPS pour véhicules électriques… » ; site web = `https://organicmaps.app` ; aucun topic. |
| Issues GitHub | **Désactivées** sur le dépôt. |
| `FUNDING.yml` | Bouton « Sponsor » vers les dons d'Organic Maps. |
| Documentation Volt | `docs/volt/` en français, à jour sauf `docs/volt/README.md` qui disait le planificateur « pas encore relié aux itinéraires » (il l'est depuis `2ff1c07f`). |

## 2. Nouvelle identité graphique

Détail et règles d'usage : [`BRAND_GUIDELINES.md`](BRAND_GUIDELINES.md).

- **Nom** : VoltNav, en un mot, V et N capitales. « Volt » reste le nom de travail dans le code, sans renommage.
- **Symbole** : flèche de navigation (le repère « vous êtes ici » des GPS automobiles) traversée par un éclair découpé. Dégradé vertical bleu électrique → vert énergie. L'éclair est découpé par un masque, le symbole fonctionne donc sur fond clair comme sombre.
- **Logotype** : Inter Display Bold Italic vectorisé, « Volt » en blanc doux (ou bleu nuit sur fond clair), « Nav » en bleu électrique. L'italique reprend celui du logotype des maquettes (`docs/design/mockups/navigation-dark.png`, PR #2).
- **Palette** : bleu électrique `#00C8FF`, bleu nuit `#0B1220`, vert énergie `#53D8A1`, blanc doux `#F4F7FA` (demandés), plus trois teintes dérivées : encre électrique `#0079A3` (texte bleu sur fond clair, 4,9:1 sur blanc, car `#00C8FF` n'y fait que 2,0:1), acier `#8FA3BC` (texte secondaire sur fond sombre, 7,3:1), surface nuit `#121C2E`.
- **Bannière** : carte de nuit abstraite (routes, itinéraire lumineux, une borne), logo, signature « Built for electric journeys. » et « Open-source EV navigation for Android · based on Organic Maps ». Fond propre et liseré bleu à 22 % : lisible sur les thèmes clair et sombre de GitHub. Aucune géographie réelle, donc pas d'extrait OSM à attribuer.
- **Cohérence avec les maquettes** : même fond bleu nuit, même bleu d'itinéraire lumineux, vert pour la batterie, logotype italique. Le symbole de la maquette (éclair seul) est remplacé par la flèche-éclair, plus distinctive et liée à la navigation.

Tous les SVG sont produits par [`tools/volt/brand_assets.py`](../../tools/volt/brand_assets.py) (fontTools), textes convertis en tracés : un SVG affiché par `<img>` sur GitHub ne charge pas de police web.

## 3. Fichiers créés et modifiés

Créés :

| Fichier | Contenu |
|---|---|
| `README.fr.md` | Version française du README |
| `CHANGELOG.md` | Historique depuis le fork, format Keep a Changelog |
| `.github/pull_request_template.md` | Description, tests réellement faits, règles OBD2 / données / attributions |
| `.github/release.yml` | Catégories des notes de version générées |
| `.github/ISSUE_TEMPLATE/vehicle_report.md` | Compte rendu véhicule / OBD2 (sans VIN ni trace GPS) |
| `.github/ISSUE_TEMPLATE/charging_data.md` | Erreur de borne, avec renvoi vers la source IRVE |
| `docs/branding/BRAND_GUIDELINES.md` | Charte graphique |
| `docs/branding/RELEASE_TEMPLATE.md` | Modèle de notes de version |
| `docs/branding/BRANDING_REPORT.md` | Ce rapport |
| `docs/branding/assets/*.svg` | Symbole, marque, logos clair et sombre, bannière, aperçu social, palette |
| `docs/branding/assets/voltnav-social-preview.png` | Aperçu social 1280 × 640 (75 Ko) à téléverser dans les réglages GitHub |
| `docs/branding/previews/mockup-*.jpg` | Maquettes de la PR #2 réduites à 540 px (58 et 70 Ko) |
| `tools/volt/brand_assets.py` | Générateur des SVG |

Modifiés :

| Fichier | Changement |
|---|---|
| `README.md` | Réécrit en anglais (voir §6) |
| `CONTRIBUTING.md` | Le lien symbolique vers `docs/CONTRIBUTING.md` devient un guide VoltNav qui renvoie au guide d'Organic Maps pour le reste |
| `.github/ISSUE_TEMPLATE/bug_report.md`, `feature_request.md`, `config.yml` | Adaptés à VoltNav ; liens vers OpenStreetMap et Organic Maps pour ce qui relève d'eux |
| `docs/volt/README.md` | Titre VoltNav, liens vers les README et la charte, phrase d'état corrigée |

Hors fichiers : 9 étiquettes GitHub créées (`vehicle`, `obd2`, `charging-data`, `planner`, `android-auto`, `ui`, `upstream`, `branding`, `skip-changelog`), utilisées par les modèles et `release.yml`.

Aucun fichier de code, de build, de ressource Android, de CI ni de données n'est modifié.

## 4. Éléments upstream conservés et raisons

| Élément | Raison |
|---|---|
| `LICENSE`, `NOTICE`, `DATA_LICENSE.txt`, `LICENSES/`, `.reuse/dep5`, `data/copyright.html`, `CONTRIBUTORS` | Obligations légales (Apache 2.0 §4, ODbL, licences tierces). Non modifiés. |
| `docs/CONTRIBUTING.md`, `docs/CODE_OF_CONDUCT.md`, `docs/DCO.md`, `docs/*` upstream | Toujours valables pour le code hérité ; le guide VoltNav y renvoie. Les modifier créerait des conflits à chaque fusion. |
| `docs/badges/`, `docs/privacy/`, `docs/sponsors/`, `qt/res/logo.png` | Plus utilisés par le README, mais fichiers upstream : les supprimer ne gagne rien et crée des conflits « modify/delete ». |
| `.github/FUNDING.yml` | Gardé : il soutient Organic Maps, dont VoltNav dépend (cartes, serveurs). À trancher par Guillaume (§7). |
| `.github/CODEOWNERS` | Équipes `@organicmaps/*` sans effet sur ce dépôt ; gardé pour ne pas diverger. |
| Workflows upstream désactivés, `AGENTS.md`, `GEMINI.md`, `.github/copilot-instructions.md` | Fonctionnement du projet, pas présentation. |
| Namespaces, packages, `app.organicmaps.*`, `fr.hexoria.volt`, nom d'APK, signatures, mises à jour | Hors périmètre (consigne explicite). |
| Liens upstream utiles | README : dépôt Organic Maps, issues upstream pour le moteur, page de dons, organicmaps.app. |

Conflits futurs avec upstream : seuls `README.md`, `CONTRIBUTING.md` et deux modèles d'issues divergent d'Organic Maps. En cas de conflit lors d'une fusion, garder la version VoltNav.

## 5. Vérification des licences et attributions

- **Apache 2.0 / NOTICE d'Organic Maps** : `NOTICE` demande une mention visible « Organic Maps Project » avec un lien vers https://organicmaps.app. Le README la donne dès l'introduction et dans « Credits and licenses ». Dans l'application, l'écran À propos d'Organic Maps est conservé (`docs/volt/README.md`).
- **OpenStreetMap (ODbL)** : « © OpenStreetMap contributors » avec lien vers https://www.openstreetmap.org/copyright dans les deux README, le modèle de release et la charte (aucune image de carte réelle sans attribution). L'attribution dans l'app est celle d'Organic Maps, inchangée.
- **IRVE (Licence Ouverte 2.0)** : source (transport.data.gouv.fr, lien vers le jeu de données), licence (lien Etalab 2.0) et date de l'extraction citées dans les README, le CHANGELOG et le modèle de release ; l'app les affiche déjà (`docs/volt/CHARGING_DATA.md`).
- **Autres données** (Wikipédia CC BY-SA, relief) : renvoi vers `DATA_LICENSE.txt`.
- **Police Inter** : SIL OFL 1.1, qui autorise l'usage des glyphes vectorisés dans un logo ; mentionné dans les README et la charte.
- **Maquettes** : générées avec ChatGPT (`docs/design/README.md`, PR #2) ; présentées comme maquettes, jamais comme captures.
- **Marques** : clause de non-affiliation (Organic Maps, OpenStreetMap, Stellantis, Peugeot, Google) et mention des marques Android / Android Auto.

## 6. Fonctionnalités présentées dans le README et état réel

Sources : `docs/volt/ROADMAP.md`, `docs/volt/DECISIONS.md` (limites connues), `docs/volt/ARCHITECTURE.md`, notes de la release `v2026.12.15-debug`.

| Présenté comme | Fonctionnalité | État réel vérifié |
|---|---|---|
| ✅ hérité | Cartes et recherche hors ligne, guidage vocal, sans pistage | Code Organic Maps inchangé. Une première version de débogage a été installée et lancée par Guillaume sur son Samsung Galaxy S26 Ultra ; les fonctions électriques et la nouvelle interface restent à y valider (dit juste sous le tableau). |
| 🧪 | Android Auto | Implémentation Organic Maps + 2 accroches VoltNav ; jamais lancé avec l'APK VoltNav. |
| ✅ tests | Garde-fou OBD2 lecture seule | `Elm327.isAllowed`, testé unitairement (ROADMAP phase 2). |
| ✅ | Simulateur `SIM` | Fait (ROADMAP phase 2). |
| ✅ | Pack IRVE hors ligne, 44 484 stations | Fait et testé (ROADMAP phase 3, `CHARGING_DATA.md`). Disponibilité inconnue, dit explicitement. |
| 🧪 | Batterie OBD2 Bluetooth e-208 | 🟡 dans la ROADMAP ; jamais essayé sur un adaptateur. |
| 🧪 | Planificateur d'arrêts | Testé unitairement, branché ; jamais sur un vrai trajet. |
| 🧪 | Arrêts automatiques | 🟡 dans la ROADMAP. |
| 🧪 | Apprentissage de la consommation | 🟡 dans la ROADMAP. |
| 🧪 | Batterie dans Android Auto | 🟡 ; ni DHU ni voiture. |
| 🔍 | Mise à jour du pack depuis l'app | PR #1 ouverte. |
| 🔍 | Refonte visuelle | PR #2 ouverte. |
| Feuille de route | Première installation sur téléphone cochée ; restent : validation sur téléphone puis en voiture, validation PID, Android Auto, pastille batterie, arrêts dans Android Auto, recalcul en route, temps réel, météo / tarifs | ⬜ dans la ROADMAP. |

Avertissements visibles : prototype jamais essayé en voiture (haut du README), maquettes et non captures (section Preview), APK de débogage installé sur un seul téléphone sans validation des fonctions électriques (section Download), serveurs de cartes d'Organic Maps à régler avant diffusion publique (sections Download et Data sources).

Badges : tous dynamiques ou factuels, vérifiés le 15/12/2026 via shields.io (`build: passing` sur `volt-android.yaml`, `release: v2026.12.15-debug`). Les badges statiques (statut prototype, Android, Apache-2.0, basé sur Organic Maps) décrivent des faits vérifiables. Aucun badge de magasin, de téléchargements ou de couverture.

## 7. Modifications restantes

À faire par Guillaume (l'API refuse ces réglages depuis cette session) :

1. **Description du dépôt** (Settings › General) : `VoltNav: open-source EV navigation for Android. Offline maps, read-only OBD2 battery, charging-stop planning. Prototype, based on Organic Maps.`
2. **Site web** : retirer `https://organicmaps.app` (laisser vide ou mettre le lien du README).
3. **Topics** : `electric-vehicle`, `ev-charging`, `navigation`, `android`, `android-auto`, `obd2`, `openstreetmap`, `offline-maps`, `organic-maps`, `kotlin`.
4. **Aperçu social** (Settings › Social preview) : téléverser `docs/branding/assets/voltnav-social-preview.png`.
5. **Activer les Issues** : elles sont désactivées, alors que le README, `CONTRIBUTING.md` et les modèles invitent à en ouvrir.
6. **`FUNDING.yml`** : garder le soutien à Organic Maps ou le supprimer.

Plus tard, dans d'autres chantiers :

- ~~`docs/volt/ROADMAP.md` indique encore « ⬜ Installation sur le S26 Ultra »~~ : coché par la fusion de la PR #1.
- Remplacer les maquettes du README par de vraies captures de l'app (aucune capture de l'application n'est disponible dans le projet à ce jour ; les images partagées montrent la CI GitHub).

### Branding Android restant (futur chantier, hors périmètre ici)

Ce chantier ne touche ni au code ni aux ressources Android. Restent à traiter, en gardant `fr.hexoria.volt`, les signatures et les mécanismes de mise à jour inchangés :

| Élément | Emplacement | État actuel |
|---|---|---|
| Nom affiché | `android/libs/branding/src/main/res/values/` (`app_name`) | ✅ « VoltNav » (« VoltNav Debug », « VoltNav Beta », « VoltNav Profile ») depuis v0.1.0-alpha.1 |
| Icône de lancement | `android/libs/branding/src/*/res/mipmap-*/ic_launcher*.png`, `ic_launcher_background` (`#0A84FF`) | ✅ Icône adaptative vectorielle (`drawable/ic_volt_launcher_foreground.xml`, fond `#0B1220`, calque monochrome pour les icônes à thème) depuis v0.1.0-alpha.1. PNG `mipmap-*` (Android 7.1 et moins) VoltNav depuis le chantier branding (`tools/volt/legacy_launcher_icons.py`) |
| Couleurs de marque | `android/libs/branding/.../colors` (`logo` `#006C35`, `base_accent`) | ✅ `logo` (accent des notifications) = `#0079A3` jour, `#00C8FF` nuit ; `base_accent` relève du thème UI 2.0 |
| Nom du fichier APK | Build Gradle hérité | ✅ `VoltNav-<versionCode>-google-debug.apk` (`base.archivesName`) depuis v0.1.0-alpha.1 |
| Support, « Report a bug », dons, « Noter l'app » | Code hérité (`Utils.java` et ressources) | ✅ Rapports de bug sans destinataire (plus d'envoi à Organic Maps), « Faire un don » retiré (UI 2.0). Pas encore d'adresse de support VoltNav |
| Fiches magasins | `android/app/src/fdroid/play/`, `android/app/src/google/play/` | Textes, captures, e-mail et site d'Organic Maps |
| À propos | Écran hérité | Garder la mention « Organic Maps Project » et le lien exigés par `NOTICE`, ajouter VoltNav |

### Actualisation après fusion des PR #1 et #2

Un commentaire HTML en tête de la section Features des deux README le rappelle. À faire :

1. Passer les lignes 🔍 (mise à jour du pack IRVE, refonte visuelle) en 🧪, ou ✅ une fois validées sur le téléphone.
2. Remplacer le lien vers la PR #2 par `docs/design/README.md`, et la mention « in review » de la section Preview.
3. Remplacer les maquettes par de vraies captures dès que la nouvelle interface tourne sur le téléphone, en indiquant la version.
4. Cocher l'installation sur téléphone dans `docs/volt/ROADMAP.md` et mettre `CHANGELOG.md` à jour (section Unreleased → In review).
5. Faire les mêmes changements dans `README.md` et `README.fr.md`.
- Mettre en forme les notes de la release existante avec `RELEASE_TEMPLATE.md` (non modifiées ici).
- Traduire la documentation technique `docs/volt/` en anglais si une audience internationale arrive.

## 8. Risques identifiés

- **Serveurs de cartes d'Organic Maps** : l'APK télécharge les cartes depuis `cdn*.organicmaps.app` (`private.h`). Le README d'Organic Maps demande de les contacter avant d'utiliser leurs serveurs pour un autre produit (`legal@organicmaps.app`). Négligeable pour un prototype personnel, **à régler avant toute diffusion publique** (accord ou serveurs propres). Les deux README le disent dans un encadré « Important » (Data sources) et le rappellent dans la section Download.
- **Conflits avec les PR #1 et #2** : aucun fichier en commun (vérifié par `git merge-tree` sur les deux branches). Les maquettes sont copiées en JPEG réduit sous `docs/branding/previews/`, pas sous `docs/design/mockups/`, pour ne pas toucher aux fichiers de la PR #2.
- **Conflits avec upstream** : `README.md`, `CONTRIBUTING.md` (lien symbolique remplacé par un fichier), `bug_report.md`, `feature_request.md`, `config.yml`. Faibles et faciles : garder la version VoltNav.
- **Rendu GitHub** : vérifié par un rendu local (markdown-it + github-markdown-css, thèmes clair et sombre, Chromium) : toutes les images se chargent, aucun lien relatif cassé. Les blocs `[!WARNING]`, `[!NOTE]`, `[!CAUTION]` et le diagramme Mermaid n'ont pas été vus dans le vrai rendu GitHub (github.com n'est pas joignable depuis cette session) : à regarder sur la PR.
- **Maquettes générées par IA** : présentées comme telles. Le statut juridique des images générées est flou ; elles ne servent qu'à illustrer une direction.
- **Écart de nom** : l'app s'appelle encore « Volt » ; le README le dit pour éviter la confusion.
- **Badges** : `status: prototype` est statique et devra être changé à la main.

## 9. Suites de la contre-expertise ChatGPT (15/12/2026)

| Demande | Réponse |
|---|---|
| Corriger « jamais installé sur un téléphone » | Corrigé dans les deux README, le CHANGELOG et ce rapport : première version installée et lancée sur le Samsung Galaxy S26 Ultra de Guillaume ; fonctions électriques et nouvelle interface à valider séparément. La légende 🧪 dit « pas encore validé sur téléphone ». |
| Serveurs Organic Maps dans les deux README | Encadré « Important » dans Data sources / Sources de données, et renvoi depuis Download / Téléchargement. |
| Revérifier attributions, licences, liens | Refait : liens relatifs et images vérifiés par script (aucun cassé), liens externes hors github.com en HTTP 200, mentions OSM / IRVE / Organic Maps / Inter présentes dans les deux README, `LICENSE`, `NOTICE`, `DATA_LICENSE.txt` intacts (`git diff origin/main --stat`). |
| Cohérence avec `main` | `main` est toujours à `2ff1c07f` ; chaque ligne du §6 correspond à la ROADMAP de ce commit, sauf l'installation sur téléphone, plus récente que la ROADMAP (voir §7). |
| Branding Android restant | Tableau au §7. |
| Actualisation après #1 et #2 | Liste au §7 et commentaire HTML dans les deux README. |

## 10. Après la fusion de la PR #1 (15/12/2026)

`main` (fusion `2cfc2f80`) a été fusionné dans la branche de la PR #3, sans conflit.

- Ligne « mise à jour du pack depuis l'app » : 🔍 → ✅, avec la portée exacte de la validation (9 tests fonctionnels sur le S26 Ultra, `docs/volt/IRVE_REVIEW_REPORT.md`) et la mention que la planification énergétique en conditions réelles **n'est pas** validée.
- Pack embarqué : ✅ inchangé. Planificateur, arrêts automatiques, apprentissage : 🧪 inchangés (🟡 dans la ROADMAP).
- Légende ✅ élargie à « validé sur téléphone quand c'est précisé » ; feuille de route et avertissement de téléchargement des deux README ajustés ; CHANGELOG : la PR #1 passe de « In review » à « Added ».
- Restent après la PR #2 : ligne refonte visuelle, lien `docs/design/README.md`, et maquettes gardées jusqu'à de vraies captures de la nouvelle interface.
