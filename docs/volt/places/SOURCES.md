# VoltNav Places : sources

Comparatif des sources de points d'intérêt pour la France, puis l'Europe. Colonne « Statut » :
**utilisée** (dans les packs du pilote 80/62), **à intégrer** (jugée utile, pas encore branchée),
**écartée** (avec la raison). Les fréquences et volumes marqués *mesuré* viennent des fichiers téléchargés le
20/12/2026 ; le reste est l'information publiée par le producteur et n'a pas été vérifié par nous.

Interdit quelle que soit la source : aspirer Google Maps, Waze, Apple Plans, Bing, TripAdvisor, PagesJaunes ou
tout service propriétaire (conditions d'utilisation et droit des bases de données).

## 1. Sources utilisées

| Source | Licence | Rafraîchissement réel | Couverture 80/62 (mesuré) | Coordonnées | Horaires | Usage dans VoltNav |
|---|---|---|---|---|---|---|
| Overture Maps Places (release 2026-12-16.0) | CDLA-Permissive-2.0 ; enregistrements Foursquare Apache-2.0 ; AllThePlaces CC0 | mensuelle | 113 494 lieux dans le rectangle, 91 690 dans les communes 80/62 ; téléphone 82 %, site web 55 % ; date de mise à jour médiane 30/11/2026 | point (souvent centroïde ou pin d'adresse) | non | ossature : noms, marques, catégories, téléphones, sites |
| SIRENE établissements (stock 01/12/2026) + géolocalisation INSEE (11/2026) | Licence Ouverte 2.0 (Etalab) | stock mensuel, API quotidienne | 156 845 établissements retenus avant filtre (115 917 ouverts, 40 936 fermés) | Lambert 93 de l'adresse, qualité variable | non | existence officielle, fermetures, enseignes, exploitant (franchises) |
| Prix des carburants (flux instantané v2) | Licence Ouverte 2.0 | toutes les 10 min | 973 stations | point déclaré par la station | oui (par jour, souvent partiel) | stations, carburants, services, horaires ; prix = dynamique, hors packs |
| IRVE consolidée (transport.data.gouv.fr, 20/12) | Licence Ouverte 2.0 | consolidation quotidienne | stations du rectangle 80/62 | point déclaré | champ libre, rarement exploitable | **lien seulement** (`charger_link`) ; le flux `chargers` reste celui du fil Application |
| Annuaire de l'administration (service-public.fr, export du 20/12) | Licence Ouverte 2.0 (DILA) | mise à jour continue | 3 231 services, 2 809 retenus (mairies, police, gendarmerie, France services, CAF, CPAM, trésoreries…), 1 815 avec horaires lisibles | adresse géocodée | oui (plages par jour ; ignorées si un commentaire libre les accompagne) | existence officielle, horaires, téléphones des services publics ; les agents nommés ne sont jamais lus |
| IGN ADMIN EXPRESS COG CARTO 2026 | Licence Ouverte 2.0 | annuelle (+ mises à jour) | toutes les communes et communes déléguées | polygones | - | découpage par département, pivot commune de la recherche (Hesdin dans Hesdin-la-Forêt) |
| OpenStreetMap (Geofabrik / openstreetmap.fr, 20/12) | **ODbL 1.0** | quotidienne | 36 072 POI, 10 822 rapprochés d'un lieu du cœur, 25 250 OSM seulement | nœuds, polygones, entrées, parkings, voirie | oui (`opening_hours`) | **fichier séparé `places-osm`** : horaires, accès voiture, POI absents ailleurs |

## 2. Sources à intégrer

| Source | Licence | Intérêt | Point bloquant |
|---|---|---|---|
| Base permanente des équipements (BPE, INSEE) | Licence Ouverte 2.0 | couverture exhaustive santé, enseignement, sport, commerces par grandes familles, géolocalisés | annuelle, pas de noms pour beaucoup d'équipements : sert à vérifier une couverture, pas à nommer |
| DATAtourisme | Licence Ouverte 2.0 (annoncée par le producteur, à confirmer fichier par fichier) | restaurants, hôtels, sites touristiques, horaires d'ouverture, accessibilité | depuis 12/2026 export national quotidien public sur data.gouv.fr, sans compte : CSV par région (périodes d'ouverture seulement, 25 476 objets en 80/62) et RDF `datatourisme.nt.zip` 1,7 Go (horaires hebdomadaires `openingHoursSpecification`) ; **mesuré le 20/12 (`bench/datatourisme_hours.py`)** : 25 183 objets en 80/62, 17 880 avec des périodes d'ouverture, mais aucune ne porte de jour de semaine (périodes datées, souvent périmées : 2013-2025) ; 1 seul horaire hebdomadaire valide aujourd'hui ; 0 lieu du pack gagnerait un horaire. Les horaires hebdomadaires existent dans d'autres régions (311 785 jours de semaine au national) : à remesurer région par région pour la France |
| La Poste : calendrier d'ouverture des bureaux, agences postales et relais poste | **ODbL** (fiche data.gouv.fr du 20/12) | horaires jour par jour des 3 mois à venir, heures limites de dépôt | ODbL : ne peut aller que dans une couche séparée et attribuée (comme `places-osm`), jamais dans le cœur ; horaire hebdomadaire déduit seulement si les semaines du calendrier concordent, sinon rien |
| AllThePlaces (localisateurs de magasins des enseignes) | CC0 annoncée par le projet, mais données extraites des sites des enseignes : droit sui generis des bases de l'enseigne non levé, débat ouvert dans la communauté OSM | horaires des chaînes (restauration rapide, supermarchés, carburant, auto) | **à arbitrer par Guillaume** ; non utilisé (le cahier exclut l'aspiration de services propriétaires, un localisateur d'enseigne n'est réutilisable que si l'enseigne l'autorise) |
| Localisateurs officiels des enseignes | conditions du site de chaque enseigne | horaires à jour | conditions pas encore lues enseigne par enseigne ; par défaut aucune réutilisation sans autorisation écrite de l'enseigne, pas d'aspiration |
| Open data des collectivités (Amiens Métropole, CA du Boulonnais, Région Hauts-de-France) | Licence Ouverte en général | équipements publics, marchés, parkings | volumes faibles hors équipements publics déjà couverts par l'Annuaire de l'administration |
| La Poste : points de contact et horaires | à confirmer | bureaux, relais, horaires détaillés | serveur datanova injoignable depuis le conteneur le 20/12 |
| Base nationale des lieux de stationnement, aires de covoiturage | Licence Ouverte 2.0 | parkings publics, gabarit, gratuité, nombre de places | à brancher sur le calcul d'accès voiture |
| Toilettes publiques, aires de camping-car, aires de repos | variable (collectivités, concessionnaires autoroutiers) | requêtes « toilettes sur les 30 prochains km », « aire de repos avec recharge » | données éparses ; OSM couvre déjà une partie dans `places-osm` |
| Name Suggestion Index (marques) | BSD-3-Clause (à revérifier avant intégration) | normalisation des enseignes européennes | rien ; à brancher pour l'Europe (aujourd'hui `data/brands.tsv`, 110 marques) |
| Wikidata | CC0 | identifiants de marques, multilingue | aucun |
| Foursquare OS Places (direct) | Apache-2.0 | déjà présent via Overture ; utile seulement si Overture cessait de le reprendre | - |

