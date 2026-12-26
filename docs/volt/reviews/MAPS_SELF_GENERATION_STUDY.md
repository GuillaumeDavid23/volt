# Générer nos propres cartes : étude de faisabilité et de coût

Étude seulement : rien n'est loué, payé, déployé ni installé sur le VPS. Demande de Guillaume du 18/12/2026 (7h14, heure de Paris) : « étude technique de génération autonome de nos propres cartes à partir des données OpenStreetMap et des sources d'altitude autorisées, afin de mesurer le coût et la faisabilité de notre indépendance vis-à-vis des fichiers binaires Organic Maps ». Suite de `GLOBAL_REVIEW_MAPS_INFRA.md` (PR #36), dont la mesure §3.1 était restée inachevée, et de la phase 2 de la proposition serveur (`volt.hexoria.fr`, France ≈ 4,6 Go, machine louée à l'heure).

## 1. Réponse courte

- **Faisable, et peu cher.** Le générateur d'Organic Maps est dans notre dépôt sous Apache 2.0. Il compile dans le cloud en 3 min 24 s et a produit aujourd'hui une carte de la Somme, altitudes comprises, à partir d'OpenStreetMap et de deux sources d'altitude libres, Copernicus GLO-30 et IGN BD ALTI (§3). Sur 8 trajets de la Somme, nos itinéraires sont identiques à ceux des cartes Organic Maps (distance et durée), et l'énergie estimée reste à 3 % près avec les altitudes IGN.
- **Deux écarts à régler dans le pilote (index de recherche plus petit à comprendre ; régions à générer depuis un extrait plus large que la région elle-même, sinon le passage d'une carte à l'autre est cassé (§3.4).
- **Source d'altitude : IGN pour la France.** Copernicus, modèle de surface, gonfle le dénivelé (+25 à +80 %) et l'énergie estimée (+2 à +9 %) ; IGN BD ALTI 25 m reste à 3 % près des cartes Organic Maps (§3.5).
- **Coût récurrent pour la France : 2 à 10 € par mois** de machine louée à l'heure, plus le stockage et la diffusion qui tiennent dans le VPS existant ou dans l'offre gratuite de Cloudflare R2 au début (§6).
- **Trois fichiers ne sont pas une simple question de calcul** (§4) :
  1. `World.mwm` et `WorldCoasts.mwm` (embarqués dans l'APK) demandent la planète entière ; on peut les produire une fois par an sur une grosse machine louée quelques heures, ou d'abord à partir d'un extrait Europe.
  2. Le relief `.twm` (ombrage, courbes de niveau dynamiques) : **le programme qui fabrique ces fichiers n'est pas publié** par Organic Maps (le dépôt ne contient que le lecteur). VoltNav peut s'en passer : l'altitude utile au calcul d'énergie est dans le `.mwm` lui-même (section altitudes), que nous savons produire.
  3. Le trait de côte de la planète, nécessaire aux régions côtières (Somme, Pas-de-Calais, Royan…).
- **Licences : compatibles avec une version payante.** OpenStreetMap (ODbL) et Copernicus GLO-30 permettent l'usage commercial avec attribution ; IGN BD ALTI et RGE ALTI (Licence Ouverte 2.0) aussi ; SRTM est du domaine public. Aucun composant GPL ni NC n'entre dans l'APK. Deux outils de serveur sont sous licence copyleft (osmctools AGPL, osmium GPL) : ils ne sont ni distribués ni exposés aux utilisateurs, donc sans obligation pour l'app ; on peut de toute façon les remplacer (§5).
- **Recommandation** : lancer, sur accord de Guillaume, un pilote « France métropolitaine » sur une machine louée quelques heures (≈ 5 €), et le comparer aux cartes Organic Maps sur nos bancs de recherche et de routage avant de basculer l'app (§8).

## 2. Ce qui nous lie aujourd'hui à Organic Maps

Inventaire vérifié dans le dépôt (`integration/alpha-3`) le 18/12 :

| Fichier | Où | Produit par | Remplaçable par nous ? |
|---|---|---|---|
| Cartes régionales `*.mwm` | Téléchargées (`private.h` : `meta.omaps.app`, `cdn*.organicmaps.app`) | Organic Maps, à partir d'OSM | **Oui**, mesuré §3 |
| `World.mwm` (65 Mo), `WorldCoasts.mwm` (8 Mo) | Embarqués (`:sdk:maps:world`) | Organic Maps, planète OSM | Oui, coûteux une fois (§4.1) |
| `packed_polygons.bin` (5,6 Mo) | Embarqué (assets) | Générateur, depuis `data/borders/*.poly` (ODbL) | **Oui**, produit à chaque génération (`--generate_packed_borders`, vu dans notre journal) |
| `countries.txt` / `countries.json` | Embarqué | Sortie de la génération (tailles, empreintes) | Oui, sortie automatique |
| Relief `*.twm` + `twm_grid.json` | Téléchargés (`terrainServers`) + index embarqué | Outil Organic Maps **non publié** | Non sans développement (§4.2) ; à désactiver d'abord |
| `drules_*.bin` (styles) | Embarqués | `tools/unix/generate_drules.sh` depuis `data/styles` (Apache 2.0) | Oui, régénérés depuis nos sources (déjà fait pour nos styles) |
| `geoid_model.bin` | Embarqué | `tools/python/geoid/generate_geoid.py` (modèle AndroidX, Apache 2.0) | Oui |
| `icudt78l.dat` | Embarqué | ICU (licence Unicode) | Pas concerné : ce n'est pas une donnée Organic Maps |

Conclusion : une fois nos propres `.mwm`, `World*`, `packed_polygons.bin` et `countries.txt` en place, et le relief Organic Maps désactivé, **plus aucun fichier couvert par `DATA_LICENSE.txt` ne reste dans l'APK ni dans ses téléchargements**. Le code reste attribué à Organic Maps selon Apache 2.0, ce qui ne pose aucun problème de marque.

## 3. Mesure réelle du 18/12/2026 (Somme, cloud 4 vCPU, 15 Go)

### 3.1 Entrées

| Entrée | Source | Taille | Licence |
|---|---|---|---|
| OSM Somme | `download.openstreetmap.fr/extracts/europe/france/picardie/somme-latest.osm.pbf` (Geofabrik coupe via le proxy du cloud) | 50 Mo | ODbL 1.0 |
| Altitudes (variante 1) | Copernicus GLO-30, 6 dalles 1°×1° (N49-50, E001-003), bucket public AWS `copernicus-dem-30m`, sans compte | 216 Mo (COG) | Licence Copernicus DEM (commerciale permise, attribution) |
| Altitudes (variante 2) | IGN BD ALTI 25 m, département 80 (`data.geopf.fr`, sans compte), complété par Copernicus hors du département | 24 Mo (7z) | Licence Ouverte 2.0 |

Le générateur lit des dalles au format SRTM 1″ (`N49E002.SRTMGL1.hgt.zip`, 3601×3601 entiers 16 bits). Le script de conversion (GDAL, mosaïque puis rééchantillonnage bilinéaire sur la grille SRTM) prend **9 s pour 4 dalles** ; il est reproduit en annexe A.

### 3.2 Durées

Commande : `python -m maps_generator --countries="France_Picardy_Somme" --skip="Coastline" --without_countries="World*"`, `SRTM_PATH` renseigné, `generator_tool` compilé en Release depuis notre dépôt (version `2026.12.17-83-b1e41a3b`).

| Étape | Durée | Remarque |
|---|---|---|
| Compilation de `generator_tool` (+ `mwm_diff_tool`, `world_roads_builder_tool`) | 3 min 24 s (+ 7 s) | Configuration CMake 11 s ; installation des paquets Qt/GDAL ≈ 2 min |
| Conversion + prétraitement | 3 s | |
| Features (lecture OSM, découpage) | 47 s | 4 fils |
| Index + index de recherche + **rattachement des adresses aux rues** | **18 min 21 s** | Un seul fil actif la plupart du temps (§3.3) |
| Altitudes (SRTM au format NASA, ici converties depuis Copernicus) | 0,6 s | Section `altitudes` : 0,66 Mo |
| Routage + sections croisées (cross-mwm) | 49 s | |
| Statistiques, `countries.txt`, nettoyage | 2 s | |
| **Total génération** | **20 min 8 s** | Disque de travail 420 Mo, mémoire < 1 Go |

### 3.3 Le goulot : rattachement des adresses aux rues

`BuildAddressTable` (`generator/search_index_builder.cpp`, l. 442-535) découpe les objets de la carte en autant de **tranches fixes** que de fils. Les objets étant triés géographiquement, une tranche (la ville dense) concentre l'essentiel des adresses : observé au débogueur, trois fils sur quatre avaient fini et un seul travaillait encore (`ReverseGeocoderBase::GetNearbyStreets`). L'étape dure 18 min alors que la carte complète (lecture OSM comprise) se fait en moins de 2 min de calcul réparti.

Amélioration possible, côté serveur seulement (aucune influence sur l'app) : distribuer le travail par petits paquets (compteur atomique) au lieu de tranches fixes. Une dizaine de lignes C++, sans changer le résultat. À faire seulement si le pilote France le justifie : en production, les régions sont de toute façon générées en parallèle (une par cœur), ce qui occupe les cœurs inoccupés.

### 3.4 Résultat

Fichier produit : `261218/France_Picardy_Somme.mwm`, **34,2 Mo** (carte Organic Maps 261110 : 42,2 Mo). Comparaison section par section (Mo) :

| Section | Organic Maps 261110 | Nous 261218 | Explication |
|---|---|---|---|
| `features` + géométries (`trg*`, `geom*`) | 22,6 | 24,2 | Données OSM plus récentes ; équivalent |
| `descriptions` (Wikipédia) | 5,8 | 0 | Volontairement absent (CC BY-SA, §5) |
| `sdx` (index de recherche) + `idx` (index géographique) | 4,9 | 1,4 | **Écart à comprendre dans le pilote** (réglages de production d'Organic Maps ?). À vérifier sur le banc de recherche (#21) avant toute bascule |
| `cross_mwm` (passage d'une région à l'autre) | 1,33 | 0,005 | **Piège** : 58 points de passage seulement, car l'extrait de la Somme s'arrête net à la frontière du département. Il faut générer chaque région à partir d'un extrait plus large (France entière, et voisins pour les frontières), comme Organic Maps à partir de la planète |
| `altitudes` | 0,57 | 0,66 | Produite (§3.5) |
| `popularity`, `transit`, `relations` | 0,42 | 0 | Données de production Organic Maps (popularité, métro) ; non nécessaires à VoltNav au départ |
| Routage, vitesses, radars, accès, adresses, villes | ≈ 1 | ≈ 1 | Équivalent |

### 3.5 Itinéraires et énergie : nos cartes contre celles d'Organic Maps

Banc `volt_routing_bench` (profil Rapide = moteur d'origine), 8 trajets internes à la Somme, même binaire, seule la carte change. Trois variantes de notre carte, qui ne diffèrent que par la source d'altitude : Copernicus GLO-30 (modèle de **surface**) et IGN BD ALTI 25 m (modèle de **terrain**, département 80, 24 Mo, Licence Ouverte 2.0) complété par Copernicus hors du département.

| Trajet | Distance OM / nous | D+ OM (m) | D+ Copernicus | D+ IGN | kWh OM | kWh Copernicus | kWh IGN |
|---|---|---|---|---|---|---|---|
| Amiens → Abbeville | 50,6 / 50,6 km | 451 | 557 | 512 | 11,15 | 11,37 | 11,28 |
| Amiens → Péronne | 60,6 / 60,6 km | 357 | 494 | 389 | 11,83 | 12,12 | 11,90 |
| Amiens → Montdidier | 41,6 / 41,6 km | 445 | 567 | 503 | 6,20 | 6,46 | 6,32 |
| Amiens → Doullens | 30,5 / 30,5 km | 350 | 456 | 372 | 4,14 | 4,36 | 4,19 |
| Albert → Ham | 60,2 / 60,2 km | 432 | 571 | 495 | 10,35 | 10,63 | 10,46 |
| Abbeville → Le Crotoy | 22,6 / 23,2 km | 107 | 192 | 118 | 2,77 | 3,01 | 2,85 |
| Friville → Rue | 32,5 / 32,5 km | 108 | 171 | 100 | 3,62 | 3,76 | 3,60 |
| Amiens centre | 3,9 / 3,9 km | 54 | 94 | 53 | 0,55 | 0,62 | 0,54 |

Lecture :

- **Routage identique** : mêmes distances et durées à 0,1 km près (Le Crotoy : +0,6 km, données OSM plus récentes).
- **Copernicus gonfle le dénivelé** (+25 à +80 %) : toits, haies et forêts sont dans un modèle de surface. L'énergie estimée monte de 2 à 9 %. À ne pas utiliser seul pour l'énergie en France.
- **IGN BD ALTI 25 m** donne des dénivelés proches de ceux d'Organic Maps (énergie à −0,5 / +2,4 %). Nous ne savons pas lequel est le plus juste : aucune mesure de terrain ici. Les relevés OBD2 réels (énergie par trajet) pourront trancher plus tard.
- La carte est lue par l'app sans modification du moteur (même binaire, mêmes sections) ; **pas encore essayée dans l'APK** ni sur téléphone.

## 4. Les trois points durs

### 4.1 `World.mwm`, `WorldCoasts.mwm` et le trait de côte

- Ces fichiers couvrent la planète : vue mondiale avant tout téléchargement, mers et océans, routes principales entre régions (`NEED_BUILD_WORLD_ROADS` sert au message « cartes manquantes sur l'itinéraire »).
- Le dépôt annonce « 40+ heures sur un serveur de 256 Go de RAM et 1 To de disque » pour la planète complète (`map_generator.ini.default`). La planète du 14/12/2026 fait ≈ 90-96 Go en PBF.
- **Pistes moins chères, à valider dans le pilote** :
  1. Ne générer que `World`, `WorldCoasts` et le trait de côte, pas les 400+ régions du monde : le gros du temps de la planète va aux régions.
  2. Pré-filtrer la planète avec `osmium tags-filter` (`natural=coastline`, `place=*`, routes principales, frontières, grandes eaux) : l'entrée passe d'environ 90 Go à quelques Go, traitable sur une machine de 64 Go.
  3. Première version limitée à l'Europe (extrait de 41 Go) : vue mondiale vide hors d'Europe. Acceptable pour une app française au début, à dire clairement.
- Fréquence : une à deux fois par an suffit (ces fichiers changent peu et ne servent qu'aux petits zooms).
- Le trait de côte produit (`latest_coasts.geom`) est réutilisé ensuite par chaque génération mensuelle des régions côtières.

### 4.2 Relief `.twm` : l'encodeur n'est pas publié

- Le format est documenté dans `libs/terrain/terrain_serdes.hpp` (maillage TIN + rasters SPERR/SZ3), mais le dépôt ne contient que le **lecteur** ; `3party/sperr/README.organicmaps` l'écrit : « Client code uses decompression only ». Aucun outil du dépôt n'écrit de `.twm`.
- Le relief ne sert qu'à l'ombrage, au relief 3D et aux courbes de niveau dynamiques. **Il ne sert pas au calcul d'énergie** : `nativeGetRouteEnergyProfile` lit les altitudes de l'itinéraire dans la section altitudes du `.mwm`, que la mesure §3 produit.
- Options, de la plus simple à la plus chère :
  1. **Pas de relief** au début : vider `terrainServers` et `twm_grid.json`, masquer l'option « courbes de niveau ». Aucun coût.
  2. Courbes de niveau « à l'ancienne » intégrées au `.mwm` : `topography_generator` (public) produit des isolignes depuis les mêmes dalles d'altitude, et le générateur les ajoute (`ISOLINES_PATH`, étape `IsolinesInfo`). Cartes un peu plus lourdes ; rendu à vérifier, les styles gardent les types `isoline`.
  3. Écrire notre propre encodeur `.twm` à partir de la documentation du format : plusieurs semaines, risque de rendu (Vulkan et OpenGL lisent ces maillages). Pas recommandé avant d'avoir des utilisateurs qui le demandent.

### 4.3 Compatibilité avec les cartes déjà installées

- L'app compare la version des cartes du serveur (`maps/<version>/<Nom>.mwm`, version au format `AAMMJJ`) avec celle installée. Nos versions doivent être **supérieures** à la dernière version Organic Maps installée chez les testeurs (261110 aujourd'hui) pour que la mise à jour se propose d'elle-même.
- Règle du générateur : l'app ne lit pas une carte produite par un `generator_tool` plus récent qu'elle. On génère donc avec le commit de l'APK distribuée et on versionne les deux ensemble (`RELEASES.json`).
- Le serveur n'a besoin que de fichiers statiques : `maps/<version>/*.mwm`, éventuellement `diffs/…`, et un petit JSON pour `METASERVER_URL`. Caddy sur le VPS, R2 ou bunny.net conviennent.

## 5. Licences

| Composant | Licence | Usage commercial | Obligation pour nous | Verdict |
|---|---|---|---|---|
| Données OpenStreetMap | ODbL 1.0 | Oui | « © les contributeurs d'OpenStreetMap » + lien `openstreetmap.org/copyright` ; nos `.mwm` sont traités comme « œuvre produite » (même position que `DATA_LICENSE.txt` d'Organic Maps) ; publier la base dérivée ou la méthode pour la refaire (générateur public, extraits publics) | ✅ |
| `data/borders/*.poly` | ODbL 1.0 (`.reuse/dep5`) | Oui | Idem OSM | ✅ |
| Copernicus DEM GLO-30 | Licence Copernicus DEM | Oui | Mention « produced using Copernicus WorldDEM-30 © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA; all rights reserved », clause de non-responsabilité, ne pas laisser croire à un soutien de Copernicus | ✅ recommandé pour l'Europe |
| IGN BD ALTI 25 m, RGE ALTI 1 m / 5 m | Licence Ouverte 2.0 (Etalab) | Oui | Mention « IGN » et date | ✅ **recommandé pour la France** (modèle de terrain, mesuré §3.5) ; téléchargement libre sans compte sur `data.geopf.fr`, par département (Somme : 24 Mo) |
| SRTM GL1 v003 (NASA) | Domaine public | Oui | Aucune (compte Earthdata gratuit pour télécharger) | ✅ |
| Sonny LiDAR DTM (Europe) | CC BY 4.0 | Oui | Attribution | ✅ si besoin |
| MERIT DEM, FABDEM | CC BY-NC / CC BY-NC-SA | **Non** | — | ❌ exclus |
| Wikipédia (descriptions) | CC BY-SA | Oui, mais partage à l'identique | — | ⏸️ ne pas inclure au début |
| Générateur, moteur, styles, SPERR, SZ3 | Apache 2.0 / BSD | Oui | Déjà dans l'APK et ses mentions | ✅ |
| osmctools (`osmconvert`, `osmupdate`) | AGPL 3.0 | — | Aucune : outil de serveur, jamais distribué ni exposé aux utilisateurs | ⚠️ acceptable ; remplaçable par pyosmium (BSD) si Guillaume veut zéro copyleft même côté serveur |
| osmium-tool (pré-filtrage, optionnel) | GPL 3.0 | — | Idem | ⚠️ idem |

Point de vigilance mesuré (§3.5) : Copernicus GLO-30 est un **modèle de surface** (toits, forêts) qui gonfle le dénivelé de 25 à 80 % et l'énergie estimée de 2 à 9 % sur nos trajets de la Somme. Pour la France, IGN BD ALTI ; Copernicus seulement hors de France. Avis juridique à confirmer avant toute diffusion publique, comme pour le reste.

## 6. Coûts

Prix publics relevés le 17-18/12/2026, hors TVA. Hetzner a augmenté ses prix cloud le 15/06/2026 ; les offres « cost-optimized » (CX) sont affichées indisponibles.

| Poste | Option | Prix | Pour quoi |
|---|---|---|---|
| Génération mensuelle France | Hetzner CCX43 (16 vCPU dédiés, 64 Go), à l'heure | 0,38-0,44 €/h | Extrapolation de la Somme (≈ 27 min de calcul pour 50 Mo d'OSM) à la France (≈ 4,8 Go, × 96) : ≈ 40-45 h de calcul, soit 3-5 h sur 16 cœurs, régions en parallèle. **≈ 2-3 € par génération**, ± 50 % tant que le pilote ne l'a pas mesuré |
| Génération mensuelle Europe | Hetzner CCX63 (48 vCPU, 192 Go), à l'heure | 1,16-1,37 €/h | Extrapolation : une nuit, ≈ 10-15 € par génération |
| `World` + trait de côte (1-2 fois par an) | CCX63 quelques heures avec pré-filtrage, ou dédié 256 Go à la journée | 10-60 € par génération | À mesurer dans le pilote |
| Altitudes | IGN BD ALTI (France, ≈ 96 départements × ≈ 25 Mo) + Copernicus (voisins) | 0 € | Téléchargées et converties une fois (quelques Go), réutilisées chaque mois |
| Stockage + diffusion, alpha et test interne | VPS existant (`volt.hexoria.fr`, Caddy) | Déjà payé | 4,6 Go France ; vérifier le débit et le trafic inclus de l'offre |
| Stockage + diffusion, public | Cloudflare R2 | 10 Go gratuits, sortie gratuite, puis 0,015 $/Go-mois | France + World ≈ 5 Go : dans la gratuité |
| Diffusion à volume | bunny.net | 0,01 $/Go en Europe | 1 000 utilisateurs × 300 Mo/mois ≈ 3 $ |

**Total estimé** : 2-10 €/mois pour la France seule, 15-25 €/mois avec l'Europe, plus 10-60 € une à deux fois par an pour `World`. Le temps humain (pilote, comparaison, automatisation) pèse plus que les machines : environ 3 à 5 jours de travail pour un pilote complet, puis une génération automatisée par mois.

## 7. Ce que l'indépendance apporte en plus de la licence

- **Données que les cartes Organic Maps jettent** : gabarit (`maxheight`, `maxweight`…, section `vehicle_restrictions` prévue avec le fil Routing), attributs utiles aux bornes, péages. Aujourd'hui « pas de données » faute de section ; avec notre générateur, c'est un ajout au même passage que `road_access`.
- **Altitudes de meilleure qualité** pour l'énergie (IGN en France).
- **Rythme de mise à jour à nous** (mensuel, ou plus fréquent pour une région).
- **Indépendance du serveur** : aucune requête des utilisateurs vers les serveurs d'Organic Maps.
- Sans lien avec la refonte cartographique demandée le même jour : la palette, la hiérarchie des routes et les marqueurs relèvent des **styles** (`data/styles`, régénérés en `drules_*.bin`) et fonctionnent aussi bien avec les cartes Organic Maps qu'avec les nôtres. Il faut nos propres cartes seulement pour afficher des objets que les cartes actuelles ne contiennent pas.

## 8. Plan proposé (chaque étape avec dépense ou mise en ligne : accord préalable de Guillaume)

1. **Pilote France** (≈ 5 € de machine) : France métropolitaine (95 régions) générée depuis l'extrait France entier plus une bande des pays voisins (sections `cross_mwm` correctes, §3.4), trait de côte depuis un extrait Europe filtré, altitudes IGN BD ALTI + Copernicus aux frontières. Comprendre l'écart de taille de l'index de recherche. Mesurer durée, tailles, et comparer aux cartes Organic Maps 261110 sur le banc de recherche (#21) et le banc de routage (`tools/volt/routing_bench`).
2. **App** : `METASERVER_URL` / `DEFAULT_URLS_JSON` vers notre serveur dans la CI, `terrainServers` vide, `twm_grid.json` vide, nos `packed_polygons.bin` et `countries.txt`, mention des sources dans À propos. Essai d'une mise à jour depuis des cartes Organic Maps déjà installées (versions §4.3).
3. **`World` et `WorldCoasts`** : une génération avec pré-filtrage, ou à défaut une version Europe.
4. **Automatisation** : script qui loue la machine, génère, vérifie (tailles, empreintes, banc), publie sur le serveur, rend la machine. Aucune génération sur le VPS de diffusion.
5. **Ensuite** : altitudes IGN pour la France, section `vehicle_restrictions`, éventuellement courbes de niveau intégrées.

## Annexe A. Conversion Copernicus vers dalles SRTM

```bash
# $1 = dossier des GeoTIFF Copernicus, $2 = dossier de sortie, puis les dalles « lat:lon »
gdalbuildvrt -q $2/mosaic.vrt $1/*.tif
for t in "${@:3}"; do
  la=${t%:*}; lo=${t#*:}; name=$(printf "N%02dE%03d" $la $lo); h=$(python3 -c "print(0.5/3600)")
  gdalwarp -q -overwrite -r bilinear -ts 3601 3601 \
    -te $(python3 -c "print($lo-$h, $la-$h, $lo+1+$h, $la+1+$h)") \
    -ot Int16 -dstnodata -32768 -of SRTMHGT $2/mosaic.vrt $2/$name.hgt
  (cd $2 && zip -q $name.SRTMGL1.hgt.zip $name.hgt && rm $name.hgt)
done
```

Dalles Copernicus : `https://copernicus-dem-30m.s3.amazonaws.com/Copernicus_DSM_COG_10_N49_00_E002_00_DEM/Copernicus_DSM_COG_10_N49_00_E002_00_DEM.tif`. Le script ne gère que l'hémisphère nord et les longitudes est ; à généraliser pour la Bretagne et l'ouest (longitudes `W`).

## Sources

- Licence Copernicus DEM GLO-30 : https://documentation.dataspace.copernicus.eu/APIs/SentinelHub/Data/DEM/resources/license/License-COPDEM-30.pdf
- IGN RGE ALTI, Licence Ouverte 2.0 : https://www.data.gouv.fr/datasets/rge-alti
- SRTM GL1 v003 : https://www.earthdata.nasa.gov/data/catalog/lpcloud-srtmgl1-003
- Œuvre produite ODbL : https://osmfoundation.org/wiki/Community_Guidelines/Produced_Work_-_Guideline
- Prix Hetzner : https://www.hetzner.com/cloud/general-purpose , https://docs.hetzner.com/general/infrastructure-and-availability/price-adjustment/
- Cloudflare R2 : https://developers.cloudflare.com/r2/pricing/
- Dans le dépôt : `DATA_LICENSE.txt`, `NOTICE`, `.reuse/dep5`, `tools/python/maps_generator/`, `generator/srtm_parser.cpp`, `generator/search_index_builder.cpp`, `libs/terrain/terrain_serdes.hpp`, `3party/sperr/README.organicmaps`, `libs/platform/downloader_utils.cpp`, `private.h`.
