# VoltNav Places : couverture nationale, mesurée

État au 21/12/2026, nuit. Mesures faites dans le conteneur cloud (4 vCPU, 16 Go, Python mono-cœur), **pas sur le
PC de Guillaume** (génération des cartes en cours, intouchable). Rien n'est publié. Chaque chiffre est *mesuré*
ou *estimé* (avec l'hypothèse). Remplace les estimations de [FRANCE_INDUSTRIALISATION.md](FRANCE_INDUSTRIALISATION.md)
§ 2-3. Architecture et mises à jour : [HYBRID_SEARCH.md](HYBRID_SEARCH.md).

## 1. Ce qui a été lancé

| Essai | Contenu |
|---|---|
| Lot de 13 départements | Île-de-France (75, 77, 78, 91, 92, 93, 94, 95) + Hauts-de-France (02, 59, 60, 62, 80) : les plus denses de France (Paris, Nord) ; sources du 16/12 (Overture 2026-12-16.0, SIRENE stock 01/12, carburants, IRVE, OSM du 18-20/12) ; même code que q3f + correctifs mémoire de cette nuit (592c8bea, 5056a781) |
| Préparation nationale | SIRENE France entière (101 départements) et Overture rectangle France |
| Deux générations successives 80/62 | Overture de novembre puis de décembre, registres enchaînés (mesure du différentiel, HYBRID_SEARCH.md § 6) |

## 2. Temps et mémoire

Lot de 13 départements (558 221 lieux, 25 % de la France estimée), *mesuré* :

| Étape | Durée | Pic mémoire | Remarque |
|---|---|---|---|
| Préparation Overture (1,4 M lignes) | 70 s | 1,8 Go | était tuée à 8,3 Go avant le correctif 592c8bea (lecture par paquets) |
| Préparation SIRENE (5,2 M lignes lues) | 84 s | 3,5 Go | |
| Préparation OSM (6 extraits, 849 Mo de .pbf, 8,7 M bâtiments) | 942 s | 5,1 Go | la plus lourde des préparations |
| Carburants, IRVE, communes | 5 s | 0,5 Go | |
| Génération : rapprochement de 920 000 observations | 2 582 s | | **quadratique en densité** : Paris seul = 73 % du coût |
| Génération : lieux, couche OSM | 679 s | | |
| Génération : 13 zones (packs, points d'accès, pins sur chaussée) | 1 940 s | | ~150 s par département |
| **Total génération** | **5 208 s (1 h 27)** | **8,7 Go** | + 18 min de préparation |

Préparation nationale, *mesurée* : SIRENE France 354 s, 6,5 Go (1,38 M établissements ouverts retenus + 0,48 M
fermés récents) ; Overture rectangle France 678 s, 6,5 Go (3,69 M retenus dont 1,73 M en France, le reste en pays
voisins). La 1re tentative SIRENE avait été tuée à 11 Go : DuckDB est maintenant plafonné à 4 Go et déborde sur
disque (5056a781).

Modèle du rapprochement : temps ≈ 27 µs × Σ n² (n = observations par case de 0,002°), calé sur le pilote 80/62
(215 s) et vérifié sur le lot (2 597 s prévus, 2 582 s mesurés).

France entière, *estimé* à partir de ces mesures (même machine, un seul processus) :

| Étape | Estimation | Base |
|---|---|---|
| Préparations | ~1 h 45 | SIRENE et Overture mesurés au national ; OSM France (~4,6 Go de .pbf) à 942 s pour 849 Mo |
| Rapprochement | ~1 h 35 | Σ n² France = 210 M mesuré sur les observations nationales (Paris 70 M) |
| Lieux, couche OSM, packs | ~2 h 55 | 4,7 ms par lieu mesuré × 2,26 M lieux |
| **Total** | **~6 h 15 en série dans le cloud** | |

Mémoire : 8,7 Go pour un lot de 13 départements denses, 2,4 Go pour 2 départements (pilote). Sur le PC (20 Go
WSL) : lots d'environ 8 départements, deux en parallèle, Paris seul dans son lot ; la durée PC reste à mesurer
(processeur différent), jamais pendant la génération des cartes.

## 3. Tailles

*Mesuré* sur le lot (packs SQLite compressés gzip -6, comme servis) :

| Département | Lieux (cœur) | Cœur gzip | Couche ODbL gzip | Total |
|---|---|---|---|---|
| 75 Paris | 150 451 | 55,8 Mo | 19,0 Mo | 74,8 Mo |
| 59 Nord | 70 311 | 26,4 Mo | 15,8 Mo | 42,2 Mo |
| 62 Pas-de-Calais | 39 927 | 15,2 Mo | 8,7 Mo | 23,8 Mo |
| 92 Hauts-de-Seine | 39 937 | 15,7 Mo | 7,5 Mo | 23,2 Mo |
| 93 Seine-Saint-Denis | 39 994 | 14,1 Mo | 6,0 Mo | 20,1 Mo |
| 77 Seine-et-Marne | 37 772 | 14,3 Mo | 7,6 Mo | 21,9 Mo |
| 78 Yvelines | 37 322 | 14,3 Mo | 7,9 Mo | 22,2 Mo |
| 94 Val-de-Marne | 31 410 | 11,9 Mo | 6,2 Mo | 18,0 Mo |
| 91 Essonne | 29 265 | 10,9 Mo | 7,6 Mo | 18,5 Mo |
| 95 Val-d'Oise | 29 047 | 10,7 Mo | 5,8 Mo | 16,5 Mo |
| 60 Oise | 21 960 | 8,3 Mo | 5,7 Mo | 14,0 Mo |
| 80 Somme | 17 073 | 6,6 Mo | 3,7 Mo | 10,3 Mo |
| 02 Aisne | 13 752 | 5,2 Mo | 3,3 Mo | 8,5 Mo |
| **Lot** | **558 221** | **209 Mo** | **105 Mo** | **314 Mo** (1,0 Go non compressé) |

Soit 375 octets gzip par lieu pour le cœur et 188 pour la couche ODbL, et 0,63 lieu publié par observation.

France entière, *estimé* (observations nationales mesurées par département × 0,63, tailles par lieu du lot) :
**2,26 millions de lieux, 0,85 Go de cœur + 0,42 Go de couche ODbL = 1,27 Go gzip** (4,0 Go non compressé) pour
100 départements (Mayotte absente des sources géolocalisées). Par département : médiane 17 200 lieux et
**9,7 Mo**, minimum Lozère ~2,0 Mo, maximum Paris 75 Mo (mesuré). Les anciennes estimations (2,0-2,9 M lieux,
0,7-1,0 Go de cœur) sont confirmées dans le bas de la fourchette. Un utilisateur qui installe sa région
(5 départements moyens) télécharge ~50 Mo ; l'Île-de-France entière 215 Mo.

## 4. Index national des enseignes

Voir HYBRID_SEARCH.md § 2 : 118 746 magasins de 107 enseignes + 16 167 grands lieux, **3,1 Mo gzip**, 7,9 s,
0,8 Go (*mesuré*, prototype `voltplaces/brand_index.py`).

## 5. Établissements absents des sources, ouvertures, fermetures, changements d'enseigne

Mesuré sur les packs de référence q3f (80/62, 59 224 lieux) et les observations du 16/12.

**Qui apporte quoi.** Overture seul 22 457 lieux (38 %), SIRENE seul 19 643 (33 %), les deux 13 993 (24 %),
annuaire des services publics 2 789, carburants 342. Un tiers des lieux n'existe que par le registre SIRENE et un
gros tiers que par Overture : aucune source ne suffit seule.

**Ouvertures.** SIRENE enregistre 913 établissements ouverts au public dans les 6 derniers mois en 80/62
(2 546 en 12 mois) ; ils sont tous publiés. Overture n'en connaît que 175 sur 913 (19 %) et 551 sur 2 540 (22 %)
à 12 mois. **Les ouvertures viennent de SIRENE** : un nouveau commerce apparaît dans VoltNav à la mise à jour
mensuelle suivant son immatriculation, avec un nom (enseigne) et une position géocodée à l'adresse.

**Fermetures.** SIRENE déclare ~3 000 fermetures par an en 80/62 (2 819 en 2023, 2 972 en 2024, 2 985 en 2025,
2 074 en 2026 à fin novembre). 7 395 fermetures depuis 2024 sans réouverture du même nom au même endroit ; une fiche
Overture « ouverte » subsiste pour 702 d'entre elles et le lieu publié porte alors : incertain 584, déplacé 91,
**ouvert 27** (4 % des cas). La règle actuelle (fermeture SIRENE → statut « incertain » ou « déplacé ») fonctionne ;
les 27 restants sont des lieux où une autre fiche SIRENE ouverte du même nom confirme l'activité.

**Changements d'enseigne et reprises.** 637 cas mesurés depuis 2024 (fermeture puis ouverture à moins de 60 m, même
catégorie, autre nom, dans les 12 mois : Vival → Coccinelle Express, Monop'Station → KFC, Market Express → Cabri,
Grape Hospitality → B&B Hotels). Le nouveau nom est publié dans 546 cas (86 %) ; l'ancien nom reste publié
« ouvert » dans **1 cas sur 637**. Les 91 autres nouveaux noms ne sont pas publiés car leur nom SIRENE est une
raison sociale (« Lebon 17 ») sans enseigne : c'est la limite principale.

**Ce qui manque structurellement.**

| Cause | Mesure | Piste |
|---|---|---|
| Établissements non diffusibles (opposition à la diffusion, surtout entrepreneurs individuels) | 12 989 actifs sur 74 642 (17 %) dans le commerce, la restauration, l'hébergement, la santé et les services à la personne en 80/62 | aucune légale : ces données ne peuvent pas être publiées ; Overture en couvre une partie |
| Établissement sans enseigne déclarée (raison sociale seule) | 161 039 écartés sur le lot de 13 départements (`no_name`), 600 371 en France | rapprochement avec Overture/OSM par adresse ; ne jamais publier une raison sociale comme nom de commerce |
| Lieux sans nom commercial (parcs, aires, parkings, toilettes) | trou principal du corpus holdout (BENCHMARKS.md) | couche OSM (ODbL) déjà utilisée ; DATAtourisme (Licence Ouverte) à intégrer |
| Tourisme et loisirs | DATAtourisme trouvé à 59 % sur le corpus indépendant | intégrer DATAtourisme (flux national, Licence Ouverte) |
| Retard d'Overture | 19-22 % des ouvertures récentes | SIRENE mensuel (déjà) ; API SIRENE quotidienne possible (gratuite, clé INSEE à créer : accord de Guillaume) |
| Positions SIRENE à l'adresse | qualité « numéro » sinon rue/commune | `attr.pin` déjà publié (lieu / adresse / rue / commune / douteuse) |

**Recommandation.** Garder SIRENE comme source des ouvertures, fermetures et reprises (elle les date), mise à jour
mensuelle avec le stock ; ajouter DATAtourisme pour le tourisme ; évaluer l'API SIRENE quotidienne seulement si
les essais montrent un besoin de fraîcheur infra-mensuelle ; aucune collecte communautaire avant d'avoir une
modération (hors Alpha).

## 6. Service national sur le VPS

*Mesuré* (moteur de référence Python `voltplaces.search.Engine`, celui de `server/api.py`, cloud, 15 requêtes × 3) :

| Packs ouverts | Mémoire | p50 | p95 |
|---|---|---|---|
| 80 + 62 (4 fichiers) | 33 Mo | 15 ms | 90 ms |
| Paris (2 fichiers) | 28 Mo | 12 ms | 124 ms |
| 13 départements (26 fichiers) | 114 Mo | 155-237 ms | 0,87-1,08 s |

La mémoire reste faible (SQLite sur disque, cache du système), mais **le temps croît avec le nombre de packs
interrogés** : la France entière (200 fichiers) dans un seul moteur dépasserait plusieurs secondes. Le service
national doit donc choisir les packs d'une requête : département de la commune nommée et ses voisins (index
national), sinon ceux autour de la position (2 à 6 packs), ce qui le ramène aux 15-90 ms mesurés ci-dessus. Disque :
4,0 Go non compressés pour la France (+ la version précédente pendant la bascule). À écrire avant tout
déploiement (sélection des packs), rien n'est ouvert.

