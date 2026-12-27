# Corpus 7, mesure unique de décision

400 sites mesurés, 316 valides. Statuts du relevé : entree 316, non_identifie 31, pin_faux 28, pas_client 25.
A' = A : positions q3g et q3h identiques sur les 400 sites (gel INPUTS.sha256). Dd et D sont des oracles de diagnostic, jamais un résultat de l'application.

## 1. Résultats globaux

| Variante | strict valides | IC 95 % | strict global | 4/4 directions | fonctionnel | v2 |
|---|---|---|---|---|---|---|
| A | 240/316 (75.9 %) | 71-80 % | 240/400 | 239 | 248 | 247 |
| A' | 240/316 (75.9 %) | 71-80 % | 240/400 | 239 | 248 | 247 |
| B | 240/316 (75.9 %) | 71-80 % | 240/400 | 239 | 248 | 247 |
| B fastest | 113/316 (35.8 %) | 31-41 % | 113/400 | 113 | 188 | 113 |
| C | 267/316 (84.5 %) | 80-88 % | 267/400 | 265 | 276 | 267 |
| Dd (oracle) | 277/316 (87.7 %) | 84-91 % | 277/400 | – | – | 280 |
| D (oracle) | 303/316 (95.9 %) | 93-98 % | 303/400 | – | – | 303 |

## 2. Comparaisons appariées (strict, sites valides)

| Comparaison | pertes | gains | McNemar exact p |
|---|---|---|---|
| A' contre A (données) | 0 | 0 | 1 |
| B contre A' (sélection) | 0 | 0 | 1 |
| B contre A (bénéfice global) | 0 | 0 | 1 |
| C contre A (diagnostic) | 12 | 39 | 0.000198 |
| Dd contre A (potentiel des données, oracle) | 0 | 37 | 1.46e-11 |
| D contre A (potentiel total, oracle) | 0 | 63 | 2.17e-19 |

## 3. Arrivées critiques (toutes les directions, tous les sites)

| Variante | arrivées critiques | régressions critiques contre A |
|---|---|---|
| A | 84 | – |
| B | 84 | 0 |
| B fastest | 106 | 76 |
| C | 113 | 55 |

## 4. Par strate

| groupe | valides | A | B | C | Dd | D |
|---|---|---|---|---|---|---|
| aire_autoroute | 23 | 13 (37-74 %) | 13 (37-74 %) | 10 (26-63 %) | 15 (45-81 %) | 18 (58-90 %) |
| borne_privee | 34 | 24 (54-83 %) | 24 (54-83 %) | 26 (60-88 %) | 30 (73-95 %) | 34 (90-100 %) |
| centre_commercial | 23 | 15 (45-81 %) | 15 (45-81 %) | 16 (49-84 %) | 17 (54-87 %) | 22 (79-99 %) |
| double_chaussee | 30 | 26 (70-95 %) | 26 (70-95 %) | 25 (66-93 %) | 27 (74-97 %) | 29 (83-99 %) |
| grande_surface | 22 | 14 (43-80 %) | 14 (43-80 %) | 20 (72-97 %) | 19 (67-95 %) | 22 (85-100 %) |
| source_unique | 11 | 9 (52-95 %) | 9 (52-95 %) | 10 (62-98 %) | 10 (62-98 %) | 10 (62-98 %) |
| station_urbaine | 12 | 11 (65-99 %) | 11 (65-99 %) | 12 (76-100 %) | 11 (65-99 %) | 12 (76-100 %) |
| temoin | 161 | 128 (73-85 %) | 128 (73-85 %) | 148 (87-95 %) | 148 (87-95 %) | 156 (93-99 %) |

## 5. Par département

| groupe | valides | A | B | C | Dd | D |
|---|---|---|---|---|---|---|
| 04 | 22 | 19 (67-95 %) | 19 (67-95 %) | 19 (67-95 %) | 19 (67-95 %) | 21 (78-99 %) |
| 18 | 19 | 15 (57-91 %) | 15 (57-91 %) | 17 (69-97 %) | 18 (75-99 %) | 19 (83-100 %) |
| 25 | 25 | 19 (57-89 %) | 19 (57-89 %) | 22 (70-96 %) | 24 (80-99 %) | 24 (80-99 %) |
| 2B | 26 | 17 (46-81 %) | 17 (46-81 %) | 19 (54-86 %) | 20 (58-89 %) | 24 (76-98 %) |
| 31 | 39 | 32 (67-91 %) | 32 (67-91 %) | 30 (62-87 %) | 34 (73-94 %) | 36 (80-97 %) |
| 40 | 34 | 23 (51-81 %) | 23 (51-81 %) | 29 (70-94 %) | 28 (66-92 %) | 34 (90-100 %) |
| 49 | 31 | 26 (67-93 %) | 26 (67-93 %) | 30 (84-99 %) | 30 (84-99 %) | 31 (89-100 %) |
| 52 | 21 | 11 (32-72 %) | 11 (32-72 %) | 19 (71-97 %) | 17 (60-92 %) | 19 (71-97 %) |
| 56 | 22 | 19 (67-95 %) | 19 (67-95 %) | 18 (61-93 %) | 19 (67-95 %) | 20 (72-97 %) |
| 74 | 38 | 31 (67-91 %) | 31 (67-91 %) | 33 (73-94 %) | 34 (76-96 %) | 36 (83-99 %) |
| 93 | 39 | 28 (56-83 %) | 28 (56-83 %) | 31 (64-89 %) | 34 (73-94 %) | 39 (91-100 %) |

