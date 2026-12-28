# Durée des trajets (heure d'arrivée)

## Ce que le moteur compte
Le moteur d'Organic Maps calcule la durée d'un tronçon par sa longueur et une vitesse. Cette vitesse vaut la limite multipliée par un coefficient par type de route (`libs/routing_common/car_model_coefs.hpp`). Sur autoroute, le coefficient vaut 0,93 : 121 km/h sur une autoroute à 130, 102 km/h sur une autoroute à 110.

Le temps aux carrefours, aux ronds-points et aux barrières de péage n'est pas compté dans la durée. Les pénalités de virage ne servent qu'au choix de la route (`Purpose::Weight`).

## Correction 6.1.1 : autoroutes aux vitesses mesurées
Source : ONISR, *Observatoire des vitesses, résultats 2024* (France métropolitaine). Les mesures sont faites par radar en bord de voie, en trafic fluide (« vitesse libre »), de jour et de nuit, sur au moins 7 jours par point. Moyenne des véhicules de tourisme, jour et nuit ensemble :

| Réseau | Limite | Vitesse mesurée | Ancien modèle |
|---|---|---|---|
| Autoroutes de liaison | 130 km/h | 114,3 km/h | 120,9 km/h |
| Autoroutes de dégagement | 110 km/h | 99,2 km/h | 102,3 km/h |

Règle (`libs/routing/volt_eta.*`) : un tronçon d'autoroute dont la limite est 130 ou 110 km/h n'est jamais compté plus vite que la vitesse mesurée pour cette limite. Un tronçon déjà plus lent garde sa durée (bretelle, trafic, limite conditionnelle). Les autres routes ne changent pas.

Ce n'est pas un coefficient global. Sur les autres réseaux, l'Observatoire mesure des vitesses égales ou supérieures à celles du modèle : 2x2 voies à 110 km/h, 103,1 km/h mesurés contre 99 dans le modèle ; routes à 80 km/h, 77,4 km/h contre 68. Mais il mesure en section courante. Le modèle de ces routes compte implicitement les villages et les carrefours, et les durées concordent avec les références (OSRM, Valhalla) à ± 10 %. Elles restent donc telles quelles.

### Ce qui ne change pas
- **Le choix de l'itinéraire.** La correction s'applique après la construction de la route (`IndexRouter::RedressRoute`), et les poids du moteur ne changent pas. Une seule exception : les règles qui comparent les durées de deux propositions (péage à garder s'il fait gagner 5 min et 5 %, `ChooseRoutes`, `TollChoice`) voient les nouvelles durées.
- **La vitesse de croisière lue par le modèle d'énergie.** Chaque tronçon garde le temps ajouté (`RouteSegment::GetVoltEtaExtraSec`), et `GetRouteEnergyProfile` le retire. Le calcul de la batterie voit donc la même vitesse qu'avant.

## Reste à mesurer sur de vrais trajets
- Le temps perdu aux barrières de péage, aux ronds-points et aux feux. Aucune valeur n'est ajoutée sans mesure.
- L'écart restant sur les longs trajets d'autoroute. L'objectif est une erreur médiane sous 5 % sur des trajets réels.

Les trajets réels sont rejoués en privé. Le dépôt ne contient ni lieu, ni date, ni heure d'un vrai trajet.
