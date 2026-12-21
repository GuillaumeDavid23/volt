# Accès automobile aux destinations — seconde campagne (20/12/2026)

Demande de Guillaume du 20/12 (19h43 Paris) après audit de `reach_places.py` :
seuils 10 à 150 m, qualité réelle des destinations, plusieurs directions d'arrivée,
corpus indépendant de 100 établissements complexes vérifiés à la main, comparaison
avec Organic Maps d'origine, quatre niveaux distincts. **La proximité géométrique
n'est jamais comptée comme une entrée automobile.**

Ce qui est mesuré ici : calcul d'itinéraire réel (moteur VoltNav, cartes 261218
80/62 et voisines) et contrôles automatiques sur OpenStreetMap (extrait du 18/12).
Le corpus est vérifié **au bureau** sur orthophoto IGN (Licence Ouverte) + OSM,
pas sur le terrain. Rien n'a été essayé en voiture.

## 1. Le 99,6 % de la première campagne

Mesuré au seuil **150 m**, distance **candidat d'accès → route** (candidats faibles
track/path/driveway exclus). Il ne varie presque pas avec le seuil :

| seuil | 10 m | 25 m | 50 m | 100 m | 150 m |
|---|---|---|---|---|---|
| candidat → route (1re campagne) | 99,58 % | 99,58 % | 99,58 % | 99,58 % | 99,61 % |

Cause : les candidats Places sont déjà posés sur la voie (projection sur la route la
plus proche, ou bord de bâtiment). Ce chiffre dit seulement que le routeur trouve
une route à côté du candidat. **Il ne prouve rien sur l'entrée.** Places a corrigé sa
doc (d7af5ee7) : « Ok » = « route atteignable à proximité » uniquement.

## 2. Seconde campagne : mêmes lieux, mesure pin → arrivée

3 054 lieux (les 3 064 moins 10 fusions de la q2 de Places), 11 191 cibles : le pin
du lieu + les 8 137 candidats q2. Pour chaque cible, **4 itinéraires** depuis 2 km
au nord, à l'est, au sud et à l'ouest (`volt_routing_bench --reach_compass_m=2000`),
avec le point d'arrivée réel et les 300 derniers mètres roulés.

Distance **pin du lieu → point d'arrivée** (la direction la plus favorable / les 4) :

| cible | 10 m | 25 m | 50 m | 100 m | 150 m |
|---|---|---|---|---|---|
| pin, meilleure direction | 57,2 % | 86,3 % | 95,2 % | 99,3 % | 99,7 % |
| pin, les 4 directions | 56,8 % | 85,8 % | 94,6 % | 98,8 % | 99,1 % |
| candidat rang 1 Places, 4 directions | 14,8 % | 37,8 % | 56,8 % | 79,1 % | 92,6 % |
| (candidat rang 1 → route, ancien critère) | 96,9 % | 99,7 % | 99,8 % | 99,8 % | 99,8 % |

Directions : le point d'arrivée est **le même pour les 4 directions** dans 99,6 %
des lieux. C'est le comportement du moteur hérité d'Organic Maps : la destination
est projetée sur la voie la plus proche, quel que soit le côté d'où l'on vient ;
seule l'approche change. Les approches sont contrôlées une à une (§3).

## 3. Contrôles de qualité (OSM autour de chaque arrivée)

Part des 3 054 lieux (destination = pin) où au moins une direction déclenche le
contrôle :

| contrôle | lieux |
|---|---|
| parking client (OSM, ≤ 60 m du pin) atteint | 36,2 % |
| parking client présent mais **non atteint** (arrivée sur la rue) | 20,5 % |
| barrière fermée sur les 300 derniers mètres (portail, barrière levante, bollard, blocs) | 2,3 % |
| voie privée ou livraison sur l'approche | 1,2 % |
| arrivée sur voie privée / livraison | 1,0 % |
| autoroute ou voie rapide à moins de 60 m du lieu (information) | 1,5 % |
| clôture, mur, haie, glissière entre l'arrivée et le lieu | 0,5 % |
| arrivée sur chemin ou zone piétonne | 0,6 % |
| arrivée sur autoroute / voie rapide | 0,2 % |
| cours d'eau / voie ferrée entre l'arrivée et le lieu | 0,2 % |
| autre route ou chaussée opposée entre l'arrivée et le lieu | 0 % |
| approche à contresens d'un sens unique (contrôle de cohérence) | 0,1 % (4 lieux, à revoir : probablement un défaut d'appariement sur chaussées séparées) |

