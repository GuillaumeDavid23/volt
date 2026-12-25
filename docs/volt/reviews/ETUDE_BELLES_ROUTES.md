# Étude : itinéraire « belles routes » et confort de conduite (cahier 6.1, point 2.9)

Étude seulement. Rien n'est codé pour ce point dans la 6.1.

## Ce que le conducteur attend

- Une route agréable plutôt que la plus rapide : paysages (côte, forêt, vallée, vignes), peu de trafic, peu de traversées de zones commerciales, des virages sans excès.
- Un détour raisonnable et annoncé : le temps en plus est toujours affiché, jamais caché.
- Rien de dangereux ni d'interdit : pas de piste, pas de chemin non revêtu, pas de route de montagne étroite pour un camping-car.

## Ce que les cartes savent déjà

| Indice | Où | Limite |
|---|---|---|
| Classe de route (autoroute, nationale, départementale, petite route) | mwm, déjà utilisé par `volt_weighting.cpp` | ne dit rien du paysage |
| Revêtement, `track`, `service` | mwm (types `psurface`, `highway`) | déjà évités par le profil Confort |
| Traversée de ville | `minorInCity` dans `volt_weighting.cpp` | approximatif |
| Altitude et pente | sections d'altitude des mwm | une pente forte coûte de l'énergie |
| Sinuosité | calculable depuis la géométrie des segments | à mesurer, rien d'écrit |
| Forêts, eau, côte, points de vue | objets de la carte, pas liés aux routes | il faut calculer, à la génération, la part de chaque route qui longe ces zones |
| `scenic=yes` d'OpenStreetMap | non gardé dans nos mwm | rare en France ; jamais compté |

## Méthode proposée (après la 6.1)

1. Ne jamais rendre une route moins chère que son temps réel. Le moteur A* exige des facteurs d'au moins 1 (voir `volt_weighting.hpp`). On pénalise donc les routes « sans intérêt » (autoroute, voie rapide, zones commerciales) au lieu de favoriser les belles routes.
2. Ajouter, à la génération des cartes, un indice de paysage par segment : part de la longueur à moins de 200 m d'une forêt, d'un plan d'eau ou de la côte, plus la sinuosité. Il faut une nouvelle section de mwm documentée, lisible aussi sur iPhone, et une nouvelle génération des cartes.
3. Proposer une variante « Découverte » sur demande seulement, jamais par défaut, gardée seulement si elle coûte moins de 25 % de temps en plus et que le confort reste au niveau du profil Confort (pas de petites routes inutiles, pas de piste).
4. Faire juger le résultat par Guillaume sur des trajets connus avant toute mise en avant. On ne règle aucun réglage sur un seul trajet.

## Coût et risques

- La génération des cartes s'allonge et le format des mwm change : à prévoir avec une génération déjà décidée, jamais pour ce seul point.
- Un trajet plus long consomme plus d'énergie : la batterie à l'arrivée et les recharges doivent être recalculées pour cette variante, comme pour les autres.
- Le mot « belle » est subjectif : il faut des retours de testeurs avant d'en parler comme d'une fonction.

## Décision attendue

Garder ce point hors de la 6.1, avec cette étude comme livrable. La suite demande une génération des cartes et l'avis de Guillaume.
