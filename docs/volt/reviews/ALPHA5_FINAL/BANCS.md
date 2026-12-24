# Bancs avant/après

Tous les chiffres de ce fichier viennent de bancs **dans le cloud** (moteur C++ de recherche compilé en bureau,
1 fil, cartes réelles 261110/261218). Ils ne disent rien du temps sur le S26 Ultra : la mesure téléphone est
prévue dans la campagne finale ([PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md)).

Outils : `volt_search_bench` (`--packs_dir`, `--typing`, `--taxonomy_dir`), `tools/volt/search/typing_sim.py`,
`tools/volt/addresses/strict_score.py`. Corpus : `dev` (360 requêtes Places, sert à régler), `osm` (312),
`manual` (25 requêtes écrites à la main), `poi` (requêtes catégorie et adresse). Le corpus `holdout` de Places
est **gelé** : seuls ses agrégats sont lus, jamais ses lignes.

## 1. Adresses (pack BAN 80/62)

| Mesure | Cartes seules | Alpha 5 (cartes + pack BAN) |
|---|---|---|
| 200 adresses BAN, bonne adresse en tête | 52 % | 99,5 % |
| 300 variantes (fautes, abréviations), en tête | 53 % | 97 % |
| 300 adresses jamais vues (graine 20261220), **exacte** en tête, mesure stricte | 25 % | 98,3 % |
| Lieux identiques avant/après (non-régression) | 83/83 | 83/83 |

Niveau : testé auto. Détail : [`RECHERCHE_ADRESSES_ALPHA5.md`](../RECHERCHE_ADRESSES_ALPHA5.md).

## 2. Lieux (packs Places)

Moteur C++ de l'app (fusion cartes + packs), 3 cartes (Somme, Pas-de-Calais, Nord) :

| Corpus | Cartes seules | Packs 20/12 | Packs q3 + générique | Packs q3f (e9590a88) | Contre-expertise (531a4fe1) |
|---|---|---|---|---|---|
| dev, en tête / top 5 / trouvés | 68,1 % | — | 76,5 % | 276 / 327 / 351 sur 360 | 278 / 327 / 351 |
| dev jugé comme Python (`--category_only`) | — | — | — | — | 313 / 347 / 358 (87 %) |
| osm, en tête / top 5 / trouvés | 73 % | 81 % | — | 255 / 296 / 304 sur 312 | 258 / 297 / 305 |
| manual, en tête / top 5 / trouvés | 64 % | 72 % | — | 17 / 23 / 25 sur 25 | 17 / 23 / 25 |
| poi | — | — | 71 | 73 / 76 / 80 sur 83 | 72 / 76 / 80 |
| diagnostic (graine 20261222) | — | — | — | 292 / 327 / 341 sur 360 | 292 / 329 / 340 |
| **final indépendant** (graine 20261221) | — | — | — | 288 / 322 / 332 sur 360 | **284** / 325 / 334 |
| holdout gelé (agrégats sur 534) | — | — | 72,5 / 94,4 % | 386 / 428 / 504 | 389 / 430 / 504 |
| holdout jugé comme Python (`--category_only`) | — | — | — | — | 452 / 496 / 527 (84,6 / 92,9 / 98,7 %) |

Moteur Python de Places sur les mêmes packs : dev 302/360 (83,9 %), holdout 82,4 / 91,6 / 93,1 %. Jugé de la même façon, le
C++ de l'app fait 84,6 / 92,9 / 98,7 % sur le holdout (mesure d'agrégats seulement, rien n'a été réglé dessus). L'écart avec
l'app venait surtout du banc : le C++ exigeait le nom attendu pour « catégorie » et « autour », pas Python. Jugé
pareil, le C++ fait 87 % sur dev ([CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md) §2).

### Essai rejeté cette nuit

« Distances comptées depuis la commune demandée » (pour « Carrefour Roye », « gare Angers ») : améliore ces cas
mais fait perdre 5 premiers rangs sur `osm` (255 → 250 : « Action Abbeville », « crédit agri arras », « banque
Arras », « subwey etaples », « centre leclerc fruges » passent 2e ou 4e), parce que le centre de la grande ville
remplace la position de l'utilisateur. **Non retenu** ; patch gardé dans
`/mnt/project-files/alpha5/rejete/query-pivot-v2.patch`.

## 3. Contrôles ciblés (12 départements)

