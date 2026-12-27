# Cartes et manifeste commun des données (20/12)

Comparaison de la publication des cartes (`tools/volt/maps_pipeline`, PR 70) avec le manifeste des packs
de recherche du fil Application (`docs/volt/DATA_PACKS.md`, `ev/packs/DataPackManifest.kt`, schéma 1).
But : un seul gestionnaire de téléchargements, un seul serveur, aucune donnée téléchargée deux fois,
dimensionné pour l'Europe.

## 1. Ce que publient les cartes aujourd'hui

| Élément | Cartes (`voltmaps publish`) | Packs (schéma 1) |
|---|---|---|
| Unité | une version = toutes les régions `.mwm` + `countries.json` | un fichier `.sqlite.gz` par (type, région) |
| Version | entier `AAMMJJ` (exigé par le stockage d'Organic Maps : `data_version.json`, `countries.json` `v`) | `source_date` (AAAA-MM-JJ) + `generated` |
| Région | nom OM (`France_Picardy_Somme`), arbre `countries.json` | code `FR-80-62` |
| Intégrité par fichier | `countries.json` : taille `s` + BLAKE3 tronqué `h` (lu par le stockage natif) ; `manifest.json` : taille + SHA-256 | `size`/`sha256` + `installed_size`/`installed_sha256` |
| Signature | `manifest.json.sig` Ed25519 (openssl `pkeyutl -rawin`), vérifiée par le VPS avant bascule | aucune (à aligner) |
| Serveur | `releases/<version>/`, lien `current` atomique, retour arrière (`voltmaps_vps.py`) ; Caddy `/maps/<version>/`, `/data_version.json`, `/irve/current/` | `https://volt.hexoria.fr/packs/` (pas encore hébergé) |
| Client | stockage natif d'Organic Maps (`MapFilesDownloader`, reprise, contrôle `h`) | `DataPackInstaller` (reprise `Range`, SHA-256, rename atomique) |
| Relief | **dans le `.mwm`** (section `altitudes`, IGN 25 m) : aucun fichier de relief séparé | — |

## 2. Écarts et proposition

1. **Garder deux téléchargeurs bas niveau, un seul catalogue.** Le stockage natif des cartes gère déjà
   l'arbre des régions, les mises à jour et l'espace ; le réécrire en Kotlin casserait l'iOS futur. Le
   gestionnaire commun pilote les deux à partir d'un catalogue unique (`catalog.json`) qui pointe vers
   `maps/<version>/countries.json` et liste les packs.
2. **Région de référence = région `.mwm`.** L'utilisateur choisit des régions de carte ; chaque pack
   déclare `mwm: ["France_Picardy_Somme", …]` (régions couvertes). `DataPackPlan` filtre sur ces noms au
   lieu de codes propres. Le code `FR-80-62` reste un identifiant de fichier. Ça vaut pour toute l'Europe :
   l'arbre `countries.json` d'Organic Maps la découpe déjà.
3. **Une seule clé Ed25519 « données »**, distincte des clés d'APK (K1/M1) : même format que les cartes
   (signature brute des octets du manifeste, `*.sig` à côté), clé publique figée dans l'app. Le catalogue,
   le manifeste des cartes et celui des packs sont signés par elle.
4. **Un seul serveur et un seul mécanisme de bascule** : `volt.hexoria.fr/maps/`, `/packs/`, `/irve/`,
   publiés par `voltmaps_vps.py` (`releases/` + `current` atomique + retour arrière + rétention). Les packs
   deviennent un type de « release » de plus. Mise en ligne = accord de Guillaume.
5. **Aucun double téléchargement** : relief inclus dans les cartes (pas de `.twm` à télécharger pour
   l'énergie) ; bornes = un seul flux (IRVE quotidien) partagé par la carte et la recherche ; adresses
   OSM du `.mwm` + BAN du pack : doublons à fusionner à l'affichage (même numéro, même voie, < 30 m), pas
   à retirer des fichiers.
6. **Versions** : les cartes gardent l'entier `AAMMJJ` (contrainte du moteur), les packs leur
   `source_date` ; le catalogue porte `issued_at` et, par entrée, la date affichée à l'utilisateur.
7. **Mises à jour différentielles** : le moteur sait appliquer des diffs `.mwm` (`mwm_diff`) ; à ajouter
   au générateur quand les cartes seront servies (gain attendu important sur une mise à jour mensuelle,
   non mesuré).

## 3. Dimensionnement Europe (estimations)

- France : 87 régions, ~4 à 5 Go de cartes, ~20 h de génération sur le PC (16 fils, 16 Go).
- Europe (~5 à 6 fois la France en données OSM) : ~25 Go de cartes par version, ~100 à 120 h de
  génération sur le même PC, ~250 Go de disque de travail ; 3 versions conservées = ~75 Go sur le serveur.
  Une machine louée ou plusieurs nuits seraient nécessaires (dépense = accord de Guillaume).
- Le découpage par zones de `voltmaps plan` et la reprise par région valent tels quels pour l'Europe ;
  seuls `regions_*.txt` et le polygone source changent.
