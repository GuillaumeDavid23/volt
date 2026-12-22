# Corpus public de non-régression

Rejoué par `EnergyCorpusTest` à chaque passage des tests. Cinq trajets de la voiture de Guillaume, **portés sur une route inventée**, la même pour tous (`tools/volt/telemetry/public_trip.py`). On garde ce qui met le moteur à l'épreuve : l'écart entre la voiture et le modèle, le retard de la jauge, un changement d'itinéraire. On ne garde ni lieu, ni date, ni la suite réelle des dépenses d'énergie, qui permettrait de vérifier une route que l'on soupçonne. Durée, énergie et niveau de départ sont arrondis.

Les trajets réels, au détail près, sont rejoués à part par [`tools/volt/energy_bench`](../../../../../../../tools/volt/energy_bench/README.md), hors du dépôt.

- `index.csv` : un trajet par ligne, avec son véhicule (profil, jamais la personne) et l'énergie d'un point de batterie utilisée par le modèle.
- `trip-*.csv` : secondes depuis le départ, énergie que le modèle prévoit encore, niveau de la batterie, énergie comptée, nouvel itinéraire (0/1), arrivée affichée avant l'Alpha 6.
- `reference.csv` : les quatre mesures de chaque trajet, pour le niveau tel que lu (`fine`), arrondi au point (`whole`) et arrondi avec compteur d'énergie (`whole+meter`). Les deux dernières imitent la jauge d'autres voitures : ce ne sont pas des trajets d'autres voitures.

| Mesure | Sens |
|---|---|
| `initial` | première arrivée affichée moins l'arrivée réelle (positif : trop optimiste) |
| `in_trip` | écart moyen à l'arrivée réelle pendant le trajet |
| `instability` | allers-retours de l'arrivée affichée |
| `detection` | part d'une surconsommation réelle de 25 % déjà visible à mi-parcours (0,5 : ce qui est déjà brûlé) |

**Aucun trajet de testeur ici, sous aucune forme** : leur accord ne couvre pas une publication, et un fichier publié ne peut plus être effacé.
