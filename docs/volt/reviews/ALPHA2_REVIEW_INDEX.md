# Index des rapports de l'Alpha 2

Point d'entrée de la contre-expertise globale. Pour chaque chantier : la PR, le rapport, la version exacte auditée et l'état d'intégration dans `integration/alpha-2`. Ce fichier est tenu à jour par le fil d'intégration à chaque fusion. Plan et critères : [`../ALPHA2_PLAN.md`](../ALPHA2_PLAN.md). Synthèse des décisions, contrôles et limites : [`ALPHA2_GLOBAL_REPORT.md`](ALPHA2_GLOBAL_REPORT.md). Livraison : [`GLOBAL_ALPHA_2_REVIEW.md`](GLOBAL_ALPHA_2_REVIEW.md).

Référence : **Alpha 1** = `main` à `ad48bc9f` (copie figée `release/alpha-1`), auditée dans `../GLOBAL_REVIEW_REPORT.md` et `../GLOBAL_INTEGRATION_REVIEW.md`.

## Rapports par chantier

| Lot | PR | Rapport (chemin sur la branche de la PR) | SHA audité | Tête de la PR (16/12) | Dans `integration/alpha-2` |
|---|---|---|---|---|---|
| A2-0 plan | #22 | `docs/volt/ALPHA2_PLAN.md`, ce fichier | — | `e00030f4` | oui |
| A2-0 / A2-12 CI | #17 | `docs/volt/CI.md` | — | `f47d0466` | oui |
| A2-0 retours | #18 | `docs/volt/USER_FEEDBACK.md` (FB-001 à FB-017) | — | `4ad47f39` | oui |
| A2-2 recherche | #21 | `docs/volt/reviews/GLOBAL_REVIEW_SEARCH.md` | `ad48bc9f` | `b9c51f2f` | oui |
| A2-3 radars | #27 | `docs/volt/reviews/pr11-radars.md`, `pr11-infos-routieres.md` §2 à §4 | — | `03289b47` | oui |
| A2-4 identité | #16 | `docs/volt/reviews/GLOBAL_REVIEW_BRANDING.md` | `7a6601f5` | `65edfab1` | oui |
| A2-5 cartes | #19 | `docs/volt/reviews/GLOBAL_REVIEW_MAPS.md` | `ad48bc9f` | `30bb382f` | oui |
| A2-6 interface | #20 | `docs/design/UI_2_1_PROPOSALS.md`, maquettes `docs/design/ui21/` | — | `a279e53f` | oui (lot A) |
| A2-7 routage | #13 | `docs/volt/ROUTING_ENGINE_REVIEW.md`, résumé `docs/volt/reviews/GLOBAL_REVIEW_ROUTING.md` | `fc26ab77` (code) sur base `3dff4b98` | `ff832dc7` | oui |
| A2-8 évitement, étapes, gabarit | #38 | `docs/volt/ROUTING_ENGINE_REVIEW.md` §15 | — | `550c16c9` | oui |
| A2-2 recherche (St/Saint) | #37 | `docs/volt/reviews/GLOBAL_REVIEW_SEARCH.md` §10 | — | `4a335c9a` | oui |
| A2-9 trafic | #11 | `docs/volt/reviews/GLOBAL_REVIEW_PR11.md` ; `pr11-licences-sources.md`, `pr11-relais-vps.md`, `pr11-acces-bison-fute.md` | `698fc18d` (contre-expertise), corrections `ad139601` | `6c05bb48` | oui |
| A2-14 Places Engine | #34 | `docs/volt/reviews/GLOBAL_REVIEW_PLACES.md` (§10 réalisation), `docs/volt/PLACES_PACK_FORMAT.md`, outils `tools/volt/places/` | moteur C++ `libs/search/volt/`, écran « Commerces hors ligne » | `f1159acf` | oui |
| Portabilité iOS / CarPlay | #32 | `docs/volt/reviews/PORTABILITY_IOS.md`, `docs/volt/KMP.md` ; règles dans `CLAUDE.md` | — | `bd0d7fa8` | oui |
| A2-10 Natural | #14 | `docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md` | `8626a6ef` | `325ec3b8` | oui |

## Rapports de l'Alpha 1 (dans `main`, toujours valables)

