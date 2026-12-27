# Indépendance cartographique de VoltNav vis-à-vis d'Organic Maps (Alpha 6)

État au 22/12/2026, soir. Demandes de Guillaume du 22/12, 19h05 à 19h15 (heure de Paris) : nos propres fichiers
binaires, aucun téléchargement résiduel vers Organic Maps (OM), les licences et la provenance de chaque fichier, ODbL,
puis la Belgique et le Luxembourg, et une chaîne industrialisée.

Pourquoi c'est bloquant : `DATA_LICENSE.txt` (« Organic Maps Binary Data License ») couvre les `.mwm`, les `.twm`,
`packed_polygons.bin` « et les autres `.bin` ». Elle interdit tout rebranding sans accord écrit d'OM. Le code reste
sous Apache-2.0 (`.reuse/dep5`), et nous le gardons avec ses mentions.

## 1. Verdict fichier par fichier (APK/AAB et iPhone, même `data/`)

| Fichier | Origine aujourd'hui | Verdict | Action |
|---|---|---|---|
| World.mwm | OM (binaire, DATA_LICENSE) | **bloquant** | remplacé par le nôtre (§2), SHA 6ba56bf7… |
| WorldCoasts.mwm | OM (binaire, DATA_LICENSE) | **bloquant** | remplacé par le nôtre (§2), SHA 82604df8… |
| packed_polygons.bin | OM (binaire, DATA_LICENSE) | **bloquant** | produit par nous depuis `data/borders` (ODbL), SHA 87effb82… |
| countries.json | OM, puis catalog_countries.py (s/h de nos 89 régions + 1 072 feuilles de repli vers le CDN d'OM) | **bloquant** | catalogue France seule : 89 régions + World + WorldCoasts (§3) |
| Cartes régionales 261220 (89) | générées par nous (OSM 18/12 + IGN BD ALTI + Copernicus GLO-30 en bord de dalle) | conformes, à garder | ODbL : mentions + fichier de licence servi avec les cartes (§4) |
| Relief `.twm`, twm_grid.json | CDN OM (terrain 261104) | **bloquant tant qu'il est téléchargé** | courbes retirées par le fil Application (c9ec27da) ; ne plus embarquer twm_grid.json |
| drules_*.bin | compilés depuis `data/styles` (Apache) | acceptable | les recompiler dans notre CI et noter le SHA, pour qu'ils soient bien notre production |
| geoid_model.bin | tools/python/geoid depuis AndroidX (Apache) | acceptable | — |
| icudt78l.dat | ICU (licence Unicode) | acceptable | mention ICU dans les licences |
| shaders_pack.spv | compilé depuis nos shaders (Apache) | acceptable | — |
| classificator, types, categories, countries-strings, sound-strings, symbols | dépôt (Apache) | acceptable | — |
| Polices Noto, DejaVu, Droid, Roboto, Padauk, Jomolhari | OFL, Bitstream Vera, Apache | acceptables | citées dans copyright.html |
| 06_code2000.ttf | shareware, payant par utilisateur | **interdit** | retiré (fil iPhone, 5db0e8b5) |
| 05_khmeros.ttf | LGPL 2.1 | contraire à notre règle « pas de GPL » | remplacé par Noto (5db0e8b5) |
| organic_maps_emoji.ttf | SVG du dépôt (data/organic_maps_emoji) | Apache-2.0 (`Files: *`) | — |

Hors fichiers embarqués, toujours chez OM : liens FAQ et partage `omaps.app`, OAuth OSM et identifiant Kayak d'OM dans
private.h. Ce ne sont pas des téléchargements automatiques, mais il faut les retirer ou les remplacer avant toute
diffusion publique (fil Application).

## 2. World, WorldCoasts et packed_polygons.bin produits par nous

`tools/volt/maps_pipeline/build_world_fr.sh` (mesuré dans le cloud, 4 vCPU) :
- Entrées : extrait OSM France openstreetmap.fr (données du 17/12 02:29 UTC, ODbL), filtré aux objets que garde World
  (osmium tags-filter, 5 min, 346 Mo) ; côtes France du dépôt (`assets/coasts-france`) ; `data/borders`.
- World + WorldCoasts : 36 min, pic 3,9 Go de RAM. Deux correctifs de chaîne : `VOLT_ALL_BORDERS` vaut aussi pour une
  construction World seule, et `world_roads_builder` ignore les routes coupées par le bord de l'extrait.
- Résultat : World 905 Ko (celui d'OM fait 65 Mo pour le monde entier), WorldCoasts 95 Ko, avec le graphe
  `routing_world`.
- Recherche sur World seul, 21 villes depuis un point de la Somme : les 18 villes françaises et Genève sont trouvées en tête ;
  Bruxelles et Madrid ne le sont pas, ce qui est normal ici. OM trouve 20 des 21 villes : il manque Royan.
- packed_polygons.bin France (89 polygones, ceux de countries.json 261220) : 1 min. La version monde produite de la même
  façon donne la même région qu'OM sur 99,9 % de 40 000 points tirés au hasard (écarts au bord des frontières,
  simplification).
- **Non essayé** : rendu dans l'app (démarrage sans carte régionale, faible zoom, appui hors de France). C'est à faire
  sur émulateur, avec la prochaine APK.
- Fichiers et SHA-256 : `/mnt/project-files/maps-pilot/play/`.

Après la France, World se reconstruit depuis la planète sur le PC (environ 85 Go de disque) pour couvrir l'Europe ; la
même commande sert, avec la planète en entrée.

## 3. Catalogue France seule

Une région que nous n'hébergeons pas ne doit plus apparaître ni être téléchargée (consigne : désactiver plutôt que
basculer sans le dire). La solution la plus courte :
- countries.json = sous-arbre France (89 feuilles) + World + WorldCoasts, avec les s/h de nos fichiers ;
- packed_polygons.bin France, cohérent avec cet arbre (un point hors de France n'appartient à aucune région : pas de
  proposition de téléchargement) ;
