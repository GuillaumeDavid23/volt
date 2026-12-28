# Différences entre la 6.1 (30519988) et la 6.1.1

Référence : bundle 30519988, commit `89521fcb`, gardé sur la branche `claude/voltnav-61-ref-30519988`.
Version corrective : branche `claude/voltnav-611-candidate`.

Ce rapport ne compte comme livré que ce qui est fusionné dans la 6.1.1. « Testé » veut dire testé sur ordinateur, sauf
mention contraire. À ce stade, **aucune correction n'a été vue sur un téléphone, dans Android Auto ou en voiture**, et le
passage sur émulateur de la version assemblée reste à faire.

## Corrections

| N° | Ce que le conducteur voyait en 6.1 | Ce qui change en 6.1.1 | PR | Test de non-régression | Pas prouvé | État |
|---|---|---|---|---|---|---|
| 1 | En guidage, les niveaux « à la prochaine borne » et « à l'arrivée » restaient ceux du départ, avec ou sans OBD2. Présent depuis l'Alpha 4, ce n'est pas une régression de la 6.1. | Les deux niveaux partent du niveau actuel. Après une saisie, l'estimation prend la suite après 1 % consommé au lieu de 5 %. | 307 | `EnRouteChargePlannerTest`, `NavTripSummaryTest`, `MotorwayTripWithoutObdTest` | Aucune vraie prise OBD2. Un écart de 13 points vu une fois en essai reste inexpliqué. | À fusionner |
| 2 | Un trajet repris pouvait perdre sa recharge, et « Démarrer » était possible avant la fin de la restauration. | Les recharges sont vérifiées sur chaque itinéraire recalculé. « Démarrer » attend la fin, sur le téléphone et dans la voiture. Au bout d'une minute, le conducteur peut partir en étant prévenu. | 309 | `VoltResumeStartTest`, `ResumeGateTest`, `VoltTripRepairTest`, `Campagne5Test` | Reprise réelle, application fermée par Android. | Fusionnée |
| 3 | Trajet fermé ou repris sur le téléphone : la voiture gardait un écran ou un bouton périmé. | L'écran et les boutons de la voiture suivent le trajet du téléphone. | 312 | 8 tests, dont 4 échouent sans la correction | Une vraie liaison Android Auto, coupée puis rétablie. | À fusionner |
| 4 | Le « 6 » rouge du menu restait après la mise à jour des cartes : il comptait des cartes à plus de 100 km, absentes de l'écran. | Ces cartes sont proposées dans « Cartes autour de vous », avec leur nombre. | 313 | `VoltNearbyMapsTest.theMapsToUpdateFarAwayAreOffered` | La cause est déduite du code. Elle n'a pas été lue sur le téléphone concerné. | À fusionner |
| 5 | « Batterie pleine simulée » s'affichait à deux endroits alors que le conducteur venait de la choisir. | La mention disparaît du téléphone, d'Android Auto et de l'iPhone. | 313 | `VoltTripRepairTest`, `VoltCarPreparationTest` | L'écran iPhone n'a pas été vu. | À fusionner |
| 6 | La recharge et le séjour à destination n'étaient demandés que si la réponse changeait l'aller. Sinon ils restaient dans « Détails ». | Voir « Questions à destination » plus bas. | 313 | `DestinationChargeTest`, `TripQuestionsTest`, `VoltTripQuestionsTest` | Les 40 km comptés sur place sont un choix, pas une mesure. | À fusionner |
| 7 | La fiche d'une borne prévue était longue et disparaissait au passage du jour à la nuit. | Elle s'ouvre sur l'essentiel, le reste est sous « Plus de détails », et elle reste ouverte. | 313, 314 | `VoltStopSheetTest` | Vue seulement en images dessinées sur ordinateur. | À fusionner |

## Fonctions terminées

| Fonction | PR | Ce qui change | Pas prouvé | État |
|---|---|---|---|---|
| Pauses repas | 294 | Heures et enseigne préférée réglables. Pause proposée aussi sans recharge et pour une voiture thermique. | L'ajout réel de l'arrêt au trajet n'est couvert par aucun test. Les lieux connus sont proches des bornes rapides. | À fusionner |
| Recherche en ligne | 285 | Le serveur et le téléphone cherchent en parallèle. | **Verrouillée** : sans réponse du relais VoltNav, l'application cherche comme en 6.1. Jamais mesurée sur un téléphone ni sur un réseau lent. | À fusionner |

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
- Commits `1f42455b` et `7c289969` : la branche 6.1.1 passe les mêmes contrôles que la 6.1.

## Ce qui n'a pas changé

- **Sortie manquée** : le nouvel itinéraire se calcule en quelques secondes, mais l'application met longtemps à constater
  que la voiture a quitté la route quand la bretelle longe l'autoroute. Cette limite vient du moteur d'Organic Maps et
  existait avant la 6.1.
- Les cartes et la voix sont les mêmes.
