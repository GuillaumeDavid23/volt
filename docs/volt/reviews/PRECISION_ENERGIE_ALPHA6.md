# Précision énergétique, Alpha 6 (22/12/2026)

Question de départ : sur un trajet de 29 km, l'arrivée annoncée est passée de 41 % à 43 puis 45 %, pour finir à 41 % réels. L'hypothèse était qu'une faible consommation des premiers kilomètres était prolongée au reste du trajet.

## Ce que disent les mesures

Télémétrie privée de cinq trajets de la e-208 (niveau au centième toutes les 10 s, tension × courant toutes les 2 s). Aucune position, date ni lieu dans ce dépôt.

| Vérifié | Résultat |
|---|---|
| Prévision initiale du trajet | 40,9 % ; réel 40,8 % |
| Pic affiché | 44,1 % après 6 min |
| Énergie réellement sortie de la batterie à ce moment (U × I) | environ 0,81 kWh, pour 0,61 prévu : **plus**, pas moins |
| Baisse du niveau affiché au même moment | l'équivalent de 0,37 kWh |
| Relief | utilisé (altitudes présentes sur tous ces trajets) |

1. **La voiture n'a pas peu consommé au départ : c'est sa jauge qui a tardé.** Après un repos, le niveau affiché de la e-208 baisse trop lentement pendant environ 5 min, puis rattrape. Vu sur 4 trajets sur 5 (l'autre suivait un arrêt de 24 min seulement). VoltNav y lisait un départ économe et le prolongeait à tout le trajet.
2. **Une seconde cause touchait l'apprentissage.** Le modèle est proche de l'énergie mesurée (0,99 à 1,10 sur les trajets de plus de 20 km), mais le niveau baisse bien plus vite quand la batterie est froide : 34 à 40 kWh pour 100 % entre 8 et 11 °C, 45 vers 20 °C. VoltNav mettait tout dans un seul facteur de consommation, appris batterie froide, puis l'appliquait à une batterie tiède : 3 points trop pessimiste sur le trajet e.

## Corrections

- `InTripEnergy` : l'écart est partagé entre biais durable, bruit local et retard de jauge ; seul le premier est prolongé, moins si le type de route change ([modèle §5](../ENERGY_MODEL.md)).
- `ConsumptionLearner`, `EnergyCalibration` : consommation et effet de la batterie froide appris séparément ([modèle §6](../ENERGY_MODEL.md)).

Rien n'est calé sur un trajet : pas de constante par lieu, pas de correction fixe pour le froid.

## Rejeu des cinq trajets, avant et après

Écart entre l'arrivée calculée en route et l'arrivée réelle, en points (`InTripReplayTest`). Correction en trajet seule, avec les prévisions d'origine.

| Trajet | écart moyen | plus haut optimisme | plus grand saut |
|---|---|---|---|
| a | 0,55 → 0,78 | +1,8 → +1,8 | 0,9 → 0,4 |
| b | 2,38 → 2,08 | +6,5 → +3,7 | 1,4 → 1,2 |
| c | 1,50 → 1,67 | +7,5 → +4,8 | 2,9 → 0,9 |
| d (le trajet de la question) | 0,46 → 0,33 | **+3,4 → +0,9** | 1,2 → 0,4 |
| e | 0,73 → 0,78 | +1,5 → +0,6 | 3,6 → 0,5 |

L'écart moyen ne baisse pas partout (a, c et e montent de 0,05 à 0,23 point) : le gain porte sur l'optimisme trompeur et la stabilité. Les excès restants de b et c viennent de leur prévision initiale, faite avant tout apprentissage.

Apprentissage : avec les trois trajets froids comme seul passé, la consommation attendue batterie tiède (20 °C) passe à environ 1,1 fois le modèle, pour 1,105 constaté (`ColdBatteryLearningTest`). C'est **un seul** trajet tiède : à confirmer.

Depuis, le retard de jauge est appris voiture par voiture et ces trajets forment un corpus permanent : [étude](BATTERIE_PAR_VEHICULE.md).

## Pas encore prouvé

- Rien de tout cela n'a roulé en voiture : ce sont des rejeux.
- Cinq trajets, une seule voiture, un seul mois. Le retard de jauge n'est pas connu sur la Kona.
- La température de batterie (D877) n'est pas validée par un outil de diagnostic.
