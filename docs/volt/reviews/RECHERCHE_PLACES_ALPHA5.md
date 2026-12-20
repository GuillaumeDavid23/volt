# Recherche : packs Places FR-80/62 dans la barre unique (Alpha 5, 20/12/2026)

Banc natif `volt_search_bench` (bureau), cartes Organic Maps 261110 (Somme, Pas-de-Calais, Nord, World),
packs Places du 20/12 (`places-FR-80` 16 938 lieux, `places-FR-62` 39 709, schéma 2) + pack BAN 80/62.
`m_needAddress = true` comme l'application. Corpus du fil Places (`tools/volt/places/bench/`, `alt:` = autres
réponses justes) et corpus historique `tools/volt/search_bench/scenarios.tsv` (83). Niveau : **banc natif sur
cartes réelles**, pas le téléphone.

| Corpus | Cartes seules : 1er / top 5 / trouvé | Cartes + packs : 1er / top 5 / trouvé | Mieux / moins bien |
|---|---|---|---|
| Lieux OSM (312) | 73 % / 86 % / 88 % | **81 % / 95 % / 97 %** | 44 / 20 |
| Manuel (25) | 64 % / 80 % / 84 % | **72 % / 92 % / 100 %** | 4 / 5 |
| Historique (83) | 86 % / 89 % / 92 % | **87 % / 90 % / 95 %** | 3 / 4 |

Médiane de temps par requête : 105-183 ms sans pack, 112-154 ms avec.

## Correctifs de fusion (première mesure : 1er rang 64 → 48 % sur le manuel, 86 → 76 % sur l'historique)

- Lecture du schéma 2 (sur-ensemble du 1) ; le fichier `places-osm` (même région) n'est jamais pris pour le cœur.
- Une ville nommée comme demandé reste devant les lieux des packs (« Amiens » n'est pas l'« Hôtel d'Amiens »).
- Un résultat trouvé par son type (« banque » → Crédit Agricole) vaut un lieu dont la catégorie est le mot ; la
  catégorie d'un lieu compte comme son nom, le type de la carte aussi : la distance les départage.
- Score commun aux deux côtés (`PlaceTextScore`) : les mots de la ville ne font pas le nom (« carrefour fruges »
  ne trouve plus « Fruges Carrosserie »).
- Doublon carte/pack : même nom à 250 m (au lieu de 100 m), le point d'un magasin étant son bâtiment d'un côté,
  son entrée ou son parking de l'autre.

## Reculs restants : données des packs (transmis au fil Places)

- Noms SIRENE sans l'enseigne, en tête alors que le magasin de la carte est le même : « City Amiens Saint
  Pierre », « Express Montreuil Général De Gaulle », « Market Saint-Martin-Boulogne Nord », « Contact Crécy En
  Ponthieu », « Clcam d'Hesdin », « Agence Amiens » (Société Générale).
- Établissements non ouverts au public : « AUCHAN E-commerce France, Entrepot Lesquin » (classé à Arras).
- Rapprochements flous trop larges : « Wallon Christine » pour « le callon ».

Sorties brutes : `/mnt/project-files/alpha5/places-bench/`.