`docs/volt/reviews/GLOBAL_REVIEW_PR6.md` (voix), `GLOBAL_REVIEW_PR7.md` (Android Auto), `GLOBAL_REVIEW_PR8.md` (UI 2.0), `GLOBAL_REVIEW_PR9.md` (OBD2), `GLOBAL_REVIEW_NOTIFICATIONS.md` (PR #4 et #10).

## Journal d'intégration

Une ligne par fusion dans `integration/alpha-2` : date, PR et tête fusionnée, commit de fusion, run CI et APK.

| Date | PR | Tête | Commit de fusion | CI / APK |
|---|---|---|---|---|
| 16/12/2026 | #17 CI | `f47d0466` (CI verte : Plan, Tests and style, Debug APK, Ready to merge) | `e025d219` | run [49777544764](https://github.com/GuillaumeDavid23/volt/actions/runs/49777544764) sur `2c16e8f9` : vert (APK après une relance : plugin Gradle introuvable au 1er essai) |
| 16/12/2026 | #16 identité | `65edfab1` (CI verte sur la PR) | `eb1a74da` | idem |
| 16/12/2026 | #18 registre | `4ad47f39` (documentation) | `91396f2b` | idem |
| 16/12/2026 | #22 plan | `e00030f4` (documentation) | `f9b55bdb` | idem ; conflit `docs/volt/README.md` résolu (deux liens gardés) |
| 16/12/2026 | #24 registre (FB-010) | `6e670019` (documentation) | `cc6ebd58` | run [49780785982](https://github.com/GuillaumeDavid23/volt/actions/runs/49780785982) sur `a803ee18` : vert |
| 16/12/2026 | #11 trafic | `6c05bb48` (CI verte sur la PR, base `ad48bc9f`) | `edbd9bfd` | run 49780785982 : vert |
| 16/12/2026 | #19 cartes autour de vous | `30bb382f` (CI verte sur la PR, base `2c16e8f9`) | `042accd8` | run 49780785982 : vert ; conflit `ARCHITECTURE.md` résolu (deux lignes gardées) |
| 16/12/2026 | #25 registre (Places Engine) | `165ed4bb` (documentation) | `0e78deee` | run [49782246363](https://github.com/GuillaumeDavid23/volt/actions/runs/49782246363) sur `8c3fdf02` : vert (APK après une relance : plugin Gradle) |
| 16/12/2026 | #21 recherche | `b9c51f2f` (CI verte sur la PR) | `9ba06365` | run 49782246363 : vert |
| 16/12/2026 | #20 interface, lot A | `a279e53f` (CI verte sur la PR) | `3f9c52fb` | run [49785908420](https://github.com/GuillaumeDavid23/volt/actions/runs/49785908420) sur `9ee95f40` : vert |
| 16/12/2026 | #26 cartes : plafonds, premier démarrage | `79e46c0f` (CI verte sur la PR) | `2992f202` | run 49785908420 : vert |
| 16/12/2026 | #28 banc de recherche (outil de bureau) | `aa10411f` (CI verte sur la PR) | `2564ee87` | run 49785908420 : vert |
| 16/12/2026 | #13 routage (Routing Engine 2.0, interrupteur éteint, profil fast par défaut) | `ff832dc7` (CI complète verte sur `c27023e0`, puis documentation et projet Xcode) | `358f6e79` | run [49787033875](https://github.com/GuillaumeDavid23/volt/actions/runs/49787033875) sur `4125465b` : vert ; conflit `ARCHITECTURE.md` résolu (deux sections gardées) ; `prefs_main.xml`, `Config.java`, `VoltSettings.kt` fusionnés automatiquement avec #20/#26 |
| 16/12/2026 | #32 étude de portabilité iOS / CarPlay | `560613f0` (documentation) | voir l'historique | run 49787033875 sur `4125465b` : vert |
| 16/12/2026 | #29 CI : caches écrits sur `integration/**` | `183c1a2a` (CI verte sur la PR après une relance du test instable `ObdRobustnessTest`) | `37a1432c` | run 49787033875 sur `4125465b` : vert |
| 16/12/2026 | #33 interface : cartes au premier démarrage, couleurs de Mes lieux dans `libs/ev` | `a001c5b8` (CI verte sur la PR) | `49ac7e16` | CI complète de la tête de cette poussée |
| 16/12/2026 | #32 suite : preuve de concept Kotlin Multiplatform (projet Gradle séparé, hors build de l'app) | `bd0d7fa8` | `dcd39e46` | idem |
| 16/12/2026 | #14 VoltNav Natural (interrupteur éteint, gestion des modèles dans les réglages) | `325ec3b8` (CI verte : runs 49786443711, 49786453372) | `4b728426` | idem |
| 16/12/2026 | #36 étude d'infrastructure cartographique indépendante | `e6d0a278` (documentation) | `e28fed3d` | run [49788917440](https://github.com/GuillaumeDavid23/volt/actions/runs/49788917440) sur `8a04b923` : vert (vaut pour #33, #32 suite, #14, #36) |
| 16/12/2026 | #37 recherche : St/Saint, fautes de frappe des communes | `4a335c9a` (contrôles rapides verts ; natif vérifié par la CI finale) | `b3c8fa60` | CI complète de la poussée finale |
| 16/12/2026 | #27 radars conformes, trafic en affichage seul | `03289b47` (CI complète verte sur la PR) | `823f5fcd` | idem |
| 16/12/2026 | #31 test OBD2 instable corrigé | `8486acdb` (CI verte sur la PR) | `85895b99` | idem |
| 16/12/2026 | #35 CI (branche) : aucune compilation pour la documentation seule, `release/**` | `1764613b` | `ae6ea377` | idem |
| 16/12/2026 | #34 VoltNav Places Engine | `f1159acf` (CI complète verte : run 49792688208) | `7ce94c19` | idem |
| 16/12/2026 | #38 routage : étapes, zones à éviter, gabarit | `550c16c9` (correctif glaze après l'échec NDK du run 49794218637) | `6a9e865e`, `42c39bfd` | idem ; conflits `VoltSettings.kt` et `Framework.cpp` (JNI) résolus en gardant les deux côtés |
| 16/12/2026 | Interface : « Zones à éviter » dans Plus et sur la fiche lieu | `23cae5b7` (contrôles locaux du fil UI) | avance rapide | idem |
| 16/12/2026 | **Poussée finale (livraison)** | — | `bc0ad2c6` | run [49796113999](https://github.com/GuillaumeDavid23/volt/actions/runs/49796113999) : vert (Plan, Tests and style, Debug APK, Ready to merge) ; APK `VoltNav-26121699-google-debug-bc0ad2c6.apk`, SHA-256 `3a1d5f84…c7c9233` |
| 17/12/2026 | #44 retours d'essais FB-024 à FB-029 (contre-expertise traitée, §1 ter de `ALPHA2_FIELD_FEEDBACK.md`) | `b17d3ac0` | `621da780` | run [50010491695](https://github.com/GuillaumeDavid23/volt/actions/runs/50010491695) : vert, démarrage sur émulateur compris ; APK `VoltNav-26121703-google-debug-621da780.apk`, SHA-256 `72465350…d7729c` ; rapport `LIVRAISON_17DEC.md` |
