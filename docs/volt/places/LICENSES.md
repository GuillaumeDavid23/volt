# VoltNav Places : licences et attributions

Contrainte produit : une version payante est prévue. Aucune donnée GPL, aucune clause « non commercial » dans
l'APK ni dans les packs. Les données ODbL restent dans un fichier séparé et attribué. Ce document n'est pas un
avis juridique ; les points marqués « à confirmer » doivent l'être avant la diffusion publique.

## 1. Fichiers produits

| Fichier | Contenu | Licence du fichier | Attribution affichée |
|---|---|---|---|
| `places-<zone>.sqlite.gz` (type `places`) | Overture, SIRENE, prix-carburants, annuaire service-public, liens IRVE, communes IGN | `cdla-permissive-2.0 AND apache-2.0 AND etalab-2.0` (champ `meta.license`) | « Overture Maps Foundation ; Foursquare ; INSEE SIRENE ; ministère de l'Économie (prix des carburants) ; IGN ADMIN EXPRESS ; IRVE data.gouv.fr » (champ `meta.attribution`) |
| `places-osm-<zone>.sqlite.gz` (type `places-osm`) | POI, horaires et points d'accès issus d'OpenStreetMap, liens vers les lieux du cœur ; horaires La Poste (`attr.src = laposte`) | **ODbL 1.0** (`meta.license = odbl-1.0`) | « © les contributeurs d'OpenStreetMap, ODbL » avec lien vers openstreetmap.org/copyright ; « Horaires : La Poste, ODbL 1.0 (data.laposte.fr) » |

Aucune donnée OSM n'entre dans le fichier `places` : ni nom, ni position, ni horaire. Le rapprochement OSM ↔ lieu
est stocké dans le fichier ODbL (table `link`), pas dans le cœur. Le cœur reste donc utilisable sans ODbL.

## 2. Obligations par licence

**CDLA-Permissive-2.0 (Overture).** Redistribution et usage commercial permis ; fournir le texte de la licence
ou un lien avec les données. Aucune obligation de partage à l'identique.

**Apache-2.0 (enregistrements Foursquare dans Overture).** Usage commercial permis ; conserver la mention de
licence et de copyright (NOTICE) avec les données redistribuées.

