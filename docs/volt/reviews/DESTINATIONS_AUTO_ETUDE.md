# Étude « qualité des destinations automobiles » (Maps + Places)

Demandée par Guillaume le 21/12/2026 après la contre-expertise (ACCES_DESTINATIONS_CAMPAGNE2.md §13).
Statut : cadrage. Rien n'est activé dans l'application. L'APK Alpha 5 n'attend pas cette étude.

## 1. Point de départ mesuré
- Sur 4 corpus aléatoires (C2-C5), le critère strict donne 150/176 sites valides (85,2 %). Avec le pin Places seul, la cible est d'environ 90 %.
- La carte n'a pas d'effet : le banc apparié OM/VoltNav donne 457 mesures identiques. Le gain doit donc venir de la destination elle-même : bon point, bon accès, bon côté.
- Les échecs de C4 et C5 se répartissent ainsi :
  - pins faux ou décalés de plus de 30 m : environ 1/3 ;
  - mauvaise voie d'arrivée (voie arrière ou voisine) : environ 1/3 ;
  - accès client ambigu ou réservé : le reste.
- Aucune des règles géométriques globales essayées n'a battu le pin (porte de parking, façade, objet OSM).

## 2. Principe retenu : une destination = plusieurs accès
Un lieu n'a plus un seul point d'arrivée mais une liste d'accès :

| champ | valeurs |
|---|---|
| sid | id Places du lieu |
| lat, lon | point de l'accès sur la voie |
| kind | client, livraison, personnel, borne, piéton |
| sens | entrée, sortie, les deux |
| chaussée | pour une aire d'autoroute ou une voie séparée : ref + sens de circulation |
| source | relevé ortho, OSM, graphe Maps, Places (provenance par ligne ; OSM = couche places-osm ODbL) |
| confiance | 0-1, cf. §5 |

Seuls les accès `client` d'entrée sont des destinations. Les accès livraison et personnel servent seulement à les exclure. On n'impose jamais un accès unique quand plusieurs accès client sont légitimes.

## 3. Choix dynamique de l'accès
L'itinéraire réel choisit l'accès. Trois variantes à comparer :
- **A. Oracle.** On calcule un itinéraire vers chaque accès et on garde le plus court en temps. Cela donne la borne haute, avec un coût de N calculs.
- **B. Arrivées multiples dans le routeur.** IndexRouter relie déjà un point d'arrivée à plusieurs arêtes (MakeFakeEnding sur finishSegments) ; on y ajouterait les accès comme arrivées équivalentes. Le coût est d'un seul calcul. C'est la variante visée si elle égale A.
- **C. Choix par direction d'approche.** On prend l'accès dont la chaussée ou le côté correspond au sens de l'itinéraire, sur un trajet calculé vers le pin. Ce n'est pas cher, mais c'est seulement une approximation.

Pour les aires d'autoroute, l'aire devient deux destinations, une par chaussée, et l'itinéraire choisit celle de son sens.
- Le relevé des sens est fait : places/motorway/corpus_motorway_v1_maps.tsv.
- Places regroupe les doublons de stations (physical_group).

## 4. Chantiers par thème
| thème | Maps | Places |
|---|---|---|
| Coordonnées aberrantes | pin sur chaussée/giratoire (pin_on_road.py), pin inatteignable, accroche autoroute | écart entre sources (Overture/SIRENE+BAN/OSM/IRVE), commune ≠ commune du pin, pin_check |
| Accès client / livraison | contrôles campaign2 (privé, barrière, sens interdit) | horaires/étiquettes livraison OSM, relevés |
| Deux sens des aires | sens par le graphe (fait le 21/12) | groupes physiques, doublons |
| Bornes réellement accessibles | ComputeAccess, barrière, parking privé ou souterrain | champ IRVE `condition_acces`, horaires, niveau |
| Terre-pleins, voies séparées | crosses_opposite_carriageway, arrivée chaussée opposée ≠ entrée | — |
| Centres commerciaux, parkings | entrées de parking client par le graphe | liste des enseignes de la galerie → accès du centre |
| Commerce ≠ destination auto | accès séparé du pin | position du commerce gardée pour l'affichage |
| Score de confiance | atteignabilité, contrôles | accord des sources, type de pin |

## 5. Score de confiance (proposition à calibrer)
- Il combine :
  - l'accord des sources sur la position (moins de 30 m) ;
  - le type de pin (lieu / adresse / rue / commune) ;
  - le résultat de pin_on_road et de pin_check ;
  - l'atteignabilité depuis les 4 directions ;
  - l'absence d'alerte bloquante ;
  - la présence d'un accès relevé.
- Il se calibre sur les corpus déjà utilisés (C1-C5, servent de dev) et se vérifie une fois sur C6.
- Usage prévu : sous un seuil, l'app annonce « arrivée approximative » et ne prétend pas amener à l'entrée.

## 6. Corpus 6 (préenregistré, indépendant)
- Tirage après le commit du PREREG, graine 20261225.
- 120 sites dans les départements couverts par les 23 cartes VoltNav : au moins 15 départements, au plus 10 sites par département.
- 70 sites complexes :
  - grandes surfaces à 2 accès ou plus : 15 ;
  - centres commerciaux ou parcs d'activités commerciales : 15 ;
  - aires d'autoroute hors corpus_motorway_v1 : 10 ;
  - bornes en parking privé, souterrain ou d'hôtel : 15 ;
  - sites le long d'une double chaussée ou d'un terre-plein : 15.
