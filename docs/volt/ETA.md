# Durée des trajets (heure d'arrivée)

## Ce que le moteur compte
Le moteur d'Organic Maps calcule la durée d'un tronçon par sa longueur et une vitesse. Cette vitesse vaut la limite multipliée par un coefficient par type de route (`libs/routing_common/car_model_coefs.hpp`). Sur autoroute, le coefficient vaut 0,93 : 121 km/h sur une autoroute à 130, 102 km/h sur une autoroute à 110.

Le temps aux carrefours et aux ronds-points n'est pas compté dans la durée (celui des gares de péage l'est depuis la 6.2, voir plus bas). Les pénalités de virage ne servent qu'au choix de la route (`Purpose::Weight`).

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

## Correction 6.2 : gares de péage
Source : traces GPS publiques et horodatées, sans aucune donnée de VoltNav. Ce sont les traces d'OpenStreetMap déposées comme « traçables » (API `trackpoints`) et les séquences photo de Panoramax. Seul un chiffre agrégé en est tiré : ni trace, ni nom, ni position individuelle n'entre dans le dépôt.

Méthode (outil d'étude hors dépôt) :
- Pour chaque passage d'une trace à moins de 20 m d'une gare (`barrier=toll_booth`, guichets à moins de 300 m regroupés), on mesure le temps mis entre 300 m avant et 300 m après la gare.
- On compare ce temps au même chemin parcouru à la vitesse de la trace elle-même sur les 300 m qui précèdent et les 300 m qui suivent.
- Ne restent que des voitures : au moins 40 km/h de chaque côté, et pas plus de 180 km/h (erreur GPS).
- Le moteur est mesuré de la même façon, sur les gares de ses propres routes, avec les durées du banc (`--geojson_dir`).

| | Passages | Gares | Temps perdu, médiane | Quartiles |
|---|---|---|---|---|
| Traces mesurées | 57 | 10 (Somme, Pas-de-Calais, Nord) | 30,5 s | 23 à 46 s |
| dont gares en pleine voie (plus de 80 km/h des deux côtés) | 32 | | 28 s | 23 à 37 s |
| dont gares de sortie ou d'entrée | 25 | | 41 s | |
| Moteur, sur les gares de 5 trajets du banc | 10 | | 5 s | |

Règle (`volt::TollPlazaPassages`, `volt::kTollPlazaS`) : on ajoute 25 s, soit l'écart des médianes, à chaque entrée et à chaque sortie des routes à péage. Une interruption de moins de 1 km de l'étiquette « péage » ne compte pas comme une sortie, ni le départ ou l'arrivée sur une route à péage. Sur 5 trajets à péage du banc, ce compte vaut 2 par trajet, autant que les gares d'OpenStreetMap sur les mêmes routes.

C'est le même mécanisme que pour les autoroutes : la durée seule change, ni le choix de la route ni la vitesse vue par le modèle d'énergie. Effet : environ 50 s de plus sur un trajet à péage.

Limites :
- Une gare en pleine voie, à l'intérieur d'une section à péage (système ouvert), n'est pas comptée.
- Une entrée sans gare (section ouverte qui commence à un échangeur) l'est.
- Les traces mêlent télépéage, carte et ticket, sans heure de pointe identifiable.

Contrôle sur les mêmes lieux : à 4 gares de péage situées sur les routes du banc, on compare le temps des traces au temps du moteur sur le même kilomètre et deux cents mètres (300 m avant et après la gare, plus la zone d'approche de chaque côté). Sur 25 passages, les traces sont plus lentes de 24,9 s en médiane, ce qui confirme les 25 s.

## Ronds-points, feux, traversées de communes : rien à ajouter (6.2)
Même source et même contrôle : temps des traces contre temps du moteur sur les mêmes 1 200 m, autour de points des routes du banc (cartes 261226, Somme, Pas-de-Calais, Haute-Normandie).

| Lieu | Passages | Lieux | Traces moins moteur, médiane | Quartiles |
|---|---|---|---|---|
| Rond-point | 287 | 111 | +2,2 s | −7,9 à +11,2 s |
| Feux | 37 | 21 | 0,0 s | −8,7 à +8,4 s |
| Traversée de village (sans carrefour à moins de 350 m) | 18 | 3 | −8,6 s | −12,9 à −3,9 s |
| Témoin : route principale sans carrefour à moins de 700 m | 327 | 63 | −3,3 s | −5,1 à +2,3 s |

Lecture :
- Le moteur ne compte aucun freinage avant un rond-point ni aucune attente à un feu. Mais il roule moins vite que les voitures réelles entre les carrefours : 8 % plus lent sur les tronçons témoins, ce que confirment aussi les vitesses de nuit des stations de l'État. Les deux écarts se compensent à quelques secondes près, en moyenne sur un carrefour.
- Ajouter du temps aux ronds-points ou aux feux rendrait donc l'heure d'arrivée trop pessimiste. Il faudrait d'abord accélérer les routes entre les carrefours, ce qui toucherait aussi le profil de vitesse lu par le modèle d'énergie. Ce n'est pas fait.
- Les feux et les villages ne sont pas prouvés : les échantillons sont petits. De plus, les traces dont l'enregistreur s'arrête plus de 12 s sont écartées, ce qui peut retirer des attentes au rouge.

## Reste à mesurer sur de vrais trajets
- Les feux et les traversées de villages, avec plus de passages.
- L'écart restant sur les longs trajets d'autoroute. L'objectif est une erreur médiane sous 5 % sur des trajets réels.

Les trajets réels sont rejoués en privé. Le dépôt ne contient ni lieu, ni date, ni heure d'un vrai trajet.
