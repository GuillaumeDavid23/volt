# Routage naturel : demi-tours déguisés, raccourcis, carrefours (19/12/2026)

Demande de Guillaume (19/12, après le cas Abbeville Motoland) : comprendre le demi-tour absurde à l'entrée nord
d'Abbeville, corriger la cause générale sans exception géographique, puis vérifier les demi-tours déguisés,
les traversées de parking, les changements de direction absurdes, les petites rues préférées pour quelques
secondes et les carrefours complexes, avec une pénalisation proportionnée, des mesures distance / temps /
énergie, des tests permanents et des cartes avant/après.

Tout est **mesuré** sur bureau (moteur Organic Maps de la branche, `volt_routing_bench`), horloge figée au
vendredi 18/12/2026 22 h (`faketime`, car l'accès conditionnel dépend de l'heure : marché d'Arras le samedi
matin), sur nos cartes 261218 (23 régions) et, pour les cas permanents, aussi sur les cartes Organic Maps
261110. Rien n'est essayé sur téléphone ni en voiture : c'est l'étape 7-8 du protocole
`ESSAI_ANDROID_CARTES.md` (project-files `maps-pilot/`). Aucune donnée OpenStreetMap n'a été modifiée.

## 1. Cas Abbeville : la cause

- Côte de la Justice (D1001) est à chaussées séparées au nord d'Abbeville : deux voies à sens unique
  (OSM 251518069 vers le nord, 251518070 vers le sud) qui se rejoignent à la pointe du terre-plein
  (nœud 5652504159). La seule restriction présente (no_u_turn 17929446) porte sur l'autre sens.
- Le moteur tournait à droite depuis la route de Motoland, remontait 30 m et repartait vers le sud à la
  pointe : un virage de 171°. Pour lui ce n'était pas un demi-tour : la pénalité de demi-tour (2 min)
  ne visait que le retour sur **la même** voie. Passer d'une voie à l'autre coûtait un simple virage.
- Même itinéraire avec les cartes Organic Maps et les nôtres : **ni les données ni le générateur ne sont en
  cause, c'est l'algorithme**. Aucune modification OSM n'est proposée : rien n'indique une erreur de données (à confirmer sur le terrain si besoin).

## 2. Correctifs (moteur C++, `libs/routing/index_graph.cpp`)

1. **Pointe de terre-plein** : un changement de direction de 160° ou plus vers une autre voie compte comme
   un demi-tour (pénalité 2 min).
2. **Brèche ou bretelle à sens unique** (demi-tour « déguisé » en deux virages) : une voie à sens unique de
   moins de 60 m, entre des voies à sens unique de sens opposés, qu'on ne peut prendre qu'en venant à
   contresens de la sortie, coûte **un tiers** de la pénalité (40 s) : une brèche est faite pour faire
   demi-tour, une pointe non. Une brèche qu'une rue à double sens ou une autre direction dessert reste un
   carrefour ordinaire (tourne-à-gauche légal, ou peut-être le départ du trajet). Deux réglages écartés après
   mesure : une version plus large donnait un faux positif à Arras (départ sur une petite rue à double
   sens) ; la pénalité pleine (2 min) envoyait Arras → Lille à travers la ville (+97 s, avec un vrai
   demi-tour) parce que l'arrivée était sur l'autre chaussée.
3. **Proportionné, pas interdit** : la pénalité ne joue que sur le choix de l'itinéraire. Le temps de trajet
   affiché n'est pas allongé. Si le détour coûte plus que la pénalité, le demi-tour légal reste proposé
   (cas « Lille, rue de la Barre » et « Arras → Lille » ci-dessous).
4. **Plantage corrigé** (`directions_engine.cpp`, CHECK ligne 193) : un itinéraire qui repasse sur la même voie
   (z1-088 Val-de-Marne → Ille-et-Vilaine) arrêtait l'app en debug.

Tests unitaires (`turn_penalty_tests.cpp`) : 4 nouveaux, qui échouent sans les correctifs ; toute la suite
`routing_tests` passe.

## 3. Résultats mesurés

| Banc | Trajets | Modifiés | Distance | Temps | Énergie | Demi-tours hors giratoire |
|---|---|---|---|---|---|---|
| Interrégional et Nord, 1-450 km | 244 | 3 | +0,15 % | +0,02 % | +0,26 % | 13 → 12 |
| Urbain court 1,5-5 km, Amiens / Abbeville / Arras / Lille | 120 | 5 | +0,41 % | +0,32 % | +0,40 % | 5 → 1 |

- Les 12 virages de plus de 150° restants sur les trajets longs (151-163°, la plupart sous le seuil de 160°)
  sont surtout en Île-de-France, dont un même point à Paris emprunté par 4 trajets. Probablement des
  bretelles en épingle : **non vérifié**, pas examinés un par un.
- Trajets longs modifiés : Boufflers → Abbeville (pointe, +11 s), z1-076 (brèche, +21 s), z1-110 (voir plus bas).
- Abbeville nord : 1,56 km avec demi-tour → 1,99 km par les deux giratoires (+11 s). Depuis Motoland :
  0,42 → 1,83 km. Boufflers → Abbeville : 25,82 → 26,25 km (+11 s).