Avec le candidat rang 1 Places comme destination, la ligne arrivée → lieu traverse
**une autre route dans 34 % des lieux** et une chaussée opposée dans 12,4 % : le
candidat « bord de bâtiment » est souvent du mauvais côté.

Limite : ces contrôles ne voient que ce qui est dans OSM. Une route parallèle sans
accès (talus, haie non cartographiée) ou une entrée de livraison non étiquetée
passent inaperçues : c'est précisément ce que le corpus mesure (§4).

## 4. Corpus indépendant : 100 établissements complexes

`tools/volt/maps_pipeline/validation/access_corpus/` : 2 demandés (Lidl Hesdin,
Quick Abbeville), 16 aires d'autoroute (bornes et carburant, A1/A16/A26/A28/A29), 29 en
zones commerciales d'Amiens, 53 autres sites complexes (hypers, drives, centres-villes).
Relevé à la main sur orthophoto IGN + surcouche OSM, grille de 13 m, entrées
client / livraison / piétonne / privée. 82 sites ont une entrée automobile client
identifiée ; 11 pins Places sont faux (lieu ailleurs ou introuvable sur l'image,
surtout des fiches issues de SIRENE seul), 4 lieux non identifiés, 1 entrepôt sans
accueil client.

« Entrée atteinte » = les 4 directions arrivent à moins de 30 m d'une entrée client
relevée, ou entrent par elle et s'arrêtent dans le parking client.

| destination calculée | sites | entrée atteinte (4 directions) |
|---|---|---|
| **Organic Maps d'origine** (objet OSM, cartes OM 261110) | 69 trouvés dans OSM | **38 (55 %)** |
| VoltNav, pin Places, mêmes 69 sites | 69 | **49 (71 %)** |
| VoltNav, pin Places, tous | 82 | 56 (68 %) |
| VoltNav, candidat rang 1 Places | 82 | 47 (57 %) |

13 des 82 sites n'existent pas dans OSM : Organic Maps ne peut pas les trouver.
Par groupe (pin Places) : demandés 1/2 (Lidl Hesdin oui, Quick Abbeville non : pin
dans le giratoire), autoroute 9/14, zones d'Amiens 17/23, autres 29/43.

Fiabilité des niveaux automatiques, vérifiée sur le corpus (pin Places) :
- « accès probable » : 41 sur 54 réellement à l'entrée (**76 %**) ;
- « route atteignable à proximité » seulement : **0 sur 13** à l'entrée.

Quelques échecs sont des arrivées dans le bon parking mais à plus de 30 m du point
relevé (aires d'autoroute de Saint-Hilaire-Cottes, Leroy Merlin Amiens) : le critère
est volontairement strict, rien n'a été ajusté après coup.

## 5. Comparaison avec Organic Maps d'origine (3 054 lieux)

- Mêmes pins sur cartes OM 261110 et sur nos cartes : point d'arrivée identique pour
  346 cibles sur 357 (le moteur VoltNav ne change pas la logique de destination).
- Organic Maps route vers l'objet OSM : 1 704 des 3 054 lieux (56 %) ont un objet OSM
  correspondant à moins de 400 m ; les 1 350 autres sont introuvables dans OM.
- Objet → arrivée sur cartes OM (1 704) : 46,7 / 82,5 / 92,2 / 99,2 / 100 % à
  10/25/50/100/150 m ; pin Places → arrivée sur nos cartes, mêmes lieux : 59,0 / 87,0 /
  95,2 / 99,5 / 100 %.
- Niveaux, mêmes 1 704 lieux, mesurés depuis le pin Places : OM probable 49 %,
  proche 39 %, incertain 11,7 % ; VoltNav probable 70 %, proche 30 %, incertain 0,1 %.
  (Biais à connaître : quand l'objet OSM est loin du pin Places, c'est parfois le pin
  qui est faux. La comparaison non biaisée est celle du corpus, §4.)

## 6. Les quatre niveaux

| niveau | règle | 3 054 lieux (pin) |
|---|---|---|
| Entrée automobile vérifiée | corpus seulement : entrée client relevée atteinte | 12 (0,4 %) |
| Accès automobile probable | ≥ 3 directions, toutes à ≤ 50 m du pin, accord ≤ 60 m, aucun contrôle bloquant (§3, dont parking client non atteint) | 2 193 (71,8 %) |
| Route atteignable à proximité | au moins une arrivée à ≤ 150 m, rien de plus | 840 (27,5 %) |
| Destination incertaine | rien à ≤ 150 m | 9 (0,3 %) |

Avec le candidat rang 1 comme destination : 0,3 / 41,8 / 51,1 / 6,8 %.

## 7. Conclusions et suites proposées

1. Garder le pin Places comme destination ; **ne pas remplacer le pin par le candidat
   rang 1** (moins bon partout : 57 % contre 68 % sur le corpus).
2. « Accès probable » n'est fiable qu'à ~76 % sur sites complexes : à afficher comme
   tel, jamais comme une entrée.
3. Gain le plus net : quand un parking client OSM existe et que l'arrivée reste sur
   la rue (20,5 % des lieux), router vers l'entrée de ce parking (porte d'accès du
   polygone sur la voirie publique). À coder et mesurer sur le corpus.
