# q3i : confiance des entrées topologiques recalibrée sur C6 + C7 (22/12/2026, part Places)

Corpus 7 mesuré et clos par Maps (e78ea36e), désormais corpus de développement. Toute règle issue d'ici sera jugée
sur un corpus 8 inédit. q3g et q3h ne changent pas. Seuil de la règle R : 0,8, inchangé.

Scripts : `bench/q3i_features.py` (variables par entrée), `bench/q3i_add_bdtopo.py` (route BD TOPO la plus proche,
WFS IGN), `bench/q3i_analyse.py` (validation croisée par département). Données :
`/mnt/project-files/places/destinations/q3i-places/` (`feat_all.tsv`, `calib_q3i.json`).

## 1. Données

Entrées topologiques OSM (`bench/topo_entrances.py`) des sites C6 qui ont un extrait OSM dans le cloud (12 dép.)
et des 400 sites C7 (11 dép.) : 1 044 entrées, dont **710 sur 163 sites qui ont une entrée client relevée**
(252 parkings), 234 justes à 30 m. 23 départements. Un parking compte pour **une** observation : chaque entrée est
pondérée par 1 / (nombre d'entrées du parking).

## 2. Confirmation BD TOPO : non discriminante (résultat négatif)

Les 710 entrées étiquetées ont toutes une route BD TOPO à moins de 15 m (706 « Libre », 3 « ayants droit », 1
« physiquement impossible »). C'est attendu : une entrée topologique est par construction une jonction avec une
voie publique, que BD TOPO contient aussi. **La condition ne sépare rien** ; elle est écartée comme confirmation
d'une confiance à 0,9 (réserve de Maps confirmée).

## 3. Calibration en validation croisée (un département retiré à la fois)

| Modèle | AUC | Brier |
|---|---|---|
| Règle D : exclusions (route publique traversée entre pin et entrée, sortie seule, restriction), puis tranche de distance au pin | 0,736 | 0,184 |
| Logistique légère (tranches de distance, route traversée, restriction, sortie seule, nombre d'entrées, surface, pin dans le parking) | 0,827 | 0,146 |

Taux observés par tranche de confiance prédite (effectif d'entrées ; parkings équivalents) :

| Prédit | Règle D | Logistique |
|---|---|---|
| 0-0,2 | 0,17 (451 ; 145) | 0,08 (365 ; 117) |
| 0,2-0,4 | 0,80 (29 ; 12) | 0,42 (146 ; 54) |
| 0,4-0,6 | 0,30 (102 ; 39) | 0,28 (47 ; 15) |
| 0,6-0,7 | — | 1,00 (10 ; 7) |
| 0,7-0,8 | 0,78 (128 ; 56) | 0,79 (122 ; 52) |
| 0,8-0,9 | — | 0,70 (20 ; 8) : **surestimé** |

Coefficients (modèle complet, lisibles) : entrée à moins de 50 m du pin +1,65 ; à 100 m ou plus −1,47 ; route publique
traversée −1,43 ; restriction −0,39 ; sortie seule −0,21 ; le reste faible. Cohérent avec Maps (AUC 0,78 sur C1-C6).

## 4. Ce qui compte : le gain sur le pin, pas la justesse de l'entrée

Sur les 280 sites avec entrée client relevée, le pin est déjà juste 153 fois. Choisir la meilleure entrée au-dessus
d'un seuil :

| Seuil | Sites changés | Entrée juste | Gains (pin faux → juste) | Pertes (pin juste → faux) | Net |
|---|---|---|---|---|---|
| D 0,7 | 71 | 55 (0,66-0,86) | 16 | 11 | +5 |
| D 0,8 | 0 | — | 0 | 0 | 0 |
| Logistique 0,7 | 72 | 55 | 15 | 10 | +5 |
| Logistique 0,8 | 13 | 9 | 2 | 3 | **−1** |

Même juste à 77 %, une entrée remplace souvent un pin **déjà bon** : l'essentiel des changements ne gagne rien et
une perte sur trois environ fait reculer. Au seuil 0,8, aucune variante ne donne de gain net. Conclusion : la
confiance d'une entrée n'est pas le bon objet. Pour q3i, il faut estimer **la probabilité de gain** : probabilité
que l'entrée soit juste **et** que le pin soit faux. Cela demande des variables qui prédisent l'échec du pin
(pin hors de tout parking, pin sur un bâtiment éloigné de toute voie, pin de source unique, catégorie grande
surface ou borne en parking privé), et pas seulement la qualité de l'entrée.

## 5. Recommandation pour q3i (à juger sur corpus 8)

1. Exclusions explicables gardées : route publique traversée, sortie seule, restriction.
2. Score de **gain** (entrée juste et pin faux), même validation croisée par département, un parking = une
   observation, précision sélective par site, pertes comptées à part. R ne déplace le pin que si ce score dépasse
   0,8.
3. BD TOPO écarté comme confirmation ; ortho relevée = seule confirmation forte aujourd'hui.
4. Rien n'est activé ; aucun seuil n'est baissé.

## 6. Limites

- 163 sites, 252 parkings : intervalles larges (par exemple 0,70 observé en 0,8-0,9 sur 8 parkings équivalents).
- Critère géométrique 30 m ; le critère fonctionnel de Maps peut différer.
- Les 7 départements C6 du lot national n'ont plus d'extrait OSM dans le cloud.

## 7. Étiquette routée de Maps sur C7 : gain contre accès bon (22/12, suite)

Données : `good_access_below_tau.tsv`, `decomp-c7.tsv` (fil Maps, C7 en développement) et la couche q3h gelée.
Le pin réussit déjà sur 240 des 316 sites valides. On compte 1 610 accès sur 313 sites. Chaque site compte pour
une observation. Validation croisée : un département retiré à la fois (11). Les variables sont seulement celles
disponibles sans vérité terrain : famille d'accès, route traversée, restriction, sortie seule, famille de catégorie
(pas les strates du tirage), densité, pin dans un parking, distance du pin à la route, source unique, distance de
l'accès au pin. Script : `bench/q3i_gain.py`. Sorties : `q3i-places/q3i_gain.json`,
`scores_*_lodo.tsv`.

| Cible | AUC | Brier | Au seuil 0,8 |
|---|---|---|---|
| Gain direct (accès bon ET pin faux) | 0,669 | 0,053 | ne dépasse jamais 0,5 : rien ne change (événement rare, 39 sites) |
| Accès bon à l'arrivée routée stricte | 0,825 | 0,168 | 63 sites changés, **4 gains, 0 perte** |

Pour la cible « accès bon », la calibration est correcte : 0,84 prévu pour 0,86 observé au-dessus de 0,8
(113 accès, 23,5 sites équivalents), et 0,75 prévu pour 0,77 observé entre 0,7 et 0,8. Les 59 autres changements
sont neutres : le pin et l'accès réussissent tous les deux. Au seuil 0,7, on compte 7 gains et 2 pertes ; à 0,9,
un seul site change.

Lecture : modéliser le gain directement ne marche pas, l'événement est trop rare. En revanche, une probabilité
calibrée d'arrivée routée stricte, avec R inchangée à 0,8, donne une amélioration **sélective** : +4 sites sur
316 (environ 1,3 point), sans perte sur le développement. Variables les plus fortes du modèle complet : distance
de l'accès au pin (−2,6 par 100 m), route traversée (−0,8), pin dans un parking (+0,8), pin loin de la route
(+0,6 par 100 m).

À faire avant toute conclusion :
1. Maps rejoue R sur ces scores (`scores_access_good_lodo.tsv`) avec les critères strict, fonctionnel et 4/4,
   et compte les régressions critiques, même parmi les changements neutres.
2. Geler le modèle (`model_all_c7`, coefficients dans `q3i_gain.json`) **avant** le corpus 8, puis juger sur le
   corpus 8 seulement.
3. Ne rien activer ; un gain de 4 sites en développement n'est pas une performance.

## 8. Rejeu Maps et gel du modèle (22/12)

Rejeu de R par Maps avec les scores hors département (b60bc8e0, DESTINATIONS_AUTO_ETUDE §12.8). Au seuil 0,8, en
choisissant le plus rapide : strict +2/−3, fonctionnel +3/−0, 4/4 +2/−3. En choisissant **la plus haute confiance
puis le temps** : +2/−0 en strict, en fonctionnel et en 4/4. Aucune régression critique (84 arrivées critiques, comme
avec le pin). À 0,7 : strict +8/−20, ce qui confirme qu'il ne faut pas baisser le seuil. +2 sur 316 n'est pas une
preuve.

Modèle **gelé** avant le corpus 8 : `voltplaces/data/q3i_model_c7.json` (entraîné sur tout C7). Le score
s'applique avec `bench/q3i_score.py` à tous les accès d'une liste de sites, valides ou non, sans lire de vérité
terrain. Copie gelée et empreintes : `/mnt/project-files/places/destinations/q3i-places/frozen-model/`
(`SHA256SUMS.txt`). Règle à préenregistrer pour le corpus 8 : R à 0,8, plus haute confiance puis temps, sinon pin.
