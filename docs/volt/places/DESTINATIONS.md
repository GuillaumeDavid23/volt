# VoltNav Places : qualité des destinations automobiles (part Places de l'étude Maps + Places)

Étude lancée par Guillaume le 21/12/2026. Cadrage commun : `docs/volt/reviews/DESTINATIONS_AUTO_ETUDE.md` (branche du fil
Maps). Rien n'est activé par défaut sans mesure sur le corpus 6 préenregistré. Les corpus gelés ne sont pas modifiés.

## 1. Partage des rôles

| Sujet | Places | Maps |
|---|---|---|
| Coordonnées aberrantes | détection générique, score de confiance (entrées par lieu) | vérification orthophoto et arrivée |
| Accès multiples | schéma `access` (PACK_FORMAT.md), couche selon la provenance | calcul des accès, choix selon l'itinéraire |
| Aires d'autoroute | modèle, doublons, `physical_group` (MOTORWAY_AREAS.md) | sens et accès par le graphe routier |
| Corpus 6 | base de tirage hors 80/62 (10 départements générés) | PREREG, tirage, étiquetage |

## 2. Entrées du score de confiance

`bench/confidence_inputs.py` → `/mnt/project-files/places/destinations/confidence_q3g_80_62.tsv`, un lieu par
ligne : sources, nombre de sources géolocalisées, écart max entre leurs positions, précision du pin, contrôles OSM
(`pin_check`, `pin_on_road`), conditions d'accès des stations IRVE liées. Sur q3g 80/62 (59 224 lieux) : 74 % des
lieux n'ont qu'une source géolocalisée ; quand il y en a plusieurs, écart médian 15 m, p90 83 m, 90 lieux > 200 m.

## 3. Détection des coordonnées aberrantes (candidate, non activée)

Jeu de développement : les 300 sites des corpus d'accès 1 à 5 du fil Maps, dont 40 jugés faux (pin faux,
non identifié, pas un lieu client). Signal mesuré par indice (faux / justes / part de tous les lieux 80/62) :

| Indice | Faux (40) | Justes (256) | Tous |
|---|---|---|---|
| station carburant sans entrée du fichier carburants à moins de 300 m | 12 | 8 | 0,4 % |
| pin en plein champ, bois ou eau (`pin_check = open_land`) | 6 | 1 | 1,3 % |
| pin au centre de la commune | 2 | 0 | 0,5 % |
| nom de société (SAS, SARL, marketing, raffinage, direction, bureaux, entrepôt…) | 2 | 7 | 0,6 % |
| une seule source géolocalisée | 36 | 159 | 74 % (trop large) |
| écart entre sources > 150 m | 1 | 7 | 0,8 % (peu utile) |

Règle combinée (l'un des trois premiers indices, ou nom de société avec une seule source) : **17 faux sur 40
signalés (43 %), 10 justes sur 256 signalés à tort (4 %), 2,4 % de tous les lieux**. Signaler veut dire « position à
vérifier » (niveau de confiance abaissé, pas de suppression). Réglée sur le jeu de développement : ces chiffres sont
optimistes ; la mesure qui compte se fera sur le corpus 6. Les faux restants (pin sur une maison, une seule source
Overture) ne se voient pas sans image ni contour de bâtiment : c'est la limite des données, pas une règle à ajouter.
Script : `bench/pin_anomalies.py`.

**Mesure préenregistrée sur le corpus 6 de Maps (21/12, règle figée à 9f19ce8a, une seule mesure)** : 120 sites
évaluables (19 départements), 32 jugés faux ou non identifiés. Signalés : **9 faux sur 32 (28 %)**, 5 justes sur 88
(5,7 %). Résultat nettement en dessous du jeu de développement (43 % / 4 %), comme attendu d'une règle réglée sur
celui-ci. Les faux manqués sont surtout des lieux connus de SIRENE seule dans des catégories de grand format
(hypermarché, ameublement, centre commercial : grossistes, sièges, enseignes absentes) et des pins Overture sur
un bâtiment sans commerce. Le corpus 6 devient jeu de développement ; toute nouvelle règle se mesurera sur un
corpus 7 préenregistré. Rien n'est activé.
