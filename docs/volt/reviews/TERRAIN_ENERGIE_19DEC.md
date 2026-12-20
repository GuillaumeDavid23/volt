# Écarts d'énergie sur les trajets réels du 18 et du 19/12/2026 (e-208 2020)

Analyse du 19/12/2026 sur la télémétrie de test, lue en lecture seule sur le serveur privé (classe « réel », un appareil,
un véhicule `peugeot-e208-2020`). Aucune coordonnée ne figure ici. Les chiffres « mesurés » viennent de l'OBD2
(Vgate, liaison SPP). Les chiffres « modèle » viennent de `PhysicsEnergyModel` (libs/ev), rejoué hors application.

## 1. Les trajets disponibles

| Trajet | Version | Distance | OBD2 | Niveau départ → arrivée | Prévision de départ | Comparable |
|---|---|---|---|---|---|---|
| 19/12, 12h53-13h20 | 89449aa6 (Alpha 4.5 candidate) | 29,4 km roulés (27,0 prévus, 4 recalculs) | oui, sans coupure en roulant | 72,35 → 62,16 % | 65,94 % (prudente 65,24 %) | **oui** |
| 18/12, 15h53-16h17 | 89449aa6 | 24,3 km, 60 km/h de moyenne | **non** | inconnu (dernier niveau saisi à la main, périmé) | aucune | **non** |
| 19/12, 17h10 (en cours de réception) | 36b94db2 (4.5.2) | court | oui | 58,6 → ? | 57,4 % | à reprendre une fois terminé |

Le trajet du 18/12 n'a ni niveau mesuré, ni mesure tension × courant, ni prévision au départ. On ne peut donc
comparer aucune estimation à une mesure. Il reste seulement un profil roulé : 24,3 km, 221 m de montées GPS, 9,6 °C et
5,8 m/s de vent prévu.

## 2. Ce qui a été mesuré le 19/12

- **Énergie à la batterie** (tension × courant intégrés, 1 565 s couvertes sur 1 579, aucun trou de plus de 45 s) :
  5,22 kWh consommés, 0,56 kWh récupérés, soit **4,66 kWh nets**. Cela fait **158 Wh/km** sur 29,4 km.
- **Niveau** : 72,35 → 62,16 %, soit 10,19 points.
- **Capacité utile de la voiture** : 4,66 kWh ÷ 10,19 points donnent **45,8 kWh pour 100 points**, 1 % sous les
  46,3 kWh du catalogue, que VoltNav utilise (`capacity_source = catalogue`). **Correction du 20/12 (contre-expertise
  4.5.3)** : ce n'est **pas** une confirmation. Tension et courant n'étaient lus que toutes les 20 s : sur un trajet
  de ville et de route, l'intégrale peut se tromper de ±0,6 à 0,75 kWh (1 écart-type, soit ±13 à 16 % de 4,66 kWh ;
  rééchantillonnage par moitiés : 3,1 à 6,6 kWh). Une seule mesure de ce bruit est **compatible** avec 46,3 kWh, elle
  ne la confirme pas. La 4.5.3 lit tension et courant toutes les 2 s et calcule l'incertitude de chaque intégrale.
- **SoH lu (90,6 %)** : il ne doit pas être appliqué à 46,3 kWh. 46,3 × 0,906 donnerait 41,9 kWh, soit 9 % sous la
  mesure. Il se rapporte vraisemblablement à la capacité brute (50 kWh × 0,906 = 45,3 kWh). VoltNav ne l'applique pas
  aujourd'hui (signal à source unique) : c'est correct.
- **« Énergie restante » lue par l'OBD2** : 26,66 → 22,73 kWh, soit 3,92 kWh pour les mêmes 10,19 points. Le signal
  suppose environ 38,6 kWh pour 100 points. Il ne représente **pas** l'énergie utile. Le contrôle automatique
  `EnergyCheck` l'aurait pourtant validé après trois niveaux espacés de 20 points : il ne vérifiait qu'une droite
  plausible, entre 50 % et 105 % du catalogue. **Corrigé** (§5).
- **Température** : 10,1 °C dehors (prévision MET Norway), batterie à 18-19 °C.
- **Chauffage** : non mesuré. Aucun signal OBD2 du climatiseur n'est lu, et le trajet n'a que 15 s à l'arrêt, ce qui
  ne suffit pas pour isoler les auxiliaires.
- **Vitesses** (GPS) : moyenne de 67 km/h. Répartition : 18,2 km au-dessus de 80 km/h, 4,4 km entre 60 et 80, 5,3 km
  entre 40 et 60, 1,6 km en dessous de 40.
