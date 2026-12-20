# VoltNav Places : licences et attributions

Contrainte produit : une version payante est prévue. Aucune donnée GPL, aucune clause « non commercial » dans
l'APK ni dans les packs. Les données ODbL restent dans un fichier séparé et attribué. Ce document n'est pas un
avis juridique ; les points marqués « à confirmer » doivent l'être avant la diffusion publique.

## 1. Fichiers produits

| Fichier | Contenu | Licence du fichier | Attribution affichée |
|---|---|---|---|
| `places-<zone>.sqlite.gz` (type `places`) | Overture, SIRENE, prix-carburants, annuaire service-public, liens IRVE, communes IGN | `cdla-permissive-2.0 AND apache-2.0 AND etalab-2.0` (champ `meta.license`) | « Overture Maps Foundation ; Foursquare ; INSEE SIRENE ; ministère de l'Économie (prix des carburants) ; IGN ADMIN EXPRESS ; IRVE data.gouv.fr » (champ `meta.attribution`) |
| `places-osm-<zone>.sqlite.gz` (type `places-osm`) | POI, horaires et points d'accès issus d'OpenStreetMap, liens vers les lieux du cœur | **ODbL 1.0** (`meta.license = odbl-1.0`) | « © les contributeurs d'OpenStreetMap, ODbL » avec lien vers openstreetmap.org/copyright |

Aucune donnée OSM n'entre dans le fichier `places` : ni nom, ni position, ni horaire. Le rapprochement OSM ↔ lieu
est stocké dans le fichier ODbL (table `link`), pas dans le cœur. Le cœur reste donc utilisable sans ODbL.

## 2. Obligations par licence

**CDLA-Permissive-2.0 (Overture).** Redistribution et usage commercial permis ; fournir le texte de la licence
ou un lien avec les données. Aucune obligation de partage à l'identique.

**Apache-2.0 (enregistrements Foursquare dans Overture).** Usage commercial permis ; conserver la mention de
licence et de copyright (NOTICE) avec les données redistribuées.

**CC0 (AllThePlaces dans Overture).** Aucune obligation ; l'attribution est faite par courtoisie.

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
   à traiter une fois pour toutes avec le fil Maps).
2. Conditions de DATAtourisme fichier par fichier avant intégration.
3. Licence des données La Poste.
4. Attribution exacte attendue par Overture pour chaque fournisseur amont (Meta, Microsoft, Foursquare,
   PinMeTo, AllThePlaces) : aujourd'hui « Overture Maps Foundation ; Foursquare ».
