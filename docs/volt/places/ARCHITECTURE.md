# VoltNav Places : architecture

Chantier permanent « VoltNav Places » : collecte, rapprochement, packs hors connexion et recherche de points
d'intérêt (POI), indépendants des cartes Organic Maps. Priorité France (pilote Somme 80 et Pas-de-Calais 62),
dimensionné pour l'Europe. Code : `tools/volt/places/voltplaces/` (chaîne de génération, moteur de référence),
`tools/volt/places/server/` (API complémentaire), lecteur natif sur le téléphone : `libs/search/volt/places*`
(moteur C++ existant, schéma 1, à étendre au schéma 2 avec le fil Application).

Contrat commun des données hors ligne : [../DATA_CONTRACT.md](../DATA_CONTRACT.md) (fil Application). Places
produit le type `places` (et propose `places-osm`, §4) ; le manifeste est assemblé par `make_manifest.py`, signé et
publié par la chaîne du PC de Guillaume. Places n'écrit jamais le manifeste et n'a ni clé ni accès au VPS.

## 1. Vue d'ensemble

```
 sources (HTTPS, sans compte)          génération (PC ou conteneur, Docker)                  téléphone
 ─────────────────────────────         ─────────────────────────────────────                ─────────────
 Overture Places (mensuel)  ─┐                                                              PlacesIndex (C++)
 SIRENE + géoloc (mensuel)  ─┼─► sources.py ─► obs_*.parquet ─► match.py ─► build.py ─► places-FR-80.sqlite.gz
 prix-carburants (quotidien)─┤    (schéma commun,      zones IGN      groupes    identifiants   + places-osm-FR-80
 IRVE (quotidien, liens)    ─┘     catégories,                       canoniques  vn: (registre)   (ODbL, optionnel)
 OpenStreetMap (ODbL)       ───► osm.py ──────────────────────────► attach_osm, access.py ──┘
                                                                                     │
                                                          make_manifest.py (fil Application) → signature → VPS /packs/
                                                          API complémentaire (server/api.py) lit les mêmes fichiers
```

## 2. Séparation des licences (règle dure)

- **Pack `places-<zone>`** : Overture Places (CDLA-Permissive-2.0, Apache-2.0 pour les fiches Foursquare),
  SIRENE, prix des carburants, IRVE (Licence Ouverte 2.0), communes IGN ADMIN EXPRESS (Licence Ouverte 2.0).
  **Aucune donnée OpenStreetMap**, ni directement ni indirectement : les groupes, les identifiants `vn:` et le
  filtre de publication sont calculés sans OSM.
- **Pack `places-osm-<zone>`** (ODbL 1.0) : lieux connus seulement d'OSM, faits OSM (horaires, PMR, toilettes,
  drive…) rattachés par identifiant `vn:`, points d'accès automobiles. Base dérivée d'OSM publiée sous ODbL, à
  part. L'app fonctionne sans lui.
- Les parkings BNLS et aires de covoiturage BNLC sont sous ODbL : s'ils sont ajoutés, c'est dans le fichier ODbL.

## 3. Modèle de données

