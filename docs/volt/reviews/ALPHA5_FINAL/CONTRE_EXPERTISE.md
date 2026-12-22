# Contre-expertise du 20/12 au soir : ce qui a changé (P1, P2, P4, P5)

Demande de Guillaume (20/12 22h58) après la revue indépendante d'ALPHA5_FINAL et des PR 69, 70, 75, 76 :
avancer dans le cloud seulement, pendant la génération des cartes France. Le fil Application porte P1, P2, P4 et
P5 ; P3 (Maps et Places) est résumé au §5. Tout est **développé et testé automatiquement** dans le cloud ; rien
n'est vu sur le S26, à l'émulateur ni en voiture.

## 1. P1 : vitesse de la recherche

Changements (commit `511bfc56`) :

- Les packs hors ligne et l'index national sont fusionnés et envoyés **avant** la lecture des cartes : la liste se
  remplit en quelques dizaines de millisecondes.
- Un dernier mot d'1 ou 2 lettres est cherché dans les cartes comme un mot entier (« eu », « bk », « a1 »), puis
  comme un préfixe dans une 2e passe que la touche suivante annule. La 2e passe est sautée quand la liste complète
  déjà le mot (« carrefour c » montre Carrefour City).
- Une recherche annulée n'est plus fusionnée avec les packs (elle retardait la suivante sur l'unique fil moteur).
- Cache borné des recherches dans les packs (32 requêtes), vidé à chaque ajout ou retrait de pack.
- Une commune tapée entière ou commencée vient de l'index national, même sans sa carte (Eu, Y, « ami » → Amiens).

