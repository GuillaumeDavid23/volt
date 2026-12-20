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

| Corpus | Cartes seules | Packs 20/12 | Packs q3 + générique | Tête de branche (3ff869f2) |
|---|---|---|---|---|
| dev, en tête / top 5 / trouvés | 68,1 % | — | 76,5 % | 276 / 327 / 351 sur 360 (76,7 / 90,8 / 97,5 %) |
| osm, en tête / top 5 / trouvés | 73 % | 81 % | — | 255 / 296 / 304 sur 312 (81,7 / 94,9 / 97,4 %) |
| manual, en tête | 64 % | 72 % | — | 17 / 23 / 25 sur 25 |
| poi, en tête | — | — | 71 | 72 |
| holdout (agrégats), en tête / trouvés | — | — | 72,5 / 94,4 % | non relancé (gelé) |

Moteur Python de Places sur les mêmes packs : holdout 82,4 / 91,6 / 93,1 %. L'écart avec l'app (≈ 10 points en
tête) vient du classement dans la fusion C++, pas des données ([PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md)).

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
| Carrefour Roye | Carrefour City Roye 2e | inchangé (voir §2, essai rejeté) |
| gare Angers | Rue de la Gare (autre commune) | inchangé |
| Leclerc Caen, Auchan Berck, « Abeville », WC sans nom, « Y » | — | encore faux ou faibles, listés dans [PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md) |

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

¹ Mesuré pendant que deux autres bancs tournaient sur la même machine : chiffres gonflés, à refaire seul.

Le **30 départements** demandé attend les cartes France 261220 du PC : le cloud n'a que 26 cartes utilisables.
Script prêt : [DEMAIN.md](DEMAIN.md).

Simulateur de frappe continue (`typing_sim.py`, 12 dép.) : premier résultat pertinent depuis la touche qui le
rend possible, p95 ≈ 4,1-4,4 s selon la version (écarts dans le bruit). C'est **loin** de l'objectif (p95 < 200 ms) :
les suggestions < 100 ms ne viennent aujourd'hui que de l'affinage local de la liste précédente. Cause mesurée :
mot final d'1-2 lettres (p95 1,3 s, p99 2,2 s sur 1 fil) et coût ×1,7-2 de 3 à 12 départements. Remède prévu
(non fait) : index de préfixes 2-3 lettres et cartes proches pour les saisies courtes.

## 5. Planificateur

Pas de mesure nouvelle possible dans le cloud : le banc ne route plus entre cartes (RouteNotFound), seul
Abbeville (intra-Somme) tourne, identique. Le rejeu des 5 anciens ROUTE_FAILED et des trajets
Annecy/Royan/Paris/Beauvais/Amiens se fera sur le PC avec `tools/volt/alpha5/rejeu_planificateur.sh` puis
`compare_rejeu.py` ([DEMAIN.md](DEMAIN.md)).
