# Contrat des données hors ligne de VoltNav (manifeste v2)

Ce contrat est commun aux trois chantiers : **Maps** produit les cartes `.mwm` (relief inclus) et la table des zones, **Places** produit les
packs de lieux (POI), **Application** produit les packs d'adresses (BAN) et de bornes, et les télécharge tous avec un
seul gestionnaire. Un producteur qui a besoin d'autre chose propose une modification de ce document ; aucun format
parallèle. Version du contrat : **2** (le schéma 1, jamais
publié, n'est plus lu ; détails côté téléphone : [DATA_PACKS.md](DATA_PACKS.md)).

## 1. Régions et zones

- La **région de référence** est la région de carte Organic Maps (`France_Picardy_Somme`, `Belgium_Hainaut`) :
  c'est ce que l'utilisateur choisit, dans l'arbre `countries.json` qui découpe déjà toute l'Europe. Le gestionnaire
  de téléchargements ne crée pas de second sélecteur.
- Chaque fichier de données déclare `mwm` : la liste des régions de carte qu'il couvre. C'est le champ de filtrage.
- Il déclare aussi `zones` : codes **ISO 3166-2** (`FR-80`, `BE-WHT`, `DE-NW`) ou **ISO 3166-1** pour un petit pays
  (`LU`, `MC`), utilisés pour nommer les fichiers (`places-FR-80`), les afficher et les produire. France
  métropolitaine = département (`FR-2A`/`FR-2B` pour la Corse ; `FR-75` pour Paris, `FR-75C` accepté à la lecture).
- La correspondance zone ↔ régions de carte est la table `zones.json` (§2), tenue par le chantier Maps
  (`tools/volt/maps_pipeline/zones.json`, outil `zones_table.py` : `{"zones": {"FR-80": {"name", "country", "mwm", "share"}}}`) :
  `FR-80` → `France_Picardy_Somme` ; `FR-44` → deux régions (Nantes, Saint-Nazaire). Un fichier qui couvre une région
  partagée par deux zones est listé une fois et téléchargé une fois (§4).
- Un fichier couvre **une zone** par défaut. Un fichier multi-zone (ex. lot BAN `FR-80`+`FR-62`) est permis mais ne
  coexiste jamais avec des fichiers mono-zone du même type pour les mêmes zones.
- **Régions voisines (une seule règle, cartes et packs)** : les régions de carte autour d'une position sont celles
  qui contiennent des points échantillonnés dans le rayon choisi (`libs/ev` `fr.hexoria.volt.ev.maps` :
  `NearbyRegions.samplePoints` puis `rank`, rayon `NearbyRadius`, lot `MapBatchPlan` ; écran
  `VoltNearbyMapsActivity`). Un pack (lieux, adresses, prix des carburants régionaux) n'a pas de règle à lui : il suit
  les régions retenues par son champ `mwm`. Le rayon par défaut (25 km, proposition 50 km en Wi-Fi) est une décision
  produit du chantier testeurs ; iOS reprend la même règle depuis `libs/ev`.

## 2. Catalogue et serveur (statique, HTTPS, un seul serveur)

```
https://volt.hexoria.fr/catalog.json (+ .sig)              catalogue racine, petit, signé
https://volt.hexoria.fr/maps/<AAMMJJ>/countries.json       cartes : format natif d'Organic Maps (taille s, BLAKE3 h)
https://volt.hexoria.fr/packs/<pays>/manifest.json (+ .sig) packs d'un pays (adresses, lieux, bornes)
https://volt.hexoria.fr/packs/<pays>/<kind>/<fichier>      fichiers immuables, nom = contenu + version
https://volt.hexoria.fr/zones.json                         table zones ↔ régions de carte
```

- **Deux téléchargeurs bas niveau, un seul pilote.** Les cartes restent téléchargées par le stockage natif d'Organic
  Maps (version entière `AAMMJJ`, contrôle `h`, reprise, mises à jour, portable iOS) ; les packs par
  `DataPackInstaller`. Le gestionnaire commun lit `catalog.json` et pilote les deux pour les régions choisies.
- Le **relief** utile au calcul d'énergie est dans le `.mwm` (section `altitudes`) : aucun fichier de relief séparé.
- Un manifeste de packs **par pays** : l'Europe (≈ 45 pays) se lit sans fichier de plusieurs Mo ; le téléphone ne
  lit que les pays de ses régions.
- Publication par `voltmaps_vps.py` (fil Maps) : `releases/<version>/`, lien `current` atomique, retour arrière,
  rétention ; les packs sont un type de version de plus. Fichiers immuables (cache long), seuls `catalog.json`,
  `zones.json` et les manifestes changent (cache court, `ETag`).
- **Rien n'est hébergé** tant que Guillaume n'a pas donné son accord pour `/packs/` et `/maps/` sur le VPS.

## 3. `catalog.json` et `manifest.json`

```json
{"schema": 2, "issued_at": "2026-12-21T09:00:00Z",
 "maps": {"version": 261220, "source_date": "2026-12-19",
          "countries": {"url": "https://volt.hexoria.fr/maps/261220/countries.json", "sha256": "…"}},
 "zones": {"url": "https://volt.hexoria.fr/zones.json", "sha256": "…"},
 "packs": [{"country": "FR", "mwm_roots": ["France"], "issued_at": "2026-12-21T09:00:00Z",
            "url": "https://volt.hexoria.fr/packs/FR/manifest.json", "sha256": "…", "size": 41200}]}
```

```json
{"schema": 2, "country": "FR", "issued_at": "2026-12-21T09:00:00Z", "files": [
  {"id": "addresses/FR-80", "kind": "addresses", "zones": ["FR-80"], "mwm": ["France_Picardy_Somme"],
   "format": "sqlite", "format_schema": 1, "version": "2026-12-18", "source_date": "2026-12-18",
   "generated": "2026-12-20T15:01:03Z",
   "url": "https://volt.hexoria.fr/packs/FR/addresses/addresses-FR-80-2026-12-18.sqlite.gz",
   "compression": "gzip", "size": 5120000, "sha256": "…", "installed_size": 12800000, "installed_sha256": "…",
   "license": "etalab-2.0", "attribution": "Base Adresse Nationale (IGN, DGFiP, collectivités)"}]}
```

| Champ | Règle |
|---|---|
| `id` | `<kind>/<zone>` (ou `<kind>/<zone>+<zone>` pour un multi-zone), stable d'une version à l'autre : clé de mise à jour. Unique. |
| `kind` | `addresses`, `places`, `places-osm`, `chargers` (réservés : `terrain`, `traffic`). `places-osm` (ODbL, schéma 2) : horaires OSM et points d'accès voiture des lieux du pack `places` de la même zone, fichier séparé (ODbL jamais mêlé au cœur), `requires` = `places/<zone>` : proposé avec le cœur, supprimé avec lui ; le lecteur natif des lieux l'ignore (`meta.kind`). Un type inconnu est ignoré (serveur plus récent que l'app). |
| `mwm` | Régions de carte couvertes. Jamais vide. Champ de filtrage. |
| `zones` | Codes ISO du §1. Jamais vide. |
| `format`, `format_schema` | `sqlite` (packs FTS5) ; `format_schema` illisible par l'app → « mise à jour de l'app nécessaire », le fichier installé reste. |
| `version` | Comparable dans l'ordre lexicographique au sein d'un même `id` (`YYYY-MM-DD`, suffixe `.N` pour une reconstruction le même jour). Jamais de retour en arrière silencieux. |
| `source_date` | Date des données sources (affichée « données du … »). `generated` = construction. Ni l'une ni l'autre n'est une vérification sur le terrain. |
| `compression` | `gzip` ou `none` (`zstd` réservé). |
| `size`/`sha256` | Fichier téléchargé. `installed_size`/`installed_sha256` : fichier installé. |
| `license`, `attribution` | Identifiant SPDX en minuscules et texte affiché dans « À propos ». Les données ODbL restent dans des fichiers séparés des autres licences. |
| `requires` | Optionnel : `id` d'autres fichiers indispensables. |
| `min_app` | Optionnel : `versionCode` minimal. |

Dans `catalog.json`, `mwm_roots` donne les nœuds de l'arbre Organic Maps couverts par le pays (`France` couvre
`France_Picardy_Somme`) : le téléphone ne lit que les manifestes des pays de ses régions.

URL non HTTPS, SHA-256 mal formé, `id` en double ou taille ≤ 0 → manifeste refusé en entier.

## 4. Pas de téléchargement en double

- Le téléphone calcule l'**union** des fichiers des régions choisies : un fichier listé par deux régions n'est
  téléchargé qu'une fois ; un fichier dont le `installed_sha256` est déjà présent n'est jamais re-téléchargé.
- Les cartes ne passent que par le stockage natif ; les bornes ne forment qu'un flux (IRVE), partagé par la carte et la
  recherche ; adresses OSM du `.mwm` et BAN du pack se fusionnent à l'affichage (même numéro, même voie, < 30 m),
  sans retirer de données des fichiers.
- Désélectionner une région ne supprime un fichier que si aucune région encore choisie ne le liste.
- Les packs d'adresses et de lieux sont lus par le même moteur natif (`AddressIndex`, `PlacesIndex`) ; une même source
  n'est livrée que dans un seul type (la BAN n'entre pas dans les packs de lieux, les bornes IRVE vont dans `chargers`).