Banc `volt_search_bench --typing`, 889 frappes du corpus `osm` (60 requêtes tapées lettre par lettre), packs q3f,
machine cloud à 4 cœurs, 1 fil moteur, chaque frappe menée à son terme (pas d'annulation par la suivante) :

| 12 départements, à froid | Avant (`e9590a88`) | Après | Objectif de Guillaume |
|---|---|---|---|
| Première liste, p50 / p95 | 252 / 1 429 ms | 23 / 139 ms | < 100 ms : **pas atteint** au p95 |
| Premier résultat pertinent (top 5), p50 / p95 | 243 / 1 467 ms | 24 / 445 ms | < 300 ms p95 : **pas atteint** |
| Liste stabilisée, p50 / p95 | 258 / 1 439 ms | 214 / 989 ms | < 700 ms p95 : **pas atteint** |
| Liste complète, p95 / p99 | 1 478 / 2 564 ms | 1 314 / 2 600 ms | — |
| Première frappe de la session (froid) | 1 431 ms | 2 268 ms | — (plus lente : 2 passes) |
| Frappes où le lieu finit dans le top 5 | 601 | 593 | — |
| Changements de tête d'une frappe à l'autre | 244 / 717 | 305 / 717 | plus d'instabilité (packs puis cartes) |
| Mémoire max / CPU total | 373 Mo / 374 s | 387 Mo / 379 s | — |
| Chargement : moteur / packs / index national | 114 / 4 / 55 ms | 105 / 3 / 60 ms | — |

À chaud (12 dép., `--warm`), avant → après : première liste p95 1 253 → 115 ms, pertinent p95 1 322 → 426 ms,
stabilisée p95 1 290 → 876 ms. Sur **3 départements** (à froid) : première liste p95 483 → **88 ms**, pertinent p95
483 → **259 ms**, stabilisée p95 485 → **423 ms** : les trois objectifs sont tenus **sur ce banc cloud avec 3
cartes**, pas avec 12. Première frappe de session à froid : 491 → 748 ms (3 dép.). Détail : [BANCS.md](BANCS.md) §4.
Tailles : index national 10,5 Mo
(4,5 Mo compressé dans l'APK), packs Places q3f 80+62 : 109 Mo décompressés, adresses BAN 80/62 : 24,5 Mo.

Ce qui manque pour les objectifs : la première frappe à froid (ouverture des cartes), le p95 des frappes dont la
liste se complète en 2e passe, et la mesure sur le S26 (aucun chiffre téléphone). L'index de préfixes des
enseignes (schéma proposé par Places, `brand_stat`/`brand_place`) n'est **pas** branché : en attente de sa
confirmation.

## 2. P2 : pertinence

**L'écart « 10 points » entre Python et C++ venait surtout du banc.** Le banc C++ exigeait le nom attendu pour
les requêtes « catégorie » et « autour », alors que `corpus.hit()` de Places accepte tout lieu de la bonne
catégorie près de la cible. Jugé comme Python (`--category_only`, commit `d4634e6c`), le C++ fait **313/360 en
tête (87 %)** sur `dev`, contre 302 (83,9 %) pour Python. Comparaison ligne à ligne avec l'ancien jugement :
Python gagnait 64 requêtes (30 « catégorie », 16 « autour », presque toutes par la règle du banc), le C++ 39.

Changements (`511bfc56`, `c90aca9e`, `531a4fe1`) : lecture « quoi + commune » (« carrefour roye », « kfc
abeville » avec une faute) qui met d'abord les résultats de cette commune et cherche les packs autour d'elle ;
commune en tête quand rien n'y est trouvé (sa carte peut alors être proposée) ; homonymes petits et lointains
écartés ; départements jamais pris pour des communes (bug de l'index national corrigé : « Nord »).

| Corpus (3 cartes, packs q3f) | Avant | Après | Remarque |
|---|---|---|---|
| dev (360, sert à régler) en tête / top 5 / trouvés | 276 / 327 / 351 | 278 / 327 / 351 | |
| osm (312) | 255 / 296 / 304 | 258 / 297 / 305 | |
| manual (25) | 17 / 23 / 25 | 17 / 23 / 25 | |
| poi (83) | 73 / 76 / 80 | 72 / 76 / 80 | « Château de Rambures » : doublon pack/carte |
| diagnostic (360, graine 20261222, neuf) | 292 / 327 / 341 | 292 / 329 / 340 | lignes lues pour corriger |
| **final indépendant** (360, graine 20261221, jamais réglé) | 288 / 322 / 332 | **284 / 325 / 334** | **baisse en tête** |
| holdout Places (534, gelé, agrégats) | 386 / 428 / 504 | 389 / 430 / 504 | jamais lu ligne à ligne |
| holdout jugé comme Python | — | 452 / 496 / 527 | Python : 440 / 489 / 497 (82,4 / 91,6 / 93,1 %) |

Le corpus final (`tools/volt/alpha5/corpus/final_80_62.tsv`, `final_corpus.py`) est tiré des packs Places sans
OSM, hors lieux du corpus dev ; seuls ses totaux et ses totaux par type sont lus. Il a été mesuré pour 4 versions (avant,
puis 3 versions) ; les corrections viennent du corpus de diagnostic. La baisse de 4 premiers rangs (−1,1 point)
se répartit en « nom » −2, « nom + commune » −2, « enseigne » −2, « catégorie » +2 ; le top 5 gagne 3. **Non résolue** : la lecture « quoi + commune » reste un compromis (familles corrigées, tête un peu
moins bonne sur ce corpus). Elle est isolée dans `places_merge.cpp` (`MergePlaces`, bloc « town ») et peut être
coupée sans toucher au reste si Guillaume le préfère.

| Famille (12 départements ou 3 cartes) | Avant | Après |
|---|---|---|
| Carrefour Roye | Carrefour City Roye 2e | 1er |
| Eu, Y | rues et commerces « … Eu », « … Y » | la commune en tête |
| gare Angers, Leclerc Caen, Lidl Le Mans (cartes absentes) | Station Hangest, Leclerc d'Arras | la commune en tête (carte à proposer) |
| Auchan Berck (pas d'Auchan à Berck dans les données) | Auchan Billy-Berclau | Berck en tête |
| Abeville (faute seule) | Rue d'Abeville puis Abbeville | inchangé |
| WC sans nom | nom vide, commune seule | inchangé (affichage du type à vérifier à l'émulateur) |

`query-pivot-v2` n'a pas été réintroduit.

## 3. P4 : stabilité et énergie

- **Plantage natif du 20/12** : le garde-fou caméra (`882af5cf`) écrit maintenant, quand il refuse un écran non
  fini, la description de l'animation fautive (chemin, poses de départ et d'arrivée, durées, temps écoulé ;
  `fbbd4e98`). Le prochain rapport dira quelle animation produit le NaN. Rappel : la trace complète est déjà dans
  les rapports de plantage (`/telemetrie/v1/crash-reports/…/text` et `tombstone.pb`), symbolisable avec le `.so`
  non dépouillé gardé avec l'APK.
- **Android Auto** : cycle de vie relu (`CarAppSessionBase`, `NavigationScreen`) : intentions mises en file pendant
  le chargement des cartes et rejouées dans l'ordre, reprise du trajet du téléphone à l'affichage de la voiture
  (`onRestoreRoute`), écran de guidage retiré si le téléphone a arrêté le guidage, positions arrivées après la
  reprise par le téléphone ignorées, arrêt du guidage confirmé (`1f10c620`). Rien de nouveau codé ; **rien testé
  sur DHU ni en voiture**. À regarder pendant l'essai : changement de destination depuis le téléphone pendant un
  guidage AA, déconnexion USB puis reconnexion en roulant.
- **Énergie** : [ENERGIE.md](ENERGIE.md) §4. Aucun calage possible sur deux trajets : l'apprentissage demande
  20 km et 8 points par échantillon, rétrécit et borne le facteur.

## 4. P5 : branche candidate et données sur le S26

- Branche candidate = `claude/project-thread-gm7j0x` (PR 69). Les PR 75 (site) et 76 (Places, outils Python)
  fusionnent sans conflit mais n'apportent rien à l'APK. La PR 70 (Maps) : son code de routage est identique à la
  branche, sauf deux commits repris ici (`f98ec97e` serveur de cartes VoltNav optionnel, `e76eb9ea` vitesses
  conditionnelles illisibles) ; son `bench/volt_access` est plus ancien (non repris) ; conflit seulement sur
  `docs/volt/ARCHITECTURE.md`.
- Import sans VPS : « Recherche hors ligne » → Importer accepte maintenant **plusieurs fichiers** (`8645255f`).
  Procédure : [DEMAIN.md](DEMAIN.md) « Données sur le S26 ». Les métadonnées des 6 fichiers (BAN 80/62, Places q3f
  80 et 62, couche OSM 80 et 62, index national) donnent bien leur type et leur région ; le moteur C++ les charge
  tous (banc). L'index national sert aussi quand l'interrupteur Places est coupé.
- Tests : `search_tests` verts ; contrôles Kotlin (`:libs:ev:testDebugUnitTest`, ktlint, detekt) verts ;
  `search_integration_tests` : 1 échec (`ProcessorTest_SkipSuggestWithAddress`) **déjà présent avant** ces
  changements (vérifié sur les sources de `e9590a88`).

## 5. P3 (fils Maps et Places), pour mémoire

- Maps : corpus 4 strict 32/41 (78 %), règle v2 33/41 ; trois corpus aléatoires 108/130 (83,1 %), v2 86,2 % ;
  22 causes d'échec classées ; rien à intégrer dans l'APK.
- Places : q3f reste la référence unique ; rangs Python du dev dans `/mnt/project-files/places/rangs/`.

## 6. Ce qui reste ouvert

Objectifs de temps non atteints (§1) ; baisse en tête du corpus final (§2) ; index de préfixes des enseignes à
brancher ; mesure du S26 ; tout le reste de [PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md).
