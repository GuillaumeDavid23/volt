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
on ne fusionne pas deux magasins sur la seule base de la marque), « supermarche » depuis une petite commune (une
épicerie au nom de son exploitant en tête).

Les corpus de développement partent désormais de Saint-Riquier (`make_corpus.py`, `make_manual_corpus.py`) ;
les mesures de ce document ont été prises avec l'ancien point de départ et quatre lignes P001-P004 de
`corpus_osm.tsv` ont été retirées : elles seront refaites à la prochaine mesure.

**Objectif p95 < 100 ms local** : atteint pour le corpus manuel cœur seul, pas pour les fautes de frappe
(recherche trigrammes : 200-500 ms en Python). Le moteur du téléphone est le C++ natif (`libs/search/volt`),
dont la mesure est à faire par le fil Application avec le même corpus. Comparaison avec la recherche Organic Maps
actuelle : idem, banc natif `volt_search_bench` du fil Application (le corpus a les mêmes colonnes que
`tools/volt/search_bench/scenarios.tsv`).

## 2 bis. Deuxième itération qualité (mesuré, génération du 20/12 soir)

Packs livrés dans `/mnt/project-files/places/2026-12-20-q2/` (résultats bruts dans `bancs/`).

**Corpus indépendant** `bench/holdout_80_62.tsv` : 534 recherches tirées une fois (graine fixe) d'OSM, gelé
avant tout réglage et jamais utilisé pour régler (seuls les agrégats sont lus). Requêtes : nom exact 168, nom
avec faute 168, enseigne 96, catégorie 102 ; 80 : 258, 62 : 276 ; urbain 166, intermédiaire 184, rural 184.
Les réponses attendues viennent d'OSM : « cœur seul » sous-estime (les lieux OSM seuls n'y sont pas),
« cœur + OSM » surestime. Les deux sont donnés.

| Strate | n | Cœur seul top 1 / top 5 / trouvé | Cœur + OSM top 1 / top 5 / trouvé |
|---|---|---|---|
| **Total** | 534 | 58,2 / 67,6 / 68,2 % | **80,1 / 89,0 / 90,3 %** |
| Somme (80) | 258 | 58,9 / 69,4 / 70,2 % | 79,8 / 87,6 / 89,1 % |
| Pas-de-Calais (62) | 276 | 57,6 / 65,9 / 66,3 % | 80,4 / 90,2 / 91,3 % |
| Urbain | 166 | 59,0 / 71,1 / 72,9 % | 77,7 / 88,6 / 91,6 % |
| Intermédiaire | 184 | 62,0 / 68,5 / 68,5 % | 84,2 / 90,8 / 91,3 % |
| Rural | 184 | 53,8 / 63,6 / 63,6 % | 78,3 / 87,5 / 88,0 % |
| Sans faute | 366 | 62,8 / 72,4 / 73,2 % | 80,1 / 89,1 / 90,4 % |
| Avec faute | 168 | 48,2 / 57,1 / 57,1 % | 80,4 / 88,7 / 89,9 % |
| Alimentation / restauration | 115 | 71,3 / 82,6 / 82,6 % | 78,3 / 87,8 / 87,8 % |
| Loisirs | 62 | 14,5 / 22,6 / 24,2 % | 77,4 / 88,7 / 93,5 % |
| Hébergement | 72 | 81,9 / 88,9 / 88,9 % | 91,7 / 97,2 / 97,2 % |
| Mobilité | 84 | 39,3 / 48,8 / 50,0 % | 79,8 / 89,3 / 91,7 % |
| Services | 108 | 63,9 / 73,1 / 73,1 % | 75,9 / 84,3 / 85,2 % |
| Commerces | 93 | 63,4 / 73,1 / 74,2 % | 80,6 / 89,2 / 90,3 % |

