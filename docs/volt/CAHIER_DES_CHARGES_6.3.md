# VoltNav : cahier des charges 6.3

Dernière mise à jour : 30/12/2026. Demande de Guillaume du 29/12/2026 : planification intelligente et optimisation globale des trajets.

**La 6.3 n'est pas livrée. Rien n'a été vu sur un téléphone, en voiture ou sur Android Auto.** Les preuves sont des essais automatiques sur ordinateur, des trajets entiers simulés sur émulateur, des trajets calculés par le vrai moteur et des images des écrans dessinées sans téléphone.

## 1. Où lire le code

| Quoi | Branche | Départ |
|---|---|---|
| Intégration 6.3 | `claude/voltnav-63-intelligence` | 6.2 figée, `36d887f2c` |
| Planificateur | `claude/voltnav-63-planificateur` | Intégration 6.3 |

La 6.2 continue sa stabilisation de son côté. Ses branches ne sont jamais modifiées par la 6.3. Une fois la 6.2 figée et validée, elle est fusionnée dans la 6.3, jamais l'inverse. Aucune fusion vers `main`, aucune publication, aucun serveur touché.

## 2. Demandes

« Ordinateur » : essai automatique ou banc. « Image » : écran réel dessiné sans téléphone, avec des chiffres d'exemple.

| Demande | État | Preuve la plus forte | Ce qui manque |
|---|---|---|---|
| Comparer les itinéraires sur durée, coût, distance, arrêts, arrivée, routes | Fait | Émulateur | Téléphone |
| Doublons et routes inutiles retirés, jamais trois itinéraires inventés | Fait | Ordinateur | |
| Rapide, Intelligent, Économique, Confort | Fait | Ordinateur | Retour d'usage de Guillaume sur les réglages |
| Sans péage, vraie contrainte | Fait, avec le réglage existant | Ordinateur | |
| Limites : temps, péages, coût, recharges, petites routes | Fait | Ordinateur, image | |
| Limites : arrivée minimale, pause après un temps de conduite, zones à éviter | Réglages existants de la 6.2, pas répétés dans la nouvelle feuille | | Les rassembler |
| Phrases de gain compréhensibles | Fait | Ordinateur, image | |
| Stratégies de recharge | Fait | Émulateur (cartes d'un trajet avec recharge) | Téléphone |
| Prochaine aire d'autoroute sur un long trajet, avec ce qu'on y trouve ([MOTORWAY_AREAS.md](MOTORWAY_AREAS.md)) | Fait à l'écran du téléphone et à la voix | Ordinateur, émulateur | Téléphone, Android Auto, voiture |
| Prises de la voiture, type de recharge voulu, fast-foods et magasins préférés | Fait | Ordinateur, émulateur (type de recharge) | Enseignes et prises sur émulateur, téléphone |
| Coût détaillé, énergie consommée et dépense en route distinctes | Fait | Ordinateur, image | La valeur de l'énergie restante est calculée, pas affichée |
| Essence, diesel, hybrides | Fait | Ordinateur | Téléphone |
| Simulation 110 et 120 km/h | Fait | Ordinateur | Mesure réelle |
| Partir maintenant, à une heure choisie, arriver avant une heure | Fait | Ordinateur, image | Téléphone |
| Comparer plusieurs heures de départ | Fait : 1, 2, 4 et 8 h plus tard, dans « Détails » | Ordinateur | Téléphone |
| Écran de préparation : cartes, geste latéral, détails, jour, nuit, petit écran, grandes lettres | Fait | Émulateur (cartes, détails, préférences), image pour le reste | Fluidité et geste sur téléphone |
| Choisir un itinéraire sur la carte | Repris de la 6.2, avec la lettre et la durée de chaque carte | Ordinateur | Émulateur, téléphone |
| Android Auto : au plus trois itinéraires, même choix que le téléphone | Fait | Ordinateur | Émulateur Android Auto, DHU, voiture |
| Recommandations en roulant : silence, durée, refus mémorisés | Fait pour « recharge inutile » et pour un autre itinéraire plus rapide ou moins cher | Ordinateur | Émulateur, téléphone. L'autre itinéraire demande les ralentissements mesurés, éteints par défaut, et un trajet sans arrêt restant |
| Interrupteur vers la préparation de la 6.2 | Fait | Ordinateur | |
| Version installée à côté de la 6.2 | Voir [VALIDATION_6.3.md](VALIDATION_6.3.md) | | Installation sur téléphone |

## 3. Limites connues

- Au-delà de 700 km à vol d'oiseau, aucun itinéraire de rechange n'est cherché.
- La recherche sans péage d'un long trajet arrive bien après le premier itinéraire, qui reste utilisable pendant ce temps. Mesures : [BENCHMARK_PLANIFICATEUR.md](BENCHMARK_PLANIFICATEUR.md).
- Sans consommation ou sans prix, aucun total n'est donné et aucun trajet n'est dit « le moins cher ».
- Le trafic reste éteint par défaut : les durées sont celles sans bouchon, et aucun autre itinéraire n'est proposé en roulant.
- Le coût du retour, l'usure et le stationnement ne sont pas comptés.

## 4. Pour contre-expertise

Points à regarder d'abord : `TripAdvisor` (protections et classement), `TripMoney` (rien de compté deux fois), `VoltPreferredRoute.toShow` (le choix du conducteur l'emporte toujours), `VoltTripPrep.usePlan` (changement de stratégie de recharge).