## 5. Identifiants de déduplication entre moteurs

Chaque enregistrement d'un pack porte ses identifiants sources sous la forme `<espace>:<id>` :

| Espace | Exemple | Origine |
|---|---|---|
| `osm` | `osm:n123456`, `osm:w42`, `osm:r7` | objet OpenStreetMap, comme le `FeatureID` d'Organic Maps le rattache |
| `ban` | `ban:80021_0420_00012` | `id` de la BAN (clé d'interopérabilité) |
| `irve` | `irve:FRS80P123456` | `id_pdc_itinerance` du schéma IRVE |
| `siret` | `siret:12345678900012` | établissement SIRENE |
| `ovt` | `ovt:08f…` | identifiant Overture (GERS) |
| `vn` | `vn:FR-80:000123` | identifiant stable VoltNav attribué par le chantier Places, jamais réutilisé |

La barre de recherche fusionne carte Organic Maps, adresses, lieux, bornes et complément en ligne : deux résultats
sont le même objet s'ils partagent un identifiant (sinon règles de `places_merge.cpp` : nom normalisé, numéro,
distance). Le résultat le plus riche est gardé, les autres sont masqués, l'ordre est celui du moteur natif.

## 6. Signature

- Une seule clé **Ed25519 « données »**, distincte des clés d'APK (K1/M1), signe `catalog.json`, le manifeste des
  cartes et chaque `manifest.json` de packs : signature brute des octets (`openssl pkeyutl -sign -rawin`) dans un
  fichier `.sig` voisin, clé publique figée dans l'app. Clé générée et gardée sur le PC de Guillaume ; tant qu'elle
  n'existe pas, seul un build debug accepte un catalogue non signé, et le signale.
- Les fichiers ne sont pas signés un par un : leur empreinte est dans un manifeste signé.

## 6 bis. Tables nationales (pseudo-pays `XV`)

`packs/XV/manifest.json` a la même forme (schéma 2, signé) pour les petits fichiers nationaux : `id` et `kind` `tables/…`, sans `zones` ni `mwm`, et en plus `rollout`, `min_app` et `replaces`. Il n'est pas dans `catalog.json` : l'app le lit directement. Détails : [REMOTE_UPDATES.md](REMOTE_UPDATES.md).

## 7. Ce que chaque chantier livre

| Chantier | Produit | Outil |
|---|---|---|
| Maps | cartes `.mwm` + `countries.json`, `zones.json`, publication `voltmaps_vps.py` | voltmaps (PR 70) |
| Places | `places` (`.sqlite`, schéma lieux), identifiants `vn:` stables | branche du fil Places |
| Application | `addresses` (BAN), `chargers` (IRVE), `catalog.json`, manifestes de packs, gestionnaire de téléchargements, recherche unique | `tools/volt/packs/make_manifest.py` |

Le manifeste d'un pays est assemblé par `make_manifest.py` à partir des fichiers produits par chacun ; un producteur
n'écrit jamais le manifeste lui-même.
