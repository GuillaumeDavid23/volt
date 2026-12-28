# Différences entre la 6.1 (30519988) et la 6.1.1

Référence : bundle 30519988, commit `89521fcb`, gardé sur la branche `claude/voltnav-61-ref-30519988`.
Version corrective : branche `claude/voltnav-611-candidate`.

Deux étapes :

| Bundle | Commit | Contenu depuis 30519988 | État |
|---|---|---|---|
| 30520250 | `82990d24` | n° 1 et n° 2 seulement | Publié en test interne par Guillaume le 28/12, essai R8 réussi sur un code Android identique |
| Version suivante | `128a417f` | tout ce rapport | Gelée. Passage sur émulateur fait : les deux arrêts de recharge essayés passent |

Ce rapport ne compte que ce qui est fusionné dans `128a417f`. « Testé » veut dire testé sur ordinateur, sauf
mention contraire. **Aucune correction n'a été vérifiée sur un téléphone, dans Android Auto ou en voiture.**

## Corrections

| N° | Ce que le conducteur voyait en 6.1 | Ce qui change en 6.1.1 | PR | Test de non-régression | Pas prouvé | État |
|---|---|---|---|---|---|---|
| 1 | En guidage, les niveaux « à la prochaine borne » et « à l'arrivée » restaient ceux du départ, avec ou sans OBD2. Présent depuis l'Alpha 4, ce n'est pas une régression de la 6.1. | Les deux niveaux partent du niveau actuel. Après une saisie, l'estimation prend la suite après 1 % consommé au lieu de 5 %. | 307 | `EnRouteChargePlannerTest`, `NavTripSummaryTest`, `MotorwayTripWithoutObdTest` | Aucune vraie prise OBD2. Un écart de 13 points vu une fois en essai reste inexpliqué. Pendant 40 à 90 s après le départ, les niveaux restent ceux du plan. | Fusionnée, dans 30520250 |
| 2 | Un trajet repris pouvait perdre sa recharge, et « Démarrer » était possible avant la fin de la restauration. | Les recharges sont vérifiées sur chaque itinéraire recalculé. « Démarrer » attend la fin, sur le téléphone et dans la voiture. Au bout d'une minute, le conducteur peut partir en étant prévenu. | 309 | `VoltResumeStartTest`, `ResumeGateTest`, `VoltTripRepairTest`, `Campagne5Test` | Reprise réelle, application fermée par Android. | Fusionnée, dans 30520250 |
| 3 | Trajet fermé ou repris sur le téléphone : la voiture gardait un écran ou un bouton périmé. | L'écran et les boutons de la voiture suivent le trajet du téléphone. | 312 | 8 tests, dont 4 échouent sans la correction | Une vraie liaison Android Auto, coupée puis rétablie. | Fusionnée |
| 4 | Le « 6 » rouge du menu restait après la mise à jour des cartes : il comptait des cartes à plus de 100 km, absentes de l'écran. | Ces cartes sont proposées dans « Cartes autour de vous », avec leur nombre. | 313 | `VoltNearbyMapsTest.theMapsToUpdateFarAwayAreOffered` | La cause est déduite du code. Elle n'a pas été lue sur le téléphone concerné. | Fusionnée |
| 5 | « Batterie pleine simulée » s'affichait à deux endroits alors que le conducteur venait de la choisir. | La mention disparaît du téléphone, d'Android Auto et de l'iPhone. | 313 | `VoltTripRepairTest`, `VoltCarPreparationTest` | L'écran iPhone n'a pas été vu. | Fusionnée |
| 6 | La recharge et le séjour à destination n'étaient demandés que si la réponse changeait l'aller. Sinon ils restaient dans « Détails ». | Voir « Questions à destination » plus bas. | 313 | `DestinationChargeTest`, `TripQuestionsTest`, `VoltTripQuestionsTest` | Les 40 km comptés sur place sont un choix, pas une mesure. | Fusionnée |
| 7 | La fiche d'une borne prévue était longue et disparaissait au passage du jour à la nuit. | Elle s'ouvre sur l'essentiel, le reste est sous « Plus de détails », et elle reste ouverte. | 313, 314 | `VoltStopSheetTest` | Vue seulement en images dessinées sur ordinateur. | Fusionnée |
| 8 | Voiture garée dans le parking, à plus de 10 m du point de la borne : l'arrêt restait devant, et le guidage pouvait y ramener en repartant. | L'arrêt compte comme fait quand la recharge est suivie à moins de 300 m, ou après 5 minutes à l'arrêt à moins de 100 m. L'itinéraire repart de la position GPS de la voiture. | 315, 326 | `TestVoltPassStopReachedFromACarPark`, `aWholeStopBesideTheCharger`, `RoutingManager_StopPassedUnderAnotherScreenStartsAtTheCar` | Réussi sur émulateur : voiture garée à 50 m de la borne, sans fermer l'application. Pas essayé garée à l'écart avec l'application fermée. | Fusionnée |
| 9 | Application fermée pendant une recharge, puis reprise : la carte montrait le niveau d'avant le branchement, et le trajet repassait par la même borne. | Pendant une recharge, seul un niveau lu sur la voiture est affiché sur la carte de reprise. Le trajet est recalculé avec le niveau prévu au départ de la borne. | 318, 324 | `anOpenChargeHidesTheLevelFromBeforeIt`, `aTripPreparedDuringAChargeStartsWithTheLevelItLeavesWith` | Réussi sur émulateur : application fermée puis reprise, voiture à la borne. | Fusionnée |
| 10 | En guidage, un nouvel itinéraire faisait revenir un instant les niveaux de la préparation. | Les niveaux affichés restent en place jusqu'au calcul suivant. | 321 | `VoltEnRouteChargeTest` | Pas revu sur émulateur. | Fusionnée |
| 11 | L'heure d'arrivée comptait l'autoroute plus vite que la moyenne mesurée en France : 121 km/h au lieu de 114,3 sur une section à 130. | La vitesse comptée ne dépasse plus la moyenne mesurée (ONISR, 2024). Les durées sur autoroute s'allongent un peu. Les autres routes, les itinéraires et l'énergie ne changent pas. | 316 | `VoltEta_OtherSegmentsUnchanged`, `Volt_RouteEnergyProfile_KeepsTheCruiseSpeed` | Aucune comparaison avec un trajet réel. Ni les péages ni les carrefours ne sont ajoutés. | Fusionnée |
| 12 | Écran de guidage de la voiture chargé : deux croix, deux fois la batterie, seconde instruction peu utile. | Une seule croix, un seul chiffre de batterie quand l'arrivée est normale, seconde instruction seulement avant un vrai changement de direction. | 322 | `VoltCarNextStepTest`, `VoltCarJourneyTest`, `VoltCarTripTest` | Pas revu dans Android Auto depuis la modification. | Fusionnée |
| 13 | Le signe « ≈ » précédait les pourcentages de batterie. | Il disparaît, sur le téléphone et dans la voiture. Une estimation reste dite en mots ou signalée par « ✎ ». Kilomètres, minutes, kWh et prix gardent leur signe. | 322, 323 | `VoltChargeScreenTest`, `VoltResumeSheetTest`, `VoltVehicleTest` | Textes seulement, pas vus sur un téléphone. | Fusionnée |