- **Dénivelé** (altitude GPS lissée) : 210 m de montées et 254 m de descentes, soit −44 m net. L'altitude GPS est
  bruitée : ces valeurs sont des ordres de grandeur.

## 3. La prévision de départ et son écart

La prévision de départ était de 2,98 kWh pour 26,9 km (110 Wh/km). La mesure est de 4,66 kWh pour 29,4 km
(158 Wh/km), soit un écart de **+1,68 kWh** (+56 %). Il se décompose ainsi :

| Part de l'écart | kWh | Comment on le sait |
|---|---|---|
| Distance roulée plus longue que l'itinéraire prévu (+2,5 km, 4 recalculs) | +0,28 | 2,98 × 29,4 / 26,9 |
| Profil réel au lieu du profil prévu (vitesses, relief) | +0,09 | rejeu sur le profil GPS (3,35 kWh) − prévision ramenée à la distance (3,26) |
| **Écart du modèle sur le profil réellement roulé** | **+1,31** (soit −28 % pour le modèle) | 4,66 mesurés − 3,35 rejoués |

Le rejeu utilise le modèle e-208 de la version 89449aa6, identique à celui de la 4.5.2 (aucune modification de
`PhysicsEnergyModel` ni des paramètres e-208 entre les deux). Il prend des tronçons de 300 m du trajet GPS, avec la
vitesse réelle, l'altitude lissée, le cap, la météo du départ (10,1 °C, 7,7 m/s venant du 196°) et la batterie à
18,5 °C :

| Variante du rejeu | Wh | Wh/km | Vent | Récupération | Auxiliaires |
|---|---|---|---|---|---|
| Profil réel, pompe à chaleur (paramètres actuels) | 3 354 | 114 | −581 | −1 330 | 251 |
| Sans relief | 3 458 | 118 | −636 | −430 | 251 |
| Sans vent | 3 955 | 134 | 0 | −1 397 | 251 |
| Sans relief ni vent | 4 099 | 139 | 0 | −430 | 251 |
| Chauffage résistif | 3 595 | 122 | −581 | −1 330 | 492 |
| Vitesse moyenne constante | 3 255 | 111 | −505 | −1 470 | 251 |
| +100 kg (conducteur, chargement) | 3 480 | 118 | −581 | −1 417 | 251 |
| **Mesuré** | **4 660** | **158** | | **560** récupérés | ? |

## 4. Causes, de la plus probable à la moins sûre

1. **Le relief n'atteint jamais le modèle dans l'application.** `RoutingManager::SetRouterImpl` (amont Organic Maps)
   ne charge les altitudes que pour la marche et le vélo (`loadAltitudes = vehicleType != Car`). L'itinéraire voiture
   arrive donc sans altitude (`elevation_known = false`, repli `no_elevation` dans chaque `energy_contrib`), et le
   relief compte pour 0. Le banc du simulateur du site, lui, les charge : l'application et le site ne calculaient pas
   la même chose. Sur ce trajet presque plat en net (−44 m), l'effet est faible (≈ +0,1 kWh). Sur un trajet en
   montée, l'erreur peut être de plusieurs kWh. **Corrigé dans le code** (§5), à vérifier sur le terrain.
2. **La récupération est surestimée.** Le modèle crédite 1,33 kWh de récupération sur le profil réel ; la batterie
   n'a reçu que 0,56 kWh (énergie à puissance négative). La comparaison n'est pas parfaite : une descente peut aussi
   réduire la consommation sans que la puissance devienne négative. Mais l'écart (0,77 kWh) est du même ordre que
   l'erreur. Le rendement de récupération (`regenEfficiency`) et le mode de conduite (D ou B, la e-208 récupère peu en
   D) sont les pistes. Le mode de conduite n'est pas relevé aujourd'hui.
3. **Le vent est crédité trop généreusement.** Avec 7,7 m/s prévus à 10 m et un vent de dos, le modèle retire
   0,58 kWh. Il réduit la prévision à 70 % de la hauteur de la voiture et ne garde que la composante dans l'axe. Il
   ignore le vent de travers, qui augmente la traînée, ainsi que l'abri des haies et des talus. Par tronçons de
   2,5 km, les portions vent de dos ne sont pas plus sobres que les autres. Un seul trajet ne suffit pas pour chiffrer
   ce biais.
4. **Base de consommation et auxiliaires.** Même sans vent ni relief, le modèle donne 139 Wh/km contre 158 mesurés
   (−12 %). Le chauffage est supposé assuré par une pompe à chaleur (0,25 kW de base + chauffage à 10 °C). Si la
   voiture n'en a pas, il manque 0,24 kWh. La présence de la pompe à chaleur sur cette e-208 n'est toujours pas
   confirmée. Le roulement à 10 °C, la masse réelle et la pression des pneus ne sont pas connus.

