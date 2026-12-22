# Corpus permanent des trajets réels

Rejoué par `EnergyCorpusTest` à chaque passage des tests. **Aucune position, aucune date, aucun nom** : le dépôt est public. Un trajet n'est jamais retiré parce qu'il gêne.

- `index.csv` : un trajet par ligne, avec son véhicule (profil, jamais la personne) et l'énergie d'un point de batterie utilisée par le modèle.
- `trip-*.csv` : secondes depuis le départ, énergie que le modèle prévoit encore, niveau lu sur la voiture, énergie comptée par tension × courant, nouvel itinéraire (0/1), arrivée affichée à l'époque.
- `reference.csv` : les quatre mesures de chaque trajet, pour le niveau tel que lu (`fine`), arrondi au point (`whole`) et arrondi avec compteur d'énergie (`whole+meter`). Les deux dernières imitent la jauge d'autres voitures : ce ne sont pas des trajets d'autres voitures.

| Mesure | Sens |
|---|---|
| `initial` | première arrivée affichée moins l'arrivée réelle (positif : trop optimiste) |
| `in_trip` | écart moyen à l'arrivée réelle pendant le trajet |
| `instability` | allers-retours de l'arrivée affichée |
| `detection` | part d'une surconsommation réelle de 25 % déjà visible à mi-parcours (0,5 : ce qui est déjà brûlé) |

**Aucun trajet de testeur ici, ni ailleurs dans le dépôt** : leur accord couvre une analyse par l'équipe pendant 30 jours, pas une publication, et un fichier publié ne peut plus être effacé. `tools/volt/telemetry/energy_corpus.py` prépare un tel trajet pour un rejeu privé, dans une copie de travail jamais envoyée : une ligne dans `index.csv`, les lignes de référence imprimées par le test, puis tout est supprimé au bout de 30 jours, ou dès que le testeur efface ses données. Le trajet doit être mesuré de bout en bout.
