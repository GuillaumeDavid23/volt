# Gabarit du véhicule : restrictions (expérimental)

## État Alpha 2

- Les cartes Organic Maps utilisées par VoltNav ne contiennent **aucune** restriction `maxheight`, `maxwidth`, `maxlength`, `maxweight` ni `hgv`/remorque (vérifié dans `generator/road_access_generator.cpp` et les mwm 261110, §13 de ROUTING_ENGINE_REVIEW.md).
- L'app enregistre le gabarit saisi (Réglages > Navigation > Gabarit du véhicule) dans `volt_vehicle_size.json` du répertoire inscriptible (`{"version":1,"heightCm":280,"widthCm":210,"lengthCm":600,"weightKg":3500,"trailer":false}`, champ absent = inconnu, `VehicleSizeFile`) et affiche, une fois par nouvelle destination et seulement si un gabarit est saisi, « Gabarit : pas de données ». Rien n'est promis, l'itinéraire n'est pas modifié.
- Avertissement affiché seulement avec le moteur d'itinéraires expérimental allumé.
- Le contrôle (`fr.hexoria.volt.ev.routing.VehicleSizeCheck`) distingue trois cas : `NoData` (aucune donnée sur le trajet, toujours le cas aujourd'hui), `NoKnownConflict` (données présentes, aucune limite connue sous le véhicule ; des restrictions non cartographiées peuvent exister), `Conflicts` (limite connue dépassée). Une valeur inconnue, côté véhicule ou côté carte, n'est jamais un conflit ni une autorisation.

## Schéma des valeurs (commun avec le fil Cartes, section mwm `vehicle_restrictions`)

Une restriction par segment routier, entiers, valeurs absentes = inconnues :

| Champ | Unité | Source OSM |
| --- | --- | --- |
| `maxHeightCm` | cm | `maxheight`, `maxheight:physical` |
| `maxWidthCm` | cm | `maxwidth`, `maxwidth:physical` |
| `maxLengthCm` | cm | `maxlength` |
| `maxWeightKg` | kg | `maxweight`, `maxweightrating` |
| `noTrailer` | booléen | `trailer=no` |

- Clé : `(featureId, segmentIdx)` dans la mwm ; côté route, ramené à une distance depuis le départ (`SizeRestriction.distanceM`).
- Section absente ou version inconnue = « pas de données » pour les segments de cette mwm, jamais « autorisé ». La couverture du trajet (`covered`) n'est vraie que si toutes les mwm traversées portent la section.
- Valeurs OSM non numériques (`default`, `none`, `below_default`) : inconnues. Conversion des pieds/pouces et des tonnes au moment de la génération.
- Licence : données OSM sous ODbL, à attribuer comme les cartes.

## Reporté après l'Alpha 2

Génération de la section par le fil Cartes, lecture C++ le long de la route et appariement partagé avec le trafic, avertissement par point sur la route, évitement via les zones E1 (étapes G2 à G4 du §13).