## 3. Sources écartées

| Source | Raison |
|---|---|
| Google Maps, Waze, Apple Plans, Bing, Here, TomTom (gratuits ou non) | conditions d'utilisation, pas de redistribution, coût |
| Pages Jaunes, TripAdvisor, Yelp, sites d'avis | aspiration interdite, droit des bases de données |
| BAN dans les packs Places | déjà livrée par le pack `addresses` du fil Application (règle du contrat) |
| IRVE brute dans les packs Places | flux `chargers` unique (contrat) ; Places ne garde qu'un lien station → lieu |
| Données « NC » ou « usage non commercial » (certains open data locaux) | version payante prévue : aucune clause NC |
| SIRENE non diffusible, entreprises individuelles sans enseigne, domiciliations | données personnelles, pas d'accueil du public |

## 4. Filtres appliqués à SIRENE

Pour ne pas publier des domiciles ni des sociétés sans accueil :

- établissements diffusibles seulement (`statutDiffusionEtablissement = O`) ;
- code NAF présent dans `data/map_naf.tsv` (commerces, restauration, santé, services au public) ; les codes
  marqués `sign` (agences immobilières, médecins, dentistes, coiffure à domicile…) exigent une enseigne ;
- une enseigne, ou une dénomination de personne morale (jamais le nom d'un entrepreneur individuel) ;
- adresses écartées si elles contiennent APPT, ETAGE, BAT, CHEZ, RESIDENCE ; noms écartés si DOMICILE, MOBILE,
  AMBULANT, HOLDING, SCI ;
- un établissement SIRENE seul ne crée un lieu que s'il est ouvert ; fermé, il sert à marquer un lieu existant
  « fermé » ou « peut-être fermé ».

## 5. Europe

Overture, OSM, Foursquare OS Places, Wikidata et NSI couvrent toute l'Europe sous les mêmes licences ; c'est
l'ossature européenne. Les registres officiels équivalents à SIRENE sont nationaux et de licences variables
(Belgique BCE, Pays-Bas KvK payant, Espagne, Italie, Allemagne sans registre ouvert) : à étudier pays par pays,
jamais intégrés sans vérification de licence. Voir [ARCHITECTURE.md](ARCHITECTURE.md) §10.