- 50 témoins tirés au hasard, toutes familles (comme C2-C5), pour vérifier qu'aucune famille ne recule.
- Base de tirage :
  - places-brands-FR, IRVE national (Licence Ouverte) et le lot national Places ;
  - OSM seulement pour les centres commerciaux et les doubles chaussées, sans réglage dessus.
- Relevé : orthophoto IGN, tous les accès client légitimes avec leur sens d'entrée, accès livraison notés. Le relevé est fait au bureau, pas sur le terrain.
- Critères :
  - principal = strict actuel, une arrivée à n'importe quel accès client légitime comptant comme réussie ;
  - secondaire = accès choisi à moins de 60 s du meilleur accès légitime depuis la même direction.
- Les deux métriques (valide / global) sont présentées, par famille.
- Objectif : plus de 90 % strict sur les sites valides, et aucune famille témoin à plus de 1 site sous le pin seul.
- C1-C5 restent gelés : on ne les modifie jamais. Ils servent de jeu de développement, puisqu'ils ont déjà été utilisés.

## 7. Garde-fous
- Aucune activation par défaut sans preuve sur C6.
- Le moteur n'est modifié que derrière une option, et la génération France n'est pas touchée.
- L'APK Alpha 5 n'est pas bloquée.
- Aucune donnée OSM publique n'est modifiée.
- Les accès issus d'OSM restent dans places-osm (ODbL).

## 8. Ordre de marche
1. Contrat de la table d'accès avec Places (schéma, provenance).
2. Variantes A et C sur C1-C5 dans le banc (sans moteur), puis B si A apporte un gain.
3. Score de confiance sur dev.
4. PREREG C6 commité, tirage, relevé.
5. Une seule mesure sur C6, puis rapport. Décision d'activation par Guillaume.

## 9. Premières mesures sur les corpus de développement C1-C5 (21/12)
Ces mesures sont faites sur les corpus déjà utilisés (C1-C5), sans aucun réglage. Le critère est strict, et C2-C5 sont comptés sur les sites valides. Le choix « dynamique » prend, pour chaque direction, l'accès qui donne le trajet le plus court en temps (variante A, oracle).

| variante | C1 | C2-C5 |
|---|---|---|
| pin seul (référence, identique au §13) | 62/82 | 150/176 (85,2 %) |
| porte OSM du parking si elle existe | 63/82 | 139/176 (79,0 %) |
| dynamique pin + porte OSM | 63/82 | 142/176 (80,7 %) |
| dynamique pin + accès relevés | 63/82 | 164/176 (93,2 %) |
| accès relevés seuls (plafond, circulaire) | 67/82 | 171/176 (97,2 %) |

Lecture :
- Le choix dynamique ne sert que si les accès sont justes. Avec les portes OSM, il dégrade le résultat.
- Avec de vrais accès client relevés, il dépasse 90 %. Cette mesure est en partie circulaire, puisque les accès relevés servent aussi de vérité. La preuve viendra du corpus 6, avec des accès tirés de données et non du relevé.
- Le levier est donc la source des accès client, pas l'algorithme de choix.

Scripts et résultats : places/destinations/maps-multi-acces/.

Référence Places : depuis le 21/12, c'est q3g (places/2026-12-21-q3g/) ; q3f reste gelé. Le corpus 6 sera tiré de q3g et de la base de tirage. Les évolutions iront dans q3h.

## 10. Mesure unique sur le corpus 6 (21/12)

Correction (contre-expertise du 21/12) : le corpus 6 n'est pas entièrement indépendant géographiquement. Il compte 13 sites dans les départements de développement (9 dans le Pas-de-Calais, 4 dans la Somme). Hors 80/62 : pin 66/90 (73,3 %), plafond 74/90. Voir §11.

Relevé commité avant la mesure (2265a374) : 103 sites avec accès client ou urbain, 11 pins faux, 17 non identifiés,
4 sans accueil client. Départs centrés sur le premier accès relevé, cartes VoltNav 261218. Portes de parking OSM
calculées avant la mesure pour tous les sites (parking_targets.py --all_places, 43 sites, SHA-256 86d70dbc…).
Aucune table access q3h n'était livrée : la variante 2 ne contient donc que les portes OSM.

| Destination | Strict, valides | v2, valides | Global (135) | Critère 60 s |
|---|---|---|---|---|
| 1. Pin Places q3g (référence) | 75/103 = 72,8 % | 76/103 | 75 | 64/67 |
| 2. Dynamique pin + portes OSM | 68/103 = 66,0 % | 69/103 | 68 | 65/67 |
| 3. Plafond : dynamique pin + accès relevés (information) | 85/103 = 82,5 % | 85/103 | 85 | 67/67 |

Par strate, strict (pin / pin + portes / plafond) : aire d'autoroute 6/6/5 sur 8, borne privée 7/7/11 sur 15,
centre commercial 4/4/8 sur 10, double chaussée 9/8/10 sur 13, grande surface 5/5/4 sur 7, source unique 9/9/9 sur 9,
témoins 35/29/38 sur 41.

Décision selon la règle préenregistrée : aucune variante n'atteint 90 %, la variante 2 perd 7 sites (6 témoins) ;
le pin reste la destination. Rien n'est activé.