## 7. Recommandation

1. **Packs par département, France entière, mise à jour mensuelle**, générés sur le PC après les cartes, en lots
   d'environ 8 départements (Paris seul), deux lots en parallèle au plus, publiés tout ou rien après `validate.py`.
   Taille médiane 9,7 Mo par département, 1,27 Go pour la France (*estimé* à partir de 25 % mesurés).
2. **Mises à jour différentielles par journal de lignes** (6 % d'un pack, *mesuré* sur un vrai changement de
   sortie Overture) ; pas de patch binaire (45-55 % seulement). En attendant le code, pack complet.
3. **Index national embarqué** = `places-index-FR` (4,5 Mo) + `places-brands-FR` (3,1 Mo, prototype), à
   régénérer à partir de la génération nationale pour avoir les ids `vn:` et un dédoublonnage exact.
4. **Service national optionnel** sur le VPS avec sélection des packs par requête, mêmes packs que le téléphone ;
   rien d'ouvert sans accord.
5. Avant la France : réduire le coût quadratique du rapprochement à Paris (blocage par mots du nom, en vérifiant
   que les groupes restent identiques sur 80/62 et Paris) : gain attendu sur 73 % du temps du lot ; non fait cette
   nuit pour ne pas changer le rapprochement de la référence q3f.
