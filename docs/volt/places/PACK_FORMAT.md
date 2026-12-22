# VoltNav Places : format des packs (schéma 2)

Le schéma 2 **étend** le schéma 1 ([../PLACES_PACK_FORMAT.md](../PLACES_PACK_FORMAT.md)) sans rien changer à
ses tables ni au sens de ses colonnes. Le lecteur natif `libs/search/volt/places.cpp` n'a qu'à accepter
`schema` 1 **ou** 2 (aujourd'hui il refuse tout schéma ≠ 1) et à ignorer les packs dont `meta.kind` n'est pas
`places`. Producteur : `tools/volt/places/voltplaces/pack.py`. Distribution, manifeste et signature : contrat
commun [../DATA_CONTRACT.md](../DATA_CONTRACT.md).

## 1. Fichiers

| Nom | Type (`meta.kind`) | Licence | Obligatoire |
|---|---|---|---|
| `places-FR-80.sqlite.gz` | `places` | CDLA-Permissive-2.0 + Apache-2.0 + Licence Ouverte 2.0 | oui |
| `places-osm-FR-80.sqlite.gz` | `places-osm` (proposé au contrat) | ODbL 1.0 | non ; `meta.requires = ["places/FR-80"]` |

Un pack par zone ISO 3166-2 (département en France), champ `mwm` = région .mwm de référence (contrat). Une
application qui ne connaît pas `places-osm` l'ignore (règle du contrat sur les types inconnus).

## 2. Tables du schéma 1 (inchangées)

`meta`, `place`, `source`, `name`, `synonym`, `fts`, `tri` : voir le schéma 1. Précisions :

- `place.sid` est l'identifiant stable VoltNav `vn:FR-80:0001234` (au lieu de `ov:`/`sirene:` du schéma 1).
  Il n'est jamais réutilisé. Un lieu fusionné garde l'id majoritaire ; l'autre devient un alias (table `alias`).
- `place.id` est un numéro interne au fichier, qui change d'une version à l'autre : ne jamais le stocker.
- `fts.city` contient toutes les communes du lieu (commune déléguée et commune nouvelle, commune SIRENE et
  commune Overture si elles diffèrent).
- `source.license` vaut NULL : la licence est celle du fichier.

## 3. Colonnes ajoutées à `place`

| Colonne | Contenu | Inconnu |
|---|---|---|
| `brand` | clé de marque (`mcdonalds`, `lidl`, voir `data/brands.tsv`) | NULL |
| `postcode`, `citycode` | code postal, code INSEE de la commune | NULL |
| `phone` | E.164 (`+33321…`) | NULL |
| `website` | URL | NULL |
| `status` | `open`, `temp_closed`, `uncertain` (sources contradictoires), `moved` (registre fermé, même entreprise ouverte ailleurs à < 20 km : `attr.moved_to` donne l'id du nouveau lieu) | `open` seulement si une source l'affirme |
| `hours` | `opening_hours` (sous-ensemble OSM) **si la source est sous la licence du fichier** | NULL |

## 4. Tables ajoutées

| Table | Colonnes | Rôle |
|---|---|---|
| `ref` | `place`, `ns`, `id` | identifiants sources : `ovt` (GERS Overture), `siret`, `fuel` (prix-carburants), `osm` (fichier ODbL seulement) |
| `attr` | `sid`, `key`, `value`, `src`, `updated` | faits par lieu avec leur source : `opening_hours`, `fuels`, `services`, `highway`, `drive_through`, `toilets`, `wheelchair`, `maxheight`, `parking_fee`, `ev_charging_nearby`… ; `value` texte ou JSON |
| `category` | `id`, `grp`, `labels` (JSON par langue), `flags` | taxonomie (80 catégories, 6 groupes) ; `flags` : `d` conducteur, `e` VE, `o` ouvert tard |
| `catword` | `word`, `cat` | mots (plié) → catégorie, toutes langues et synonymes : « boulangerie », « bakery », « pain » |
| `alias` | `old`, `new` | ancien id stable → id actuel après une fusion |
| `commune` | `code`, `name`, `folded`, `lat`, `lon`, `population`, `kind` | communes et communes déléguées de la zone, pour « intermarché hesdin » |
| `geo` | R-tree `id`, `minlat`, `maxlat`, `minlon`, `maxlon` | recherche par position, rectangle ou couloir d'itinéraire |
| `charger_link` | `place`, `station`, `dist_m` | jusqu'à 3 stations IRVE à moins de 400 m (distance à vol d'oiseau) ; `station` = `id_station_itinerance` du flux `chargers` |

Attribut `pin` (cœur, depuis le 20/12/2026 soir, `src = 'volt'`) : ce que désigne la position du lieu.

| Valeur | Origine de la position | Usage conseillé |
|---|---|---|
| `lieu` | Overture (Meta, Microsoft, AllThePlaces…), registre des carburants, annuaire service-public | pin utilisable comme destination (avec les candidats d'accès) |
| `adresse` | SIRENE géocodé au numéro, ou BrightQuery seul | adresse postale : sur un grand site, peut être loin de l'entrée client |
| `rue` | SIRENE, numéro non trouvé (position au hasard dans la rue) | ne pas router au pin ; afficher « position approximative » |
| `commune` | SIRENE, rue inconnue (position au hasard dans la commune) | ne pas router au pin ni l'afficher comme position |
| `douteuse` | Foursquare seul dans Overture | souvent périmé ou décalé : avertir, ne pas router sans confirmation |

Mesure (corpus de 100 sites complexes relevés à la main par le fil Maps, 20/12, cas difficiles donc pessimiste) :
pins faux 1/63 pour Overture hors Foursquare, 4/16 Foursquare seul, 6/17 SIRENE seul. `conf` reste la
confiance d'existence du lieu, `pin` la précision de sa position : ce sont deux choses distinctes.

Valeur `releve_ortho` (depuis q3e) : position relevée à la main sur l'orthophoto IGN BD ORTHO (Licence Ouverte
2.0, attribution « IGN, BD ORTHO » ajoutée à `meta.sources`), au bureau et non sur le terrain. Elle vient du
fichier de données `voltplaces/data/verified_positions.tsv` (daté, aucune exception dans le code). Attributs
associés (`src = 'volt'`) : `pin_source` (méthode et date), `pin_original` (`[lat, lon]` remplacé),
`entrances` (`[[lat, lon], …]` entrées client relevées). Une ligne sans position = pin jugé incohérent, bon lieu
non trouvé : `pin = douteuse` et `pin_source` dit pourquoi.

Attribut `upstream` (cœur, `src = 'volt'`) : liste JSON des jeux de données amont d'Overture qui décrivent le
lieu, fusions comprises (`["AllThePlaces","meta"]`). Sert à l'audit des licences et à l'option de génération
`--exclude-upstream`.

Fichier `places-osm` seulement :

| Table | Colonnes | Rôle |
|---|---|---|
| `access` | `sid`, `kind`, `lat`, `lon`, `conf`, `way`, `note` | points d'accès voiture candidats : `parking_entrance`, `parking`, `road`, `parking_gate` ; `conf` 0-1 ; `note` : `oneway`, `dual_carriageway`, `road_between` |
| `link` | `sid`, `ns`, `id` | lieu du cœur ↔ objet OSM |

**Accès multiples (étude « destinations automobiles », accord Maps + Places du 21/12/2026, pas encore produit).**
Un lieu = une liste d'accès ; l'itinéraire choisit l'accès, on n'impose pas une destination unique quand un site a
plusieurs accès clients légitimes. Colonnes ajoutées à `access`, toutes **nullables** (un lecteur actuel les ignore) :

| Colonne | Valeurs |
|---|---|
| `use` | `client`, `livraison`, `personnel`, `borne` (NULL = inconnu, traité comme `client` probable) |
| `dir` | `entree`, `sortie`, `les_deux` |
| `carriageway` | aires d'autoroute : chaussée et sens d'où l'accès est atteint (`A16 sud`), sinon NULL |
| `src` | `osm`, `maps` (calcul sur nos cartes), `ortho` (relevé orthophoto IGN), `irve`, `volt` |
| `verified` | date de la dernière vérification, NULL si calculé seulement |

Règle de couche : un accès calculé sur OSM ou sur nos cartes (dérivées d'OSM) va dans `places-osm` ; le cœur reçoit
une table `access` de même schéma **seulement** pour les accès sans donnée OSM (relevés sur orthophotographie IGN,
position d'une station IRVE). Rien n'est activé par défaut sans mesure sur le corpus préenregistré de l'étude.

`parking_gate` (depuis le 20/12/2026 soir, option `--parking-gates` du build) : porte du parking client calculée
par le fil Maps (intersection d'une voie publique et du contour d'un parking OSM public ou clients à moins de 60 m
du pin). Gardée seulement quand la voie la plus proche du pin ne passe pas déjà dans ce parking (10 880 lieux
en 80/62). `way` = id OSM du parking ; `note = road_between` quand une voie coupe la ligne porte → pin (souvent
l'allée du site, parfois le parking d'en face). `conf` 0,6 : **jamais au-delà de « accès probable »**.

Attribut `pin_on_road` (fichier `places-osm`, `src = 'osm'`, depuis le 20/12/2026 soir) : le pin tombe sur la
chaussée (`carriageway`) ou sur un giratoire, anneau ou îlot central (`roundabout`). Règle générique, sans
exception par établissement : distance du pin à l'axe d'une voie inférieure à sa demi-largeur type (autoroute
10 m, voie express 8 m, primaire 6 m, secondaire 5 m, tertiaire 4 m, bretelles 3,5 à 5 m, desserte 3 m), ou pin
à moins de 6 m d'un anneau, ou pin à l'intérieur d'un giratoire fermé. Depuis q3d, la valeur vient du fichier du fil Maps
(`build --pin-on-road`, propriétaire unique de la géométrie) : liste séparée par des virgules de `roundabout`,
`carriageway`, `median` (entre deux chaussées opposées). Usage (règle du fil Maps) : pour `roundabout`, `median`, et
`carriageway` hors parkings et bornes, ne pas dépasser le niveau « route atteignable à proximité » et afficher
« accès à vérifier » tant que la position n'est pas corrigée. Mesuré sur le cœur q3 80/62 (59 224 lieux) : 128 `roundabout`, 4 876 `carriageway`. Quick
Abbeville est détecté `roundabout`. La règle `carriageway` sur les voies de desserte reste large (pins
d'adresse posés sur l'axe de la rue) : à confirmer avec le fil Maps sur ses 100 sites avant d'en faire un refus.

Attribut `pin_check` (fichier `places-osm`, `src = 'osm'`, depuis q3e) : position incohérente pour un lieu qui
est un bâtiment (commerces, restauration, carburant, garages, services, hôtels, musées…). `open_land` = pin dans
un champ, une prairie, un bois, un verger ou l'eau (polygones OSM fermés ; pelouses exclues) ; `no_building` =
aucun bâtiment OSM à moins de 80 m. Mesure (corpus d'accès du fil Maps) : corpus 1 (réglage) 1 pin faux sur 11
détecté, 0 fausse alerte sur 89 ; corpus 2 (vu pendant l'exploration, donc pas tout à fait neutre) 3 sur 4,
0 sur 46. Les autres pins faux du corpus 1 sont des adresses SIRENE déjà marquées `rue`, `commune` ou `adresse`.
Usage : traiter comme `pin = douteuse` (jamais « accès probable », afficher « position à vérifier »).

Portes de parking (`parking_gate`) : **absentes des packs depuis q3e**. Sur deux corpus aléatoires du fil Maps,
aucune règle de porte ne bat le pin seul (corpus 2 : porte 39/45, pin 40/45 ; corpus 3 : porte 35/44, pin 36/44,
grandes surfaces seulement 33/44). L'option `--parking-gates` reste dans le code (limitée aux supermarchés,
hypermarchés, bricolage, jardinerie, ameublement) pour une future règle validée.

Pins faux du corpus 3 (jamais vu avant la mesure) : la détection `pin_check` n'en attrape aucun sur 7. Elle trouve
les pins perdus en campagne (champ, bois, aucun bâtiment), pas les pins sur le mauvais bâtiment d'une zone bâtie.

Dans `places-osm`, la table `place` contient les lieux connus d'OSM seulement (`flags` 256), avec des ids
`vn:` du même registre ; `attr` contient aussi les faits OSM des lieux du cœur (clé `sid` du cœur).

Horaires La Poste (ODbL, depuis le 20/12/2026), dans `attr` du fichier `places-osm` avec `src = 'laposte'`, sur
le `sid` du bureau de poste du cœur (ou d'un lieu de la couche, `sources = 'La Poste'`, quand le cœur n'a pas ce
point de contact) :

| `key` | Valeur |
|---|---|
| `opening_hours` | semaine régulière, sous-ensemble OSM (déduite du calendrier jour par jour ; absente si la semaine n'est pas régulière) |
| `hours_exceptions` | JSON `[{"date": "2026-12-25", "hours": "off"}, …]` : jours qui diffèrent de la semaine régulière |
| `hours_valid_until` | dernière date du calendrier publié : **au-delà, ne plus afficher l'horaire** |
| `hours_source` | « La Poste AAAA-MM-JJ » (date de lecture) |
| `postal_point` | `bureau`, `agence`, `relais`, `partenaire` |
| `laposte_id` | identifiant du point de contact La Poste |

Un même `sid` peut donc avoir `opening_hours` venant d'OSM et de La Poste : préférer `src = 'laposte'` tant que
`hours_valid_until` n'est pas passé (source officielle, datée).

### 4 bis. Parkings, accès et bornes (proposition q3h, contre-expertise du 21/12/2026, pas encore produite)

Objectif : un parking peut servir plusieurs lieux, un lieu peut avoir plusieurs entrées ; le commerce, le parking,
ses accès et les bornes sont des objets distincts. Les mesures des sources sont dans `ACCESS_SOURCES.md`.
Mêmes tables dans les deux fichiers ; une ligne va dans le cœur ou dans `places-osm` **selon sa provenance**
(OSM, cartes dérivées d'OSM, base nationale des stationnements = ODbL → `places-osm` ; orthophoto IGN, BD TOPO,
IRVE = Licence Ouverte → cœur). Une ligne n'est jamais faite de deux provenances de licences différentes.

| Table | Colonnes | Rôle |
|---|---|---|
| `lot` | `lid`, `kind`, `name`, `lat`, `lon`, `cap`, `height_max`, `cond`, `src`, `src_id`, `src_date`, `license` | un parking ou une aire : `kind` = `client`, `public`, `couvert`, `aire_service`, `station_recharge` ; `lat`/`lon` = centre du parking (jamais une entrée) ; `cond` = `libre`, `clients`, `abonnes`, `reserve`, NULL |
| `lot_access` | `aid`, `lid`, `lat`, `lon`, `dir`, `use`, `carriageway`, `restrict`, `src`, `src_id`, `src_date`, `license`, `verified`, `conf`, `conf_bucket` | une entrée ou sortie du parking ; `restrict` = liste JSON (`barriere`, `hauteur:210`, `horaires`, `peage`, `bdtopo_ayants_droit`) ; `conf` = probabilité calibrée (ci-dessous) ; `conf_bucket` = famille de calibrage |
| `place_lot` | `sid`, `lid`, `role`, `src`, `conf` | lien lieu ↔ parking, plusieurs par lieu et par parking ; `role` = `dedie`, `partage` (centre commercial), `public_proche`, `borne` |
| `charger` | `irve_id`, `lid`, `sid`, `lat`, `lon`, `implantation`, `cond`, `src_date` | station IRVE comme objet à part ; sa position n'est **jamais** un accès |

Identifiants : `lid` et `aid` sont stables (`vn:FR-80:L0000001`, `vn:FR-80:A0000001`), numérotés par le registre
de la zone dans leurs propres suites, comme les lieux (ID_STABILITY.md).

Confiance : `conf` = part des accès de la même famille (`conf_bucket`, par exemple `osm_gate`, `ortho_verified`)
trouvés à moins de 30 m d'une entrée client vérifiée sur les corpus de développement, avec son intervalle dans
`meta.access_calibration` (`{"osm_gate": {"n": 33, "ok": 16, "p": 0.48, "ci95": [0.33, 0.65]}}`). Mesure du 21/12
sur C6 : `osm_gate` 0,48 ; seul `ortho_verified` est au-dessus de 0,8. Règle proposée au lecteur et au routeur :
un accès sous le seuil fixé par l'étude n'est jamais préféré au pin pour gagner du temps ; parmi les accès au-dessus
du seuil, le choix se fait au temps de trajet.

Repli : `place.lat`/`lon` (le pin) ne change jamais à cause de cette table ; un lieu sans `place_lot`, ou un
lecteur qui ignore ces tables, garde exactement le comportement de q3g. La table `access` actuelle reste lue telle
quelle tant que le lecteur ne connaît pas `lot_access`.

Non produit : commerces de rue (le pin y réussit déjà, voir ACCESS_SOURCES.md §2).

## 5. `flags`

| Bit | Sens |
|---|---|
| 2 | confirmé par un registre officiel ouvert (SIRENE actif, prix-carburants) |
| 4 | confiance Overture < 0,5, gardé grâce à un registre |
| 8 | registre seul (position = adresse géocodée) |
| 16 | sources contradictoires sur l'ouverture : afficher `meta.possibly_closed_label` |
| 32 | fermé temporairement |
| 64 | absent des dernières sources, gardé pendant 45 jours : afficher `meta.stale_label` |
| 128 | aucun vrai nom connu : `name` = libellé de catégorie |
| 256 | OSM seulement (fichier `places-osm`) |

## 6. `meta`

Valeurs JSON. Clés : `kind`, `schema` (2), `format_schema`, `region` et `zones` (`FR-80`), `mwm`, `version`
(jour de génération), `source_date` (date des sources, obligatoire au contrat), `generated`, `places`,
`sources` (liste nom, licence, attribution), `license` (SPDX), `attribution` (texte affiché),
`unverified_label`, `possibly_closed_label`, `stale_label`, `lang`, et `requires` pour `places-osm`.
`profile` (si le build en reçoit un) : `{"name": "alpha" | "commercial", "excluded_upstream": [...]}`. `commercial`
= distribution sans AllThePlaces (LICENSES §5) ; `alpha` = toutes les sources, référence des bancs.
`build` (à partir de q3h) : identifiant de génération `AAAA-MM-JJ-xxxxxxxx`, le même dans le cœur et dans sa couche
`places-osm` d'une zone. Le lecteur n'associe la couche ODbL à son cœur que si les deux `build` sont égaux ; sinon il
ouvre le cœur seul (comportement « sans couche OSM », vérifié par l'Application sur q3g) et signale l'écart. Absent
des deux fichiers (packs jusqu'à q3g inclus) = rien à comparer, accepté. `validate.py` refuse une génération dont une
couche n'a pas le `build` de son cœur ou n'a pas de cœur.

## 7. Compatibilité et contrôle

- SQLite ≥ 3.43 pour FTS5 `contentless_delete` (déjà requis par le schéma 1 ; le moteur natif embarque SQLite).
- Toute colonne ou table ajoutée plus tard est facultative pour le lecteur. Un changement de sens incrémente
  `schema`.
- Normalisation `fold` identique à `FoldForSearch` (schéma 1).
- Avant publication, `validate.py` refuse un pack si : schéma ou `meta` incomplets, `PRAGMA integrity_check`
  en échec, id stable en double, nombre de lieux hors ±15 % de la version publiée (sauf `--accept-change`),
  ou banc de recherche minimal en régression.
