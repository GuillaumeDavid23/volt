# Sources des accès voiture : mesures pour q3h (21/12/2026)

Contre-expertise de l'étude « destinations automobiles » (commit de32e369), §4 et §5, part Places. La méthode,
les derniers mètres et le rapport consolidé sont dans `DESTINATIONS_AUTO_ETUDE.md` (fil Maps).

Statut : **mesure seulement**. Rien n'est produit dans un pack, rien n'est activé. q3g et l'APK Alpha 5 ne
changent pas. Aucune conclusion juridique : la licence indiquée est celle que la source déclare ; la compatibilité
avec une distribution commerciale reste à valider par Guillaume (LICENSES.md).

Vérité terrain : `corpus6_entrances.tsv` et `corpus6_verified.tsv` du fil Maps (gelés, lus seulement). 135 sites,
dont 67 ont une entrée client (`client` ou `client?`) relevée avec des coordonnées. Les corpus C1 à C5 n'ont que
des cases de grille, sans coordonnées, et ne servent pas ici. Le relevé lui-même est incertain : 1 site en
confiance haute, 66 moyenne, 36 basse (voir « Limites »).

Reproduire : `tools/volt/places/bench/access_sources_c6.py` (options `--bnls`, `--irve`, `--wfs [--fetch]`,
`--gates`).

## 1. Résultats par source

