# VoltNav Places : mesures et estimations

Chaque chiffre est marqué **mesuré** (sortie d'un outil sur les données réelles du 20/12/2026, reproductible avec
les commandes indiquées) ou **estimé** (calcul à partir de mesures, avec l'hypothèse écrite). Machine : conteneur
cloud partagé 4 vCPU Xeon 2,1 GHz, 15 Go ; les latences y varient de ±30 % d'une exécution à l'autre.
Rien n'a été mesuré sur téléphone.

## 1. Génération du pilote 80/62 (mesuré)

Commande : `python3 -m voltplaces.build --work W --out O --zones FR-80,FR-62 --day 2026-12-20
--source-date 2026-12-16 --osm W/osm.pkl` puis `bench/pack_stats.py O`.

| Étape | Valeur |
|---|---|
| Observations dans les communes 80/62 | Overture 91 690, SIRENE 156 845 (avant filtres, dont 40 936 fermés), carburants 973 |
| Lieux publiés (cœur) | **56 647** (FR-80 16 938, FR-62 39 709) |
| Sources fusionnées par lieu publié | 1,29 en moyenne (72 802 références pour 56 647 lieux) |
| Provenance FR-80 | Overture seul 40,5 %, SIRENE seul 34,0 %, Overture + SIRENE 24,9 %, carburants 0,7 % |
| Confirmés par un registre officiel (flag 2) | 56 % (80), 59 % (62) |
| « Fermeture possible » (sources contradictoires) | 3,7 % (80), 3,2 % (62) |
| Téléphone / site web | 56 % / 38 % (80) ; 53 % / 36 % (62) |
| Horaires | 0,3 % dans le cœur (carburants seulement) ; **11,6 % (80) et 9,0 % (62)** avec la couche OSM |
| Lieux à moins de 400 m d'une station IRVE | 10 351 (80), 21 449 (62) |
| Couche OSM (ODbL) | 6 513 + 15 795 lieux OSM seuls (64 % sans nom : surtout des parkings) ; 10 822 lieux OSM rattachés au cœur |
| Accès voiture | 99,5 % des lieux du cœur ont au moins un candidat ; 78 % (80) et 83 % (62) un candidat de confiance ≥ 0,6 (entrée ou bord de parking) |
| Durée totale | 432 s (rapprochement 251 s, accès voiture ~3 min) ; 1re version 1 160 s avant mise en cache |
| Mémoire de la génération | ~1,3 Go (RSS observé) |
| Stabilité des ids | 2e génération sur les mêmes sources : 56 647 / 56 647 ids identiques avec les mêmes sources |

Tailles (mesuré) :

| Fichier | Brut | gzip -9 |
|---|---|---|
| places-FR-80 | 16,3 Mo | 6,0 Mo |
| places-FR-62 | 37,7 Mo | 13,9 Mo |
| places-osm-FR-80 | 12,4 Mo | 3,5 Mo |
| places-osm-FR-62 | 29,7 Mo | 8,3 Mo |

Répartition de FR-62 (avant réduction de l'index de catégories) : table `place` 24 %, index plein texte 20 %,
trigrammes 6 %, `source` + `ref` + index 17 %, `attr` 5 %, R-tree 4 %, `charger_link` 7 %.

## 2. Recherche (mesuré, moteur Python de référence)

Commande : `bench/run_bench.py O CORPUS [--core-only]`. Deux corpus :

- `corpus_manual.tsv` : **25 scénarios écrits à la main** (Lidl Hesdin, Quick Abbeville, McDo, BK, Intermarché
  Hesdin à Marconnelle, fautes « lidel », « carefour », « intermarcher », catégories, frontière 80/62).
  Position attendue lue dans OSM, donc indépendante du cœur.
- `corpus_osm.tsv` : 312 requêtes tirées d'OSM dans 20 villes (enseigne, surnom, indépendant, faute,
  catégorie). Biaisé en faveur de la couche OSM quand elle est chargée : le chiffre honnête est « cœur seul ».

| Corpus | Packs | Top 1 | Top 5 | p50 | p95 | p99 | RSS |
|---|---|---|---|---|---|---|---|
| manuel (25) | cœur seul | 76 % | **96 %** | 14 ms | 51 ms | 74 ms | 27 Mo |
| manuel (25) | cœur + OSM | 76 % | 96 % | 30 ms | 97 ms | 140 ms | 33 Mo |
| OSM (312) | cœur seul | 76,6 % | 84,3 % | 26 ms | 120 ms | 219 ms | 53 Mo |
| OSM (312) | cœur + OSM | 79,2 % | 88,8 % | 52 ms | 239 ms | 425 ms | 67 Mo |

Ce qui reste faux dans le corpus manuel : « mcdo abbeville » (2e : un 2e McDonald's d'Overture à 1,5 km du pin
OSM, existence non vérifiée), « auchan arras » (un établissement SIRENE « AUCHAN E-commerce France » passe
devant), « intermarche doullens » (un doublon Foursquare périmé à 940 m passe devant, non fusionné exprès :
on ne fusionne pas deux magasins sur la seule base de la marque), « supermarche » depuis Boufflers (une
épicerie au nom de son exploitant en tête).

**Objectif p95 < 100 ms local** : atteint pour le corpus manuel cœur seul, pas pour les fautes de frappe
(recherche trigrammes : 200-500 ms en Python). Le moteur du téléphone est le C++ natif (`libs/search/volt`),
dont la mesure est à faire par le fil Application avec le même corpus. Comparaison avec la recherche Organic Maps
actuelle : idem, banc natif `volt_search_bench` du fil Application (le corpus a les mêmes colonnes que
`tools/volt/search_bench/scenarios.tsv`).

## 3. France (estimé)

Facteurs d'échelle 80/62 → France, mesurés sur les sources :

| Mesure | 80 + 62 | France | Facteur |
|---|---|---|---|
| Overture Places 2026-12-16.0 (pays FR) | 91 690 (dans les communes) | 4 456 557 | 48,6 |
| SIRENE actifs diffusibles avec enseigne ou dénomination usuelle | 63 238 | 2 888 734 | 45,7 |
| Population | ~2,0 M | ~68,4 M | ~34 |

Estimation avec un facteur 34-49 (hypothèse : même densité de lieux publiés par observation qu'en 80/62 ;
Paris et les métropoles ont plus de lieux par habitant, d'où la borne haute) :

| Grandeur | Estimation France |
|---|---|
| Lieux publiés (cœur) | 1,9 à 2,8 millions |
| Packs cœur | 1,8 à 2,6 Go bruts, **0,7 à 1,0 Go gzip** (≈ 0,36 Ko gzip par lieu) |
| Couche OSM | 1,4 à 2,1 Go bruts, 0,4 à 0,6 Go gzip |
| Génération | rapprochement en Python 2 h 30 à 3 h 30 sur 1 cœur (251 s × facteur, si linéaire), accès voiture 1 h 45 à 2 h 30 ; la RAM d'une génération en une fois n'est pas mesurée (1,3 Go pour 80/62) : **génération par région** (découpage naturel par département, bordures prises par un tampon de 2 km) sous 2 Go |
| Téléchargement mensuel par département moyen | ~10 Mo gzip (cœur) + 6 Mo (OSM) |

Réductions identifiées, non encore mesurées : retirer `source` (doublon de `ref` gardé pour le schéma 1),
diff entre versions (la plupart des lieux ne changent pas d'un mois à l'autre), réduire `charger_link` aux
lieux de catégories utiles pendant une recharge.

## 4. Europe (estimé)

Overture Places 2026-12-16.0, rectangle -25/34 → 45/72 (mesuré, requête du 20/12, 111 s) : 35,98 millions
d'enregistrements, dont DE 6,12 M, GB 4,82 M, FR 4,46 M, IT 4,20 M, ES 2,75 M, NL 1,39 M, PL 1,25 M,
BE 0,84 M, CH 0,76 M. UE + Royaume-Uni + Suisse + Norvège ≈ 32 M.

Hors de France, pas de SIRENE : le taux de publication sera plus proche de celui des lieux « Overture seul »
(confiance ≥ 0,5). Hypothèse : 55-70 % publiés, 0,30 Ko gzip par lieu (sans les champs SIRENE).
Estimation : **18 à 22 millions de lieux, 5 à 7 Go gzip** pour toute l'Europe, découpés par région
ISO 3166-2 comme les cartes. Les registres d'entreprises nationaux sont à étudier pays par pays
([SOURCES.md](SOURCES.md) §5).

## 5. Serveur (estimé, rien déployé)

- API : 1 processus, < 100 Mo de RSS pour 80/62 (mesuré 67 Mo en banc), lecture SQLite mmap : pour la France,
  ~2 Go de fichiers servis depuis le disque, RAM selon le cache de pages ; plafond Docker 512 Mo, 1 CPU.
- Distribution des packs : France cœur + OSM ≈ 1,1 à 1,6 Go par version ; avec 2 versions gardées
  (courante + précédente pour le retour arrière) ≈ 3 Go de disque.
- Génération France : sur le PC de Guillaume (pas sur le VPS), comme les cartes.