Aucune de ces causes n'est compensée par un coefficient : le moteur n'a pas été recalé sur ce trajet.

## 5. Ce qui est corrigé dans le code (843edd66 → suite)

- **Altitudes des itinéraires voiture** : `libs/map/routing_manager.cpp` charge les altitudes pour la voiture aussi.
  Les poids de routage voiture ne les utilisent pas (`GetCarClimbPenalty` = 1) : l'itinéraire choisi ne change pas.
  Le coût est un peu plus de mémoire et de lecture de cartes, à mesurer sur le S26 (temps de calcul
  d'Amiens → La Flèche).
- **`EnergyCheck`** : l'énergie restante lue par l'OBD2 n'est validée que si elle concorde à 8 % près avec la capacité
  mesurée par tension × courant (`throughputFullKwh`). Sans cette mesure, elle reste hors des calculs. Le tableau de
  bord le dit au conducteur. VoltNav garde 46,3 kWh, avec lequel la mesure du 19/12 est compatible (pas une
  confirmation : voir la correction du §1).

## 6. Données manquantes, à relever en priorité

- Trajets avec OBD2 dès le départ (le 18/12 n'en avait pas) et niveau mesuré au départ et à l'arrivée.
- Mode de conduite (D ou B), consigne et usage du chauffage, présence de la pompe à chaleur (fiche de la voiture).
- Une minute à l'arrêt, voiture allumée et chauffage en marche, au début d'un trajet : c'est la puissance des
  auxiliaires mesurée directement.
- Relief cartographique (corrigé ci-dessus) au lieu de l'altitude GPS pour les rejeux.
- Vent observé (station Météo-France la plus proche) pour comparer à la prévision.
- Des trajets variés : autoroute à 110-130 km/h, montée nette, froid sous 5 °C, pluie. Un seul trajet comparable ne
  permet aucune conclusion statistique.

## 7. Méthode d'apprentissage proposée, par véhicule

Le principe est d'apprendre des **paramètres physiques**, pas un coefficient global. Chaque correction doit garder un
sens, rester bornée et rester explicable dans le labo.

1. **Fenêtres de mesure** : couper chaque trajet OBD2 en fenêtres de 1 à 2 km sans trou. Pour chacune, relever
   l'énergie nette mesurée (tension × courant), la distance, la vitesse moyenne et sa dispersion, le relief de la
   carte, le cap, la météo et les températures (dehors, batterie). L'énergie récupérée est relevée à part.
2. **Capacité** : rapporter l'énergie nette aux points de niveau perdus, sur toutes les fenêtres où le niveau baisse
   de plus de 5 points. On obtient la capacité effective (`throughputFullKwh`), qui sert aussi au contrôle de
   l'« énergie restante ».
3. **Ajustement** : estimer cinq grandeurs par régression robuste, avec des a priori tirés du catalogue (moyenne et
   écart-type par paramètre, régularisation bayésienne) :
   - roulement (Crr × masse) ;
   - aérodynamique (Cd × S, et prise en compte du vent de travers) ;
   - rendement de traction ;
   - rendement de récupération ;
   - puissance des auxiliaires selon la température.

   Tant que les données sont peu nombreuses, les a priori dominent ; chaque paramètre a un intervalle de confiance.
4. **Garde-fous** :
   - rien n'est appliqué avant 100 km mesurés couvrant au moins deux plages de vitesse ;
   - aucun paramètre ne sort de bornes physiques (par exemple Cd × S entre 0,5 et 1,0 m²) ;
   - un trajet aberrant (OBD2 coupé, recharge pendant la fenêtre) est écarté ;
   - l'incertitude affichée suit l'intervalle de confiance au lieu d'une valeur fixe.
5. **Résidu** : les bandes de correction actuelles (vitesse, température, pluie) ne corrigent plus que ce qui reste
   après l'ajustement physique. Elles sont plafonnées et visibles dans le labo.
6. **Contrôle** : chaque nouveau trajet est d'abord prédit avec les paramètres appris **avant** lui (validation hors
   échantillon). L'erreur de départ par trajet est suivie dans la télémétrie. Le moteur est déclaré meilleur seulement
   si cette erreur baisse sur au moins 10 trajets.

Les étapes 1 et 2 réutilisent `MeasuredEnergyIntegrator` et la télémétrie existante. Les étapes 3 à 6 sont à
développer dans `libs/ev`, avec des tests JVM sur des trajets réels anonymisés (sans coordonnées).