| Source | Licence déclarée | Fraîcheur | Taille, coût | Couverture sur C6 | Précision sur C6 | Faux positifs |
|---|---|---|---|---|---|---|
| Base nationale des lieux de stationnement (transport.data.gouv.fr) | ODbL | fichier du 09/01/2024, inchangé depuis | 210 Ko, 826 parkings en France | **0/135 sites** à moins de 500 m ; 0 en 80/62 | non mesurable (aucun recouvrement) | non mesurable |
| IRVE consolidée (data.gouv) | Licence Ouverte 2.0 | quotidienne (fichier du 20/12) | 131 Mo CSV national, déjà dans la chaîne | bornes en parking privé : correspondance **exacte** par `id_station_itinerance` 13/15, approchée à 150 m 2/15 (toutes deux fausses, à 450 m de l'entrée), absente 0 | la station n'est pas une entrée : 4/15 à moins de 30 m de l'entrée client | `Voirie` + `Accès réservé` = 6 456 stations nationales, combinaison incohérente |
| BD TOPO 3 (IGN, WFS Géoplateforme) | Licence Ouverte 2.0 | éditions trimestrielles, objets modifiés jusqu'en 11/2025 | 270 requêtes WFS en ~5 min pour 135 sites ; national non téléchargé | parking BD TOPO à moins de 400 m : 42/67 ; **entrée client dans un parking BD TOPO : 5/67** | voie à moins de 15 m de l'entrée client : 55/67 (souvent la voie publique d'accès) | voie la plus proche d'une entrée client vérifiée marquée « Restreint aux ayants droit » 7/67 et « Physiquement impossible » 2/67 |
| OSM, portes de parking calculées par Maps (couche ODbL) | ODbL | extraits quotidiens | déjà dans la chaîne (prepare-osm ~550 s pour 10 dép.) | porte sur 43/135 sites, dont 33 avec entrée client vérifiée | **16/33 à moins de 30 m** (Wilson 95 % : 0,33 à 0,65), médiane 32 m | 10 portes sur des sites sans entrée client (7 commerces de rue, 2 pas_client, 1 non identifié) |
| BAN « entrée » (mesuré le matin sur C1-C5, `ban_entrance_vs_pin.py`) | Licence Ouverte 2.0 | mensuelle | déjà dans la chaîne | adresses-entrée rares sur les grandes surfaces | banc d'arrivée Maps : pin 150/176, BAN à la place du pin 149/176 | voir DESTINATIONS.md |
| Orthophotographie IGN (relevé à la main) | Licence Ouverte 2.0 | prises de vue de quelques années | temps humain, non mesuré | à la demande | c'est la vérité terrain du corpus | dépend du relevé (36 sites en confiance basse sur C6) |
| Données d'exploitants (Saemes, métropoles) | variable : LO 2.0, ODbL, non précisée selon le jeu | variable | petits fichiers par ville | parkings publics de centre-ville seulement | non mesurée | non mesurée |

Le fichier de la base nationale a été lu depuis la copie archivée par transport.data.gouv.fr ; son empreinte
SHA-256 (`22db1b8c…8865`) est celle annoncée par le point d'accès national. Le serveur `static.data.gouv.fr`
était injoignable depuis le cloud ce jour-là, d'où l'absence des jeux municipaux dans la mesure.

## 2. Ce que cela veut dire

- **Base nationale des lieux de stationnement** : le schéma prévoit bien la position de l'entrée (`Xlong`, `Ylat`),
  mais la base est petite (826 parcs, dont 156 dans le Rhône et 135 à Paris), figée depuis janvier 2024 et limitée
  aux parcs publics de grandes villes. Elle ne couvre aucune des familles en échec (bornes en parking privé,
  centres commerciaux, grandes surfaces). Utile seulement pour les destinations « parking public de centre-ville ».
  ODbL : elle irait dans la couche séparée, pas dans le cœur.
- **IRVE** : `implantation_station` classe 12/13 bornes exactement retrouvées « en parking ». Ce n'est **pas** une
  validation indépendante : la strate des bornes privées a été tirée depuis IRVE. La **position** de la station
  n'est pas une entrée. À garder comme attribut de la borne, jamais comme accès. Correspondance par identifiant
  d'abord ; une correspondance seulement géographique est à traiter comme absente (2/2 fausses ici).
- **BD TOPO** : bon réseau public à l'entrée (55/67), mais les parkings de commerce et leurs allées n'y sont
  presque pas (5/67). L'attribut « Restreint aux ayants droit » touche 7 entrées client vérifiées : **ne pas s'en
  servir comme interdiction automatique**, seulement comme signal de doute. `point_d_acces` est vide (mesuré le 21/12
  au matin).
- **OSM** : la seule source qui modélise les parkings de commerce, mais la porte calculée n'est juste qu'une fois
  sur deux. Le gain de Maps (+6 sur C6, +8 sur C2-C5) vient d'un oracle qui choisit la bonne arrivée ; une règle au
  temps seul en perd 7 sur 8. Il faut donc une confiance par accès, et à ce niveau (0,48) la porte OSM ne doit
  **jamais** être préférée au pin par le temps seul.
- Aucun découpage simple des portes OSM ne sépare les bonnes des mauvaises sur C6 (`road_between`,
  `pin_road_in_parking`, distance porte-pin : écarts dans le bruit, effectifs de 10 à 28). À réessayer avec les
  attributs OSM du parking (`access=customers`, bâtiment du commerce dans ou contre le parking, allée de service
  qui mène au bâtiment) sur C1-C6, puis à mesurer sur le corpus 7.

## 3. Calibration et abstention (complément du 21/12 après-midi)

Mesure sur les 75 sites C6 dont on a l'OSM dans le cloud (80/62 et les 10 départements de la base de tirage ;
les 7 départements du lot national n'ont plus d'extrait OSM ici), dont 41 avec entrée client relevée. Le pin seul
est à moins de 30 m d'une entrée client sur 21/41. Scripts : `bench/access_calibration_c6.py`,
`bench/topo_calibration_c6.py`, `bench/topo_eval_c6.py`.

Accès OSM actuels de la couche ODbL (`access`, q3g) : les confiances affichées ne sont **pas calibrées**.

| Famille (`kind`, `conf` affichée) | Effectif | À moins de 30 m | Taux observé, IC 95 % |
|---|---|---|---|
| `parking`, 0,6 | 23 | 7 | 0,30 (0,16-0,51) |
| `parking`, 0,7 | 3 | 2 | 0,67 (0,21-0,94) |
| `road`, 0,4 | 69 | 34 | 0,49 (0,38-0,61) |
| `road`, 0,3 | 4 | 1 | 0,25 (0,05-0,70) |
| `parking_entrance`, 0,8 | 0 sur sites client | — | 4 candidats, tous sur des sites sans entrée client |

Abstention : remplacer le pin par le meilleur accès parking au-dessus d'un seuil donne 15/41 (seuil 0 ou 0,5),
20/41 (0,65) et 21/41 dès 0,8, c'est-à-dire le pin. **S'abstenir (garder le pin) est la meilleure règle avec ces
accès.** Sous le seuil 0,8, 18 des 34 sites sans entrée client recevraient un accès.

Entrées déduites de la topologie OSM (prototype Places `bench/topo_entrances.py`, indépendant de celui de Maps :
voies de service dans ou contre le parking, composante connexe, jonctions avec une voie publique, sens, accès
interdits) : couverture 25/41, une bonne entrée parmi les candidates sur 13/41, précision 23/89. Par distance
entre l'entrée et le pin : < 50 m 14/18 (0,78 ; 0,55-0,91), 50-100 m 1/15, ≥ 100 m 7/50. Même conclusion que le
fil Maps (72 % sous 50 m, 31 % et 13 % au-delà) : utile comme indice, pas comme destination. Dérivé d'OSM, donc
couche ODbL. Aucun seuil n'est réglé sur le corpus 7 ; celui de la règle R (0,8) est fixé par Maps avant tirage.

## 4. Recommandation pour q3h

1. Pas de nouvelle source à intégrer pour les accès : ni la base nationale (couverture nulle sur nos échecs), ni
   BD TOPO comme source d'entrées. BD TOPO et IRVE servent d'**attributs** (restriction douteuse, type
   d'implantation).
2. Accès produits uniquement pour les lieux qui en ont besoin (parking privé, centre commercial, grande surface,
   aire), jamais pour les commerces de rue (34/36 sur C6 et 67/67 sur C2-C5 réussissent déjà avec le pin).
3. Confiance calibrée par famille d'accès sur les corpus de développement, publiée dans le pack ; aujourd'hui seuls
   les relevés orthophoto vérifiés dépassent 0,8.
4. Le pin reste toujours le repli.

## 5. Limites

- Une seule mesure, sur un petit corpus (67 entrées client). Intervalles larges.
- La vérité terrain est elle-même incertaine (36 sites en confiance basse sur 135). Portes OSM justes à 30 m par
  confiance du relevé : haute 1/1, moyenne 13/25, basse 2/7.
- « À moins de 30 m de l'entrée relevée » ne dit pas qu'on peut entrer légalement en voiture : c'est la métrique de
  Maps (arrivée effective) qui tranche.
- Les données d'exploitants n'ont pas été mesurées (serveur injoignable) ; à refaire.

## 6. Couche d'accès q3h du corpus 7 (gelée le 21/12 vers 15h Paris)

`bench/access_q3h_sites.py` calcule `lot`, `lot_access`, `place_lot` et `charger` pour les 400 sites du corpus 7, à
partir des seules données gelées (sites, OSM, packs q3h, IRVE) et de la calibration
`voltplaces/data/access_calibration_c6.json` (`bench/access_calibration_build.py`, C6 seulement, faite avant le
tirage). Aucun relevé du corpus 7 n'a été lu. 1 920 accès candidats sur 397 sites, 429 parkings, 539 liens IRVE
exacts ; **0 accès à 0,8 ou plus**, donc la règle R garde le pin partout. Dépôt et empreintes :
`/mnt/project-files/places/corpus7-base/acces-q3h/` (`SHA256SUMS.txt`).
