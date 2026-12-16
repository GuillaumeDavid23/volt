# Format des packs VoltNav Places (schéma 1)

Un pack est un fichier SQLite par région (`places-<RÉGION>.sqlite`, région au format ISO 3166-2, ex. `FR-80`), lisible sur Android et iOS par le moteur C++ `libs/search/volt/places.hpp`. Il ne contient **aucune donnée OpenStreetMap** : la séparation des bases ODbL est expliquée dans [reviews/GLOBAL_REVIEW_PLACES.md](reviews/GLOBAL_REVIEW_PLACES.md) §4. Générateur de référence : `tools/volt/places/build_pack.py`.

## Tables

| Table | Colonnes | Rôle |
|---|---|---|
| `meta` | `key`, `value` (scalaire JSON) | `schema` = 1, `region`, `generated` (ISO 8601 UTC), `places`, `sources` (liste : nom, version, licence, attribution), `license`, `attribution` (texte court affiché), `unverified_label` (texte affiché pour un lieu non confirmé par SIRENE) |
| `place` | `id`, `sid`, `name`, `grp`, `cat`, `label`, `lat`, `lon`, `cell`, `address`, `city`, `sources`, `conf`, `flags`, `updated` | Un lieu. `sid` stable : `ov:<id GERS Overture>` ou `sirene:<SIRET>`. `label` : catégorie affichée. `sources` : provenance affichée (« Overture + Sirene »). `conf` : confiance Overture ou NULL. `updated` : temps Unix de la source la plus récente |
| `source` | `place`, `src`, `src_id`, `license`, `updated` | Provenance détaillée, une ligne par fournisseur |
| `name` | `place`, `kind`, `name` | Noms : `primary`, `alt` (Overture), `legal` (enseigne ou dénomination SIRENE, anciens noms) |
| `synonym` | `variant`, `canonical` | Surnoms et fautes courantes d'enseignes, après normalisation (`macdo` → `mcdonald s`) |
| `fts` | FTS5 `names`, `city`, `cat` | Index plein texte, `unicode61 remove_diacritics 2`, préfixes 2 et 3, sans contenu |
| `tri` | FTS5 `names` | Index trigrammes pour les fautes de frappe |

`flags` : 2 = confirmé par un établissement SIRENE actif, 4 = confiance Overture < 0,5 (gardé grâce à SIRENE), 8 = SIRENE seul.

## Normalisation

Minuscules, sans accents, ligatures dépliées (œ → oe), ponctuation en espaces, « st »/« ste » → « saint »/« sainte ». Le moteur C++ (`FoldForSearch`, fondé sur `search::NormalizeAndSimplifyString`) et `build_pack.py` (`fold`) doivent rester identiques.

## Règles de compatibilité

- Un changement incompatible incrémente `schema` ; le moteur refuse un pack d'un autre schéma.
- Un pack d'une région déjà chargée la remplace.
- Les lieux d'un pack ne sont jamais présentés comme vérifiés : provenance toujours affichée, « à vérifier » sans confirmation SIRENE.
- Distribution : aujourd'hui import local depuis un fichier (.sqlite ou .sqlite.gz). Manifeste et serveur communs avec les cartes hors ligne : à décider (aucun déploiement sans accord de Guillaume).