| Requête | Avant (soir 20/12) | Tête de branche |
|---|---|---|
| Eu (commune de 2 lettres) | noyé sous des rues « … d'Eu » | Eu en tête |
| Ham | Ham (Belgique / autres) | Ham (Somme) en tête |
| BK | « Shegaon Bk », « Bkrashislung » | Burger King (synonyme d'enseigne) |
| McDo / Mac Do | catégorie restaurants | McDonald's |
| Carrefour Roye | Carrefour City Roye 2e | 1er (contre-expertise) |
| gare Angers, Leclerc Caen, Lidl Le Mans | Station Hangest, Leclerc d'Arras | la commune en tête, carte à proposer (contre-expertise) |
| Auchan Berck | Auchan Billy-Berclau | Berck en tête (aucun Auchan à Berck dans les données) |
| Y | commerces « … Y » | Y (Somme) en tête |
| « Abeville », WC sans nom | — | encore faibles, listés dans [PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md) |

## 4. Vitesse : frappe touche par touche

Banc `--typing` : 889 frappes tirées du corpus `osm` (60 requêtes tapées lettre par lettre). « first » = première
liste affichée, « full » = liste complète. Machine cloud partagée : comparer les lignes entre elles, pas aux
objectifs téléphone.

| Cartes | Version | first p50 / p95 | full p50 / p95 / p99 (ms) | RSS max | CPU |
|---|---|---|---|---|---|
| 3 dép. | avant index national (q3all) | 173 / 630 | 189 / 657 / 1 411 | 186 Mo | 225 s |
| 3 dép. | index national (q3nat) | 170 / 601 | 180 / 612 / 1 238 | 200 Mo | 217 s |
| 12 dép. | avant index national (q3all) | 320 / 1 437 | 420 / 1 692 / 3 184 | 380 Mo | 503 s |
| 12 dép. | index national (q3nat) | 305 / 1 445 | 374 / 1 560 / 3 169 | 368 Mo | 456 s |
| 12 dép. | + classement DFA (220da194) | 252 / 1 344 | 287 / 1 423 / 2 569 | 375 Mo | 381 s |
| 26 dép. | tête de branche (3ff869f2) ¹ | 368 / 1 924 | 429 / 2 360 / 4 819 | 467 Mo | 551 s |
| 12 dép. | packs q3f, à froid, avant contre-expertise (e9590a88) | 252 / 1 429 | 288 / 1 478 / 2 564 | 373 Mo | 374 s |
| 12 dép. | packs q3f, à froid, contre-expertise | 23 / 139 | 278 / 1 314 / 2 600 | 387 Mo | 379 s |
| 12 dép. | packs q3f, à chaud, avant | 230 / 1 253 | — / 1 324 / 2 477 | 403 Mo | 730 s |
| 12 dép. | packs q3f, à chaud, contre-expertise | 20 / 115 | — / 1 219 / 2 256 | 401 Mo | 675 s |
| 3 dép. | packs q3f, avant | 144 / 483 | — / 491 / — | 199 Mo | 181 s |
| 3 dép. | packs q3f, contre-expertise | 19 / 88 | — / 483 / — | 194 Mo | 165 s |

Premier résultat pertinent et liste stabilisée (p95, ms), avant → après : 12 dép. à froid 1 467 → 445 et
1 439 → 989 ; 12 dép. à chaud 1 322 → 426 et 1 290 → 876 ; 3 dép. 483 → 259 et 485 → 423. Avec 3 cartes, les
trois objectifs (100 / 300 / 700 ms) sont tenus sur ce banc cloud ; avec 12, la première liste et le premier
pertinent s'en approchent mais la liste stabilisée reste à ~0,9-1 s. Revers : la toute première frappe d'une
session à froid passe de 1,4 à 2,3 s (12 dép.) et de 0,49 à 0,75 s (3 dép.), à cause des deux passes.

¹ Mesuré pendant que deux autres bancs tournaient sur la même machine : chiffres gonflés, à refaire seul.

Contre-expertise (P1) : le banc donne aussi le **premier résultat pertinent** (lieu attendu dans le top 5) et la
**liste stabilisée** par frappe. 12 départements à froid, avant → après : pertinent p95 1 467 → 445 ms, stabilisée
p95 1 439 → 989 ms, première liste p95 1 429 → 139 ms. Objectifs (100 / 300 / 700 ms) **pas encore atteints**
au p95. Détail : [CONTRE_EXPERTISE.md](CONTRE_EXPERTISE.md) §1.

Le **30 départements** demandé attend les cartes France 261220 du PC : le cloud n'a que 26 cartes utilisables.
Script prêt : [DEMAIN.md](DEMAIN.md).

Simulateur de frappe continue (`typing_sim.py`, 12 dép., avant la contre-expertise) : premier résultat pertinent
depuis la touche qui le rend possible, p95 ≈ 4,1-4,4 s. Cause mesurée : mot final d'1-2 lettres (p95 1,3 s, p99
2,2 s sur 1 fil) et coût ×1,7-2 de 3 à 12 départements. Traité par la contre-expertise (packs d'abord, mot court
en mot entier puis 2e passe annulable) ; l'index de préfixes des enseignes reste à brancher.

## 5. Planificateur

Pas de mesure nouvelle possible dans le cloud : le banc ne route plus entre cartes (RouteNotFound), seul
Abbeville (intra-Somme) tourne, identique. Le rejeu des 5 anciens ROUTE_FAILED et des trajets
Annecy/Royan/Paris/Beauvais/Amiens se fera sur le PC avec `tools/volt/alpha5/rejeu_planificateur.sh` puis
`compare_rejeu.py` ([DEMAIN.md](DEMAIN.md)).
