# Campagne énergétique

Des trajets entiers, seconde par seconde, où une voiture de référence vide sa batterie pendant que le vrai moteur de VoltNav la suit. Elle est jouée sur ordinateur avec les tests de `libs/ev` (`EnergyCampaignTest`). Elle ne prouve rien sur un téléphone, dans Android Auto ou en voiture.

## Référence indépendante

`ReferenceCar` n'utilise aucun code ni aucun paramètre du moteur. Sa consommation passe par deux mesures publiées :

| Voiture | Mesures | Source |
|---|---|---|
| e-208 | 154 Wh/km à 90 km/h, 241 à 120 | Bjørn Nyland, mai 2020, environ 15 °C |
| Kona 48 kWh | 146,5 Wh/km à 90 km/h, 218,5 à 130 | fdrive.cz, Kona 65 (même carrosserie), environ 12 °C |

Entre les deux, la courbe est `a + b·v²` plus 500 W d'accessoires (hypothèse). Sous 90 km/h, c'est une supposition : la campagne ne juge pas la consommation en ville. Le moteur reçoit comme prévision la température de l'essai publié, sans pluie, et sans vent sauf dans les essais de recharge décrits plus bas. Trois variantes : 20 % de plus, 20 % de moins, batterie à 80 % de santé (donnée par le conducteur).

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

## Écart connu

À 120 km/h, l'essai de Nyland donne environ 8 % de plus que le moteur pour la e-208 ; d'autres essais publiés sont à moins de 6 %. Le moteur n'est pas réglé sur cette seule source : c'est à l'arrivée prudente de couvrir cet écart.

## Non couvert

Accord entre téléphone, Android Auto et notification (tests de l'application), grand froid et pluie, batterie usée dont le conducteur n'a pas donné la santé : le moteur ne peut pas la deviner et peut alors annoncer jusqu'à 11 points de trop.

L'essai court sur émulateur (`tools/volt-e2e/drive.py drain 8`, label `delivered-battery`) vide la batterie de 100 à 8 % en quelques minutes dans l'application livrée.

La consommation observée gardée après une recharge, un changement d'arrêts ou l'application fermée est contrôlée par `TripMemoryTest` (`libs/ev`) et, dans l'application livrée, par l'étiquette `delivered-replan`.
