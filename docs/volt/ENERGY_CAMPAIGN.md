# Campagne énergétique

Des trajets entiers, seconde par seconde, où une voiture de référence vide sa batterie pendant que le vrai moteur de VoltNav la suit. Elle est jouée sur ordinateur avec les tests de `libs/ev` (`EnergyCampaignTest`). Elle ne prouve rien sur un téléphone, dans Android Auto ou en voiture.

## Référence indépendante

`ReferenceCar` n'utilise aucun code ni aucun paramètre du moteur. Sa consommation passe par deux mesures publiées :

| Voiture | Mesures | Source |
|---|---|---|
| e-208 | 154 Wh/km à 90 km/h, 241 à 120 | Bjørn Nyland, mai 2020, environ 15 °C |
| Kona 48 kWh | 146,5 Wh/km à 90 km/h, 218,5 à 130 | fdrive.cz, Kona 65 (même carrosserie), environ 12 °C |

Entre les deux, la courbe est `a + b·v²` plus 500 W d'accessoires (hypothèse). Sous 90 km/h, c'est une supposition : la campagne ne juge pas la consommation en ville. Le moteur reçoit comme prévision la température de l'essai publié, sans pluie ni vent, sauf dans les essais de recharge et d'erreur absolue décrits plus bas. Trois variantes : 20 % de plus, 20 % de moins, batterie à 80 % de santé (donnée par le conducteur).

## Ce qui est joué

- Départs à 100, 90, 80, 50, 30, 20, 15 et 10 %, avec une destination atteignable et une trop lointaine.
- Niveau saisi ou lu par l'adaptateur ; adaptateur perdu, coupé 1, 5 et 20 minutes, coupé tous les 10 km.
- Sortie manquée, itinéraire recalculé dix fois, application tuée puis relancée, niveau corrigé en route.
- Une ou trois recharges, en repartant plus haut ou plus bas qu'au départ.
- Arrêts changés en route : la consommation observée est gardée.
- Début lent (4 km à 25 km/h, 4 km à 50 km/h) avant l'autoroute, niveau saisi ou lu par l'adaptateur.
- Niveau du départ trop haut de 20 points, corrigé après 30 km : une recharge est proposée dans les 6 km. L'inverse (niveau trop bas, recharge devenue inutile) est contrôlé par `SpareChargeTest` et `VoltEnergyCoherenceTest`.
- Recharge puis autoroute sans adaptateur, avec un vent de 15 km/h de face ou dans le dos, en montée et en descente régulières (4 m par km) : `LeavingAChargerWithoutObdTest`. Le vent et la pente ajoutent au plus 2,2 points à l'écart d'une route plate sans vent, et l'arrivée annoncée en repartant ne bouge pas de plus de 1,5 point ensuite.
- Tunnel de 3 minutes ; 20 minutes sans position : le niveau doit alors être dit inconnu.

## Règles vérifiées toutes les 10 secondes