**Licence Ouverte 2.0 (IGN BD ORTHO, positions relevées à la main).** Les positions et entrées de
`verified_positions.tsv` ont été lues sur l'orthophoto IGN (WMS data.geopf.fr). Usage commercial permis ;
mentionner la source « IGN, BD ORTHO » (dans `meta.sources` du cœur dès qu'un lieu en dépend). Aucune imagerie
propriétaire n'a servi.

**CC0 (AllThePlaces dans Overture).** Aucune obligation selon la licence affichée ; voir § 5 pour la réserve.
Lignes d'attribution publiées par Overture (docs.overturemaps.org/attribution, lues le 20/12/2026) et recopiées
dans `meta.sources` de chaque pack pour les fournisseurs présents : « Data from Meta. », « Data from Microsoft. »,
« Data from PinMeTo. », « Data from DAC. », « Data from BrightQuery. », « Data from Uberall. »,
« Data from OpenTravel Alliance. » (CDLA-Permissive-2.0) ; Foursquare (Apache-2.0) : « Copyright 2024 Foursquare
Labs, Inc. All rights reserved. » + fichier NOTICE ; « Data from AllThePlaces. » (CC0-1.0).

**ODbL 1.0 (La Poste, calendrier d'ouverture des points de contact).** Autorisé par Guillaume le 20/12/2026 dans
la couche ODbL séparée seulement, avec attribution, provenance (`attr.src = laposte`, `hours_source` daté),
exceptions (`hours_exceptions`) et expiration (`hours_valid_until`, fin du calendrier publié ; au-delà, l'horaire
n'est plus affiché). Les positions viennent de la liste des points de contact (Licence Ouverte).

**Licence Ouverte 2.0 (SIRENE, prix-carburants, IRVE, IGN, annuaire service-public, BPE).** Usage commercial permis ;
mentionner la source et la date de dernière mise à jour. Elle est compatible avec CC-BY et l'OGL. SIRENE ajoute
une règle propre : ne jamais publier un établissement non diffusible (respectée par le filtre, voir
[SOURCES.md](SOURCES.md) §4), et respecter le droit d'opposition à la prospection, sans objet ici.

**ODbL 1.0 (OpenStreetMap).** Usage commercial permis. Attribution obligatoire. Une base de données dérivée
diffusée doit rester sous ODbL et son contenu doit pouvoir être fourni. D'où le fichier séparé : seul
`places-osm` est une base dérivée d'OSM. Une « œuvre produite » (affichage d'un résultat de recherche) n'a pas
à être sous ODbL, mais doit porter l'attribution. Ce qui serait à éviter : recopier des champs OSM dans le cœur
(cela rendrait tout le cœur ODbL). La combinaison au moment de la recherche, sur le téléphone, des deux
fichiers est une « base collective » au sens de l'ODbL (§4.5) ; l'interprétation reste à confirmer avant la
diffusion publique, comme pour les cartes.

## 3. Affichage dans l'application

- Dans la fiche d'un lieu, sous les informations : la liste des sources du lieu (`place.sources`), traduite
  (« Overture », « SIRENE », « Prix carburants », « OpenStreetMap »).
- Un champ venant d'OSM (horaires, accès) porte « © OpenStreetMap ».
- Écran « À propos > Données » : le texte de `meta.attribution` de chaque pack installé, avec les liens de
  licence.
- Un lieu de faible confiance porte `meta.unverified_label` (« à vérifier ») ; un lieu peut-être fermé,
  `meta.possibly_closed_label`.

## 4. Ce qui reste à confirmer

1. Lecture de l'ODbL §4.5 pour l'association des deux fichiers sur le téléphone (même question que les cartes ;
   à traiter une fois pour toutes avec le fil Maps). Contrôles techniques faits : § 6.
2. Conditions de DATAtourisme fichier par fichier avant intégration (aucune donnée intégrée aujourd'hui).
3. ~~Licence des données La Poste~~ : ODbL (calendrier) et Licence Ouverte (liste des points), réglé le 20/12.
4. ~~Attribution Overture par fournisseur~~ : lignes exactes relevées et écrites dans les packs (§ 2).
5. AllThePlaces repris par Overture : décision à prendre sur la réserve du § 5.

## 5. AllThePlaces (décision du 20/12/2026 : import direct suspendu)

**Ce que c'est.** Projet libre (github.com/alltheplaces/alltheplaces) qui lit les localisateurs de magasins des
sites des enseignes et publie le résultat sous CC0. Overture reprend ces données dans Places sous CC0-1.0.

**Présence dans nos packs (mesuré, packs 2026-12-20-q2).** 2 623 lieux sur 59 210 (4,4 %) ont au moins un
enregistrement Overture venant d'AllThePlaces ; 1 393 (2,4 %) n'ont que cette source. Ce sont surtout des
agences bancaires (Crédit Agricole, Caisse d'Épargne, Crédit Mutuel, Société Générale), des supermarchés
(E.Leclerc, Intermarché, Carrefour) et des stations (Total). Champs repris : nom, position, adresse, téléphone,
site ; aucun horaire (le schéma Overture Places n'en a pas). Requête : `place.sources LIKE '%AllThePlaces%'`.

**La contestation (sources originales).**
- Forum de la communauté OpenStreetMap, « Is the license of alltheplaces suitable? », juin 2023 - janvier 2024
  (community.openstreetmap.org/t/is-the-license-of-alltheplaces-suitable/99999). Arguments : la licence CC0
  posée par le projet ne lève pas les droits de l'enseigne sur sa base (droit *sui generis* des bases de
  données dans l'UE, directive 96/9/CE) ni les conditions d'utilisation de son site ; des contributeurs européens
  écrivent les extracteurs ; risque d'un « blanchiment » de licence par une base tierce.
- Position du Licensing Working Group de l'OSMF (compte rendu du 14/08/2023, cité dans le même fil le
  05/01/2024) : pas de droit d'auteur sur des faits comme des horaires ; reprendre les horaires publiés par
  l'établissement lui-même est acceptable ; le risque juridique de l'extraction pèse sur la personne qui la fait.
  Des participants contestent que cette réponse, limitée aux horaires de premier rang, couvre le reste.
- Forum OSM, « What you think about importing opening_hours data from AllThePlaces? »
  (community.openstreetmap.org/t/…/120608) : débat sur l'import des horaires, sans conclusion juridique.
Aucune décision de justice ni position d'Overture sur ce point n'a été trouvée.

**Lecture pour VoltNav (non juridique).** Le risque porte sur le droit des bases de données des enseignes
(extraction d'une partie substantielle) et sur les conditions d'utilisation de leurs sites, pas sur la licence
CC0 elle-même. Pour 1 393 lieux il n'existe pas d'autre source dans le cœur. Options, à décider par Guillaume :
(a) garder ces enregistrements, licence affichée par Overture, attribution « Data from AllThePlaces. » ;
(b) les retirer du cœur quand aucune autre source ne confirme le lieu (−2,4 % de lieux, surtout agences et
supermarchés, souvent aussi dans SIRENE sous un autre nom : à mesurer avant) ; (c) les garder pour la recherche
mais sans téléphone ni site.

**Décision de Guillaume (20/12/2026, 20h46 Paris).** Conserver pour l'Alpha les données AllThePlaces venues
d'Overture ; marquer leur provenance lieu par lieu, fusions comprises ; pouvoir les exclure à la génération ;
chercher d'autres sources pour les lieux qui n'ont qu'elles ; réexaminer les droits avant toute
commercialisation ; toujours aucun import direct d'AllThePlaces.

Mis en œuvre le même soir :
- `attr.upstream` (cœur, `src = 'volt'`) : liste JSON des jeux de données amont d'Overture derrière chaque lieu
  (`["AllThePlaces","meta"]`…), y compris quand le lieu fusionne plusieurs enregistrements. Packs
  `2026-12-20-q3b` : 2 619 lieux citent AllThePlaces (766 en 80, 1 853 en 62).
- `python3 -m voltplaces.build … --exclude-upstream AllThePlaces` : retire, avant le regroupement, tout
  enregistrement Overture qui cite ce jeu, même s'il en cite un autre (Overture ne dit pas assez finement quel
  champ vient d'où pour faire mieux sans risque). Le lieu reste s'il a une autre source. La ligne d'attribution
  disparaît alors des métadonnées. Effet mesuré (`BENCHMARKS.md` §2 quater) : 1 641 lieux de moins (−2,8 %), recherche quasi inchangée sur les corpus (tirés d'OSM).
- Sources de remplacement pour les 1 402 lieux qui n'ont qu'AllThePlaces (liste
  `/mnt/project-files/places/atp/atp-seul-2026-12-20.tsv`, tri automatique à vérifier) :

| Piste | Lieux | Suite |
|---|---|---|
| Doublon probable : même enseigne à moins de 150 m d'un lieu d'une autre source | 87 | règle de fusion à corriger ; le lieu survit à l'exclusion |
| Voisin de même catégorie à moins de 60 m, autre nom | 313 | à vérifier : souvent le même lieu sous sa raison sociale SIRENE |
| Objet OSM rattaché (couche ODbL seulement) | 161 | survit dans la couche séparée, pas dans le cœur |
| Distributeurs de billets, consignes à colis, parkings : aucune source ouverte connue | 244 | demandes aux opérateurs (banques, Amazon, Effia…) |
| Aucune autre source trouvée | 597 | surtout garages, agences, magasins de vêtements : SIRENE à rapprocher par SIRET d'enseigne, ou demandes de partenariat |

**Variantes de distribution (demande du 20/12/2026, 21h22 Paris).** `build --profile alpha` garde toutes les
sources (référence des bancs) ; `build --profile commercial` exclut AllThePlaces par défaut et l'écrit dans
`meta.profile`. Les deux variantes sont générées et mesurées à chaque livraison (`BENCHMARKS.md` §2 quinquies),
y compris sur le corpus indépendant d'OSM `bench/indep_80_62.tsv`.

## 6. Séparation ODbL : ce qui a été vérifié (20/12/2026)

- **Le cœur ne dépend pas d'OSM** : générés le même jour avec et sans le fichier OSM, les deux `places-FR-80`
  et `places-FR-62` ont des tables identiques (place, name, ref, attr, alias, charger_link, commune, geo,
  meta hors date de génération), comparées par empreinte SHA-256 table par table.
- `validate.py` refuse un cœur contenant une référence `osm:` ; le rapprochement OSM ↔ cœur n'est stocké que
  dans `places-osm` (table `link`).
- Les horaires La Poste (ODbL) ne sont écrits que dans `places-osm` ; le cœur n'en contient aucun.
- Le registre d'identifiants (non distribué) contient des clés OSM pour numéroter les lieux OSM seuls ; il ne
  sort jamais de la machine de génération.
- Reste à traiter avant diffusion publique : la fusion des résultats Places et des objets des cartes (eux aussi
  ODbL) dans la barre de recherche unique de l'application, et le §4.5 (base collective) ci-dessus ; mise à
  disposition de `places-osm` sous ODbL sur le serveur de packs.

## 7. Audit complémentaire de la séparation ODbL (21/12/2026, contre-expertise)

Ceci est un relevé technique, **pas un avis juridique** : la conformité reste à confirmer par un juriste avant
toute commercialisation.

| Point | Constat | Suite |
|---|---|---|
| Alias d'identifiants (`alias`) | **Écart trouvé.** Quand un lieu OSM seul d'une génération précédente est rapproché d'un lieu du cœur, son ancien id devient un alias du nouveau. Ce fait vient du rapprochement avec OSM et était écrit dans le **cœur** : 1 284 alias sur 1 554 dans q3f (ids VoltNav seulement, aucun nom ni position OSM). La vérification du § 6 ne l'avait pas vu : elle comparait deux générations faites sur un registre neuf, où ce cas ne se produit pas. En plus, chaque pack du cœur contenait les alias de toutes les zones. | Corrigé pour la prochaine génération (26326627) : ces alias vont dans `places-osm-FR-xx` ; registres existants migrés à l'ouverture ; un pack ne garde que les alias de sa zone. q3f reste la référence et n'est pas regénéré. Comparaison avec/sans OSM sur un registre **déjà utilisé** : tests permanents `test_odbl_separation.py` (synthétiques, 2 générations) ; lieux OSM seuls numérotés à part (b9e53f5f) ; voir ID_STABILITY.md. Sur données réelles : à la candidate q3g. |
| Liens (`link`, `charger_link`) | `link` (lieu ↔ objet OSM) seulement dans `places-osm` ; `charger_link` (lieu ↔ station IRVE, Licence Ouverte) dans le cœur. | conforme au découpage |
| Attributs dérivés d'OSM | `pin_on_road` (fichier du fil Maps, calculé sur les routes OSM), `pin_check` (bâtiments et occupation du sol OSM), points d'accès, horaires OSM : tous écrits dans `places-osm` avec `src = osm`. `pin`, `pin_source`, `entrances` du cœur viennent des sources du cœur et des relevés sur orthophotographie IGN (Licence Ouverte). | conforme |
| Index national et `places-brands-FR` | communes IGN, codes postaux La Poste (Licence Ouverte), SIRENE, Overture : aucune donnée OSM. | peut aller dans l'APK |
| Fusion et dédoublonnage des résultats dans l'application | La liste affichée mêle cartes (OSM), Places cœur et couche ODbL : c'est une œuvre produite (affichage), qui demande l'attribution OSM visible, pas le partage du cœur. Le dédoublonnage choisit une ligne à l'affichage et n'écrit rien dans les packs. | vérifier côté application que l'attribution « © les contributeurs d'OpenStreetMap » est visible quand une ligne vient des cartes ou de `places-osm` |
| Caches | Le cache de recherche proposé (HYBRID_SEARCH.md § 5) garde 50 requêtes 24 h en mémoire : extraction non substantielle. Ne jamais écrire un cache persistant qui fusionne `places-osm` et le cœur dans une même base. | règle à respecter par l'application |
| Exports (favoris, trajets, partage d'un lieu) | quelques fiches à la fois : non substantiel ; garder la mention de source dans l'export d'une fiche issue d'OSM. | à vérifier côté application |
| Serveur (complément en ligne, non déployé) | réponses = œuvre produite, attribution déjà renvoyée (`attribution` dans la réponse) ; le serveur lit les mêmes packs séparés. | conforme sur le papier |

**Mise à disposition des bases dérivées (prête, rien de publié).** `places-osm-FR-xx` est une base dérivée
d'OpenStreetMap : en la distribuant, on doit la proposer sous ODbL 1.0. Proposition : la publier telle quelle à côté
des packs (`/packs/FR/places-osm/<version>/`), avec un `LISEZMOI` (licence ODbL 1.0, date de l'extrait OSM, version,
attribution, lien vers le code de génération `tools/volt/places/`), conserver les versions publiées autant que les
packs (rétention commune), et lister dans le manifeste la licence de chaque fichier (`license` SPDX, déjà présent).
Le cœur (`places-FR-xx`) et l'index national restent sous leurs licences d'origine (Licence Ouverte, CDLA,
Apache, CC0) sans obligation de partage à l'identique.

**Profil commercial.** `--profile commercial` exclut AllThePlaces (vérifié 20/12 : −1 641 lieux, recherche
inchangée sur le corpus indépendant) ; à garder pour toute version payante.
