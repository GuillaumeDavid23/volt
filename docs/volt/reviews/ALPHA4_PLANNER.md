# Alpha 4 : planification énergétique (chantier « planner »)

Branche `alpha4/planner`, base `c9221e1c` (Alpha 3 finale + OBD2 Alpha 4). Retours de l'essai S26 / e-208
(départ rural → Amiens, départ rural → Royan).

**Statut honnête** : vérifié par tests JVM (`libs/ev`, 630 tests, 0 échec), ktlint, detekt et compilation Kotlin de
l'app. Rien n'est vérifié sur émulateur, téléphone, voiture ni Android Auto. Le scénario Amiens n'a pas été rejoué
avec le vrai routeur : la cause est établie par lecture du code et reproduite sur des routes synthétiques.

## 1. Arrêt « 29 % → 29 %, 1 min, 0 € » (Amiens)

**Cause.** Le planificateur (`EVRoutePlanner`) ne crée jamais d'arrêt sans recharge. Le plan est fait sur l'itinéraire
sans arrêts (75 km, recharge nécessaire) ; le routeur, à qui l'on donne la borne, construit un autre itinéraire plus
court (63 km) où la recharge n'est plus utile. `PlanCheck` (`libs/ev/.../trip/PlanCheck.kt:99-101` à `c9221e1c`)
recalcule alors une cible égale au niveau d'arrivée (0 kWh, 0 €, durée nulle affichée « 1 min »), et `VoltTripPrep.check`
(`app/.../VoltTripPrep.kt:430`) ne replanifiait que si la marge manquait.

**Correction.**
- `Leg.chargedPoints` / `Leg.chargesUsefully` (seuil `PlanCheck.MIN_USEFUL_POINTS` = 3 points de batterie).
- `trip/StopPruning.kt` : retire, du moins utile au plus utile, les arrêts **automatiques** sous ce seuil tant que le
  contrôle sans eux reste faisable et sans marge plus manquante. Les arrêts ajoutés par le conducteur ne sont jamais
  retirés (ils affichent « pas de recharge nécessaire ici »).
- `TripPreparation.pruned/canPrune` : une seule suppression par demande, puis reconstruction de l'itinéraire.
  Si le routeur revient alors à l'itinéraire long et que l'arrivée passe un peu sous la marge mais au-dessus du
  plancher de 5 %, le résultat est « Prêt, juste » (arrivée basse affichée) au lieu de replanifier le même arrêt
  inutile en boucle ; sous le plancher, la replanification normale (marges relevées, 2 essais max) reprend.
- Profil véhicule : le contrôle et l'énergie des arrêts utilisaient `VoltVehicle.profile` (capacité nominale,
  `VoltTripPrep.kt:283` et `:425`) alors que le planificateur utilisait `planningProfile()` (capacité réduite selon
  l'état de santé lu en OBD2). Un même profil, figé à la demande, sert désormais aux trois.

Vérifié aussi : arrondis (le planificateur arrondit l'arrivée vers le bas, le contrôle la cible vers le haut :
prudent), seuil de dernière recharge d'appoint (5 points, `EVRoutePlanner.withoutLastTopUp`), réserve à destination
(15 %) cohérente avec le niveau d'arrivée affiché, retrait d'une borne (« Retirer » → exclusion + nouveau plan).

## 2. Itinéraires incohérents (Amiens : 58 min / 63 km contre « 1 h 05 / 75 km », « 8 min gagnées »)

**Cause.** Trois sources de chiffres différentes :
- le résumé lisait `RoutingInfo` de l'itinéraire reconstruit par les bornes (`ui/VoltTripPanel.kt:72`) ;
- le comparateur lisait les plans de `VoltRouteAlternatives`, calculés sur les variantes **sans arrêts**
  (`VoltRouteAlternatives.kt:48-72`), avec des préférences par défaut (`:56`, sans le choix de réseaux du véhicule)
  et sans les bornes exclues, gardés même après un changement de niveau ;
- la phrase « x min plus rapide » (`ui/VoltRouteCost.kt:128`) comparait les variantes du routeur sans recharge.

**Correction.** Un seul modèle pur Kotlin, `libs/ev/.../trip/TripOption.kt` :
- `TripOption` : id stable `TripOptionId(generation, variant)`, conduite, recharge, total, distance, arrêts,
  niveau d'arrivée, coût énergie (`Money`, inconnu si un prix manque), péage (`TollInfo`, inconnu possible),
  `checked` (chiffres de l'itinéraire réellement construit et contrôlé) ;
- `TripOptions` : rejette un résultat d'une autre génération ; une estimation n'écrase jamais l'itinéraire contrôlé ;
- `TripComparison` : comparaisons sur les totaux recharges comprises, seulement une fois l'itinéraire affiché contrôlé.

L'app (`VoltTripPrep.settle`) remplace l'option affichée par les chiffres du routeur (durée, distance, péage) et du
contrôle (recharges, arrivée) ; résumé, découpage conduite/recharge, ligne d'énergie, liste des itinéraires et phrase
de comparaison lisent ce même objet. Les variantes sont planifiées avec le même profil, les mêmes préférences et les
mêmes exclusions, et replanifiées (géométrie gardée) quand le niveau change.

## 3. Durées (Royan : 9 h 42 dont 2 h 17 de recharge)

Aucune erreur d'addition trouvée dans la préparation (total = conduite routeur + recharges contrôlées). Les écarts
venaient des sources mélangées du §2 (estimation planificateur pour les variantes, routeur pour le résumé).
`TripTimes.remaining` (contrat commun avec le chantier navigation) et `TripOption.times / nextStopArrivalMs /
arrivalMs` exposent conduite, recharge, total, arrivée au prochain arrêt et à destination, recharges comprises.
L'ETA en navigation relève du chantier navigation.

## 4. Tests ajoutés

- `AmiensScenarioTest` (6) : plan sur 75 km puis contrôle sur 63 km → arrêt nul retiré ; arrêt du conducteur gardé ;
  arrêt nécessaire gardé ; petite recharge gardée quand la marge en dépend ; résumé et comparaison lisent les mêmes
  chiffres.
- `TripOptionTest` (6) : total = conduite + recharge, arrivées, résultat périmé rejeté, estimation n'écrasant pas le
  contrôle, comparaison sur totaux.
- `RoyanScenarioTest` (+2, pack IRVE réel) : total = conduite + recharge à 96 et 50 % ; plan sur une variante plus
  longue de 10 % → aucun arrêt nul.
- `TripPreparationTest` (+2) : suppression une fois par demande ; replanification si infaisable après suppression.

## 5. Reste à valider sur téléphone / voiture

- Rejouer départ rural → Amiens au niveau de l'essai : vérifier qu'il n'y a plus d'arrêt nul, et noter si le résultat
  final est « sans arrêt, 63 km » ou « juste » sur 75 km (dépend du routeur).
- Vérifier que résumé, liste des itinéraires et phrase de comparaison donnent les mêmes durées et distances.
- Royan : comparer l'heure d'arrivée affichée en préparation et en navigation (chantier navigation).
- Capacité réduite issue de l'OBD2 : vérifier sur la e-208 réelle que la capacité lue reste plausible.
- Android Auto : non essayé.
