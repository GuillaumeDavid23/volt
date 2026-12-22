# VoltNav Places : stabilité des identifiants

État au 21/12/2026. À lire avant de stocker un id de lieu dans l'application (favoris, historique, destinations
enregistrées, trajets sauvegardés) ou côté serveur.

## 1. Forme et plages

`vn:<zone>:<numéro sur 7 chiffres>`, par exemple `vn:FR-80:0001234`. Le registre de la zone
(`registry-FR-80.sqlite`) attribue les numéros et retient pour chaque id les clés des sources qui l'ont formé
(`overture:…`, `sirene:…`, `fuel:…`, `osm:…`).

| Plage | Lieux | Depuis |
|---|---|---|
| 1 à 4 999 999 | lieux du cœur (`places-FR-xx`) | toujours |
| 5 000 001 et plus | lieux présents seulement dans OSM ou La Poste (`places-osm-FR-xx`, ODbL) | b9e53f5f (21/12) |

Avant b9e53f5f, les lieux OSM seuls prenaient leur numéro dans la même suite que le cœur. Les numéros du cœur
dépendaient alors du nombre de lieux OSM numérotés avant eux. Les ids déjà donnés (q3f et avant) **gardent leur
numéro**. Ne pas déduire la couche d'un id de son numéro : chercher l'id dans le cœur, puis dans `places-osm`.

## 2. Ce qui arrive à un id d'une génération à l'autre

| Événement | Effet sur l'id | Où le trouver |
|---|---|---|
| Lieu revu par les mêmes sources | même id | `place.sid` |
| Deux lieux reconnus comme un seul | l'id majoritaire reste, l'autre devient alias | `alias` du cœur |
| Lieu OSM seul ensuite trouvé par une source du cœur | nouvel id du cœur, l'ancien devient alias | `alias` de **`places-osm`** seulement (fait dérivé d'OSM, LICENSES.md § 7) |
| Lieu passé dans une autre zone (limite de département) | nouvel id de l'autre zone, l'ancien devient alias | `alias` du pack de la nouvelle zone |
| Lieu absent des sources | gardé 45 jours avec le drapeau 64 (`meta.stale_label`), puis retiré, **sans alias** ; seulement s'il était dans la génération publiée précédente (`build --previous`) et qu'aucune de ses sources n'est encore observée | — |
| Lieu écarté par une règle (fermé, bureau sans enseigne, jeu de données exclu) alors que sa source existe encore | retiré tout de suite, pas gardé 45 jours | — |
| Lieu revenu après son retrait | même id si une de ses clés de source revient (le registre les garde) | `place.sid` |
| Lieu nouveau | numéro suivant de sa plage ; un numéro n'est jamais réutilisé | `place.sid` |

Un alias peut pointer vers un id lui-même devenu alias : suivre la chaîne (le registre n'en produit que de courtes,
limiter à 8 sauts).

## 3. Conséquences pour l'application

1. **Stocker l'id et une copie de la fiche** : `sid`, nom, catégorie, latitude, longitude, adresse, date. La copie
   sert quand l'id n'est plus résolu ; elle n'est jamais présentée comme une donnée à jour.
2. **Résoudre** au chargement d'un favori, d'une entrée d'historique ou d'une destination : `place.sid` du cœur, sinon
   `alias` du cœur, sinon `place.sid` puis `alias` de `places-osm` si la couche est installée. Remplacer l'id
   stocké par l'id trouvé (le favori suit la fusion).
3. **Non résolu** (lieu retiré, couche ODbL absente, zone non installée) : garder l'entrée avec sa copie, la marquer
   « plus dans les données hors ligne » et naviguer vers la position enregistrée. **Ne jamais supprimer** un favori
   ou une destination enregistrée automatiquement.
4. **Profil sans couche ODbL** (profil commercial sans `places-osm`, ou couche non téléchargée) : un favori posé
   sur un lieu OSM seul et un alias issu d'OSM ne se résolvent pas ; la copie prend le relais (point 3).
5. **Dédoublonnage avec les cartes** : un résultat des cartes (OSM) n'a pas d'id `vn:` ; un favori posé dessus
   garde la référence des cartes, pas un id Places.
6. **Serveur** (complément en ligne, non déployé) : renvoie les mêmes `sid` que les packs de la même version ;
   l'application ne doit pas mélanger un id d'une version serveur plus récente avec des packs plus anciens sans
   passer par la résolution ci-dessus.

## 4. Ce qui protège la stabilité

- **Registre** : perdre le registre d'une zone renumérote toute la zone (tous les favoris passent en « non
  résolu »). Il doit être sauvegardé avant chaque signature (chaîne PC, `pc/publish.sh`), et une génération ne
  part jamais d'un registre neuf quand une version a déjà été publiée.
- **Registre avancé seulement par les générations publiées** : un essai fait sur le registre de référence y laisse
  des ids que la génération suivante republiait comme « gardés 45 jours » (trouvé par le diff q3f → q3g : 22 lieux,
  surtout des entrepôts et bureaux écartés par une règle). Corrigé : `--previous` (seuls les ids de la génération
  publiée précédente peuvent être gardés) et un lieu dont une source est encore observée n'est jamais « absent ».
- **Candidate à côté de la référence** : une candidate (q3g…) part d'une **copie** des registres de la référence
  (q3f) ; les registres de q3f ne sont jamais modifiés.
- **Tests permanents** (`voltplaces/tests/test_odbl_separation.py`, données synthétiques, 2 s) :
  deux chaînes de deux générations sur un registre partagé, l'une avec OSM et l'autre sans ; cœurs identiques
  à chaque génération (tables et `meta` hors heure de fabrication) ; aucune trace OSM ni id de la plage OSM dans
  le cœur ; lieu OSM seul rapproché à la génération suivante → alias dans `places-osm` seulement ; ids du cœur
  stables d'une génération à l'autre ; attributs OSM d'un lieu rapproché dans la couche seulement ; migration d'un
  registre ancien (sans `vn.via`, numérotation commune) qui garde ses ids et classe ses alias OSM. Vérifié qu'ils
  échouent si l'on remet la numérotation commune ou les alias OSM dans le cœur.
- **Mesure sur données réelles** : le rapport différentiel q3f → candidate compte les ids gardés, devenus alias
  et disparus (`docs/volt/places/reviews/`).
