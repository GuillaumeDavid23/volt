# Niveau de batterie, énergie réelle et adaptation par véhicule (Alpha 6, 22/12/2026)

Demande de Guillaume : améliorer l'adaptation en route sans généraliser le comportement de sa e-208, sans réagir à chaque mesure, sans masquer une vraie surconsommation.

**Portée** : cinq trajets réels d'une seule e-208, rejoués sur ordinateur. Rien n'a roulé avec ces changements.

## Ce que disent les cinq trajets

| Trajet | Baisse | Énergie mesurée (U × I) | Énergie par point | Plus grand retard de la jauge |
|---|---|---|---|---|
| a | 4,8 points | 1,83 kWh | 0,383 kWh | +0,3 point (trop court pour juger) |
| b | 12,2 | 4,71 | 0,385 | +1,1 |
| c | 13,2 | 4,46 | 0,338 | +1,3 |
| d | 11,6 | 4,58 | 0,395 | +1,3 |
| e | 10,6 | 4,76 | 0,448 | +0,7 |

- **Finesse** : le niveau affiché lu en OBD2 bouge par pas de 0,05 à 0,1 point, vu à chaque relevé du corpus (15 s ; la voiture est lue toutes les 10 s).
- **Niveau affiché et énergie réelle ne disent pas la même chose** : un point vaut 0,34 à 0,45 kWh selon le trajet, pour 0,463 au catalogue. Froid ou capacité réelle plus faible : non tranché.
- **Niveau interne du calculateur (BMS)** : absent des cinq trajets, donc aucune comparaison avec le niveau affiché.

## L'énergie mesurée peut-elle remplacer le pourcentage ?

Pas seule. Elle dit ce qui sort de la batterie, pas ce qu'il y reste : sur cette voiture elle annoncerait une arrivée trop haute, puisque le niveau baisse plus vite que les kWh du catalogue. Elle sert donc à :

1. mesurer la consommation quand le niveau n'est lu qu'au point entier ;
2. apprendre à part l'effet de la batterie froide (`EnergyCalibration.levelFactor`) ;
3. juger la jauge de chaque voiture (`GaugeWatch`).

## Adaptation selon la fiabilité des données

| Données disponibles | Ce que fait VoltNav |
|---|---|
| Niveau fin en OBD2 | suit la baisse réelle ; doute de départ de 1 point sur la jauge |
| Niveau fin + tension et courant | en plus, apprend le retard propre à cette voiture (trajet d'au moins 8 points, mesuré à 95 %) |
| Niveau entier + tension et courant | consommation tirée de l'énergie mesurée ; arrivée comptée depuis le dernier changement de niveau |
| Niveau entier seul | compare deux changements de niveau, jamais un niveau tenu |
| Sans OBD2 | niveau saisi, prévision du modèle, incertitude qui grandit ; la jauge n'est jamais apprise |

Le retard de la e-208 (0,5 kWh) était une constante appliquée à **toutes** les voitures. Il est maintenant propre à chaque véhicule du garage, effacé avec « oublier ce qui est appris », jamais transmis à un autre. Pour cette e-208 les trajets donnent 1,08 point, soit à peu près l'ancienne valeur : son comportement ne change presque pas.

**Défaut trouvé et réduit** : avec un niveau entier et un compteur d'énergie (cas probable d'autres voitures), l'arrivée sautait d'un point à chaque changement. Les allers-retours passent de 14 à 20 points à 4 à 9 sur les trajets b, c et d. Ce cas est imité en arrondissant le niveau de la e-208, pas mesuré sur une autre voiture.

## Corpus permanent et quatre mesures

`EnergyCorpusTest` refuse tout changement qui dégrade une mesure sur un trajet. Le corpus public suit une route inventée ; les trajets réels sont rejoués par le [banc privé](../../../tools/volt/energy_bench/README.md). Trajets réels, niveau tel que lu, en points :

| Trajet | Première annonce | Écart moyen en route | Allers-retours affichés | Surconsommation de 25 % vue à mi-parcours |
|---|---|---|---|---|
| a | +1,8 | 0,85 | 0,0 | 56 % |
| b | +3,3 | 1,95 | 1,4 | 68 % |
| c | +4,7 | 1,74 | 6,3 | 75 % |
| d | +0,2 | 0,25 | 1,3 | 78 % |
| e | −3,1 | 0,91 | 0,0 | 84 % |

La première annonce est celle du modèle de l'époque, avant l'apprentissage séparé du froid. La surconsommation est ajoutée par calcul aux trajets réels. 50 % correspond à l'énergie déjà brûlée ; au-delà, VoltNav prolonge aussi la suite.

## Reste à prouver

- Une autre voiture que cette e-208 : aucune donnée.
- Un trajet long (plus de 30 km), batterie tiède puis froide, lu de bout en bout : c'est ce qui dira si la capacité ou le froid explique l'énergie par point.
- Le niveau interne du calculateur, à comparer au niveau affiché.