4. Places : 11 % de pins faux dans le corpus, surtout fiches SIRENE seules ou
   Foursquare ; marquer leur confiance plus bas ou les exclure du routage direct.
5. Corpus à confirmer sur le terrain pour les 16 aires d'autoroute (sens de
   circulation).

## 8. Piste « parking client » (mesurée le 20/12 au soir)

Règle fixée avant mesure (`access/parking_targets.py`) : pour un lieu dont l'arrivée
reste sur la rue alors qu'un parking OSM public ou clients existe à ≤ 60 m du pin
(626 lieux sur 3 054), viser soit le **centre** du parking le plus proche, soit sa
**porte** : point où une voie automobile ouverte au public coupe le contour, le
plus proche du pin (509 lieux en ont une dans OSM).

| destination | corpus : entrée atteinte (82) | 3 054 lieux : parking atteint | « probable » |
|---|---|---|---|
| pin (référence) | 56 (68 %) | 36,2 % | 71,8 % |
| centre du parking | 55 (67 %) | 56,6 % | 74,4 % |
| **porte du parking**, sinon pin | **61 (74 %)** : 7 gagnés, 2 perdus | 52,9 % | 75,5 % |
| porte, sinon centre | 61 (74 %) | 56,6 % | 76,4 % |

Limite : pour 272 des 509 portes (53 %), la ligne arrivée → pin coupe une autre voie :
c'est souvent une allée de service du même site, mais parfois le parking d'en face.
N'utiliser la porte que s'il n'y a aucune coupure ramène le corpus à 57/82 : la
coupure seule ne distingue pas les deux cas. La porte reste donc au niveau « accès
probable », jamais « entrée vérifiée ».

Licence : le parking et sa porte viennent d'OSM (ODbL). Une cible pré-calculée doit
aller dans la couche séparée `places-osm-FR-xx`, pas dans le cœur Places.

`attr.pin` (Places q3b) : sur le corpus, « probable » est juste dans 33 cas sur 42
pour `lieu`, 3 sur 6 pour `douteuse`. L'échantillon est trop petit pour régler une
règle ; ne pas calculer « probable » sur `rue`, `commune` ou `douteuse` reste prudent.

## 9. Vers 90 % : échecs restants, détection des pins sur la chaussée (20/12, 21h30)

Consignes de Guillaume (21h22) : analyser les 2 régressions et les 21 échecs, vérifier Quick
Abbeville, détecter les coordonnées sur un giratoire ou une chaussée, règles génériques
seulement.

**Correctif générique retenu** : les parkings OSM cartographiés en multipolygone
(relations) étaient ignorés (`osm_context.py`) ; +657 parkings en 80/62. Exemple : le
parking clients de l'Aldi de Doullens. Corpus (pin + porte) : **62/82 (76 %)** au lieu
de 61. 3 054 lieux : « probable » 75,8 %, parking client atteint 54,6 %.

**Quick Abbeville** : entrée atteinte depuis les 4 directions avec la porte du parking
(arrivée dans le parking, à 21 m de l'entrée relevée).

**Les 20 échecs restants**
- 8 pins sur le mauvais bâtiment ou hors du site : toit voisin, maison voisine,
  milieu d'avenue, côté livraison (Super U Calais, Leroy Merlin Amiens et Arras,
  Carrefour Amiens et Liévin, Carrefour Contact Amiens, E.Leclerc Doullens, IONITY
  Roye). À corriger côté Places.