1. Le niveau suivi par GPS, ou lu sur la voiture, n'est jamais perdu.
2. Il reste dans l'erreur qu'il annonce.
3. L'arrivée ne remonte jamais d'un coup au-dessus de la réalité sans raison (niveau, recharge, autre itinéraire).
4. L'arrivée prudente, celle qui déclenche l'alerte, ne dépasse pas la réalité de plus de 2 points, plus un quart de point (l'adaptateur lit par demi-points).
5. L'arrivée affichée ne dépasse pas la réalité de plus de 12 % de ce qui reste à consommer, l'écart entre deux essais publiés d'une même voiture (`ReferenceConsumptionTest`). S'y ajoutent le surplus du conducteur simulé et l'erreur annoncée du niveau.
6. Une destination hors de portée est annoncée tant qu'il reste 15 % de batterie, ou la moitié du départ.

## Erreur absolue, en points de batterie

`AbsoluteErrorTest` donne l'erreur **signée** du niveau suivi sans adaptateur et de l'arrivée annoncée en quittant une borne. Un signe **+** est le côté dangereux : VoltNav annonce plus que la réalité.

**Conditions normales**, fixées avant la première mesure : route sèche, 5 à 25 °C, vent annoncé jusqu'à 25 km/h de face ou dans le dos, 4 m de montée ou de descente par km au plus, 80 à 120 km/h comme l'itinéraire le prévoit, 100 km au plus entre deux niveaux saisis justes, santé de la batterie connue. Trajet joué : deux fois 80 km, une recharge au milieu, sur route (80 puis 90 km/h) et sur autoroute (90 puis 115 km/h).

**Référence** : une droite en v² passée par moindres carrés à travers **tous** les essais à vitesse stable trouvés pour la voiture par temps doux. Un seul essai s'en écarte de 14 % au plus.

| Voiture | Essais (Wh/km) |
|---|---|
| e-208 | Nyland 154 à 90 et 241 à 120 ; Supertest 171 à 110 et 221 à 130 ; L'Argus 233 à 130 |
| Kona 48 | fdrive (Kona 65) 146,5 à 90, 181,5 à 110 et 218,5 à 130 ; Caradisiac 210 à 120 et 230 à 130 |

| Conditions | Erreur (niveau et arrivée) | Objectif de 2 points |
|---|---|---|
| Normales, e-208 sur route et autoroute, Kona sur autoroute | de −1,8 à +0,9 | tenu |
| Normales, Kona à 90 km/h | de −2,7 à −0,5 | **non tenu**, côté prudent |
| Contre chaque essai pris seul | de −4,7 à **+5,2** | **non tenu** |
| e-208 à −2 °C (un seul essai, fdrive) | de −1,3 à **+2,9** | **non tenu** en descente ou vent dans le dos |
| Forte pluie à 115 km/h, sans vent | de −1,2 à +0,8 | tenu, sur un surplus mesuré sur d'autres voitures |

Dans tous ces cas, l'**arrivée prudente**, celle qui déclenche les alertes et les recharges, reste au niveau de la réalité ou dessous ; le test l'exige. Le cas le plus serré est la e-208 de Nyland face au vent : elle y reste 1,3 point dessous quand l'arrivée affichée est 5,2 points trop haute.

À −2 °C, où l'arrivée affichée peut être 2,9 points trop haute, l'arrivée prudente reste entre 2,9 et 7,5 points sous la réalité.

**Référence changée après un premier résultat.** La première prenait le milieu de deux essais par voiture et prolongeait le Supertest sous sa vitesse la plus basse (110 km/h). Elle a été remplacée par la droite à travers tous les essais, dont les vitesses vont de 90 à 130 km/h. Les conditions et la limite n'ont pas bougé. Les deux résultats, niveau et arrivée :

| Conditions normales | Première référence (milieu de deux essais) | Référence retenue (tous les essais) |
|---|---|---|
| e-208, route (90 km/h) | de −3,5 à −1,4 | de −1,6 à +0,6 |
| e-208, autoroute (115 km/h) | de −1,2 à +1,2 | de −1,3 à +0,9 |
| Kona 48, route (90 km/h) | de −2,2 à +0,5 | de −2,7 à −0,5 |
| Kona 48, autoroute (115 km/h) | de −2,0 à +0,8 | de −1,8 à +0,4 |

Avec les deux, le côté optimiste ne dépasse pas 1,2 point.

### Où 2 points restent impossibles

- **Une voiture précise qui s'écarte de la moyenne.** Deux essais publiés de la même e-208 diffèrent de 10 % et plus à vitesse égale (pneus, finition, revêtement, méthode). Tant que rien n'est mesuré sur la voiture, 30 points consommés portent donc 3 points d'incertitude. L'apprentissage la réduit, un adaptateur OBD2 encore plus.
- **La e-208 avec vent de face** (+5,2 points contre Nyland). Cet essai donne 241 Wh/km à 120 km/h, plus que les deux essais à 130 (221 et 233). Il suppose une prise au vent 29 % plus forte que celle publiée, ce que le vent amplifie. Régler le moteur dessus le ferait mentir pour les autres.
- **Batterie usée dont la santé n'est pas donnée** : jusqu'à 11 points. La santé se saisit dans le garage.
- **Gel et route mouillée ou enneigée** : un seul essai d'hiver, aucun de ces deux voitures sous la pluie, aucun dans la neige.
- **Vent de plus de 25 km/h, rafales, ou prévision fausse.**
- **Plus de 100 km sans niveau saisi ni lu** : l'erreur grandit avec l'énergie consommée.
- **Rouler plus vite que l'itinéraire ne le prévoit** : le niveau suivi le voit, l'arrivée ne le sait qu'après.
- **Ville** : aucune référence publiée avec son profil de vitesse.
- **Arrêt de plus de 5 minutes, chauffage allumé** : voir `ENERGY_MODEL.md` §5.

## Doute sur le niveau de départ

Un niveau saisi est lu à 2 points près, un niveau suivi un peu plus. Ce doute compte dans le choix de la première borne, jusqu'à la première recharge : préparation, recherche de borne en route et contrôle de la route construite suivent la même règle (`PlannerPreferences.startErrorPercent`). Une borne acceptée n'est pas remise en question pour ce même doute : elle peut perdre 2 points, et l'arrivée prudente y reste d'au moins 5 %. Avec un adaptateur OBD2, rien ne change.

Coût, sur une route simulée (e-208, 60 à 480 km, départ de 20 à 100 %, une borne tous les 9 km, `LevelDoubtTest`) : sur 1 782 trajets, 28 gagnent un arrêt, 146 une recharge plus longue de plus de 2 minutes, 346 une autre borne ; aucun ne devient impossible.

## Écart connu

À 120 km/h, l'essai de Nyland donne environ 8 % de plus que le moteur pour la e-208 ; d'autres essais publiés sont à moins de 6 %. Le moteur n'est pas réglé sur cette seule source : c'est à l'arrivée prudente de couvrir cet écart.

## Non couvert

Accord entre téléphone, Android Auto et notification (tests de l'application), grand froid, neige, batterie usée dont le conducteur n'a pas donné la santé : le moteur ne peut pas la deviner et peut alors annoncer jusqu'à 11 points de trop.

L'essai court sur émulateur (`tools/volt-e2e/drive.py drain 8`, label `delivered-battery`) vide la batterie de 100 à 8 % en quelques minutes dans l'application livrée.

La consommation observée gardée après une recharge, un changement d'arrêts ou l'application fermée est contrôlée par `TripMemoryTest` (`libs/ev`) et, dans l'application livrée, par l'étiquette `delivered-replan`.
