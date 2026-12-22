# Décomposition de l'écart d'énergie, deux trajets batterie froide (Alpha 5)

Source : télémétrie de test, Alpha 4.5.3 `f13b164d`, moteur `energy-2.1`, e-208
2020, batterie 9-10 °C. Ni lieu, ni date, ni identifiant ici. Outil : `tools/volt/telemetry/energy_decomposition.py` (lit les
exports JSON de la télémétrie, sans rien envoyer). Suite de [TERRAIN_ENERGIE_2.md](TERRAIN_ENERGIE_2.md),
demandée par le cahier Alpha 5 (§5, « Énergie et OBD2 »).

## 1. Méthode

- **Même intervalle pour tout** : l'énergie U × I est intégrée (trapèzes, tension et courant appariés à moins de
  1,5 s) exactement entre le premier et le dernier niveau OBD2 *mesuré* du trajet, et la baisse du niveau est lue sur
  ces deux mêmes points. Aucune donnée postérieure à l'instant d'une prévision n'entre dans cette prévision.
- **Conversion énergie → points** mesurée deux fois : rapport global (énergie ÷ baisse) et pente de la régression du
  niveau sur l'énergie cumulée (tous les niveaux lus, toutes les ~10 s), avec l'écart type des résidus.
- **Prévision de départ figée** : la première prévision du trajet (`predictions[0]`), jamais une prévision faite en
  roulant. Celles-ci sont jugées à part (TERRAIN_ENERGIE_2 §2 : ±0,4 pt dès la 4ᵉ minute).
- Signal : U × I toutes les 2,04 s (médiane), au plus 3,2 s d'écart sur le trajet 2, aucun trou ; niveau OBD2 au
  1/512 de point, lu toutes les ~10 s ; courant de −136 A (récupération) à +219 A.

## 2. Mesures

| | Trajet 1, avant le plantage | Trajet 1, après | Trajet 1 entier | Trajet 2 |
|---|---|---|---|---|
| Fenêtre de mesure | 323 s | 275 s | 621 s | 759 s |
| Niveau mesuré | 56,53 → 54,33 % | 53,92 → 52,86 % | 56,53 → 52,86 % | 52,66 → 47,88 % |
| Énergie U × I nette | 0,946 kWh | 0,366 kWh | 1,450 kWh | 1,754 kWh (2,064 tirés, 0,310 récupérés) |
| kWh pour 100 % (rapport) | 43,0 | 34,8 | **39,6** | **36,7** |
| kWh pour 100 % (pente) | 44,5 (résidus 0,13 pt) | 35,3 (0,02 pt) | | 36,6 (0,045 pt) |

- Sur le trajet 2, le niveau suit l'énergie de façon très régulière (résidus 0,045 pt sur 76 lectures) : la
  conversion de ce trajet-là, environ **0,366 kWh par point**, est bien mesurée. Le modèle compte 0,463 (46,3 kWh).
- Sur le trajet 1, elle n'est pas constante : 44,5 au début, puis le niveau affiché perd 0,7 pt en 34 s autour du
  plantage, pour environ 0,3 pt d'énergie consommée. Le niveau affiché par la voiture **rattrape par paliers**. Une
  mesure de capacité sur quelques points est donc fragile, même à 2 s.
- L'énergie disponible annoncée par la batterie (`AVAILABLE_ENERGY`) donne la même tendance sur le trajet 2 :
  18,61 → 17,05 kWh (1,56 kWh), et 18,61 kWh à 52,66 %, soit environ 35 kWh pour 100 %. Elle reste un indice, pas une
  référence (elle ne suivait pas U × I sur le trajet A).

## 3. Décomposition de l'écart à l'arrivée

Trajet 2 (complet, arrivé, OBD2 du début à la fin). Prévision de départ : 52,66 → 49,71 %, soit 2,94 points
(1 363 Wh à 0,463 kWh/point). Mesuré : 4,79 points. **Écart : −1,84 point.**

