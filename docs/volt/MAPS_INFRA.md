# Infrastructure cartographique VoltNav (Android et iOS)

Demande de Guillaume du 22/12/2026 à 21h24 (heure de Paris) : ajouter des pays sans nouvelle version de l'app, avec un
catalogue qui se met à jour seul. Il faut aussi télécharger seulement le nécessaire, reprendre un téléchargement
interrompu, vérifier l'intégrité et l'authenticité, pouvoir revenir en arrière, automatiser la production et garantir
les itinéraires transfrontaliers. Pas de régénération des 89 cartes 261220.

Ce document fixe le format commun. Les parts de chacun :
- fil Cartes : production, versions, format ;
- fil Application : serveur et Android ;
- fil iPhone : iOS.
Les contraintes iOS reçues le 22/12 (catalogue C++ commun, une seule vérification, Range/ETag, HTTPS sans redirection,
ancienne version gardée en ligne) sont intégrées ci-dessous.

## 1. Ce que l'app lit : une « version de cartes »

Une version `v` (AAMMJJ) est un ensemble cohérent, publié et retiré d'un bloc :

| Fichier | Rôle | Vérification |
|---|---|---|
| `maps/<v>/countries.json` | arbre des régions proposées, avec taille `s` et BLAKE3 `h` de chaque carte | SHA-256 listé dans le catalogue signé |
| `maps/<v>/packed_polygons.bin` | frontières des régions de ce même arbre (point → région) | idem |
| `maps/<v>/<Région>.mwm` | une carte | `s` + `h` (storage.cpp, déjà en place) |
| `maps/<v>/manifest.json` + `.sig` | taille + SHA-256 de chaque fichier, signé Ed25519 (clé données) | vérifié par le VPS avant tout service |
| `catalog.json` + `.sig` | la version de cartes à suivre et les SHA-256 de countries.json, packed_polygons.bin et zones.json | Ed25519, même clé et même code de vérification partout |

Règle clé : **countries.json et packed_polygons.bin vont toujours par paire**, avec la même liste de régions. Une région
présente dans packed_polygons.bin mais absente de l'arbre fait planter le cœur (`Storage::GetNodeAttrs`,
`CHECK(!nodes.empty())` dès qu'on regarde ou touche cette zone). C'est pourquoi la version France seule embarque le
packed_polygons.bin France.

Ajouter la Belgique, c'est donc publier une version `v'` dont l'arbre et les frontières contiennent France + Belgique,
puis un catalogue qui pointe sur `v'`. Aucune mise à jour de l'app n'est nécessaire.

## 2. Ce qui existe déjà et ce qui manque

| Besoin | Existe | Manque (qui) |
|---|---|---|
| Catalogue qui se met à jour | Catalogue signé lu par VoltDataManager ; `Storage::ApplyVerifiedCountries` (C++, commun) | les builds Play ne lisent aucun catalogue (`catalogUrl` vaut null hors debug) : lire `/play/catalog.json` (Application) |
| Nouveaux pays sans nouvelle app | countries.json appliqué à chaud (Alpha 5) | **fait en patch** (gm7j0x a9d2a35c, `/mnt/project-files/maps-pilot/infra/0001-…patch`) : `Storage::StoreVerifiedCountriesWithBorders` écrit `packed_polygons-<v>.bin` puis countries.json dans le dossier de l'app, **pour le prochain démarrage seulement** (jamais pendant que l'app tourne : World, frontières et arbre en mémoire restent cohérents, iOS pouvant rester en veille plusieurs jours). Au démarrage, ces frontières ne sont lues qu'avec le countries.json stocké qui leur correspond, et seulement s'il est plus récent que celui de l'app (une app mise à jour depuis l'emporte). Test natif `StorageTest_StoreCountriesWithTheirBorders`. Reste : JNI et appel côté Android (Application), côté iOS (iPhone) |
| Seulement le nécessaire | régions voisines (NearbyRegions, libs/ev) ; dialogue des cartes manquantes sur l'itinéraire | — |
| Reprise | morceaux de 512 Ko en Range, `206` exigé ; iOS : téléchargements du système | un fichier n'est jamais remplacé à la même adresse (un dossier par version, ETag stable) : déjà le cas |
| Intégrité, authenticité | BLAKE3 par carte ; manifeste signé vérifié par le VPS ; catalogue signé vérifié par l'app | vérifier le SHA-256 de packed_polygons.bin comme celui de countries.json (Application, iPhone) |
| Retour arrière | serveur : `rollback`, `deposit` (ad1b5709) ; app : une version plus récente qui reliste les anciens fichiers | garder la version précédente en ligne au moins un mois (prune `keep` ≥ 2) |
| Production automatique | chaîne voltmaps (zones, reprise, validate, manifeste) ; `build_world_fr.sh` ; `publish.sh france-only` | une version = l'ensemble des pays hébergés, chaque pays avec sa propre date de génération (§3) |
| Transfrontalier | cross_mwm calculé avec toutes les frontières (`VOLT_ALL_BORDERS`) ; banc des frontières (12 trajets belges OK) | banc de frontière automatique dans `validate` pour chaque pays ajouté (Cartes) |

## 3. Versions et régénération

- Une version de cartes liste des régions de dates différentes. 261223 contient par exemple les 89 cartes France de
  261220, inchangées, et nos World/WorldCoasts. Ajouter un pays ne régénère jamais les autres : leurs fichiers sont
  réutilisés par lien dur, avec les mêmes `s`/`h`.
- Un téléphone ne retélécharge une carte que si son `h` change. Le cœur marque aujourd'hui « mise à jour » toute carte
  dont la version de dossier diffère. Il faut que l'app ne propose une mise à jour que si `s`/`h` change, pour ne pas
  faire retélécharger 89 fichiers identiques (Cartes : correctif C++ commun, à mesurer avant).
- Compatibilité transfrontalière : deux cartes voisines sont compatibles si elles ont été générées avec le même
  `data/borders` (les transitions cross_mwm sont alors à la même place). `validate` le vérifie par le banc des
  frontières sur chaque couple voisin nouveau ou modifié, et refuse la version en cas d'échec.
- Retour arrière d'un téléphone : seulement vers une version plus récente qui reliste les anciens fichiers (contre-
  expertise du 22/12). Le serveur garde les dossiers des versions précédentes.

## 4. Mensuel automatique (cible)

1. Le PC télécharge les extraits OSM des pays hébergés, avec reprise et contrôle MD5.
2. Il génère seulement les régions dont les données ont changé (diff des extraits), puis World.
3. `validate` : sections, tailles, banc de routage, banc des frontières.
4. Il signe sur le PC (la clé ne quitte pas Windows), puis fait `deposit` sur le VPS.
5. Il publie le catalogue Play qui pointe sur la nouvelle version, avec l'accord de Guillaume tant que le processus
   n'est pas éprouvé.
6. Il garde la version précédente.
Le relief affiché (`.twm`) suit le même schéma, plus tard (fil carte).

## 5. Prochaines étapes

1. Cartes : patch C++ commun pour la paire (fait, a9d2a35c, test natif OK, à intégrer par Application).
2. Application : lecture de `/play/catalog.json` dans les builds Play, vérification des SHA de la paire.
3. iPhone : même lecture, par le même code C++.
4. Cartes : Belgique + Luxembourg (version France + BE + LU), banc des frontières, puis une version d'essai déposée.
