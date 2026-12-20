# Index national `places-index-FR` (kind `places-index`, schéma 1)

Petit fichier SQLite, indépendant des cartes détaillées et des packs par département. L'application le lit
d'abord pour savoir quelles régions et quels packs une requête concerne (« intermarché hesdin », « 62170 »,
« bk arras », « wc »). Chaque table porte des codes ISO 3166 : un autre pays ajoute des lignes, pas des colonnes
(`places-index-BE`, `places-index-DE`…).

Génération : `python3 -m voltplaces.national_index --admin <ADMIN EXPRESS COG CARTO .gpkg> --postcodes
<base-officielle-codes-postaux.csv> --out places-index-FR.sqlite --source-date AAAA-MM-JJ` (3 s).

## Tables

| Table | Colonnes | Contenu |
|---|---|---|
| `area` | `code`, `country`, `level`, `name`, `parent`, `region`, `dep`, `lat`, `lon`, `population` | régions (`FR-HDF`), départements (`FR-80`), communes (code INSEE), communes déléguées et associées (`<code>~<nom-plié>`, le code INSEE pouvant être celui de la commune nouvelle), arrondissements municipaux ; `parent` = niveau au-dessus ; centre = point dans la surface (pas le centroïde, qui peut tomber dehors) |
| `area_name` | `folded`, `code`, `name`, `kind` | noms pliés (minuscules, sans accents ni ponctuation) et variantes : `official`, Saint/St et Sainte/Ste dans les deux sens, sans article de tête (« touquet paris plage »), `laposte` (nom La Poste), `acheminement`, `locality` (lieux-dits « ligne 5 » de La Poste), `code` (numéro de département) |
| `postcode` | `postcode`, `country`, `code`, `label`, `locality`, `lat`, `lon` | code postal → commune (un code couvre souvent plusieurs communes, et l'inverse) |
| `brand`, `brand_alias` | `key`, `display`, `cat` ; `folded`, `brand` | enseignes et alias (« bk », « mcdo ») |
| `category`, `catword` | comme dans les packs | catégories et mots, sigles compris (WC, CHU, DAB, IRVE, SP95, PMU…) |
| `meta` | `kind` = `places-index`, `schema`, `country`, `source_date`, `license`, `attribution`, `sources` | |

Les routes (« A1 ») ne sont pas dans cet index : leurs numéros viennent des cartes (fil Maps).

## Sources et licences

| Données | Source | Licence |
|---|---|---|
| Communes, déléguées, associées, arrondissements, départements, régions, population, géométrie (pour le centre) | IGN ADMIN EXPRESS COG CARTO, édition 2026 | Licence Ouverte 2.0 |
| Codes postaux, libellés d'acheminement, lieux-dits | La Poste, [base officielle des codes postaux](https://www.data.gouv.fr/fr/datasets/base-officielle-des-codes-postaux/) (fichier de data.laposte.fr) | Licence Ouverte 2.0 |
| Enseignes, catégories, sigles | tables VoltNav (`voltplaces/data`) | Apache 2.0 |

Aucune donnée ODbL : l'index peut aller dans l'APK ou à côté sans contrainte de partage à l'identique.
Attribution dans `meta.attribution`.

## Mesures (20/12/2026)

10,5 Mo (4,5 Mo en gzip) : 37 602 zones (13 régions, 101 départements, 34 877 communes, 2 566 communes
déléguées ou associées, 45 arrondissements), 51 191 noms, 6 188 codes postaux (38 928 couples code-commune),
108 enseignes et 251 alias, 719 mots de catégorie. 264 lignes La Poste hors champ : collectivités d'outre-mer
hors COG (Saint-Barthélemy, Saint-Martin, Polynésie, Nouvelle-Calédonie, Wallis-et-Futuna).

Europe (estimé, non mesuré) : environ 120 000 communes (unités LAU) soit 3 à 4 fois la France, donc 35 à 45 Mo
bruts, 15 à 20 Mo en gzip, ou un fichier par pays. Sources à choisir pays par pays : les codes postaux ouverts
n'existent pas partout et leurs licences varient ; à vérifier avant tout import (pas de NC, pas de GPL).
