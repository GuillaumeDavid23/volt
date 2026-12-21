# q3i (part Maps) et destinations de recharge : premiers résultats sur les corpus de développement

21/12/2026, branche claude/project-thread-ewlifn. Le travail est expérimental : rien n'est activé et rien ne touche q3g, q3h ou l'Alpha 5. Seuls les corpus C1 à C6 sont utilisés, tous déjà en développement. Le corpus 7 n'est pas lu.

## 1. Confiance des entrées déduites de la topologie OSM

Données :
- Fichier : `q3i_dataset.py`, sortie dans `places/destinations/maps-multi-acces/q3i/q3i_dev.tsv`.
- Contenu : 521 entrées déduites, sur 157 sites valides qui ont un parking client, dans 16 départements.
- Vérité : l'entrée est à 30 m au plus d'un accès client relevé. 152 entrées sont justes, soit 29 %.

Caractéristiques explicables testées :
- sens d'entrée ;
- restriction ou barrière ;
- livraison ;
- distance au pin ;
- rang et nombre d'entrées ;
- parkings, pin dans le parking et surface ;
- classe de la rue ;
- routes publiques, chaussée séparée et murs ou voies ferrées traversés entre le pin et l'entrée.

### Scores comparés

Comparaison faite par `q3i_model.py`, en validation croisée où l'on retire un département à la fois.

| score | Brier | AUC |
|---|---|---|
| taux constant | 0,207 | – |
| tranche de distance (façon q3h) | 0,172 | 0,72 |
| règle déterministe (entrée possible, sans restriction, rien traversé, < 50 m) | 0,192 | 0,54 |
| régression logistique légère | 0,167 | 0,78 |

### Décision sélective par site

On garde la meilleure entrée du site si son score passe le seuil, sinon on garde le pin. Un seul choix par site, donc les observations sont indépendantes.

| score | seuil | sites changés | entrée juste | IC 95 % |
|---|---|---|---|---|
| logistique | 0,8 | 35 | 22 (63 %) | 46-77 % |
| logistique | 0,9 | 15 | 9 (60 %) | 36-80 % |
| règle | 0,8 | 25 | 14 (56 %) | 37-73 % |
| tranche | 0,6 | 58 | 28 (48 %) | 36-61 % |

### Conclusion, résultat négatif

- La logistique classe mieux que les tranches, mais elle est trop confiante au sommet : 0,87 prédit pour 0,66 observé.
- Aucun score tiré de la seule topologie OSM ne dépasse environ 65 % de justesse sur les sites qu'il changerait.
- C'est le niveau du pin sur les sites à parking (37/60 en C6). Aucun gain n'est donc attendu.
- Facteurs utiles :
  - la distance au pin ;
  - le fait de traverser une route publique, qui divise le taux par deux (17-27 % contre 32-44 %) ;
  - le nombre d'entrées ;
  - la surface du parking.
- Le sens et les barrières pèsent peu.
- Pour q3i, une confiance qui puisse dépasser 0,9 demandera une preuve indépendante qui concorde : IRVE localisée, BD TOPO, orthophoto relevée ou trajets réels. Ajouter des variables OSM ne suffira pas.
- Proposition à Places : utiliser ces variables comme filtres d'exclusion (route traversée, sortie seule, restriction), pas comme preuve.

## 2. Bornes de recharge

### Résultats sur les corpus de développement

`ev_dev.tsv` contient 56 bornes valides sur C1-C6. Le pin réussit pour 39/56 sites (70 %). L'oracle D atteint 51/56.

| implantation IRVE | sites | pin A | relevés C | oracle D |
|---|---|---|---|---|
| parking privé à usage public | 32 | 22 | 26 | 31 |
| station dédiée recharge rapide | 7 | 4 | 6 | 7 |
| sans correspondance IRVE à 60 m | 14 | 11 | 10 | 13 |
| autres | 3 | 3 | 3 | 3 |

Les effectifs sont trop faibles pour conclure par sous-type. Les sous-types demandés n'ont que 0 à 2 sites chacun : souterrain, station-service, hôtel, autoroute par sens, accès sous conditions, barrière.

### Répartition nationale IRVE (59 429 stations, fichier du 20/12)

| implantation et accès | stations |
|---|---|
| voirie, accès libre | 24 026 |
| parking privé à usage public | 13 269 |
| parking public | 10 413 |
| voirie, accès réservé | 8 263 |
| station dédiée recharge rapide | 2 457 |
| parking privé réservé à la clientèle | 439 |

Indices supplémentaires :
- nom d'hôtel : 1 627 ;
- mention de souterrain ou de niveau : 1 722 ;
- mention d'aire ou d'autoroute : 693 ;
- gabarit « hauteur maximale si barrière » : 1 058.

### Proposition pour un corpus 8 « recharge »

Le corpus 8 serait préenregistré et tiré seulement après la clôture du corpus 7, avec au moins 30 sites par strate (IC d'environ ± 17 points). Strates :
- centre commercial ;
- souterrain ou couvert, d'après le gabarit, le nom ou OSM `parking=underground` / `multi-storey` ;
- station-service (carburant à 50 m au plus) ;
- hôtel ou établissement privé ;
- autoroute, mesurée par sens à partir du corpus autoroutes v1 ;
- accès réservé ;
- barrière sur la voie d'accès ;
- voirie (témoin).

Une borne n'est jamais jugée accessible parce qu'elle est proche de l'itinéraire : le critère reste l'arrivée relevée, depuis 4 directions.

### Libellés d'arrivée proposés

Ce sont des propositions de règles conservatrices, rien n'est codé dans l'application.

| libellé | condition minimale proposée |
|---|---|
| Entrée du parking identifiée | accès dont la confiance calibrée est ≥ 0,9 sur un corpus inédit. Aucun aujourd'hui. |
| Accès à confirmer | borne en parking (implantation parking ou station dédiée) sans accès de ce niveau. C'est le cas par défaut. |
| Parking souterrain | gabarit, nom ou OSM l'indique. Il s'agit d'un fait sur le lieu, pas d'une garantie d'accès. |
| Accès réservé aux clients | IRVE « accès réservé » ou « parking privé réservé à la clientèle ». |
| Arrivée approximative | pin marqué douteux ou commune par Places, ou arrivées qui divergent selon la direction. |

### Planificateur

À terme, la confiance d'accès pourrait :
- pénaliser une station dont l'accès est « à confirmer » sur un trajet serré ;
- proposer une station voisine plus sûre.

C'est à étudier avec le fil Application après l'Alpha 5. Rien n'est fait aujourd'hui.