## Fonctions terminées

| Fonction | PR | Ce qui change | Pas prouvé | État |
|---|---|---|---|---|
| Pauses repas | 294 | Heures et enseigne préférée réglables. Pause proposée aussi sur un trajet électrique sans recharge. L'arrêt se place dans l'ordre de la route. | **La question n'est jamais posée pour une voiture thermique**, alors que c'était prévu (vu sur émulateur). L'ajout de l'arrêt est testé avec un moteur simulé, pas avec le vrai. Les lieux connus sont proches des bornes rapides. Le temps du repas n'est pas compté dans l'heure d'arrivée. | Fusionnée |
| Niveau de batterie à confirmer en route, sans OBD2 | 304, 320 | Sur une longue route rapide, VoltNav demande si le niveau estimé est bon. Une correction se fait en un appui, sur le téléphone ou dans la voiture. | Jamais vue sur émulateur ni dans Android Auto. Les arrêts déjà prévus ne sont pas recalculés après une correction. | Fusionnée |

## Absent de cette version

- **Recherche en ligne** (PR 285) : pas dans `128a417f`. La recherche reste celle de la 6.1.
- **PR 319** : péages calculés hors ligne sur les grilles officielles de 2026. Elle attend la version d'après.

## Questions à destination

Avant un long trajet électrique (2 h de route, ou 1 h avec une recharge), quand la batterie ne couvre pas l'aller et le
retour :

1. « Pouvez-vous recharger sur place ? »
2. Si la réponse est « Non » ou « Je ne sais pas » : « Et ensuite, avec la voiture ? », avec trois réponses, s'en servir
   sur place puis rentrer, la laisser garée puis rentrer, ou pas de retour prévu.

Chaque question peut être passée, et il n'y en a jamais plus de quatre avant un trajet. Les réponses changent le plan :
l'arrivée garde de quoi rouler sur place (40 km par défaut, modifiables dans « Détails »), atteindre la borne publique
compatible la plus proche et y garder la réserve, sans viser plus de 50 %. La ligne « À destination » nomme cette borne.

Exemple inventé du test : 0,4 % par kilomètre, borne à 3 % de batterie, réserve de 10 % à la borne. La voiture arrive
avec 29 % si elle sert sur place, et 15 % si elle reste garée.

## Outils, sans effet sur l'application

- PR 281 : trajets entiers sur les écrans voiture, sans téléphone.
- PR 317 : réponses Google Play et fiche du bundle 30519988.
- Commits `1f42455b` et `7c289969` : la branche 6.1.1 passe les mêmes contrôles que la 6.1.

## Défauts connus de `128a417f`

- **À l'arrivée**, déjà présent avant : une fois la voiture garée à destination, l'écran « Trajet » peut revenir dans la voiture, ou le
  guidage continuer. Lu dans le code. Il faut toucher la flèche retour ou la croix, et ne pas toucher « Démarrer ».
- **Pendant une recharge** : le guidage montre encore le niveau d'avant le branchement. L'écran de recharge donne le bon
  (vu sur émulateur).
- **Après une recharge**, déjà présent avant : le niveau annoncé à l'arrivée est trop haut d'environ 15 points, et les
  alertes de batterie peuvent venir trop tard. Reproduit. Parade lue dans le code : à l'arrêt, « Arrêter », « Arrêter et
  garder la destination », puis « Démarrer ».

## Ce qui n'a pas changé

- **Sortie manquée** : le nouvel itinéraire se calcule en quelques secondes, mais l'application met longtemps à constater
  que la voiture a quitté la route quand la bretelle longe l'autoroute. Cette limite vient du moteur d'Organic Maps et
  existait avant la 6.1.
- Les cartes et la voix sont les mêmes.