- Urbain : Abbeville-20 (même pointe, +85 s), Abbeville-10 et Lille-29 (pointes, +20 s et +18 s),
  Amiens-08 (tour de pâté de maisons par une brèche, +14 s), Lille-27 (demi-tour par la bretelle du
  boulevard Vauban puis triangle dans le quartier, +29 s).
- Le seul demi-tour restant (Lille-13) est légal et nécessaire : départ sur la mauvaise chaussée, brèche
  de la rue de la Barre à 40 m ; le détour coûterait plus que la pénalité.
- Échantillon de 150 demandes de demi-tour au bout d'un terre-plein (Somme / Pas-de-Calais) : 65 utilisaient
  la pointe ; avec le correctif 45 changent (médiane +25 s et +290 m, 9 sur 10 sous +101 s et +1,2 km) et
  25 gardent le demi-tour (détour de plus de 2 min).
- Inventaire : **4 009 pointes de terre-plein sans restriction** en Somme / Pas-de-Calais / sud du Nord
  (fichier `bouts_terre_plein_somme_pdc.geojson`, liens OSM), dont 58 à moins de 20 km de Boufflers ou
  d'Abbeville. Elles sont toutes couvertes par la règle générale.
- **Traversées de parking** : 0 m sur les 364 trajets, toutes variantes. Le moteur pénalise déjà fortement
  les allées de parking. Voies de service au milieu d'un trajet : 7 km sur 19 770 km (dessertes de zones
  d'activité), sans aberration repérée.