Observation (une fiche d'une source, `sources.OBS_COLUMNS`) → groupe (même établissement) → lieu canonique :

| Champ | Règle |
|---|---|
| `vn:<zone>:<n>` | identifiant stable attribué par le registre (§5), jamais réutilisé |
| identifiants sources | `ovt:`, `siret:`, `fuel:`, `osm:` (table `ref`, et `link` dans le fichier ODbL) |
| nom, noms alternatifs | nom Overture si présent (casse soignée), sinon enseigne SIRENE ; tous les autres noms en `alt`/`brand` |
| enseigne | clé `brands.tsv` (110 enseignes, surnoms et fautes courantes) |
| catégorie | `categories.tsv` : 80 catégories stables, 7 groupes, libellés fr/en/de/nl/es/it, drapeaux conducteur/pause recharge/horaires |
| position | épingle Overture > registre carburants > adresse géocodée SIRENE |
| adresse | SIRENE (officielle) > Overture ; code commune INSEE, commune IGN (et communes déléguées) |
| horaires | syntaxe `opening_hours` restreinte (`hours.py`) ; inconnu = absent, jamais deviné |
| faits | table `attr` (clé, valeur, source, date) : provenance par information |
| statut | `open`, `temp_closed`, `uncertain` (sources contradictoires, affiché « fermeture possible »), lieux fermés non publiés |
| confiance | 0-1 : score Overture, relevé par un registre officiel, baissé par une contradiction |
| accès | candidats `parking_entrance`, `parking`, `road` avec confiance (fichier ODbL) |

## 4. Fichiers et type `places-osm`

Format détaillé : [PACK_FORMAT.md](PACK_FORMAT.md). Proposition au contrat (§3 de DATA_CONTRACT.md) : un type
`places-osm`, identifiant `places-osm/<zone>`, `requires: ["places/<zone>"]`, licence `odbl-1.0`. Un type inconnu
est ignoré par les apps plus anciennes, donc compatible.

## 5. Rapprochement et identifiants stables

`match.py` (tests `tests/test_match.py`) :

- candidats à moins de 120 m (200 m avec SIRENE, géocodé à l'adresse) ; score = similarité des noms (et noms
  alternatifs), même enseigne, même téléphone, même numéro de rue, compatibilité de catégorie, distance ;
- jamais fusionnés : deux enseignes différentes, deux téléphones différents à moins de 30 m, deux commerces du même
  bâtiment dont les noms n'ont en commun que des mots génériques (« du Centre ») ;
- au plus un établissement SIRENE par groupe ; fusion gloutonne par score décroissant, chaque membre doit être
  compatible avec chaque membre de l'autre groupe (pas de chaîne A~B~C) ;
- chaînes : deux épingles Overture de la même enseigne et catégorie à moins de 500 m = un magasin (fournisseurs en
  désaccord sur la position), sauf si chacune a son propre SIRET ;
- franchisés : un magasin d'enseigne sans SIRENE prend l'établissement SIRENE seul, de même catégorie, à moins de
  80 m, sans autre enseigne (« Amirest657 » exploite le Quick d'Abbeville) ;
- stations : la fiche prix-carburants (sans nom) rejoint la station la plus proche à moins de 150 m.

`registry.py` (tests `tests/test_registry.py`) : chaque clé source pointe vers son `vn:` ; un groupe garde l'id
de la majorité de ses clés, les autres deviennent des alias (`alias(old, new)` dans le pack) ; un lieu dont toutes
les sources disparaissent d'un coup reste 45 jours marqué « non confirmé récemment » ; la disparition d'une seule
source ne change rien tant qu'une autre le confirme. **Le registre doit être sauvegardé avec les packs** (perdre
le registre casse la stabilité des ids ; il ne contient que des clés publiques des sources).

Ouvertures, fermetures, déménagements, changements d'enseigne : un nouvel id Overture ou SIRET rejoint l'id
existant s'il est groupé avec une clé déjà connue ; un changement d'enseigne garde l'id et l'ancien nom reste
cherchable (« Le Royal Kebab » → « My Kebab House ») ; une fermeture SIRENE contredite par Overture donne
`uncertain`, jamais une suppression silencieuse.

## 6. Accessibilité automobile

`access.py`, calculé depuis OSM (fichier ODbL) : entrées de parking (`amenity=parking_entrance`) d'un parking
public ou clients contenant ou jouxtant le lieu, sinon le bord du parking le plus proche d'une voie publique, puis
les points les plus proches des voies publiques carrossables (autoroutes, voies rapides, `access=private/no/
delivery`, allées de parking, voies d'urgence et drive exclus ; +0,2 si la voie porte le nom de l'adresse ; notes
`oneway`, `dual_carriageway`). Jusqu'à 3 candidats, le routeur choisit selon le sens d'arrivée ; repli : l'épingle
(confiance 0,2). Limites connues : pas encore de test de connexité au réseau ni de traversée d'autoroute à pied.

## 7. Recherche

Moteur de référence `search.py` (règles de classement, banc, API) ; le moteur du téléphone reste le C++ natif
(même normalisation `fold`, mêmes tables). Intentions déterministes `nlq.py` : enseigne, catégorie, commune
(« lidl hesdin » → centre de Hesdin, commune déléguée de Hesdin-la-Forêt), « ouvert », « à mon arrivée »,
« sur mon trajet », « dans 100 km », « 5 minutes de détour », « avec parking/recharge/toilettes », « à pied depuis
une borne ». Le détour est estimé (2 × écart × 1,3 à 40 km/h) et marqué comme estimation tant que le routeur ne
fournit pas `detour_fn`.

Barre unique (contrat §5) : carte OM, BAN, Places et serveur sont fusionnés par identifiant partagé (`osm:`,
`siret:`…) puis par `places_merge.cpp` ; les résultats locaux ne dépendent jamais du réseau.

## 8. Mises à jour

| Données | Fréquence source | Régénération |
|---|---|---|
| Overture Places | mensuelle (3e mercredi) | mensuelle, nouvelle version de tous les packs |
| SIRENE stock + géoloc | mensuelle (1er du mois) | mensuelle ; fermetures quotidiennes possibles par l'API Sirene (non utilisée) |
| prix-carburants (horaires, services) | temps réel | hebdomadaire suffit pour les horaires ; prix = API, pas de pack |
| IRVE statique | quotidienne | liens bornes ↔ lieux hebdomadaires ; disponibilité = flux dynamique, pas de pack |
| OSM | continue | mensuelle (même cycle que les cartes) |

Vérification quotidienne : `ETag`/`Last-Modified` de chaque source ; régénération seulement si une source a
changé, publication seulement des fichiers dont `installed_sha256` change. Une génération ne remplace jamais une
version publiée sans les contrôles de `validate.py` (§9).

## 9. Publication (chaîne commune)

Générer → `validate.py` (schéma, comptes, régression par rapport à la version publiée : nombre de lieux ± 15 %,
banc minimal) → compresser → `make_manifest.py` (fil Application) → signature Ed25519 « données » sur le PC →
publication sur le VPS (`releases/<version>/`, lien `current`, retour arrière). L'API lit les mêmes fichiers.

## 10. Europe

- Zones ISO 3166-2 et régions de carte (contrat §1) ; identifiants `vn:<zone>:` déjà par zone.
- Sources européennes : Overture (mondial), OSM (mondial) ; registres nationaux à ajouter pays par pays (Belgique
  BCE/KBO, Pays-Bas KvK payant donc non retenu, Allemagne : pas de registre ouvert équivalent, Espagne/Italie :
  à étudier). Les catégories ont déjà 6 langues ; les mots de recherche (synonymes) sont à compléter par langue.
- Estimation chiffrée : [BENCHMARKS.md](BENCHMARKS.md) §France et §Europe.
