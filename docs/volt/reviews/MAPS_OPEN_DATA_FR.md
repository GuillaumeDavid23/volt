# Enrichir les cartes VoltNav avec des données ouvertes françaises

Étude du 20/12/2026 (fil cartographie, campagne de nuit). Rien n'est intégré : c'est un tri des sources, avec
leur licence et leur fraîcheur vérifiées en ligne le 19-20/12/2026, et ce qu'elles apporteraient à nos cartes
(générées depuis OpenStreetMap, licence ODbL, voir `MAPS_PILOT_FRANCE.md`).

## Compatibilité des licences

La plupart des données publiques françaises sont sous **Licence Ouverte / Open Licence 2.0** (Etalab) :
réutilisation libre, y compris commerciale, avec mention de la source et de la date. Elle est compatible avec
une version payante de VoltNav et avec une base sous ODbL : on peut combiner les deux à condition de citer
chaque source (« © contributeurs OpenStreetMap », « IGN », « Base Adresse Nationale », etc.) dans l'écran des
crédits et sur le site. Rien ici n'est GPL ni NC.

Point d'attention : une donnée issue d'OSM reste sous ODbL une fois fusionnée. Nos fichiers `.mwm` sont donc
une base dérivée ODbL ; les données Licence Ouverte qu'on y ajoute n'imposent rien de plus.

## Sources retenues, par apport

| Source | Licence | Fraîcheur constatée | Apport pour VoltNav | Priorité |
|---|---|---|---|---|
| BD ALTI 25 m (IGN) | LO 2.0 | stable, millésimes 2020-2023 par département | **déjà utilisée** : altitudes des cartes (énergie) | fait |
| MNT LiDAR HD (IGN) | LO 2.0 | dalles 1 km au pas de 50 cm, couverture métropole visée fin 2026, maj 30/09/2026 | pentes fines (ponts, trémies, côtes courtes) ; à rééchantillonner, volumineux | basse : le 25 m suffit au modèle d'énergie, à mesurer avant |
| Base Adresse Nationale (BAN) | LO 2.0 | mise à jour 18/12/2026, fichier CSV rafraîchi en continu | **recherche d'adresses** : numéros absents d'OSM, adresses rurales | **haute** |
| BD TOPO (IGN), thème transport | LO 2.0 | éditions trimestrielles + différentiel ; BD TOPO Express hebdomadaire ; maj 12/11/2026 | contrôle des sens uniques, des terre-pleins, de la hiérarchie des routes ; détecter les écarts avec OSM | moyenne : outil de contrôle, pas de fusion automatique |
| IRVE statique (QualiCharge) | LO 2.0 | maj 19/12/2026 | bornes : déjà le socle de l'app | fait (fil Application) |
| IRVE dynamique (QualiCharge, fichier `qualicharge-irve-dynamique`) | LO 2.0 | maj 19/12/2026, rythme non documenté | état des points de charge ; à n'afficher que comme « signalé », jamais certain | à étudier par le fil Application |

## Mesure : ce que la BAN apporterait à la recherche (20/12, cloud)

200 adresses tirées au hasard dans la BAN (100 Somme, 100 Pas-de-Calais, graine 2026, jeu distinct du banc de
387), cherchées avec `volt_search_bench` depuis un point à 5,5 km, réussite si le résultat est à moins de 100 m :

| Cartes | En tête | Dans les 5 premiers | Trouvée |
|---|---|---|---|
| Nos cartes (261218) | 56 % | 65 % | 68 % |
| Organic Maps (261110) | 56 % | 65 % | 68 % |

Nos cartes font jeu égal avec celles d'Organic Maps : l'écart vient des données, pas de la génération. Sur les
65 adresses non trouvées, 51 tombent sur la bonne rue mais sans le numéro (absent d'OpenStreetMap), et
plusieurs autres sont des écritures voisines (« Saint Vinocq » / « Saint-Vinocq »). Un paquet BAN récupérerait la
plupart de ces cas. Fichiers : `ban_200.tsv` et résultats dans project-files `maps-pilot/nuit-20dec/`.

## Comment les intégrer sans fragiliser la chaîne

1. **BAN dans la recherche** (proposition) : un paquet d'adresses par région construit à côté du `.mwm`
   (même découpage que `data/borders`), comme le Places Engine. La BAN ne touche pas le routage, donc aucun
   risque sur les itinéraires. Contrôle : le banc de 387 adresses (`bench_addresses_387.tsv`) doit monter, sans
   régression du top 1 (86 % aujourd'hui sur nos cartes).
2. **BD TOPO comme contrôle, pas comme source de routage** : comparer chaque mois les sens uniques et
   les chaussées séparées d'OSM avec la BD TOPO sur la Somme et le Pas-de-Calais, et sortir une liste d'écarts
   à vérifier. Aucune modification d'OSM sans vérification terrain (consigne du 19/12) ; nos cartes suivent OSM.
3. **Altitudes** : garder IGN 25 m + Copernicus hors de France (`assets/build_altitudes.sh`). Le LiDAR HD ne vaut
   la peine que si une mesure OBD2 montre une erreur d'énergie liée aux pentes courtes.

## Écartées

- Données d'autres GPS (TomTom, HERE, Google) : propriétaires.
- Overture Maps, thème transport : dérivé d'OSM (ODbL), n'apporte rien de plus que la planète OSM.
- Copernicus DEM en France : c'est un modèle de surface (arbres, bâtiments) ; il gonflait le dénivelé de 25 à
  80 % dans le pilote. On ne l'utilise que hors de la couverture IGN.

## Sources consultées

- [BD TOPO, data.gouv.fr](https://www.data.gouv.fr/datasets/bd-topo)
- [Base Adresse Nationale, data.gouv.fr](https://www.data.gouv.fr/fr/datasets/base-adresse-nationale/)
- [MNT LiDAR HD, data.gouv.fr](https://www.data.gouv.fr/fr/datasets/mnt-lidar-hd/)
- [IRVE données ouvertes (QualiCharge), data.gouv.fr](https://www.data.gouv.fr/datasets/infrastructures-de-recharge-pour-vehicules-electriques-donnees-ouvertes)
- [RGE ALTI, data.gouv.fr](https://www.data.gouv.fr/datasets/rge-alti)