Lecture :
- Le corpus 6 est plus difficile que C2-C5 (72,8 % contre 85,2 %) : il a été construit pour cela (60 % de sites complexes).
  Les témoins seuls font 35/41 (85 %), au niveau des corpus aléatoires.
- Les 28 échecs du pin ont tous la même arrivée dans les 4 directions ; l'arrivée est à 30-40 m de l'entrée relevée
  pour 8 d'entre eux, 40-60 m pour 9, 60-100 m pour 9, au-delà pour 2. Le seuil de 30 m n'est pas modifié.
- Bornes en parking privé (IRVE) : 8 échecs sur 15. Le point IRVE est dans le parking et l'arrivée reste sur la rue.
  Avec les accès relevés, 11/15 : c'est la strate où un accès de parking connu rapporte le plus.
- Les portes OSM aident les témoins aussi peu que sur C2-C5 et les dégradent (commerces de rue).
- Même avec les accès relevés, 18 sites restent en échec (accès non atteignable par le routeur, chaussée opposée,
  arrivée sur une voie de service voisine) : sources d'accès ET choix de l'arrivée sont à traiter ensemble.

Suite proposée, sans activation : accès client issus de données pour les bornes en parking privé et les centres
commerciaux (table access q3h de Places), mesurés sur un corpus 7 préenregistré. Le corpus 6 rejoint les corpus de
développement. Données : places/destinations/maps-multi-acces/corpus6/.

## 11. Contre-expertise du 21/12 : décomposition, sensibilité, derniers mètres

