# Format des paquets d'adresses VoltNav (schéma 1)

Un paquet d'adresses est un fichier SQLite par zone (`addresses-<ZONE>.sqlite`, par exemple `addresses-FR-80-62`), séparé des cartes `.mwm` et des paquets de lieux ([PLACES_PACK_FORMAT.md](PLACES_PACK_FORMAT.md)). Il se met à jour sans retélécharger le fond de carte. Source unique : la **Base Adresse Nationale** (fichiers officiels par département, Licence Ouverte 2.0, attribution « Base Adresse Nationale »). Il ne contient aucune donnée OpenStreetMap. Générateur : `tools/volt/addresses/build_ban_pack.py`. Recherche de référence : `tools/volt/addresses/search_ban_pack.py`, que le moteur C++ suit étape par étape.

## Tables

| Table | Colonnes | Rôle |
|---|---|---|
| `meta` | `key`, `value` (JSON) | `schema` = 1, `kind` = `addresses`, `region`, `generated` (UTC, date de construction du pack), `source_date` (date du lot BAN, en-tête Last-Modified des fichiers ; ni l'une ni l'autre n'est une date de vérification sur le terrain), `label`, `addresses`, `streets`, `sources` (fichiers, licence, URL), `license`, `attribution` |
| `street` | `id`, `voie` (identifiant FANTOIR de la BAN, vide s'il manque), `name`, `lieu_dit`, `city`, `old_city` (commune déléguée), `insee`, `postcode` (codes séparés par des espaces), `lat`, `lon` (centre des numéros, micro-degrés), `numbers`, `nums` | Une voie ou un lieu-dit d'une commune |
| `rep` | `id`, `rep` | Indices de répétition tels qu'écrits dans la BAN (`bis`, `ter`, `a`…) |
| `fts` | FTS5 sans contenu `names`, `city` | `names` : nom de la voie, alias, lieux-dits ; `city` : commune, commune déléguée, codes postaux. Texte replié comme les paquets de lieux, et types de voie abrégés dépliés (`av` → `avenue`, `bd` → `boulevard`…). Préfixes 2 et 3 |

`nums` : suite d'enregistrements de 15 octets en petit-boutiste, triés par numéro : numéro (`uint32`), indice `rep` (`uint16`, 0 = aucun), type de position (`uint8` : 1 entrée, 2 délivrance postale, 3 bâtiment, 4 cage d'escalier, 5 logement, 6 parcelle, 7 segment, 8 service technique, 9 autre), latitude et longitude (`int32`, micro-degrés). L'identifiant BAN d'une adresse se reconstruit (`<voie>_<numéro sur 5 chiffres>[_<rep>]`), il n'est donc pas stocké.

## Recherche

1. Replier la requête comme le paquet, sortir le numéro (et `bis`, `ter`, une lettre) et un code postal à 5 chiffres, où qu'ils soient.
2. Chercher les voies avec FTS5 : tous les mots en préfixe, puis n'importe lequel si moins de 5 voies.
3. Noter chaque voie sur les mots qu'elle explique : mot de la voie 1, mot de la commune 0,9, mot vide 0,2, une faute (une lettre, mot de 5 lettres ou plus) 0,8 ; −0,15 par mot de la voie absent de la requête (les lieux-dits ne sont jamais exigés) ; +1 si le code postal correspond ; +0,5 si le numéro existe. À égalité, la plus proche du conducteur.
4. Donner la position du numéro (préférer l'indice de répétition demandé, puis l'entrée), sinon celle de la voie, **marquée « numéro non trouvé »** : jamais présentée comme l'adresse exacte.

## Mesures (20/12/2026, BAN du jour, Somme + Pas-de-Calais)

| | Valeur |
|---|---|
| Adresses / voies | 966 328 / 50 962 |
| Taille installée / téléchargée (gzip -9) | 24,5 Mo / 9,8 Mo |
| Construction | 6 s (Python, un cœur) |
| Banc `ban_200.tsv` (fil Maps, réussite à 100 m) | **99,5 % en tête** (cartes seules : 56 %) |
| 300 variantes saisies (abréviations, faute, numéro après la voie, code postal, sans accents, sans commune) | 97,0 % en tête, 98,7 % dans les 5 |

Ces chiffres valent pour le paquet seul, sur ordinateur. La mesure qui compte, sur le téléphone, est celle de la liste fusionnée avec la recherche native : elle sera faite pendant la campagne finale.

## Compatibilité et distribution

- Un changement incompatible incrémente `schema` ; le moteur refuse un autre schéma et garde la recherche native seule.
- `data/test_data/volt/addresses-6.1.sqlite` est un paquet d'essai (voies inventées) que le moteur doit toujours lire : ne jamais le réécrire après la livraison de la 6.1. Un nouveau format ajoute un fichier (`tools/volt/packs/pack_contract_test.py write <fichier>`).
- Construction dans `<sortie>.tmp`, contrôlée (toutes les lignes importées), puis renommée : un import interrompu garde le paquet précédent.
- Distribution prévue : manifeste et paquets statiques en HTTPS, indépendants des cartes (aucun déploiement sans l'accord de Guillaume).
