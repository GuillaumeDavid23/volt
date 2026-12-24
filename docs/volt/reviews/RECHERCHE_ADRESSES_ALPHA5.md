# Recherche d'adresses BAN : mesures Alpha 5 (20/12/2026, banc natif cloud)

Banc `volt_search_bench` (bureau, Release), cartes Organic Maps 261110 (Somme, Pas-de-Calais, World, WorldCoasts),
point de départ à 5,5 km, réussite si le résultat est à moins de 100 m. « Pack » = même banc avec
`--packs_dir` contenant `addresses-FR-80-62.sqlite` (BAN, lot du 18/12/2026, 966 328 adresses, 24,5 Mo,
9,8 Mo compressé). Ce sont des mesures de banc natif sur PC cloud, pas des mesures du S26.

| Jeu | Cartes seules : en tête / 5 premiers / trouvée | Cartes + pack | Temps médian (p95) cartes → avec pack |
|---|---|---|---|
| BAN 200 (graine 2026, 100 Somme + 100 Pas-de-Calais) | 52 % / 69 % / 70 % | **99,5 % / 99,5 % / 99,5 %** | 245 ms (963) → 238 ms (941) |
| 300 variantes saisies (abréviations, fautes, numéro après, code postal, sans commune ; graine 2027) | 53 % / 64 % / 67 % | **97 % / 99 % / 99 %** | 209 ms (818) → 220 ms (741) |
| 83 requêtes de lieux et commerces (`tools/volt/search_bench/scenarios.tsv`) | 84 % / 90 % / 92 % | 84 % / 90 % / 92 %, rangs identiques | 160 ms → 160 ms |

Le rapport Maps citait 56 % / 65 % / 68 % sur BAN 200 avec un autre jeu de cartes : l'écart de 4 points en tête vient
des cartes, le classement des 65 échecs (51 sur le numéro) reste le même. Recherche dans le pack seule : 20 ms
médian, 26-37 ms p95.

Jeu de 387 adresses (`bench_addresses_387.tsv`, branche Maps) : il couvre toute la France (4 adresses par
département) ; seules 8 sont dans la Somme ou le Pas-de-Calais, toutes trouvées en tête avec le pack. Ce jeu ne
mesure le pack qu'avec un pack national (environ 26 millions d'adresses, ordre de grandeur 650 Mo non compressé,
260 Mo compressé, extrapolé du pilote, non construit).

## Règles de fusion (`places_merge.cpp`)

- Au plus 2 adresses du pack, en tête, seulement si le numéro existe dans la BAN et que la requête est couverte à
  80 % ; une adresse à plus de 0,5 point de la meilleure est une autre rue et n'est jamais montrée (cas
  « 9 Rue de Plachy » → « 9 Rue de Vers » de la même commune).
- Si la carte a déjà ce numéro à moins de 25 m (résultat nommé « rue, numéro »), pas de copie : le résultat de la
  carte est remonté en tête (17 cas sur 200 où la commune passait avant l'adresse exacte). Une rue ou une commune
  proche n'est pas l'adresse.
- Un numéro absent du pack n'est jamais présenté comme l'adresse.

Échecs restants (variantes) : homonymes sans commune (« 10 Rue Neuve », « 1 Avenue Léon Blum »), apostrophe
typographique avec deux communes au même code postal, une faute sur deux lettres. Résultats bruts :
project-files `alpha5/recherche/`.

## Contrôle final : échantillon indépendant et mesure stricte (20/12 soir)

- **Échantillon jamais vu** : 300 adresses BAN (150 Somme, 150 Pas-de-Calais), graine 20261220 tirée après le gel des
  règles, requête « numéro [suffixe] voie, commune », départ à 5,5 km (`tools/volt/addresses/ban_sample.py`).
- **Mesure stricte** (`tools/volt/addresses/strict_score.py`) : le premier résultat doit être à moins de 100 m **et**
  porter le numéro exact, suffixe compris (bis, ter, lettre), sur la même voie. La mesure « en tête » du banc ne
  regarde que la distance.
- Cartes 261110 Somme, Pas-de-Calais, Nord, World, WorldCoasts ; banc natif cloud, pas le S26.

| | Cartes seules | Pack, avant | Pack, après les 2 correctifs |
|---|---|---|---|
| En tête à moins de 100 m | 54,3 % | 99,3 % | **99,7 %** |
| Adresse exacte en tête (stricte) | 25,0 % | 97,0 % | **98,3 %** |
| Temps médian (p90) | 341 ms (920) | 365 ms (929) | même ordre |

Correctifs issus de ce contrôle (règles générales, aucune adresse codée) :

1. **Commune après la dernière virgule** (`AddressQuery::m_townFrom`) : « 51 Route de Clairmarais, Saint-Omer » donnait
   la route de Saint-Omer à Clairmarais. Les mots après la virgule comptent d'abord comme commune.
2. **Suffixe** (`places_merge.cpp`) : le 12 de la carte n'est plus pris pour le 12 C demandé ; seul un numéro de la
   carte identique, suffixe compris (« 56 bis » = « 56B »), évite la copie du pack.

Restent 5 écarts stricts : 4 où la carte et la BAN nomment la voie autrement (« Rue » / « Avenue Léo Lagrange »,
« Macquinghem » / « Maquinghen ») avec le bon point en tête, et 1 suffixe « n » de la BAN absent de la carte.
Non-régression : 300 variantes 97 % / 99 % / 99 % (inchangé) ; 83 lieux et commerces identiques avec et sans pack.
Tests `search_tests` : 3 nouveaux, tous les tests `VoltAddresses_*` et `VoltPlaces*` verts.