- une nouvelle version de publication (les 89 fichiers 261220 inchangés + nos World/WorldCoasts), signée sur le PC et
  publiée sur le VPS **avec l'accord de Guillaume**. Aucune régénération des 261220.

## 4. Mentions et ODbL

- Nos `.mwm` sont des bases dérivées d'OSM : elles sont distribuées sous ODbL 1.0. Mentions sur la carte et dans
  « À propos » : « © les contributeurs d'OpenStreetMap », avec un lien vers openstreetmap.org/copyright.
- Altitudes : « IGN – BD ALTI 25 m, éditions 2019 à 2023 » (Licence Ouverte 2.0, compatible ODbL) et, pour les bords de
  dalle hors de France, la phrase Copernicus DEM (© DLR e.V. 2010-2014 et © Airbus Defence and Space GmbH 2014-2018,
  fourni dans le cadre de COPERNICUS par l'Union européenne et l'ESA).
- Servir un fichier `LICENSE` à côté des cartes (ODbL, sources et dates, outil de génération public), et le citer dans
  le catalogue.
- Le code d'Organic Maps reste cité (Apache-2.0, NOTICE). La mention « Fichiers de cartes : © Organic Maps » est retirée
  en même temps que les fichiers d'OM, pas avant.

## 5. Relief

- Énergie : les altitudes viennent de la section `altitudes` de nos mwm (IGN en France). Rien ne dépend d'OM et rien ne
  change.
- Affichage (ombrage, courbes) : coupé dans la première version Google Play (consigne de Guillaume, 19h08). Format
  retenu avec le fil carte : garder le `.twm` v3 que lisent Android et iPhone ; le fil carte écrit l'encodeur, et la
  chaîne cartes lui fournit des dalles d'altitude neutres (GeoTIFF, avec précision et licence) par pays.
- Sources par pays, licences à vérifier une par une avant tout usage :
  - France : IGN BD ALTI (déjà utilisé) ;
  - Luxembourg : MNT LiDAR de data.public.lu ;
  - Wallonie : MNT LiDAR 2021-2022 du SPW ;
  - Flandre : DHMV II.
  Copernicus GLO-30 et SRTM ne servent que de repli (Copernicus gonflait le D+ de 25 à 80 % par rapport à IGN dans
  l'étude du 18/12).

## 6. Belgique et Luxembourg

Elles suivent la France : extraits Geofabrik ou openstreetmap.fr, mêmes étapes que la France, altitudes nationales
(§5), puis contrôle du raccordement à la France (banc des frontières, 12 trajets belges déjà rejoués sur le catalogue
mixte, tous OK). À mesurer d'abord dans le cloud (RAM, durée), puis à lancer sur le PC.

## 7. Génération sur le VPS (étude, rien n'est lancé)

VPS IONOS 6-8-240 : 6 cœurs, 8 Go de RAM, 240 Go de disque, partagés avec d'autres sites. Mesures réelles :
- France sur le PC : pic 7,6 Go par zone (12,8 Go dans le cloud pour l'étape des objets de la zone 1), environ 45 Go
  de disque au plus fort, environ 1 h 55 par zone sur 17 zones ;
- World depuis la planète : environ 85 Go de disque, plus de 12 Go de RAM pour les côtes ;
- World France ce soir : 3,9 Go.

Conclusion : la France et World planète ne tiennent pas dans 8 Go partagés sans risquer les autres sites. La
Belgique, le Luxembourg et les petites mises à jour pourraient y tenir avec une limite mémoire (cgroup, environ 4 Go) et
une priorité basse ; c'est à confirmer par une mesure dans le cloud avant toute installation. La recommandation reste :
générer sur le PC, publier et vérifier sur le VPS.
Relevé à faire par Guillaume, en lecture seule, regroupé avec les autres fils : `df -h / ; free -m ; nproc ;
uptime ; docker stats --no-stream`.

## 8. Côtes de World (23/12)

La mer de World/WorldCoasts s'arrêtait au rectangle des côtes France (-6..10° E, 41..52° N) : rectangles visibles à
l'échelle du pays. Côtes recalculées par `assets/build_coasts.sh` sur les côtes OSM de la planète avec
`VOLT_COAST_RECT=-14,35,20,60` (1 h 38, 11,8 Go de mémoire, 4 cœurs), puis `build_world_fr.sh` avec
`VOLT_COASTS_DIR` (1 h 12, 3,7 Go). WorldCoasts passe de 95 Ko à 532 Ko, World 905 Ko. Les côtes (144 Mo en xz) ne sont
pas dans le dépôt : `/mnt/project-files/maps-pilot/coasts-west-europe/` (SHA256SUMS : geom c993fcdd…, rawgeom
112e3e10…). Même source et même licence (OpenStreetMap, ODbL).
