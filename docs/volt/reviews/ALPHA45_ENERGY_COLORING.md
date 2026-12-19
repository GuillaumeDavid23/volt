# Alpha 4.5 — Coloration énergétique du tracé (expérimental)

Décision de Guillaume : principe validé, trafic prioritaire, fonction expérimentale isolée et **éteinte par défaut**, sans modification des règles énergétiques, reportée si elle fragilise le moteur graphique. Fondée sur les réserves configurées et l'incertitude réelle du modèle ; jamais de données fictives ou interpolées.

Statut : **implémentée, éteinte par défaut, non essayée sur téléphone, en voiture ni sur Android Auto.** Architecture : [ARCHITECTURE.md](../ARCHITECTURE.md#coloration-énergétique-du-tracé-expérimental-alpha-45).

## Ce qui est affiché

| Classe | Règle (en points de batterie) | Couleur |
| --- | --- | --- |
| CONFORTABLE | niveau prévu − écart ≥ réserve | couleur normale de l'itinéraire (`Route`) |
| PROCHE_RESERVE | la bande [niveau − écart, niveau + écart] contient la réserve | ambre `RouteEnergyNearReserve` (#F59E0B jour, #FBBF24 nuit) |
| SOUS_RESERVE | niveau prévu + écart < réserve | rouge `RouteEnergyBelowReserve` (#DC2626 jour, #F87171 nuit) |

- Niveau prévu et écart : ceux de la vérification `PlanCheck` du trajet affiché (même modèle `energy-2.0`, mêmes tronçons d'environ 1 km, mêmes `segmentKwh` / `planningMarginKwh`) ; le niveau en fin d'étape est exactement l'arrivée de la vérification (test `theEndLevelIsTheRouteChecksOwnArrival`).
- Réserve : celle que le conducteur a configurée (`stationMinSocPercent` sur une étape qui finit à une borne, `arrivalMinSocPercent` sur la dernière), jamais les marges relevées par le planificateur. Aucun nouveau seuil.
- Un tronçon prend la classe du niveau à sa fin (le point le plus bas d'un tronçon qui consomme) : jamais plus optimiste que le modèle.
- Après chaque recharge planifiée, l'étape suivante repart du niveau visé par le plan existant (`Leg.chargeTo`).
- Pas de coloration (tracé normal) : réglage éteint, ancien modèle sans écart (`energy-1`), pas de vérification prête, batterie pleine simulée (« simuler un départ plein »), vérification faite sur un autre itinéraire, nouvel itinéraire (recalcul, alternative choisie) tant que la préparation ne l'a pas vérifié, **ou le moindre tronçon avec une donnée de trafic** sur l'itinéraire actif.

## Rendu

Mécanisme existant `SubrouteStyleType::Multiple` (`SubrouteStyle::m_startIndex/m_endIndex`, utilisé par le transport en commun) appliqué au seul itinéraire voiture actif. Aucun shader, aucun changement Vulkan/GL, aucune nouvelle donnée envoyée au GPU.

Points vérifiés dans le code :
- **Trafic** : les couleurs de trafic restent par tronçon (`m_traffic[i]`, indices globaux) et la coloration énergie n'est posée que si aucun tronçon n'a de trafic ; avec trafic, le tracé est exactement celui d'avant.
- **Partie parcourue** : chaque morceau a son `m_distanceOffset` (longueur du tracé jusqu'à son début), déjà retiré de la distance parcourue par `RouteRenderer` (chemin du transport en commun).
- **Flèches de manœuvre** : géométrie à part, calculée sur la polyligne entière (`RouteBuilder::BuildArrows`), indépendante des styles.
- **Tronçons « fake »** (raccords hors route en tête et en queue) : leurs bornes sont des distances le long de tout le sous-itinéraire, alors que les longueurs d'un morceau partent de 0. Sans correction, le début de chaque morceau aurait pris la couleur grise des raccords. Correction dans `route_renderer.cpp` : bornes décalées de `m_distanceOffset` pour les itinéraires voiture (0 en style unique : rendu inchangé ; transport en commun non touché).

## Vérifications

- `EnergyColoringTest` (libs/ev, 9 tests JVM), `volt_energy_route_style_tests` (map_tests, 4 tests), `drape_frontend_tests` hors GPU, tests `map_tests` itinéraires/transport : OK.
- Bureau (Qt, Somme, Flixecourt → Amiens), bandes **forcées** par le patch d'étude (non commité, valeurs arbitraires 0-10 km / 10-20 km / > 20 km, sans lien avec une prévision) : coloration bleu → ambre → rouge, jour et nuit, sans gris parasite au début des morceaux.
- **Réglage éteint = rendu identique** : capture du même itinéraire avec le binaire de la tête d'intégration (415d05b7) et avec ce binaire sans bandes : identiques au pixel près (`ImageChops.difference(...).getbbox() == None`).
- Non vérifié visuellement : la partie parcourue et les flèches en mode guidage (le harnais de capture n'a pas accroché le suivi) ; vérifié seulement par lecture du code ci-dessus.

## Limites et risques

- Prévision au départ : pendant le trajet, les couleurs restent celles de la vérification (la partie parcourue est masquée) ; elles changent quand la préparation revérifie (nouvel itinéraire, nouveau plan).
- L'incertitude affichée est celle du modèle énergétique (écart prudent `planningMarginKwh`, comme pour les arrivées prudentes) ; l'incertitude du niveau de départ (estimation SoC) n'y est pas ajoutée, faute de règle existante pour les combiner.
- « Trafic » = données de vitesse sur le tracé (`SpeedGroup` des tronçons) ; les événements du bandeau trafic Volt (`TrafficCenter`) ne colorent pas le tracé et ne coupent pas la coloration énergie.
- Chaque changement de bandes ré-insère le tracé (même chemin que la reprise du moteur graphique) ; au plus une fois par vérification de la préparation.
- Android Auto dessine le même tracé : la coloration y apparaîtrait aussi une fois activée ; non essayé.