Objectifs fixés par Guillaume : 90 % en tête, 98 % dans les 5, 99 % trouvés. **Pas atteints** : l'écart est
d'abord du rappel (10 % des lieux attendus introuvables, surtout parcs, aires, parkings et services publics
sans nom commercial) puis du classement (9 points entre top 1 et top 5). La génération précédente (avant cette
itération) donnait exactement les mêmes taux sur ce corpus (58,2 / 67,6 / 68,2 et 80,1 / 89,0 / 90,3) : les
corrections de cette itération portent sur des lieux que ce corpus, tiré d'OSM, ne contient presque pas
(noms juridiques, entrepôts, doublons). Elles se voient sur les autres corpus :

| Corpus | Livraison précédente | Après |
|---|---|---|
| Manuel 25, cœur seul (top 1 / top 5) | 76 / 96 % | **80 / 100 %** |
| OSM 312, cœur seul | 76,6 / 84,3 % | 76,6 / 85,3 % (trouvés 86,9 %) |
| OSM 312, cœur + OSM | 79,2 / 88,8 % | 79,5 / 89,1 % (trouvés 91,0 %) |

Latence (moteur Python de référence, pas le moteur natif) : p95 200 ms cœur seul sur le corpus indépendant
(recherche floue par trigrammes) ; l'objectif p95 < 100 ms se mesure sur le moteur natif du fil Application.