- 7 arrivées dans un parking du site, mais ni à moins de 30 m de l'entrée relevée ni
  en passant par elle (aires de Saint-Hilaire-Cottes, Lidl Béthune, McDonald's
  Noyelles-Godault, Burger King Amiens, McDonald's Glisy, Carrefour Location Dury).
  Certaines sont peut-être justes ; le critère reste strict, il n'a pas été assoupli
  après coup.
- 3 sans parking OSM exploitable : McDonald's Calais, Aldi Albert, Carrefour Market
  Arras (barrière levante sur l'approche).
- 2 régressions dues à la porte : ESSO Amiens Henriville (la piste donne sur le
  boulevard, la porte choisie est celle d'un parking voisin) et Carrefour Express
  Amiens (supérette sans parking, parking public de l'autre côté de la rue).

**Règles essayées et non retenues** (toutes mesurées, aucune n'améliore le total)
- Pas de porte pour les stations-service : 62 (corrige Henriville, perd Assevillers Est).
- Porte seulement si le parking touche le pin (≤ 25 m) ou si aucune voie ne les sépare : 60.
- Remplacer le pin Places par l'objet OSM de même nom : 57 (≤ 50 m) à 48 (≤ 400 m).
  Les positions Places sont meilleures que celles d'OSM sur ce corpus.

**Détection des coordonnées sur la chaussée** (`pin_on_road.py`, 80 753 lieux Places
q3b 80/62, fichier `pin-on-road-FR-80-62-2026-12-20.tsv`)
- `roundabout` : dans un anneau junction=roundabout, îlot central compris (93 lieux) ;
- `carriageway` : à moins d'une demi-largeur de l'axe d'une route ouverte aux voitures
  (5 m pour les routes principales, 3 m pour les autres ; voies de service exclues) :
  4 959 lieux, dont 722 parkings et 37 bornes, souvent légitimes en voirie ;
- `median` : entre deux chaussées à sens unique de la même route, de sens opposés
  (1 653 lieux).
Sur le corpus, la détection repère Quick Abbeville et Super U Calais ; elle signale
aussi des commerces de centre-ville dont le pin est sur la rue (sans conséquence pour
l'arrivée). C'est un indicateur pour Places, pas une correction : pour ces lieux,
garder au plus « route atteignable à proximité » tant que la position n'est pas
corrigée.

**Pour atteindre 90 % (74/82)** : corriger les 8 pins mal placés (Places), puis
re-mesurer sur un **nouveau corpus** de 50 sites jamais vus. Celui-ci a désormais servi
deux fois et ne peut plus être considéré comme indépendant.

## 10. Nouveau corpus indépendant (50 sites, 20/12 soir)

Le corpus du §4 ayant servi à régler, un **second corpus** a été tiré au hasard
(graine 20261221, quotas : supermarchés 8, hypermarchés 4, restauration rapide 8,
carburant 8, bornes 6, bricolage 4, jardinerie 2, ameublement 2, sport 2,
restaurants 6), relevé à l'orthophoto IGN **avant** tout calcul, puis mesuré avec les
règles figées (aucun réglage ensuite). Fichiers :
`tools/volt/maps_pipeline/validation/access_corpus2/`.

- 50 sites ; 45 exploitables ; **4 pins faux** (champ, maison, place de village) et
  1 établissement non identifiable, renvoyés à Places (≈ 10 % de pins faux, comme au
  §4).
- **Pin Places seul : 40/45 (88,9 %)** avec l'entrée atteinte depuis les 4 directions
  (42/45 depuis au moins une). Échecs : Tulipe, Carrefour Market, Lidl, Intermarché,
  E.Leclerc (arrivée sur la rue, parking client non atteint).
- **Pin + porte de parking (§8) : 39/45 (86,7 %)**. La porte corrige 3 grandes
  surfaces (Carrefour Market Beaurains, Lidl Bapaume, Intermarché Longueau) mais en
  dégrade 4 : commerce urbain (Carrefour City Étaples), bornes derrière une clôture
  ou de l'autre côté de la chaussée (Electra Coquelles, e-Totem Méricourt), garage
  (Garage du Vimeu). Bilan net −1 : la règle telle quelle **n'est pas retenue en
  défaut**.
- Niveau automatique « probable » (sans le corpus) : 34 sites, **juste pour 32 (94 %)** ;
  « route proche seulement » : 3 sites, faux pour les 3 (confirme le §5 : la
  proximité ne vaut pas entrée).
- Critère ajouté après la mesure, sans effet sur elle : une arrivée sur la chaussée
  opposée n'est jamais comptée comme entrée atteinte.

**Lecture** : sur un échantillon représentatif (et non choisi pour sa difficulté
comme au §4), le pin seul atteint déjà ≈ 89 % ; l'objectif de 90 % dépend surtout de
la correction des pins faux par Places. Piste suivante, **non codée** : n'appliquer
la porte de parking qu'aux catégories grandes surfaces (supermarché, hypermarché,
bricolage, jardinerie, ameublement), à valider sur un troisième corpus neuf.

## 11. Nuit du 20 au 21/12 : échecs, régressions, corpus indépendant n° 3

Consignes (20/12, 21h55) : traiter les 20 échecs, analyser les 7 arrivées dans les parkings,
corriger les 2 régressions, prévoir un repli pour les 3 parkings inexploités, garder Quick
Abbeville comme test permanent, ne pas assouplir les critères, valider sur un corpus neuf.

**Mesures communes.** Les corpus 1 et 2 ont été re-mesurés avec le critère actuel (arrivée sur
la chaussée opposée jamais comptée) et le contexte OSM avec multipolygones. Corpus 1 : 84 sites
comptés (tous sauf pins faux, non identifiés et sans accueil clients ; le §4 en comptait 82, dont
le filtre écartait aussi 2 commerces de rue piétonne sans entrée voiture, comptés ici en échec).

| destination | corpus 1 (choisi, 84) | corpus 2 (aléatoire, 45) | corpus 3 (aléatoire, neuf, 44) |
|---|---|---|---|
| pin Places seul | 57 (68 %) | 40 (89 %) | **36 (82 %)** |
| porte du parking si parking non atteint (§8) | 59 | 39 | 35 |
| idem, sauf stations et bornes (règle pré-enregistrée pour le corpus 3) | 61 | 42 | 33 |
| allée du parking la plus proche du pin | 57 | 39 | non mesuré |
| porte seulement si l'arrivée au pin est à > 15 m | 57 | 43 | 36 (ne se déclenche pas) |
| + voie de service du site quand il n'y a pas de parking OSM | 58 | 41 | non mesuré |

**Conclusion.** Sur deux corpus tirés au hasard, aucune cible de parking ne fait mieux que le pin
Places. La porte aide les grandes surfaces et les fast-foods de zone commerciale (corpus 1, choisi
pour sa difficulté). Elle dégrade les commerces sur rue (Pause Délices, O'Naan Burger, Chantiers
Defer Dubois sur le corpus 3) et les bornes et stations en voirie (corpus 2). La règle
« sauf stations et bornes », fixée avant le corpus 3, y perd 3 sites : **elle n'est pas retenue**.
**Le pin reste la destination par défaut.** La règle « > 15 m » n'a fait perdre aucun site, mais
elle a été déduite des corpus 1 et 2 et ne s'est déclenchée sur aucun site du corpus 3 : elle
n'est pas confirmée. Elle est fournie en option (colonne `pin_road_m` du fichier des portes) au
niveau « probable » au plus.

**Les 2 régressions** (ESSO Amiens Henriville, Carrefour Express Amiens) disparaissent dès que
la porte n'est pas appliquée par défaut. Aucune règle générique ne les corrige tout en gardant les
gains de la porte.

**Les 7 arrivées dans un parking du site** (corpus 1) : 4 passent à 13-19 m de l'entrée relevée
(IONITY A26 ouest, IONITY Roye, Lidl Béthune, McDonald's Noyelles-Godault). Elles sont
probablement justes, mais la précision du relevé (case de 13 m, tolérance 15 m) ne permet pas de
le confirmer : elles restent « probable », sans assouplir le critère. Une vient d'un pin sur le
mauvais bâtiment (Leroy Merlin Amiens, renvoyé à Places). Deux entrent par un autre accès
légal : Burger King, dans le parking d'un hypermarché, et Fastned A26, arrivé aux bornes par
l'allée VL alors que l'entrée relevée est la bretelle de l'aire. Viser l'allée la plus proche du
pin ne rapproche aucune de ces arrivées de l'entrée.

**Repli sans parking OSM** (McDonald's Calais, Aldi Albert, Carrefour Market Arras) : viser la
voie de service du site gagne Aldi et E.Leclerc sur le corpus 1, mais perd des restaurants de
village et des artisans sur le corpus 2. Ce repli n'est pas retenu : le repli reste le pin, avec un
niveau au plus « probable ».

**Tests permanents** : `regression/check_reach.py` + `reach_cases.tsv` vérifient Quick
Abbeville (porte du parking) et Lidl Hesdin (pin), depuis 4 directions, sur l'entrée relevée,
sans passer par la cour de livraison. Les deux sont OK sur les cartes 261218.

**Corpus 3** (`validation/access_corpus3/`, graine 20261222, mêmes quotas, à plus de 300 m des
corpus 1 et 2, outil `access/sample_corpus.py`) : 50 sites, 44 exploitables, 2 pins faux,
3 non identifiés, 1 sans accueil clients. Niveau automatique « probable » juste pour 27/32
(84 %) ; « route proche seulement » faux pour 3/3. Pin → arrivée, meilleure direction : 66 % à
10 m, 88 % à 25 m, 94 % à 50 m. Échecs du pin : grands parkings où l'arrivée reste sur la voie la
plus proche du pin (Sodiloison, Intersport Courrières, Van Marcke, Carrefour City Pernes), une
station dont le pin est à 30 m des pistes (Intermarché Albert), une borne derrière une barrière
(Electra Le Touquet), une cour de matériaux (Mozaic Garden), une petite station en angle de rue
(TotalEnergies Contact Airaines).

**Où en est l'objectif de 90 %** : sur les deux corpus aléatoires, le pin seul fait 76/89 (85 %).
Le levier principal reste la position des pins : Places corrige les pins faux et ajoute la
détection des coordonnées incohérentes. Un gain du côté du routage demanderait de connaître
l'entrée réelle des grands parkings. OSM ne la donne pas de façon fiable : la porte choisie est
parfois celle d'un voisin. Les corpus 1 à 3 ont tous servi : toute nouvelle règle devra être
validée sur un corpus n° 4.

## 12. Contre-expertise : corpus n° 4, causes des échecs, objectif de 90 % (20/12, nuit)

**Référence** : Places q3f (`places/2026-12-20-q3f/alpha`) est la seule référence. Le corpus 4 en
est tiré. Les fichiers des corpus 2 et 3 gardent le nom du lot dont ils ont été tirés (q3b,
q3d) : c'est leur historique, pas une référence. Aucun script Maps ne pointe vers un lot Places
précis (`sample_corpus.py --packs` est obligatoire).

**Corpus 4** (`validation/access_corpus4/`, graine 20261223, q3f alpha, à plus de 300 m des
sites des corpus 1 à 3, donc hors `verified_positions.tsv` de Places). Protocole écrit avant le
tirage : destination = pin q3f seul, aucune porte ; deux critères mesurés, le strict (référence
historique, polygone de parking requis) et le critère v2 (`campaign2.py
--aisle_counts_as_parking` : après passage à moins de 15 m de l'entrée client relevée, l'arrêt
sur une allée de parking OSM compte comme « dans le parking » même sans polygone). Aucune autre
variante, aucun seuil changé.

50 sites, 41 exploitables, 5 pins faux, 3 non identifiés, 1 sans accueil clients.

| Corpus | Strict | Critère v2 |
|---|---|---|
| 2 (q3b, 2e usage) | 40/45 | 42/45 |
| 3 (q3d, 2e usage) | 36/44 | 37/44 |
| **4 (q3f, 1er usage)** | **32/41 (78,0 %)** | **33/41 (80,5 %)** |
| Total des 3 corpus aléatoires | 108/130 (83,1 %) | 112/130 (86,2 %) |

Sur 2 et 3, le critère v2 a été appliqué après coup ; seul le corpus 4 le mesure tel qu'il était
annoncé. **L'objectif de 90 % n'est pas atteint** et rien n'a été réglé pour l'atteindre. Quick
Abbeville et Lidl Hesdin restent bons dans les 4 directions (`regression/check_reach.py`). Le
moteur n'a pas changé : aucune régression d'accès légal n'est possible par cette mesure.

**Causes des 22 échecs stricts (13 sur les corpus 2-3, 9 sur le corpus 4)**, en regardant
l'arrivée de chaque direction :

| Cause | Corpus 2-3 | Corpus 4 | Cas |
|---|---|---|---|
| Artefact de mesure (passe à l'entrée, s'arrête sur une allée ou une voie de service du site sans polygone de parking) | 4 | 1 | Carrefour Market Beaurains, Lidl Bapaume, Electra Le Touquet, TotalEnergies Havrincourt ; Carrefour Market Verton |
| Algorithme d'arrivée (voie la plus proche du pin = route arrière, de livraison ou d'un voisin) | 2 | 4 | Intermarché Longueau, Van Marcke ; Point Vert Sains-en-Gohelle, Panofrance Arras, Vama Motoculture, Came Picardie |
| Autre accès à la légalité non vérifiée (la voiture entre par un accès non relevé) | 4 | 1 | Sodiloison, Intersport, Carrefour City Pernes, E.Leclerc Muille ; Routier Boves (arrivée sur la 2x2 voies) |
| Restriction d'accès (OSM : allée privée ou barrière avant l'arrivée) | 0 | 1 | Aux Délices Turc Rivery |
| Données Places (pin à plus de 30 m de la cible) | 1 | 1 | Intermarché Albert (pompes) ; TotalEnergies Widehem (bornes à 34 m) |
| Graphe (cour non cartographiée) | 1 | 0 | Mozaic Garden |
| Relevé imprécis | 1 | 1 | Tulipe ; Dutriaux (entrée « client? » de confiance basse) |

En plus de ces échecs, les pins faux sont un problème de données : 5 dans le corpus 4
(Friterie de la Gare Abbeville sur les voies, station Carrefour Aire-sur-la-Lys dans des
jardins, station-service Poix sur une maison, Kuehne Nagel Harnes dans un lotissement,
TotalEnergies Étaing dans les champs), transmis à Places.

**Où est la marge.** Le critère v2 récupère 4 des 5 artefacts de mesure (TotalEnergies Havrincourt s'arrête sur une voie de service, pas une allée),
mais seulement s'il est accepté comme définition : ce n'est pas un gain de routage. Le seul levier
de routage net est l'algorithme d'arrivée (6 cas) : viser la voie qui longe la façade client
plutôt que la voie la plus proche du pin. Les cibles de parking essayées jusqu'ici (porte, centre,
allée, voie de service) ne battent pas le pin. Une règle de façade devra être écrite puis
validée sur un corpus n° 5 avant toute mise par défaut. Les portes de parking restent hors défaut.

## 13. Benchmark apparié Organic Maps / VoltNav, deux métriques, façade client, corpus n° 5 (21/12)

**Correction de présentation.** Le seul comparatif direct publié jusqu'ici est celui du corpus 1
(§4) : sur les 69 sites que l'objet OSM permet de trouver, Organic Maps 38/69 et VoltNav 49/69.
Un « 83 % contre 55 % » mélange deux dénominateurs et ne doit pas être cité comme comparatif.

**Protocole apparié** (`access/paired_inputs.py`, `volt_routing_bench` colonnes
`start_lat/start_lon`) : mêmes sites, mêmes 4 départs à 2 km centrés sur l'entrée client relevée
(et non plus sur la destination), même critère, même moteur (build VoltNav ; la logique d'arrivée
n'est pas modifiée par VoltNav, §5). Destinations : pin Places q3f (VoltNav) ou objet OSM portant
le nom à moins de 400 m de l'entrée (ce que trouve Organic Maps, `osm_poi_match.py`). Données :
cartes VoltNav 261218 (OSM du 18/12) et cartes Organic Maps 261110. 4 bras sur les corpus 1 à 4,
puis sur le corpus 5.

**Effet des données cartographiques** : nul sur ces mesures. Pour une même destination, le
niveau obtenu est identique sur les deux jeux de cartes dans les 457 mesures (300 sites × pin, 157 × objet OSM). L'arrivée exacte
diffère sur 7 sites sur 250, et les temps de parcours sur environ 165 (vitesses), sans changer
le résultat. Tout l'écart vient de la destination choisie.

**Deux métriques** (critère strict ; « valide » = site avec entrée client relevée et destination
existante ; « global » = tous les sites tirés, pins faux, non identifiés, sans accueil et
introuvables comptés en échec) :

| Corpus | VoltNav valide | VoltNav global | OM valide | OM global | Apparié VoltNav / OM |
|---|---|---|---|---|---|
| 1 (sites complexes choisis) | 61/82 (74 %) | 61/100 | 40/71 (56 %) | 40/100 | 53/71 / 40/71 |
| 2 à 4 (aléatoires, déjà utilisés) | 108/130 (83,1 %) | 108/150 (72 %) | 41/59 (69 %) | 41/150 (27 %) | 48/59 / 41/59 |
| **5 (aléatoire, préenregistré, 1er usage)** | **42/46 (91,3 %)** | **42/50 (84 %)** | 5/13 | 5/50 | 12/13 / 5/13 |
| 2 à 5 | 150/176 (85,2 %) | 150/200 (75 %) | 46/72 | 46/200 | 60/72 / 46/72 |

Sur le corpus 5, le critère v2 donne les mêmes chiffres que le strict. Organic Maps ne trouve
un objet OSM nommé que pour 13 des 50 sites. Détail des sites non valides sur 2 à 5 : 13 pins
faux, 9 non identifiés, 2 sans accueil clients ; 2 sites piétons sur le corpus 1.

Le 91 % du corpus 5 dépasse l'objectif sur un seul corpus de 46 sites. L'intervalle est large
(environ 80 à 97 %), et ce corpus compte beaucoup de commerces de rue (20 entrées « urbain »).
Sur l'ensemble des corpus aléatoires, VoltNav est à **85 %** : l'objectif de 90 % n'est pas
démontré.

**Règle « façade client »** (`access/facade_targets.py`, désactivée partout). Si le pin n'est pas
à moins de 15 m d'une rue, et qu'il est dans un bâtiment d'au moins 300 m² avec un parking public
à moins de 25 m, la destination devient la voie de service la plus proche du milieu de la façade
tournée vers le plus grand de ces parkings. La règle a été mise au point sur les corpus 1 à 4 :
5 gains et 0 perte, après l'ajout de l'exclusion « commerce de rue » qui supprimait 3 pertes. Elle
était préenregistrée avant le tirage du corpus 5 (162ce35a). Une autre règle, « viser l'entrée
OSM du bâtiment », a été essayée d'abord : 0 gain et 3 pertes sur 18 sites, écartée.
Sur le corpus 5, la règle façade se déclenche 4 fois : **0 gain, 1 perte** (Memphis Lens 2, en
façade d'une galerie) et 1 amélioration de niveau (Powerdot Verquin, de proche à probable).
**Non retenue**, conformément au protocole. Elle reste un outil d'étude.

**Échecs du corpus 5 (4)** : Powerdot Verquin (pin sur le toit, arrivée par l'allée arrière
derrière une barrière : algorithme d'arrivée), TotalEnergies Nesle (pin dans le parking voisin à
47 m des pistes : données), Milence Roye (pin à l'entrée de la voie d'accès, pôle à 70 m : données,
relevé de confiance basse), Picardie Dépannage (arrivée sur la route extérieure à 43 m de l'entrée
de la cour : algorithme d'arrivée). Pins faux transmis à Places : Netto Flesselles
(FR-80:0004022), Eurarco Le Crotoy (FR-80:0001284, dans la baie).

**Dépendances vis-à-vis de la génération France.** Ces mesures n'en dépendent pas : elles
utilisent les cartes Somme/Pas-de-Calais disponibles dans le cloud. En revanche, le rejeu des
5 anciens ROUTE_FAILED du planificateur (Annecy, Royan…) exige les cartes des régions traversées,
absentes des 23 cartes du cloud : il se fera sur le PC après la génération
(`pc/validate_france.sh`, `tools/volt/alpha5/rejeu_planificateur.sh`). L'accès C++ aux bornes est
vérifié dans le cloud par `regression/check_access.py` sur nos cartes. Son exécution Android
(fils dédiés, délai, journal « VoltNav access ») ne se mesure que dans l'APK.

## Reproduire

```
osm_context.py --osm hdf.osm.pbf --points allpts.tsv --out ctx.pkl --radius 2200
volt_routing_bench --data_path=<cartes> --resources_path=<res> --reach=in.tsv --reach_compass_m=2000 > out.jsonl
corpus_entrances.py --corpus corpus.tsv --verified corpus_verified.tsv --out corpus_entrances.tsv
osm_poi_match.py --osm hdf.osm.pbf --places places.tsv --out osm_targets.tsv   # cible Organic Maps
campaign2.py --runs out*.jsonl --pins pins.tsv --context ctx.pkl --entrances corpus_entrances.tsv --out res
parking_targets.py --places res/places-ours.tsv --pins pins.tsv --context ctx.pkl --out parking.tsv
pin_on_road.py --places places.tsv --context ctx.pkl --out pin_flags.tsv
```
Bancs lancés sous `faketime '2026-12-18 22:00:00'`. Résultats détaillés :
`/mnt/project-files/places/access/maps-reach/campaign2/`.

### 11.11 Erratum de l'instrument (21/12, avant la mesure du corpus 7)

Le critère strict calculait les distances dans un repère fixe centré sur 50,3° N. Hors de 80/62, il sous-estimait
les distances est-ouest : environ 5 % vers 48°, jusqu'à 16 % en Corse. Correction : un repère par bande de 0,5° de
latitude (e8040b05, `validation/access_corpus7/PREREG_ADDENDUM_1.txt`).

- C2 à C5 : tous les résultats sont inchangés.
- C6 : A 75, B 68, R 75 et Dd 81 sont inchangés.
- C6, valeurs corrigées : C passe de 85 à 87, D de 96 à 97 et Rs de 94 à 95. Les arrivées critiques de C passent de 48 à 43 et ses régressions critiques de 35 à 30.

Les conclusions du §10 et du §11 ne changent pas.