Outil : `tools/volt/maps_pipeline/access/decompose.py` (diagnostic, rien n'est activé). Relevés gelés inchangés.
Corpus : C2-C5 (aléatoires, développement) et C6 (passé en développement après sa mesure unique). C1 (choisi à la main)
est donné à part : pin 62/82, D 81/82.

### 11.1 Classement des sites du corpus 6

| Statut | Sites |
|---|---|
| Pin faux (aucun établissement au point) | 11 |
| Lieu non identifiable sur l'orthophoto | 17 |
| Établissement sans accueil client (bureau, exploitation) | 4 |
| Valides (accès relevé) | 103 |
| dont échecs du pin | 28 : 15 sans bon candidat issu des données, 6 mauvais choix, 4 mauvais segment, 3 voie absente du graphe |

Seuls les 4 cas « mauvais segment » relèvent du routeur lui-même. Aucun échec ne vient d'une restriction d'accès.

### 11.2 Décomposition A/B/C/D (strict, sites valides)

| Variante | C2-C5 (176) | C6 (103) | C6, accès parking « client » seuls (60) |
|---|---|---|---|
| A. Pin seul | 150 (85,2 % [79-90]) | 75 (72,8 % [64-81]) | 37 (61,7 %) |
| B. Accès issus des données (portes OSM), choix du plus rapide | 142 | 68 | 35 |
| C. Accès relevés à la main, choix du plus rapide | 164 | 85 | 46 |
| Dd. Meilleure arrivée parmi pin + portes OSM (oracle) | 158 | 81 | 43 |
| D. Meilleure arrivée parmi tous les candidats (oracle) | 176 | 96 | 55 |

Intervalles de Wilson à 95 %. Tests exacts de McNemar appariés (pertes/gains contre A) :
- C6 : B 9/2 (p = 0,065) ; C 4/14 (p = 0,031) ; Dd 0/6 (p = 0,031) ;
- C2-C5 : B 12/4 (p = 0,077) ; C 3/17 (p = 0,003) ; Dd 0/8 (p = 0,008).

Lecture :
- 85/103 n'est pas un plafond. Avec les mêmes candidats, un bon choix donne 96/103 (D). Le choix du « plus rapide »
  perd 11 sites sur C6, car le pin est souvent plus rapide que la vraie entrée. Il ne faut pas choisir automatiquement
  le trajet le plus court vers un accès peu fiable.
- Avec les seules données (pin + portes OSM), le meilleur choix possible donne +6 sur C6 et +8 sur C2-C5 sans aucune
  perte. Le « plus rapide » en perd au contraire 7 et 8. Le levier est double : une source d'accès client, et une
  règle de choix fondée sur la fiabilité de l'accès, pas sur le temps.
- Quand on vise la bonne entrée, le routeur l'atteint dans 96 % (C6) à 100 % (C2-C5) des sites. Les échecs viennent
  surtout du point visé, et rarement du graphe (3 sites C6) ou de la projection (4 sites C6).

### 11.3 Sensibilité (C6, pin)

| Sous-ensemble | n | Pin | Plafond C | Oracle D |
|---|---|---|---|---|
| Confiance moyenne | 66 | 52 (79 %) | 57 | 63 |
| Confiance basse | 36 | 23 (64 %) | 27 | 32 |
| Confiance haute | 1 | 0 | 1 | 1 |
| Accès parking « client » | 60 | 37 (62 %) | 46 | 55 |
| Seulement « client? » | 7 | 4 | 5 | 7 |
| Entrée sur rue « urbain » | 36 | 34 (94 %) | 34 | 34 |
| Sans les sites « client? » seuls | 96 | 71 (74 %) | 80 | 89 |
| Hors départements 80/62 | 90 | 66 (73 %) | 74 | 85 |

Sur C2-C5, les entrées sur rue réussissent 67/67, contre 76/101 pour les accès de parking : le chiffre global mélange
un cas presque toujours réussi et le vrai problème. À l'avenir, publier les deux séparément.

### 11.4 Derniers mètres

Les 54 échecs du pin sur C2-C6 arrivent tous au même point depuis les 4 directions (278 des 279 sites valides aussi).
Le mécanisme est `IndexRouter::PointsOnEdgesSnapping::FindBestEdges` :
- l'arrivée retient jusqu'à 10 arêtes proches du point visé (recherche à 40 m, puis 500 et 2 000 m si moins de 2) ;
- elle écarte les impasses et les arêtes « clôturées », c'est-à-dire séparées du point par une autre voie (`IsFencedOff`) ;
- l'arrivée se fait ensuite sur la projection, et la liaison hors route vers le point favorise l'arête la plus proche.

La direction d'approche n'intervient donc pas. Quand le pin est au milieu d'un parking ou d'un bâtiment, l'arête la plus
proche est une allée ou une voie de service, souvent à l'arrière ou chez le voisin.

Arrivées des 54 échecs :
- types de voie : service 20, allée de parking 16, voie principale ou résidentielle 13, accès privé 3, chemin 2 ;
- distance à l'entrée relevée : 30 à 118 m, médiane 52 m ;
- parking client non atteint : 16 ; arrivée sur voie privée ou de livraison : 4 ; barrière : 2.

Critère fonctionnel indépendant des 30 m : une direction réussit si l'arrivée est à l'entrée, ou si l'itinéraire légal
vers l'accès relevé, depuis le même départ, passe à moins de 15 m de l'arrivée sans barrière, voie privée ni sens
interdit. Le conducteur n'a alors qu'à continuer tout droit.

| Variante | C2-C5 | C6 |
|---|---|---|
| A | 155/176 | 79/103 |
| B | 151 | 73 |
| C | 170 | 90 |

Le critère de 30 m reste la référence ; le critère fonctionnel est publié à côté.

### 11.5 Ce qui se fait sans régénérer les cartes

- Accès client dans les packs Places (table access q3h) : aucune donnée cartographique nouvelle.
- Moteur : `MakeFakeEnding` accepte déjà plusieurs segments d'arrivée. On peut lui donner ceux des accès fiables d'un
  lieu, pour une seule recherche A* au lieu de N itinéraires. Le choix doit être pondéré par la fiabilité de l'accès,
  et le pin doit rester en repli. C'est une évolution du moteur, livrée dans l'APK.
- Seuls les 3 sites C6 sans voie dans OSM demandent des données de carte, donc une génération.
- Coût mesuré du banc (multi-itinéraires, 4 directions) : 265 candidats en 194 s, soit 0,73 s par candidat. La
  variante arrivées multiples du routeur coûterait une seule recherche.

### 11.6 Limites et résultats négatifs

- Relevés au bureau sur orthophoto : 1 confiance haute sur 103 ; pas de terrain ; un seul annotateur.
- Les accès relevés servent à la fois de candidat (C, D) et de vérité : C et D sont circulaires, c'est un diagnostic.
- C6 a servi une fois pour décider. Il est maintenant un corpus de développement, comme C1-C5.
- Les portes de parking OSM avec le choix du plus rapide perdent sur tous les corpus. Elles ne sont pas retenues.
- Aucun résultat ne permet de parler de 90 % au niveau national.

### 11.7 Recommandation pour q3h

1. Table access q3h (Places) avec des objets distincts : lieu, parking, accès du parking, bornes. Un parking peut
   desservir plusieurs lieux, et un lieu peut avoir plusieurs accès. Chaque accès porte provenance, millésime,
   licence, sens, type, restrictions et confiance. Les accès OSM vont dans la couche ODbL, les accès dérivés dans le
   cœur, et le pin reste toujours en repli.
2. Priorité des sources : bornes en parking privé et centres commerciaux (C6 : 7/15 et 4/10 avec le pin).
3. Choix de l'accès par fiabilité puis par temps. Un accès en dessous d'un seuil de confiance n'est jamais préféré
   au pin. La règle est réglée sur C1-C6 puis jugée une seule fois sur le corpus 7.
4. Aucune activation par défaut avant le corpus 7 et l'accord de Guillaume.

Protocole proposé : `tools/volt/maps_pipeline/validation/access_corpus7/PROTOCOLE_PROPOSE.md`.

### 11.8 Sources et table access q3h (Places, b5d55040, branche o5i3ww)

Mesures de Places sur les 67 sites C6 avec entrée client relevée (docs/volt/places/ACCESS_SOURCES.md) :

| Source | Mesure |
|---|---|
| Base nationale des lieux de stationnement | 826 parcs publics de grandes villes, figée depuis 01/2024 ; aucun site C6 à moins de 500 m : inutile pour ces échecs |
| IRVE | implantation fiable (12/13 en parking) ; la station n'est pas l'entrée (4/13 à moins de 30 m) |
| BD TOPO IGN | voie publique à moins de 15 m de l'entrée 55/67 ; entrée dans un parking BD TOPO 5/67 ; « ayants droit » sur la voie la plus proche de 7 entrées client vérifiées, donc pas d'interdiction automatique |
| Portes OSM | 16/33 à moins de 30 m de l'entrée (Wilson 0,33-0,65), 10 portes sur des sites sans entrée client ; aucun critère simple ne sépare bonnes et mauvaises portes |

Schéma q3h (PACK_FORMAT §4 bis) :
- objets lot, lot_access, place_lot et charger, avec ids stables ;
- une ligne par provenance, l'ODbL restant dans places-osm ;
- confiance = probabilité calibrée par famille, avec intervalle dans meta.access_calibration.

Aujourd'hui, une porte OSM vaut 0,48 et seul un accès vérifié sur orthophoto dépasse 0,8. Règle commune Maps et
Places : en dessous du seuil, un accès n'est jamais préféré au pin pour le temps, et le pin est toujours gardé.

Conséquence : aucune source ouverte mesurée ne fournit aujourd'hui des entrées de parking client fiables à grande
échelle. Le gain de q3h dépendra des accès dérivés que Places calibrera ; il sera jugé sur le corpus 7.

### 11.9 Ajustements du 21/12 (Guillaume) : directions, sécurité des arrivées, règle de sélection

decompose.py (version de ce commit) ajoute :
- le décompte des directions ;
- les arrivées critiques ;
- la règle de sélection R, fixée avant le corpus 7 : fiabilité d'abord, puis accessibilité, puis temps de parcours,
  avec repli sur le pin.

Directions :
- Une direction est « non calculable » quand aucun candidat n'arrive depuis ce départ. C'est une panne côté départ,
  documentée par site (colonne dirs).
- Un candidat choisi qui n'arrive pas compte comme un échec.
- La règle historique (au moins 3 directions, toutes à l'entrée) n'écarte que 4 sites valides à 3 directions sur
  C1-C6, et 3 sites sans aucune arrivée (pins faux ou non identifiés).
- Résultat en 4/4 directions exigées : C2-C5 pin 148/176 au lieu de 150, et C6 inchangé (75). Les deux sont publiés.

Arrivées critiques, comptées par direction : voie rapide, chaussée opposée, sens interdit, voie privée ou de
livraison, barrière, entrée de livraison relevée. Une régression est une direction critique pour la variante alors
que le pin ne l'est pas.

Règle R : on garde les accès de confiance ≥ 0,8, on écarte ceux dont l'arrivée depuis cette direction est absente
ou critique, et on prend le plus rapide des restants ; sinon le pin. Rs applique la même règle aux accès relevés
(confiance fixée à 0,9 pour le diagnostic), ce qui teste la règle quand les accès sont bons.

| Variante | C2-C5 strict (176) | C6 strict (103) | Régressions critiques C2-C5 / C6 |
|---|---|---|---|
| A. Pin | 150 | 75 | référence |
| B. Portes OSM, plus rapide | 142 | 68 | 12 / 6 |
| C. Accès relevés, plus rapide | 164 | 85 | 14 / 35 |
| R. Portes OSM (confiance 0,48), règle | 150 (= pin) | 75 (= pin) | 0 / 0 |
| Rs. Accès relevés, règle | 175 | 94 | 0 / 0 |
| D. Oracle | 176 | 96 | diagnostic |

Lecture :
- Choisir le plus rapide crée des arrivées dangereuses ou illégales, même avec les bons accès (C : 35 régressions
  sur C6). La règle par fiabilité puis accessibilité n'en crée aucune et s'approche de l'oracle (94 contre 96).
- Avec les portes OSM actuelles, trop peu fiables, la règle s'abstient et retombe exactement sur le pin.
- Le gain dépend donc entièrement de la fiabilité des accès q3h. Rs est circulaire (accès relevés = vérité) : il
  montre ce que la règle peut faire, pas ce qu'elle fera.

### 11.10 Entrées déduites de la topologie routière OSM (demande du 21/12, avec Places)

Outil : `tools/volt/maps_pipeline/access/topo_entrances.py`. Les entrées produites dérivent d'OSM : elles iraient dans
la couche places-osm (ODbL), jamais dans le cœur.

Méthode, pour chaque lieu :
1. Parkings clients : tous les parkings ouverts au public à moins de 60 m du pin. Un parking peut servir plusieurs
   lieux.
2. Voies internes : les voies de service (allées, accès, service) qui passent dans ces parkings, prolongées le long
   des voies de service connectées jusqu'à 200 m du pin.
3. Entrées : chaque nœud où ces voies internes rejoignent une rue ouverte à la circulation, hors voie rapide.
   Pour chacune, on note le sens permis (entrée, sortie, les deux) et les restrictions à moins de 25 m (barrière,
   accès privé ou livraison). Toutes les entrées légitimes sont gardées.

Couverture et précision géométrique, comparées aux accès client relevés :

| Corpus | Lieux avec accès client relevé | dont avec entrée déduite | Entrées à ≤ 30 m d'un accès client | Accès client retrouvés |
|---|---|---|---|---|
| C1 | 69 | 49 | 62/164 | 47/105 |
| C2-C5 | 109 | 59 | 67/217 | 47/139 |
| C6 | 67 | 32 | 29/104 | 20/87 |

Précision par tranche (C1-C6 réunis, 485 entrées) :

| Tranche | Entrées à ≤ 30 m d'un accès client |
|---|---|
| Entrée à < 50 m du pin | 84/117 (72 %) |
| 50 à 100 m | 44/143 (31 %) |
| ≥ 100 m | 29/225 (13 %) |
| Rang 1 (la plus proche du pin) | 77/140 (55 %) |
| 1 ou 2 entrées sur le site | 56/102 (55 %) |
| Avec restriction | 9/32 (28 %) |

À titre de comparaison, Places mesure 16/33 pour les portes OSM sur C6.

Itinéraires sur C2-C6, 279 sites valides. La confiance de chaque entrée est la précision de sa tranche de distance :
0,72, 0,31 ou 0,13, calibrée sur ces mêmes corpus de développement.

| Variante | Réussites strictes | Fonctionnel | Régressions critiques |
|---|---|---|---|
| A. Pin | 225 | 234 | référence |
| B. Pin + entrées déduites, plus rapide | 179 | — | 29 |
| R, seuil 0,3 | 194 | 216 | 0 |
| R, seuil 0,6 | 213 | 229 | 0 |
| R, seuil 0,8 (s'abstient : aucune entrée n'atteint 0,8) | 225 (= pin) | 234 | 0 |
| Dd. Oracle pin + entrées déduites | 240 | — | diagnostic |

Résultat négatif :
- La topologie fournit de bons candidats : l'oracle gagne 15 sites.
- Mais aucune caractéristique mesurée ne les distingue assez des mauvais. Même la meilleure tranche, juste à 72 %,
  fait perdre des sites quand elle remplace un pin qui était bon.
- La règle par fiabilité s'abstient correctement au seuil de 0,8 : aucune perte et aucune arrivée critique.

Les entrées déduites ne sont pas retenues comme destination. Elles peuvent servir d'indice pour Places (association
lieu-parking, sens, restrictions) si une autre source les confirme : IRVE, BD TOPO, orthophoto.

Le seuil de 0,8 de la règle R est fixé ici, sur les corpus de développement, avant le corpus 7.

### 11.11 Erratum de l'instrument (21/12, avant la mesure du corpus 7)

Le critère strict calculait les distances dans un repère fixe centré sur 50,3° N. Hors de 80/62, il sous-estimait
les distances est-ouest : environ 5 % vers 48°, jusqu'à 16 % en Corse. Correction : un repère par bande de 0,5° de
latitude (e8040b05, `validation/access_corpus7/PREREG_ADDENDUM_1.txt`).

- C2 à C5 : tous les résultats sont inchangés.
- C6 : A 75, B 68, R 75 et Dd 81 sont inchangés.
- C6, valeurs corrigées : C passe de 85 à 87, D de 96 à 97 et Rs de 94 à 95. Les arrivées critiques de C passent de 48 à 43 et ses régressions critiques de 35 à 30.

Les conclusions du §10 et du §11 ne changent pas.

## 12. Corpus 7 : mesure unique de décision (22/12, cartes France 261220)

Mesure lancée une fois sur le PC : `pc/reach_corpus7.sh`, image voltmaps sha256:431c0a59…, 2 770 candidats, 1 217 s, rc=0. Résultats bruts dans `validation/access_corpus7/bench/results/`. L'analyse suit la procédure écrite avant la mesure (`bench/ANALYSE.md`, `c7_report.py`, addendum 1). Le rapport complet est `validation/access_corpus7/RESULTATS.md`.

### 12.1 Décision

B (couche q3h + règle R à 0,8) = A' = A sur les 316 sites valides : 0 perte, 0 gain. La règle s'abstient sur les 400 sites, car aucun accès q3h n'atteint 0,8. C'était attendu, et le seuil n'a pas été touché. Il n'y a aucune régression critique et aucun témoin perdu. **Le pin q3g reste la destination. Rien n'est proposé à l'activation.**

### 12.2 Référence sur 400 sites, cartes France

| Mesure | Résultat |
|---|---|
| Pin, critère strict | 240/316 sites valides, 75,9 % (IC 71-80 %) |
| Pin, global | 240/400 |
| Pin, 4/4 directions | 239 |
| Pin, critère fonctionnel | 248 |
| Pin, v2 | 247 |

Répartition des 84 sites non valides :

| Statut | Sites |
|---|---|
| pin faux | 28 |
| non identifiable | 31 |
| sans accueil client | 25 |

Résultats du pin par type d'accès relevé :

| Type d'accès | Pin |
|---|---|
| entrée sur rue | 95/103 |
| accès client | 101/139 |
| accès client? | 44/74 |

Strates faibles : aires d'autoroute 13/23, grandes surfaces 14/22, centres commerciaux 15/23, et le département 52 avec 11/21.

### 12.3 Potentiel (diagnostics, jamais un résultat de l'application)

| Variante | Strict | Comparé à A | Régressions critiques |
|---|---|---|---|
| Dd, oracle sur les seules données q3h | 277 | +37, sans perte | – |
| D, oracle avec accès relevés | 303 | – | – |
| Rs, règle R sur les accès relevés | 296 (93,7 %) | +57 / −1 | 0 |
| C, accès relevés, le plus rapide | 267 | +39 / −12 | 55 |
| B fastest, accès q3h, le plus rapide | 113 | – | 76 |

- Dd choisit a posteriori parmi environ 5 candidats par site. C'est une borne haute.
- Rs montre ce que le moteur et la règle de fiabilité donneraient avec des accès fiables. C'est la meilleure preuve que le levier est la donnée, pas l'algorithme.
- Choisir l'arrivée la plus rapide est dangereux, même avec des accès justes : C fait 55 régressions critiques et B fastest en fait 76. Ce choix reste écarté.

### 12.4 Causes des 76 échecs du pin

Les causes sont exclusives. 32 de ces échecs reposent sur une référence incertaine.

| Cause | Sites | Détail |
|---|---|---|
| bon candidat q3h présent mais non retenu | 37 | tous sous le seuil : meilleure confiance 0,78 (9 cas), 0,49 (15), 0,30 et moins (13) |
| aucun bon candidat dans les données | 26 | – |
| voie absente du graphe | 7 | – |
| mauvaise projection | 4 | – |
| restriction ou barrière | 2 | – |
| pin faux, position du commerce incorrecte | 28 | sites hors des valides |

Les 76 échecs ont la même arrivée depuis les 4 directions. L'arrivée reste la projection la plus proche, quelle que soit la direction d'approche.

### 12.5 Calibration C6 → C7, critère géométrique 30 m

| Tranche | Confiance prévue | Observé par site | IC 95 % |
|---|---|---|---|
| osm_road_0.4 | 0,49 | 236/310 | 71-81 % |
| osm_topo_lt50 | 0,78 | 61/82 | 64-83 % |
| osm_parking_0.6 | 0,30 | 53/175 | 24-37 % |
| osm_topo_50_100 | 0,07 | 33/111 | 22-39 % |
| osm_topo_ge100 | 0,14 | 12/114 | 6-18 % |

- osm_road_0.4 est sous-confiant.
- osm_topo_lt50 est cohérent.
- osm_topo_50_100 est sous-confiant.
- Score de Brier 0,196 sur 1 574 accès.

La calibration C6 se transpose dans l'ordre des familles, mais pas en niveau. Aucune famille n'atteint la précision qui justifierait un changement de destination.

### 12.6 Limites

- Relevé fait au bureau (orthophoto), sans vérification terrain. Double annotation des 200 sites complexes seulement (kappa 0,78).
- 82 sites valides ont une confiance basse.
- maps.sha256 ne couvre que 24 des 33 cartes : les noms avec espaces étaient mal lus par le script, corrigé depuis. La version 261220 et l'empreinte de l'image sont enregistrées.
- La mémoire du banc n'a pas été mesurée.
- Les itinéraires passant par la Suisse sont impossibles en Haute-Savoie.

### 12.7 Clôture et suites

Le corpus 7 est clos et rejoint les corpus de développement. Toute nouvelle règle se juge sur un corpus 8 inédit. Pistes pour q3i :

1. **Discriminer parmi les candidats existants.** Les 37 sites récupérables sont dans les données. La confiance doit séparer ces bons candidats des mauvais, sans baisser le seuil. À faire en validation croisée par département sur C1 à C7, en comptant un parking comme une seule observation, avec les exclusions explicables de Q3I_BORNES_MAPS §1 et une confirmation indépendante.
2. **Recalibrer la famille « route ».** Elle est sous-confiante (0,49 prévu, environ 0,7 observé).
3. **Aires d'autoroute.** C (10/23) fait pire que le pin (13/23). Il faut d'abord étudier le côté et la chaussée, avec le corpus autoroutes v1.
4. **Corpus 8 « recharge ».** Il est stratifié selon les classes de bornes de Places (CHARGER_DESTINATIONS.md).

### 12.8 Rejeu de diagnostic : R avec les scores q3i de Places (C7, développement)

Places a fourni des scores par accès (`destinations/q3i-places/scores_access_good_lodo.tsv`). Chaque score est la probabilité d'une arrivée routée stricte, calculée hors département (validation croisée en retirant un département à la fois). J'ai rejoué R sans changer le seuil de 0,8.

| Sélection parmi les accès ≥ 0,8 | strict | fonctionnel | 4/4 | régressions critiques |
|---|---|---|---|---|
| le plus rapide (règle du PREREG C7) | +2 / −3 | +3 / −0 | +2 / −3 | 0 |
| la plus haute confiance, puis le plus rapide (`--r_select confidence`) | +2 / −0 | +2 / −0 | +2 / −0 | 0 |

- 64 sites ont au moins un accès à 0,8 ou plus. Les arrivées critiques restent à 84, comme pour le pin.
- Les 3 pertes du choix « le plus rapide » sont toutes réussies au sens fonctionnel. Sur ces sites, l'accès le plus rapide parmi plusieurs accès sûrs s'arrête en chemin vers l'entrée.
- Choisir par fiabilité avant le temps respecte l'ordre demandé par Guillaume : fiabilité, puis accessibilité, puis temps.
- **Ce n'est pas une preuve.** L'effet est de +2 sur 316, non significatif. Il a été mesuré sur C7, qui a servi à concevoir le modèle, même si les scores sont calculés hors département. Les sites non valides n'ont pas de score, donc leurs éventuelles arrivées critiques ne sont pas évaluées.
- Pour le corpus 8, à préenregistrer : modèle gelé, R à 0,8 avec sélection par confiance, scores calculés sur tous les sites.

Modèle gelé par Places (model_all_c7, 8fea5ece) et appliqué aux 400 sites, sites non valides compris (`--r_select confidence`) : strict +1 / −0, fonctionnel +1 / −1, 4/4 +1 / −0. Aucune régression critique, y compris sur les 84 sites non valides (13 arrivées critiques, autant qu'avec le pin). Le modèle a été ajusté sur C7 : ce résultat n'est qu'un contrôle de cohérence. Corpus 8 : départements tirés dans `validation/access_corpus8/DEPARTEMENTS.txt`.

## 13. Suites du 22/12 : arrivées critiques du pin et sites sans bon candidat (C7, développement)

Tout ce qui suit est un diagnostic sur C7, devenu corpus de développement. Aucun seuil n'a été changé et rien n'est activé. Les départements du corpus 8 n'ont pas été lus.

### 13.1 Les 84 arrivées critiques du pin

Le détecteur du PREREG cherche les défauts autour de l'arrivée (barrière, voie privée, voie rapide, contresens). Il regarde à la fois l'arête d'arrivée et les arêtes voisines. En ne gardant que les arêtes **réellement parcourues** par l'itinéraire (`campaign2.py`, queue suivie), on passe de 84 directions critiques sur 25 sites à **64 directions sur 16 sites**. Les 20 directions et 9 sites retirés sont des faux positifs : le défaut est à côté de l'itinéraire, pas dessus.

| Classe | Sites (dont valides) | Exemples | Entrée stricte atteinte malgré tout |
|---|---|---|---|
| G1 voie rapide ou bretelle à l'arrivée | 4 (2) | Picoty et BP Annecy (pins faux), Bagnolet, Gazol'In City | 0 |
| G2 voie privée ou piste à l'arrivée | 5 (4) | Fnac Blagnac, Olmeta, CEMEX Gudmont, Manosque ; station Muret (non cliente) | 1 (Manosque) |
| G3 entrée de livraison | 1 (1) | Leclerc Aire-sur-l'Adour | 0 |
| G4 barrière sur la fin du trajet | 6 (6) | hotelF1 Villemomble et Saint-Cergues, Salomon, Chausson, Doy_doys, Vuillemin | 4 |

- Sur les 13 sites valides, 5 sont comptés comme des **réussites strictes** alors que le trajet finit derrière une barrière ou sur une voie privée. Le critère strict à 30 m ne voit pas ce risque, d'où l'intérêt de garder la métrique « critique » à côté.
- Les causes sont toujours les quatre mêmes directions d'un site. L'arrivée ne dépend pas de la direction (projection sur l'arête la plus proche, §11).

### 13.2 Correctifs génériques

- **G1, ne jamais finir sur une autoroute** (46d89df9, `IndexRouter::SetFinishOffMotorways`, éteint par défaut). Mesuré sur C2 à C6 (335 pins, 1 340 arrivées) : 4 arrivées changées sur un seul site (Relais Bosc Mesnil, pin faux), bretelle → chemin, aucun changement de statut. Mémoire de pointe 224 Mo dans les deux cas, durée 2 min 42 s contre 2 min 51 s. Effet sur C7 non mesuré : il faut les mwm 261220, qui sont sur le PC.
- **G4, barrières.** Le profil voiture d'OM traverse `barrier=gate` sans `access`. Piste à mesurer : quand une barrière sans accès explicite sépare l'arrivée de la rue, arrêter l'arrivée avant la barrière. Ce n'est pas codé.
- **G2 et G3.** Le pin est sur une voie privée ou de livraison. C'est un problème de donnée Places (pin de l'établissement, pas de l'entrée client). Il doit être traité par la table d'accès, pas par le moteur.

### 13.3 Les 26 sites sans bon candidat

- **Le graphe n'est pas en cause.** Sur les 26 sites, l'oracle D atteint l'entrée relevée (D = 1) : l'entrée est joignable légalement en voiture. Rs vaut 1 sur 22 d'entre eux.
- **Il manque un candidat.** Un générateur « façade » (pour chaque voie carrossable non rapide à moins de R du pin, regroupée par nom, le point le plus proche du pin) donne une **borne géométrique** de couverture (candidat à moins de 30 m de l'entrée relevée) :

| Groupe | Sites | R = 80 m : façade / données / union | R = 150 m : façade / union |
|---|---|---|---|
| sans bon candidat | 26 | 11 / 2 / 13 | 13 / 14 |
| bon candidat non retenu | 37 | 22 / 36 / 36 | 25 / 37 |
| pin réussi (A) | 240 | 189 / 230 / 235 | 191 / 236 |
| autres échecs | 13 | 5 / 4 / 6 | 5 / 6 |

- C'est un plafond, pas un gain : il coûte une médiane de 5 candidats par site (p90 15) à 80 m, et 13 (p90 31) à 150 m. Il faudrait ensuite les **choisir**, et sur les 37 sites où le bon candidat existe déjà, il perd face au plus proche du pin dans 26 cas sur 26 (Places, Q3I §9). Cinq sites n'ont aucune voie à moins de 80 m.
- Conclusion : ajouter des candidats façade ne vaut la peine que si un score de sélection les départage. Sans cela, au mieux +11 sur 26 en plafond, et un risque de pertes sur les 240 réussites. Pas de mesure routée ni de corpus 8 tant que la sélection n'a pas montré un gain net en validation croisée géographique sur C1 à C7.

### 13.4 Traçabilité et mémoire

- Les bancs du PC enregistrent maintenant durée et mémoire de pointe (`regression/peak_rss.py`, branché dans `pc/reach_corpus7.sh` et `pc/validate_france.sh`).
- Empreintes : 24 des 33 mwm C7 sont dans le rapport. Les 9 manquantes ont été demandées au fil Application.