**Doublons à 250 m** (`bench/dedup_check.py`) : paires de lieux distincts au même nom à moins de 250 m, 974 avant,
662 après (80 : 250 → 166 ; 62 : 724 → 496). Échantillon relu avant correction : la plupart étaient un même
commerce enregistré deux fois (successeur et prédécesseur ouverts au registre, même numéro de rue), désormais
fusionnés ; les paires restantes sont surtout des enseignes à deux adresses distinctes (boutiques homme / femme,
agences d'une même banque), qu'une fusion à 250 m sur le seul nom réunirait à tort. Aucune fusion par la seule
distance n'est faite à la génération.

**Accès automobiles** (banc du fil Maps, `volt::ComputeAccess`, cartes 261218, 3 064 lieux / 8 167 candidats
tirés du fichier `places/access/access-candidates-2026-12-20.tsv`) : rang 1 joint au réseau routier dans 100 %
(entrée de parking OSM), 99,6 % (bord de parking), 97,4 % (voie la plus proche) ; 12 lieux sans aucun candidat
joint (9 seulement sur une voie `service=driveway`, 3 injoignables). 0,24 s par candidat. Limite : ce taux compte un
seuil de 150 m entre le candidat et la route, quasi insensible (99,58 % déjà à 10 m, les candidats étant posés
sur la voie) ; Ok = « route atteignable à proximité », jamais « entrée ». Le fil Maps mesure la suite (distance
pin → arrivée, 4 directions, obstacles OSM, corpus de 100 entrées relevées à la main).

## 2 ter. Troisième itération (mesuré, génération du 20/12 au soir, packs `2026-12-20-q3`)

Nominatif = types nom, nom_faute, enseigne ; générique = categorie (mot de tous les jours + commune) et, dans le
corpus de développement, autour (mot seul). **Corpus gelé** (534, mesure seulement) :

| Corpus gelé, cœur + couche ODbL | n | q2 top 1 / top 5 / trouvé | q3 top 1 / top 5 / trouvé |
|---|---|---|---|
| **Total** | 534 | 80,1 / 89,0 / 90,3 % | **82,4 / 91,6 / 93,1 %** |
| Nominatif | 432 | 79,9 / 89,4 / 91,0 % | 80,8 / 90,3 / 92,1 % |
| Générique | 102 | 81,4 / 87,3 / 87,3 % | 89,2 / 97,1 / 97,1 % |
| Sans faute / avec faute | 366 / 168 | 80,1 / 89,1 et 80,4 / 88,7 % (top 1 / top 5) | 83,1 / 92,6 et 81,0 / 89,3 % |
| Urbain / intermédiaire / rural | 166 / 184 / 184 | 77,7 / 84,2 / 78,3 % (top 1) | 78,9 / 85,9 / 82,1 % |
| Somme / Pas-de-Calais | 258 / 276 | 79,8 / 80,4 % (top 1) | 81,8 / 83,0 % |
| Cœur seul (total) | 534 | 58,2 / 67,6 / 68,2 % | 60,3 / 70,4 / 71,5 % |

**Corpus de développement** (`bench/dev_80_62.tsv`, 360, sert au réglage) : générique 75,0 / 84,7 → 88,9 / 98,6 %
(top 1 / top 5), nominatif 80,6 / 87,0 → 80,6 / 88,9 %. Corpus manuel 25 : 80 / 100 % (inchangé) ; OSM 312 avec
couche : 79,8 / 89,4 / 91,0 %.

Objectifs (90 / 98 / 99 %) : pas atteints. Le générique en est proche (89 / 97 / 97 %). Le nominatif bloque :
un lieu sur douze attendu par son nom n'est pas trouvé, et les fautes de frappe en cœur seul restent à 48 %.
Latence Python p95 : 320 ms avec la couche (double recherche découpée / non découpée) ; à surveiller sur le
moteur natif.

**Moteur C++ de l'application** (mesure du fil Application sur q2, avant ces règles, cartes 261110 + BAN) :
corpus gelé 71,8 / 81,2 / 91,0 % ; type générique 15 / 27 sur 102 (top 1 / top 5) contre 20 / 38 avec les
cartes seules : la fusion de l'application fait reculer le générique, d'où les règles transmises au fil
Application (découpage de la commune sur les mots tapés, recherche non découpée en plus pour un nom pur,
élargissement unique à 40 km).

**Moteur C++ sur q3** (fil Application, 20/12 20h40 Paris, moteur gm7j0x 322e0c59, cartes 261110 + BAN, couche
`places-osm` cherchée avec le cœur, règles 1 et 3 reprises, règle 2 « nom pur relu sans découpage » non reprise),
top 1 / top 5 / trouvés :

| Corpus | Cartes seules | q2 | q3 |
|---|---|---|---|
| Développement (360, sert au réglage) | 68,1 / 80,9 / 83,9 % | 67,9 / 81,7 / 86,4 % | 76,5 / 90,3 / 97,5 % |
| Gelé (534, agrégat seulement) | 73,3 / 83,6 / 89,3 % | 72,0 / 80,6 / 90,5 % | 72,5 / 80,4 / 94,4 % |

Sur le corpus gelé, le type générique fait 20/38 sur 102 avec les cartes seules et 18/29 avec q3 ; les
recherches par enseigne passent de 82 à 78 en tête sur 96. Le moteur Python fait 82,4 / 91,6 / 93,1 % sur les
mêmes packs : l'écart vient du classement dans la fusion avec les résultats des cartes, pas des données.
Le réglage continue côté application sur le corpus de développement, jamais sur le corpus gelé.

**Horaires par catégorie** (q3, cœur + couche ODbL) : 12,1 % au total ; lieux à moins de 400 m d'une borne 13,4 % ;
bureaux de poste 59 % (33 % avant La Poste) ; pharmacies 60 % ; carburant 40 % ; supermarchés 30 % ; restaurants
7,8 % ; restauration rapide 6,0 % ; aires de repos 1 sur 22. Détail : `bancs/hours.md`.

## 2 quater. Packs q3b et génération sans AllThePlaces (mesuré, 20/12 au soir)

Packs `2026-12-20-q3b` = q3 + `attr.pin` (précision de la position) + `attr.upstream` (jeux amont d'Overture) ;
mêmes lieux, mêmes identifiants (0 différence de `sid` avec q3), recherche inchangée.

Génération d'essai avec `--exclude-upstream AllThePlaces` (non livrée) : 5 644 enregistrements Overture retirés,
1 641 lieux de moins (17 522 au lieu de 17 989 en 80, 40 061 au lieu de 41 235 en 62, −2,8 %), plus aucune
mention d'AllThePlaces dans les packs. Top 1 / top 5 / trouvés :

| Corpus | q3 | sans AllThePlaces |
|---|---|---|
| Gelé (534), cœur + couche ODbL | 82,4 / 91,6 / 93,1 % | 82,8 / 91,6 / 93,1 % |
| Gelé (534), cœur seul | 60,3 / 70,4 / 71,5 % | 59,7 / 69,7 / 70,8 % |
| Développement (360), cœur + couche | 83,9 / 92,8 / 93,3 % | 83,9 / 92,8 / 93,3 % |

Le corpus gelé est tiré d'OSM : la couche ODbL compense l'essentiel des lieux retirés, et le cœur seul perd
0,7 point. Ces corpus ne mesurent donc pas bien la perte pour un utilisateur sans la couche OSM.

## 2 quinquies. Variantes alpha / commerciale et corpus indépendant d'OSM (mesuré, 20/12 au soir)

Packs q3c (`/mnt/project-files/places/2026-12-20-q3c/`) : `alpha` = toutes sources, `commercial` = sans
AllThePlaces (`build --profile commercial`). Corpus `bench/indep_80_62.tsv` (650 recherches, gelé, agrégats
seulement) : `dt` = DATAtourisme (Licence Ouverte, indépendant d'OSM **et** de toutes les sources du build),
`sr` = établissements SIRENE créés depuis juin 2025 (indépendant d'OSM, pas du cœur), `ch` = enseignes SIRENE
« enseigne + commune » (même réserve). Top 1 / top 5 / trouvés, cœur + couche OSM :

| Corpus | alpha | commerciale |
|---|---|---|
| holdout (534) | 82,4 / 91,6 / 93,1 | 82,8 / 91,6 / 93,1 |
| holdout, cœur seul | 60,3 / 70,4 / 71,5 | 59,7 / 69,7 / 70,8 |
| dev (360) | 83,9 / 92,8 / 93,3 | 83,9 / 92,8 / 93,3 |
| indépendant (650) | 69,5 / 76,6 / 77,4 | 69,8 / 76,8 / 77,4 |
| … `dt` DATAtourisme (300) | 51,0 / 57,7 / 59,0 | 51,0 / 57,7 / 59,0 |
| … `sr` commerces récents (200) | 87,0 / 91,0 / 91,0 | 87,5 / 91,0 / 91,0 |
| … `ch` enseignes (150) | 83,3 / 95,3 / 96,0 | 84,0 / 96,0 / 96,0 |
| indépendant, cœur seul | 69,1 / 75,2 / 76,0 | 69,1 / 75,1 / 75,7 |

Lecture :
- **Sans AllThePlaces, la recherche ne perd rien de mesurable**, y compris sur les enseignes et les commerces
  récents : SIRENE couvre ces magasins. Les familles `sr` et `ch` viennent de SIRENE, donc c'est une borne basse
  de la perte ; `dt` n'a pas d'enseignes nationales.
- **La perte réelle est la précision du pin.** Sur les 2 619 lieux qui citent AllThePlaces, 1 542 disparaissent
  (surtout distributeurs, consignes, agences sans enseigne SIRENE) et 1 077 restent ; parmi eux 294 bougent de
  plus de 50 m et 424 de 10 à 50 m, et 687 retombent sur une position d'adresse (`pin = adresse`) au lieu du
  bâtiment. Cela touche directement l'accès voiture (Carrefour Amiens et Liévin ont un bon pin grâce à ATP).
- **Le corpus indépendant révèle un vrai trou** que les corpus tirés d'OSM cachaient : lieux touristiques
  DATAtourisme (restaurants, hébergements, sites, commerces de l'office de tourisme) trouvés à 59 % seulement.
  Piste : intégrer DATAtourisme (Licence Ouverte) comme source du cœur, à mesurer sur un autre tirage que ce
  corpus gelé.

**Pins sur le mauvais bâtiment (8 échecs d'accès du fil Maps, positions relevées sur orthophoto).** Règle
générique essayée : « plus grand bâtiment commercial (≥ 1 500 m²) du parking client le plus proche ». Elle
améliore 1 site (E.Leclerc Doullens 49 → 3 m), en dégrade 2 (Carrefour Amiens 38 → 67 m, Carrefour Liévin
9 → 37 m), laisse les autres faux (Leroy Merlin Amiens : le pin est déjà dans le bâtiment voisin). **Non retenue.**
Un bâtiment OSM nommé de l'enseigne n'existe que pour 2 sites sur 8. Les bonnes positions de grandes surfaces
viennent surtout des localisateurs de magasins (AllThePlaces, ou les enseignes en direct via les partenariats).

## 2 sexies. Ville avec une faute de frappe (20/12 nuit, développement)

« leclerc abeville » ne trouvait pas la ville : le moteur de référence exigeait le nom exact. Repli générique
(`search._split_city`) : premier ou dernier mot de 6 lettres ou plus, à une seule modification (lettre en moins,
en trop, changée ou deux lettres voisines inversées) d'une seule commune de 2 000 habitants ou plus. Vérification
`bench/town_typo_check.py` (enseigne + ville avec une faute, 193 requêtes tirées, graine 4242) : 94,3 % → 97,4 %
en tête. Holdout, dev et corpus indépendant inchangés (82,4 / 83,9 / 69,5 % en tête). Règle à reporter dans le
moteur natif.

Parité C++ (21/12, banc du fil Application, tête gm7j0x 8170cc1e, sans le repli) : 160/193 en tête. Comparaison
ligne à ligne : justes des deux côtés 158, Python seul 30, C++ seul 2, aucun 3. Relecture des 30 : le critère
Python (« commence par l'enseigne ») compte à tort Leroy Pascal pour Leroy Merlin, Cm'Beauty pour Crédit Mutuel et
Proxilys pour Proxi, et « hordain » est l'orthographe exacte de Hordain (59), pas une faute pour Houdain. Score
Python strict : **184/193 (95,3 %)** au lieu de 97,4 %. Écart réel avec le C++ : ~25 requêtes, presque toutes
« commune lointaine ou faute non repliée » (calas → Cabriès, liein, moreiul, isberguse, longeau), que le repli
corrige une fois porté.

### Évaluateur strict commun et vraies communes (21/12)

`bench/strict_eval.py` juge de la même façon le moteur Python et le C++ (`volt_search_bench`, option `--cpp`) :
juste = 1er résultat de l'enseigne attendue (clé d'enseigne des packs, famille comprise : « carrefour » accepte
Carrefour Market ; sinon les mots du résultat commencent par ceux de l'enseigne) **et** dans la commune attendue.
Corpus `bench/town_typo_strict_193.tsv` (développement, ids du banc C++) : 7 requêtes sont marquées ambiguës car le
mot tapé est une vraie commune (calas → Calas 13, clais → Clais 76, hordain → Hordain 59, longeau, feuges).

| Moteur | Clairs (186) | Ambiguës (7) |
|---|---|---|
| Python q3f, packs seuls | 178 (95,7 %) | 7 « corrigées » vers la grande ville voisine |
| Python q3f + index national | 178 (95,7 %) | 0 : vraie commune respectée, « hors des données installées » |
| C++ avant (e9590a88) | 88 (47,3 %) | 2 |
| C++ après (8170cc1e, sans repli) | 149 (80,1 %) | 1 |

Vraies communes à une lettre d'une commune de 2 000 habitants ou plus : **2 305 paires en France** (189 touchent
80/62 : Mareuil/Moreuil, Chalais/Calais, Bourges/Dourges…). Règle générique ajoutée au moteur de référence quand il
reçoit l'index national (`Engine(..., national_index=)`, `run_bench.py --national`) : un mot qui est une commune
n'est jamais corrigé ; la correction ne vise que les communes installées ; une commune connue seulement de l'index
national compte en fin de requête, jamais en tête (« marie blachère » n'est pas Marie, 06) ; une enseigne suivie
d'une telle commune ne renvoie rien (« hors des données installées », à l'application de proposer le département) ;
une catégorie ou un nom est relu sans la commune. Sans index national le moteur est inchangé.
Effet (avec index national) : dev 83,9 / 92,8 / 93,3 % inchangé ; holdout 82,4 → 82,0 % en tête (2 requêtes sur
534, agrégat seulement, non réglé dessus) ; indépendant 69,5 % en tête inchangé, trouvés 77,4 → 77,2 %.

### Pins faux transmis par le fil Maps (corpus 4, 21/12)

- 5 pins faux : marqués `douteuse` dans `voltplaces/data/verified_positions.tsv` ; une station connue seulement
  du fichier carburants a maintenant la précision `adresse` (coordonnées déclarées, non vérifiées) au lieu de
  `lieu` (d049b173). Effet à la prochaine génération ; q3f inchangé.
- 2 pins décalés, tous deux des stations TotalEnergies de l'A16 venues du localisateur de l'enseigne (Uberall) :
  Widehem, un seul lieu pour une aire à deux côtés (le côté Ouest n'existe que dans IRVE, à 591 m) ; Leubringhen
  (aire des Deux Caps), **5 lieux carburant pour une station** (ATP, meta, Uberall, « Total Marketing France »,
  fichier carburants à 231 m du pin retenu).
- Mesure générique sur 80/62 : 19 aires d'autoroute dans le fichier carburants, **16 avec plusieurs lieux carburant
  à moins de 400 m** (59 lieux au total) : stations réelles des deux sens, anciennes enseignes (Avia, Dyneff, Total à
  Havrincourt) et doublons purs. C'est le problème « aire d'en face » du planificateur, côté données.
- Règle proposée, **non codée** (à valider sur un corpus inédit du fil Maps) : une aire d'autoroute est ancrée sur
  les entrées du fichier carburants (une par sens) ; un lieu carburant d'Overture à moins de 400 m rejoint l'ancre
  de même enseigne la plus proche ; une enseigne absente du fichier carburants et de SIRENE devient incertaine.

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
| Génération | voir § 3 bis |
| Téléchargement mensuel par département moyen | ~10 Mo gzip (cœur) + 6 Mo (OSM) |

Réductions identifiées, non encore mesurées : retirer `source` (doublon de `ref` gardé pour le schéma 1),
diff entre versions (la plupart des lieux ne changent pas d'un mois à l'autre), réduire `charger_link` aux
lieux de catégories utiles pendant une recharge.

## 3 bis. Industrialiser la génération France (estimé à partir de mesures du 20/12 soir)

Mesuré sur le pilote (génération du 20/12 soir, 4 vCPU, Python mono-cœur) : **394 s** au total dont
rapprochement 231 s, **pic de mémoire 2,2 Go** (RSS échantillonné toutes les 5 s, phase couche OSM + accès
voiture), sorties 59 048 lieux. Préparation SIRENE (lecture du stock national déjà converti, 6 départements) : 35 s.

| Grandeur | Estimation France | Hypothèse |
|---|---|---|
| Découpage | 1 lot = 1 département (zone ISO 3166-2, région .mwm de référence du contrat), voisins lus pour les bordures | comme le pilote |
| Durée séquentielle | 3 h 45 à 5 h 30 | 394 s × facteur 34-49 (linéaire, mesuré sur 2 lots seulement) |
| Durée sur le PC (4 lots en parallèle) | **1 h à 1 h 30** | 16 threads, 20 Go WSL ; pas en même temps que la génération des cartes |
| Mémoire | ~2,2 Go par lot moyen, 4 à 5 Go pour Paris / Nord (densité ×2) ; 4 lots ≈ 12 Go | proportionnelle aux observations du lot |
| Disque de travail | ~15 Go (SIRENE national 2,1 Go converti, Overture France ~1,5 Go, OSM France 4,6 Go, sorties) | |
| Préparation | SIRENE 5-10 min, Overture France 10-20 min (débit S3), OSM France 20-40 min (pyosmium) | |
| Packs produits | cœur 0,7 à 1,0 Go gzip, couche OSM 0,4 à 0,6 Go gzip | § 3 |
| Serveur | 2 versions gardées (courante + précédente) ≈ 3 Go ; aucun calcul côté serveur | |

À faire avant la première génération France (rien de lancé) :

1. ~~Un registre d'ids par zone~~ : fait le 20/12 (`--registry-dir`), voir
   [FRANCE_INDUSTRIALISATION.md](FRANCE_INDUSTRIALISATION.md).
2. Lancement par lot avec reprise (un lot raté se relance seul), `validate.py` par zone, publication de
   l'ensemble seulement si toutes les zones passent (jamais une génération incomplète).
3. Même machine et même fenêtre que la chaîne des cartes (PC de Guillaume), après la fin de la génération des
   cartes ; jamais sur le VPS.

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