| Cause | Calcul | Part |
|---|---|---|
| Niveau de départ | La prévision part du niveau mesuré (52,66 %). Le départ *estimé* du `trip_start` (52,26 %) n'a servi qu'à la télémétrie (corrigé 7b328b73) | 0 |
| Trajet réellement suivi | Itinéraire recalculé à 82 s : 8,5 km restants → 10,0 km. Prévision de l'app pour le chemin roulé : 1 470 Wh, soit +107 Wh | −0,23 pt (13 %) |
| Énergie du modèle sur ce chemin | 1 754 Wh mesurés contre 1 470 prévus (+19 %) : traction et auxiliaires 2 064 contre ~1 846 Wh (+12 %), récupération 310 contre 376 Wh prévus (−18 %) | −0,61 pt (33 %) |
| Conversion énergie → points | 1 754 Wh valent 4,79 points à 0,366 kWh/point, 3,79 points à 0,463 | **−1,00 pt (54 %)** |

Trajet 1 (garé 1,1 km avant la destination, plantage au milieu) : prévision 3,35 points pour 9,42 km, environ 1,38 kWh
pour les ~8,4 km roulés ; mesuré 1,45 kWh et 3,66 points. Écart d'environ −0,7 point, dont −0,15 pour l'énergie
(+5 %) et −0,53 pour la conversion (39,6 au lieu de 46,3). Ordre de grandeur seulement : distance roulée et
chemin recalculé à 214 s sont approchés.

**Lecture** : par temps froid, plus de la moitié de l'écart vient de la conversion kWh → points, pas de l'énergie
prévue. L'énergie elle-même est sous-estimée de 5 % (trajet 1) à 19 % (trajet 2, plus urbain, 47,9 km/h, +59 m).

## 4. Ce qui n'est pas tranché, et ce qui n'est pas fait

- **Capacité ou froid ?** 36,6-39,6 kWh pour 100 % à 9 °C, contre 45,9 ± 15 % à 18 °C sur le trajet A (U × I à 20 s). Les
  deux lectures restent ouvertes : capacité utile plus basse que le catalogue, ou énergie par point plus faible
  batterie froide (et niveau affiché qui rattrape par paliers). Deux trajets courts ne suffisent pas. **Rien n'est
  corrigé** : ni 38 kWh figés, ni SOH appliqué, ni +15 % pour tous, ni `AVAILABLE_ENERGY` comme vérité.
- **Chauffage** : la voiture de Guillaume est en chauffage résistif (sans pompe à chaleur, réglage `f13b164d`). Les
  auxiliaires prévus (271 Wh, ~1,3 kW en moyenne) incluent le chauffage, mais aucun signal OBD2 lu ne donne sa
  puissance : la part chauffage de l'écart de +12 % sur la traction n'est pas isolable ici.
- **Récupération surestimée** (376 prévus, 310 mesurés) : même sens que sur le trajet A (1,33 prévu, 0,56 mesuré), écart
  plus faible depuis `energy-2.1`.

## 5. Suite proposée (sans compensation)

1. **Apprendre la conversion séparément de l'énergie.** L'apprentissage par véhicule (2.1) corrige l'énergie par
   tranche ; la conversion kWh → points doit être une grandeur à part, apprise seulement sur des trajets complets
   avec U × I sans trou et une baisse d'au moins 3 points, par plage de température batterie, avec sa confiance et
   un retour au catalogue. La calibration et la validation doivent porter sur des trajets distincts. Code à écrire
   après le protocole ci-dessous, pas avant.
2. **Protocole terrain** (déjà demandé) : deux parcours comparables d'au moins 30 km, batterie froide puis tempérée,
   OBD2 du début à la fin, chauffage noté (réglage, température demandée). Ne compter que les trajets complets
   exploitables, et publier leur nombre.
3. Les objectifs restent des objectifs : erreur absolue médiane au départ < 2 points, 90 % < 4 points. Échantillon
   actuel : 1 trajet complet (−1,84 pt) et 1 partiel (≈ −0,7 pt). Rien n'est atteint ni établi.