- **Boucles suspectes** (retour à moins de 25 m d'un point déjà passé, hors giratoire) : 2 sur 244, les deux
  légitimes (piste en limite Seine-et-Marne / Aisne, épingle à Gif-sur-Yvette).
- **z1-110 résolu** (Somme → Manche) : 387,7 km sans correctif, 416,2 avec, 384,3 maintenant (= cartes Organic
  Maps, −16 min). Ce n'était pas un demi-tour : sur les longs trajets, le moteur choisissait un seul candidat sur
  une estimation faite des poids précalculés entre régions, qui peut se tromper de plus que l'écart entre deux
  candidats. Les candidats à moins de 3 % de la meilleure estimation (3 au plus) sont maintenant calculés en
  entier et le plus léger est gardé. 244 trajets : seuls z1-110, Boufflers → Abbeville et z1-076 changent, temps
  total −0,09 %, temps de calcul total non allongé (1 126 s contre 1 528 s sans correctif, mesure bruitée).

## 4. Petites rues résidentielles : profil « intelligent »

Le profil par défaut (« rapide ») reste celui d'Organic Maps plus les correctifs ci-dessus. Le profil
« intelligent » existant (rues résidentielles ×1,3, desserte ×1,3, coût de virage 4 s, énergie) a été mesuré
sur les mêmes bancs :

| Banc | Modifiés | Distance | Temps | Énergie | Petites routes | Rues résidentielles en milieu de trajet |
|---|---|---|---|---|---|---|
| 244 trajets | 89 | −2,9 % | +0,3 % | −5,6 % | −19 % | 45,9 → 27,8 km (−39 %) |
| 120 urbains | 42 | +2,3 % | +0,75 % | +2,7 % | −22 % | 21,5 → 9,6 km (−55 %) |

Il évitait bien les rues résidentielles, mais faisait parfois l'excès inverse : Abbeville-02 contournait la
ville par la D901 (+2,4 km pour +10 s, +69 % d'énergie).

**Borne de détour** (demandée par Guillaume le 19/12) : en profil intelligent, le moteur calcule
aussi l'itinéraire rapide et ne garde le plus confortable que si ce qu'il coûte est payé par ce qu'il gagne :
coût = temps en plus + 45 s par km en plus ; gain = 90 s par km de petite route évitée + 5 s par virage évité +
120 s par kWh économisé (modèle énergétique générique) ; jamais plus de 25 % de distance en plus.

| Banc 120 urbains (référence : profil rapide) | Distance | Temps | Énergie | Petites routes |
|---|---|---|---|---|
| Intelligent sans borne | +2,2 % | +0,7 % | +2,6 % | −22 % |
| Intelligent borné | +0,06 % | +0,5 % | −0,5 % | −17 % |

| Banc 244 longs (référence : profil rapide) | Distance | Temps | Énergie | Petites routes |
|---|---|---|---|---|
| Intelligent sans borne | −2,9 % | +0,3 % | −5,6 % | −19 % |
| Intelligent borné (50 trajets sur 242 reviennent au rapide) | −2,9 % | +0,4 % | −5,6 % | −18 % |

Abbeville-02 et Abbeville-23 (+3 km pour 2 s) reviennent à l'itinéraire rapide. Le profil rapide reste le défaut.
Coût : deux calculs d'itinéraire quand le profil intelligent est choisi.

## 5. Tests permanents

`tools/volt/maps_pipeline/regression/` (13 cas, horloge figée) : Abbeville nord et Motoland, Boufflers →
Hesdin / Abbeville / Amiens / Berck et retour, Amiens → Beauvais (raccord Somme/Oise), Amiens → Arras,
z1-088 (plantage), Lille Ramponneau (bretelle), Lille rue de la Barre et Arras → Lille (demi-tours nécessaires gardés).
Vérifie : itinéraire trouvé, distance dans la plage, aucun demi-tour hors giratoire quand c'est attendu. Une
sortie vide ou incomplète, un banc en erreur ou un cas sans résultat est un échec (code de sortie 1).
Résultat : 13/13 sur nos cartes et 13/13 sur les cartes Organic Maps ; sans les correctifs, 3 échecs ; avec la pénalité pleine en brèche, Arras → Lille échoue.

## 6. Cartes avant/après

project-files `maps-pilot/routage-naturel/` : `abbeville/` (nord, Motoland, Boufflers → Abbeville),
`breches/` (Lille Ramponneau, Amiens Boyeldieu), `profil-intelligent/` (Abbeville-02, Lille-22, Lille-30).
Rouge = avant, vert = après, fond OpenStreetMap.

## 7. Validation sur des trajets jamais utilisés pour le réglage (nuit du 19-20/12)

Jeux distincts (`tools/volt/maps_pipeline/validation/`) : 24 trajets nommés autour d'Abbeville (Boufflers, centre,
gare, Auberge Fleurie au 294 côte de la Justice sur la D1001, Saint-Riquier, Le Crotoy, Amiens, Hesdin) et 100
trajets urbains aléatoires (graine 2026 : Abbeville élargi, Beauvais, Béthune, Saint-Quentin). Nos cartes 261218,
horloge figée.

| Profil rapide | Sans correctifs | Avec correctifs |
|---|---|---|
| Trajets modifiés | | 9 sur 124 |
| Distance / temps / énergie | | +0,53 % / +0,43 % / +0,56 % |
| Demi-tours (> 150°, hors giratoire) | 14 | **6, tous à moins de 500 m du départ ou à moins de 120 m de l'arrivée** |
| Boucles déguisées par des petites rues | 0 | 0 |

- **Auberge Fleurie** : c'est le secteur Motoland. Auberge Fleurie → centre et Boufflers → centre ne coupent plus
  le terre-plein de la D1001 ; ils font le tour par les giratoires D1001/A28 et D928 (+11 s depuis Boufflers ;
  +106 s depuis l'Auberge, qui est sur la chaussée montante). Cartes : project-files `maps-pilot/nuit-20dec/abbeville/`.
- **Auberge Fleurie → Saint-Riquier** : le profil rapide évite désormais le demi-tour en passant par Drucat (D82,
  +1,9 km, +43 s, 460 m de petite route en plus) ; le profil intelligent passe par la D925 sans petite route
  (+0,8 km, +53 s). Choix du modèle de temps, pas un défaut.
- **Les 6 demi-tours restants** sont des départs ou des arrivées sur la chaussée opposée d'une voie séparée
  (Beauvais rue Jean Mermoz, Béthune, Saint-Quentin, côte de la Justice). Le moteur ne peut pas faire
  autrement tant que le point d'arrivée est accroché à une seule chaussée.
- **Défaut trouvé et corrigé (10de5f2a)** : le profil intelligent comparait les durées, alors que la pénalité de
  demi-tour n'est que dans le poids ; à Beauvais il reprenait un demi-tour que le rapide évitait (-36 s affichées,
  600 m de rue en moins). La borne de détour compte maintenant 120 s par demi-tour. Effet : 1 trajet sur 124,
  0 sur les 120 urbains, 0 sur les 244 longs, 13/13 cas permanents.

| Profil intelligent borné vs rapide (jeu de validation) | Distance | Temps | Énergie | Petites routes |
|---|---|---|---|---|
| 124 trajets | −0,17 % | +0,55 % | −0,66 % | −16,6 % |

**Proposition non codée : arriver sur l'autre chaussée.** Quand la destination est à quelques mètres d'une voie
séparée (Béthune : 2 m entre les deux chaussées), le moteur va jusqu'au bout de la bonne chaussée, quitte à faire
un détour (+52 s, +0,5 km) ou un demi-tour. Accepter aussi la chaussée opposée à moins de 15 m, hors routes à
chaussées séparées par une barrière (voies rapides), réglerait ces cas et celui d'Arras → Lille. C'est un choix de
produit (le conducteur doit traverser à pied) : à trancher par Guillaume avant de coder.

## 8. Reste à faire

- Essai sur émulateur puis en voiture (protocole P1, étapes 7-8).
- Demi-tours par une brèche à double sens : non pénalisés volontairement (risque de faux positifs au départ).
- Points de départ ou d'arrivée dans une zone fermée (Notre-Dame de Paris, Grand-Place d'Arras le samedi
  matin) : « itinéraire introuvable » au lieu d'accrocher la rue ouverte la plus proche. Cause pas encore
  trouvée ; essais de correctif annulés.