## 6. Par densité

| groupe | valides | A | B | C | Dd | D |
|---|---|---|---|---|---|---|
| periurbain | 112 | 82 (64-81 %) | 82 (64-81 %) | 96 (78-91 %) | 99 (81-93 %) | 108 (91-99 %) |
| rural | 52 | 36 (56-80 %) | 36 (56-80 %) | 39 (62-85 %) | 41 (66-88 %) | 48 (82-97 %) |
| urbain | 152 | 122 (73-86 %) | 122 (73-86 %) | 132 (81-91 %) | 137 (84-94 %) | 147 (93-99 %) |

## 7. Par confiance du relevé

| groupe | valides | A | B | C | Dd | D |
|---|---|---|---|---|---|---|
| basse | 82 | 51 (51-72 %) | 51 (51-72 %) | 65 (69-87 %) | 66 (71-88 %) | 80 (92-99 %) |
| haute | 11 | 9 (52-95 %) | 9 (52-95 %) | 8 (43-90 %) | 9 (52-95 %) | 9 (52-95 %) |
| moyenne | 223 | 180 (75-85 %) | 180 (75-85 %) | 194 (82-91 %) | 202 (86-94 %) | 214 (93-98 %) |

## 8. Par type d'accès relevé

| groupe | valides | A | B | C | Dd | D |
|---|---|---|---|---|---|---|
| client | 139 | 101 (65-79 %) | 101 (65-79 %) | 115 (76-88 %) | 123 (82-93 %) | 134 (92-98 %) |
| client? | 74 | 44 (48-70 %) | 44 (48-70 %) | 57 (66-85 %) | 57 (66-85 %) | 72 (91-99 %) |
| urbain | 103 | 95 (85-96 %) | 95 (85-96 %) | 95 (85-96 %) | 97 (88-97 %) | 97 (88-97 %) |

## 9. Causes d'échec (sites valides, exclusives)

Statuts hors sites valides : pin faux = position du commerce incorrecte ; non identifié et sans accueil client sont listés en tête. Les causes s'appliquent aux sites valides ; « incertain » = référence manuelle de confiance basse ou seulement client?.

| cause | A | dont incertain | B | dont incertain |
|---|---|---|---|---|
| absence de candidat correct dans les données | 26 | 15 | 26 | 15 |
| candidat correct disponible mais non retenu | 37 | 15 | 37 | 15 |
| mauvaise projection sur le graphe | 4 | 1 | 4 | 1 |
| voie absente du graphe | 7 | 0 | 7 | 0 |
| restriction ou barrière | 2 | 1 | 2 | 1 |

Candidat correct non retenu par la règle B : {'below_tau': 37} (below_tau = confiance sous 0,8 ; critical = arrivée critique ; not_fastest = un autre accès plus rapide). Confiance du meilleur bon candidat : 0.07, 0.07, 0.07, 0.07, 0.14, 0.14, 0.14, 0.14, 0.25, 0.30, 0.30, 0.30, 0.30, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.49, 0.78, 0.78, 0.78, 0.78, 0.78, 0.78, 0.78, 0.78, 0.78.

Échecs de A avec la même arrivée depuis les 4 directions : 76/76.
Directions non calculables : 3 sites vn:FR-49:0004603 (3/4), vn:FR-49:0013445 (3/4), vn:FR-49:0013427 (3/4).

## 10. Calibration des accès q3h (critère C6 : accès à 30 m au plus d'un accès relevé)

| tranche | conf C6 | accès | justes | IC 95 % | sites | sites justes | IC 95 % |
|---|---|---|---|---|---|---|---|
| osm_parking_0.6 | 0.3 | 255 | 61 | 19-30 % | 175 | 53 | 24-37 % |
| osm_parking_0.7 | 0.67 | 19 | 9 | 27-68 % | 19 | 9 | 27-68 % |
| osm_parking_entrance_0.8 | – | 8 | 1 | 2-47 % | 6 | 1 | 3-56 % |
| osm_parking_entrance_0.9 | – | 1 | 0 | 0-79 % | 1 | 0 | 0-79 % |
| osm_road_0.3 | 0.25 | 20 | 2 | 3-30 % | 18 | 2 | 3-33 % |
| osm_road_0.4 | 0.49 | 504 | 339 | 63-71 % | 310 | 236 | 71-81 % |
| osm_topo_50_100 | 0.07 | 259 | 73 | 23-34 % | 111 | 33 | 22-39 % |
| osm_topo_ge100 | 0.14 | 329 | 22 | 4-10 % | 114 | 12 | 6-18 % |
| osm_topo_lt50 | 0.78 | 179 | 125 | 63-76 % | 82 | 61 | 64-83 % |

Score de Brier (accès, sites valides) : 0.196 sur 1574 accès.
Couverture au seuil 0.8 : 0/400 sites ; abstention 400/400.

## 11. Décision (PREREG §7)

- NON : B bat A, McNemar exact p < 0,05 (0 pertes, 0 gains, p = 1)
- OUI : B perd au plus 2 témoins (0)
- OUI : aucune strate ne perd plus d'un site (0)
- OUI : aucune régression critique (0)

Verdict : le pin reste la destination. Résultat de ce corpus, avec son intervalle ; ne vaut pas taux national.

## 12. Banc

```
version 261220 image voltmaps:latest sha256:431c0a59424048fce33bfb00c9134730e77d403cd71e6273170606b4ff2347a0
rc=0 in 1217 s
lines 2770 for 2770 inputs
2026-12-22T06:41:20Z
```
