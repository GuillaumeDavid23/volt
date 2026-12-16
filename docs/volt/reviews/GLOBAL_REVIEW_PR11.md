# Revue — PR #11 : Traffic Engine (sources publiques et prototype)

Rapport destiné à la contre-expertise. Version auditée : code au commit `d824632b` (branche `claude/project-thread-ex02pm`), ce rapport dans le commit suivant de la même PR. Rédigé le 16/12/2026.

## 1. État réel

| Niveau | État |
|---|---|
| Implémenté | Oui : package `fr.hexoria.volt.ev.traffic` (7 fichiers, Kotlin pur) |
| Compilé | Oui, module `:libs:ev` |
| Testé automatiquement | Oui : 28 tests JVM nouveaux (104 au total dans `libs/ev`, tous verts), ktlint et detekt verts |
| Simulé | Graphe routier factice uniquement (`FakeRoadGraph`) |
| Testé sur téléphone | **Non**. Rien n'est branché dans l'application |
| Testé dans Android Auto | **Non** |
| Validé sur véhicule réel | **Non** |

Aucun fichier Organic Maps ni aucun code de l'application n'est modifié. La PR ne change rien au comportement de l'alpha.

## 2. Ce que demandait Guillaume (section 8) et ce qui est fait

| Demande | Fait | Où |
|---|---|---|
| Étudier Bison Futé, transport.data.gouv.fr, DATEX II | Oui, flux réels téléchargés et analysés le 16/12 | §3 |
| Couverture, formats, licences, fraîcheur, accès, redistribution | Oui | §3 |
| Architecture indépendante des fournisseurs | Oui : `TrafficProvider`, `TrafficSnapshot`, `TrafficSource` | §4 |
| Map-matching avec le graphe | Prototype sur une interface `RoadGraphView`, implémentation C++ à faire | §4.3 |
| Sens de circulation | Oui, par chemin orienté entre les deux extrémités | §4.3 |
| Mises à jour temporaires, cache, données périmées, hors ligne | Oui : `FreshnessPolicy`, `TrafficCache`, `TrafficStore`, ETag | §4.4 |
| Couverture partielle, absence de données ≠ fluide | Oui : `TrafficCondition.NO_DATA`, testé | §4.5 |
| Fournisseurs commerciaux ou communautaires futurs | Préparé par l'interface, rien d'implémenté, aucun abonnement | §6 |
| Recalcul intelligent, aucun détour absurde | Hors de ce fil : hystérésis côté Routing Engine 2.0 ; ce fil fournit l'état « fermeture confirmée » | §4.5 |
| Aucune dépense, Apache 2.0 préservée | Oui : aucune dépendance ajoutée, données sous Licence Ouverte 2.0 | §5 |

## 3. Sources publiques françaises : constats mesurés

Téléchargements faits le 16/12/2026 vers 9 h 30 (heure de Paris) depuis l'environnement cloud.

### 3.1 Flux ouverts (sans identifiant)

Publiés par les DIR (Directions interdépartementales des routes) sur le serveur Bison Futé « tipi » et référencés par le point d'accès national transport.data.gouv.fr. Licence Ouverte / Open Licence 2.0 indiquée sur les deux jeux de données data.gouv.fr ([événements](https://www.data.gouv.fr/datasets/62558686864eeafd3af07eac), [état de circulation](https://www.data.gouv.fr/datasets/626113a9e7a3010e25422e7f)) et sur la [page Bison Futé des données RRN](https://www.bison-fute.gouv.fr/imprimer,article11219.html).

| Flux | URL (HTTPS fonctionne) | Format | Taille brute / gzip | Cadence annoncée | Constat |
|---|---|---|---|---|---|
| Événements DIR | `…/publicationsDIR/Evenementiel-DIR/grt/RRN/content.xml` | DATEX II 2.0, SOAP, `SituationPublication` | 2,38 Mo / 116 Ko | temps réel (agrégat) | 248 situations, 428 enregistrements ; heure de publication 9 min avant le téléchargement |
| Vitesses et débits (QTV) | `…/QTV-DIR/qtvDir.xml` | DATEX II 2.0, `MeasuredDataPublication` | 1,2 à 1,4 Mo / 27 Ko | 6 min | 1 366 stations, toutes horodatées de la même heure |
| Table des stations | `…/QTV-DIR/refDir.csv` | CSV `;`, Lambert-93 | 90 à 113 Ko | rare | voir anomalies ci-dessous |
| Traficolor | `…/TRAFICOLOR-DIR/` | répertoires par agglomération | — | 1 à 6 min | non exploité ; 21 agglomérations dont Calais et Lille, ni Amiens ni Arras |

Préfixe : `https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR`. Le serveur renvoie `ETag` et `Last-Modified`, et répond `304` à une requête conditionnelle (vérifié). La compression gzip divise le volume par 20 : une actualisation coûte environ 140 Ko de données mobiles, et rien quand rien n'a changé.

Contenu des événements (analyse du fichier complet) :

- Types : travaux 168, restrictions de voies 111 (dont 12 `roadClosed` et 7 `closedPermanentlyForTheWinter`), déviations 26, limitations de vitesse 25, obstacles 44, accidents 7, bouchons (`AbnormalTraffic`) 7, météo 7.
- Localisation : toujours des coordonnées WGS84 (TPEG point ou linéaire from/to) plus un code ALERT-C (table France n° 32, version 11.0) pour 395 enregistrements. Numéro de route (`roadNumber`, ex. `A0016`) ou nom de lien (`D8`) présent pour 100 % des événements lus.
- Sens : 211 événements orientés, 96 « deux sens », 115 sans sens exploitable (points avec un sens cardinal seulement).
- Validité : 274 enregistrements sur 428 ont une date de fin ; les autres n'en ont pas et se terminent quand ils disparaissent du flux. 6 enregistrements `suspended`.
- Fiabilité : `probabilityOfOccurrence` = certain 406, probable 19, risque 3. Des fermetures datent de 2024 (affaissement de chaussée sur une départementale) : elles restent valides tant qu'elles sont publiées.
- Sources : les 10 DIR, plus deux messages APRR et deux de la Gendarmerie.

### 3.2 Couverture : ce qui manque, surtout dans la Somme et le Pas-de-Calais

1. **Les autoroutes concédées ne sont pas dans les flux ouverts.** La page Bison Futé l'écrit explicitement ; les données des sociétés d'autoroutes (« QTV-SCA », « Action b ») sont en accès restreint. Dans la région de Guillaume cela exclut les autoroutes Sanef A1, A16 (section concédée au sud de Boulogne), A26 et A29. Restent couverts : A16 Boulogne–Belgique, A25, A21, A23, N25, N1, N29, N31… (réseau DIR Nord).
2. **Aucune vitesse plaçable dans le Nord.** Dans `refDir.csv`, les 163 stations DIR Nord et les 104 stations DIR Nord-Ouest n'ont ni coordonnées ni numéro de route. Leurs vitesses sont lues mais ignorées (testé). Au niveau national : 734 stations localisées sur 1 366, dont 511 avec début et fin (donc un sens).
3. **Anomalie de format :** les lignes de `refDir.csv` ont 19 champs pour un en-tête de 20. Les colonnes utiles (axe, coordonnées) sont correctes en alignant à droite ; c'est ce que fait `DirSiteTable` (commentaire et test). Le fichier servi en HTTPS (1 166 lignes) diffère de celui servi via le lien data.gouv.fr (1 366 lignes) : à signaler au producteur.
4. Événements DIR Nord dans le fichier du 16/12 : 23 ; dans la zone Nord-Pas-de-Calais–Somme stricte (lat > 49,5, lon < 3,2) : 10, sur A16, A21, A23, A25, N27, N356. Aucun bouchon mesuré, aucun temps de parcours (Bison Futé les annonce « ultérieurement »).

Conséquence honnête : pour les trajets de Guillaume, l'information utile se limitera d'abord aux **fermetures, travaux et accidents du réseau DIR**. Ni vitesse observée, ni information sur les autoroutes à péage Sanef.

### 3.3 Flux à accès restreint (non utilisés)

Bison Futé publie aussi, avec identifiants, les flux « Action b » (événements temps réel dont bouchons et fermetures, vitesses des sociétés d'autoroutes) et « Action c » (événements liés à la sécurité routière, règlement UE 886/2013). La [licence Action c](https://m.bison-fute.gouv.fr/IMG/pdf/Licence_reutilisation_donnees_action_c_-_vdef-3-3.pdf) autorise la redistribution et l'intégration dans un produit payant, sous conditions : diffusion gratuite de l'information à l'usager, mention « Information fournie par … », date de dernière mise à jour, pas d'altération, et, si le réutilisateur produit lui-même ce type de données, obligation de les publier sur le point d'accès national. L'obtention d'identifiants est une démarche au nom de Guillaume : **décision à lui laisser**, rien n'a été demandé.

## 4. Architecture du prototype

### 4.1 Fichiers

| Fichier | Rôle |
|---|---|
| `TrafficModel.kt` | Modèle commun : `TrafficEvent`, `TrafficLocation`, `SpeedObservation`, `TrafficSnapshot`, `TrafficSource` (attribution obligatoire) |
| `Datex2Parser.kt` | Lecture DATEX II 2.x (événements, mesures), normalisation des numéros de route, ISO 8601 sans java.time (minSdk 21) ; entités externes refusées (XXE) |
| `DirSiteTable.kt` | Table des stations, conversion Lambert-93 → WGS84 (algorithmes IGN) |
| `TrafficProvider.kt` | Interface fournisseur, `HttpFetcher` injecté, `BisonFuteDirProvider` (ETag, 304, repli sur le cache) |
| `TrafficCache.kt` | `FreshnessPolicy`, `TrafficCache`, `TrafficStore` (fichiers bruts persistés) |
| `TrafficMatcher.kt` | `EdgeKey`, `RoadGraphView`, appariement sur le graphe |
| `TrafficOverlay.kt` | Contrat par tronçon `EdgeTraffic` consommé par le routage |

```
HttpFetcher ─> TrafficProvider (Bison Futé, demain TomTom/HERE/communauté)
                   │ TrafficSnapshot (événements + vitesses, horodatés, attribués)
                   ▼
              TrafficCache ◄─► TrafficStore (fichiers bruts + ETag + heure de téléchargement)
                   │
                   ▼
              TrafficOverlay.build(…, TrafficMatcher(RoadGraphView = moteur C++ via JNI))
                   │ edgeTraffic(EdgeKey, now, vitesseLibre) -> EdgeTraffic
                   ▼
              Routing Engine 2.0 (coût de sélection, ETA, hystérésis) — autre fil
```

### 4.2 Séparation des responsabilités

Le moteur de trafic ne produit **que des observations**. Il ne calcule aucune pénalité et ne touche pas à l'ETA. C'est le routage qui décide comment une condition modifie le coût de sélection et le temps estimé. Partage convenu avec le fil Routing Engine 2.0 le 16/12 : vitesse observée vers l'ETA, marge de prudence uniquement dans le coût.

Clé de tronçon convenue : `EdgeKey(mwmName, mwmVersion, featureId, segmentIdx, forward)`. Elle reprend `traffic::TrafficInfo::RoadSegmentId` hérité de MAPS.ME et ajoute la carte, car un `featureId` n'est unique que dans une mwm.

### 4.3 Map-matching

Règles (toutes testées sur une 2×2 voies A16 avec une D940 parallèle à 40 m) :

- si l'événement a un numéro de route et que le graphe en connaît, seuls les tronçons de même numéro sont candidats. Sinon l'événement reste **non apparié** (`ROAD_REF_MISMATCH`) plutôt que d'être posé sur une route parallèle ;
- un événement linéaire = le plus court chemin orienté entre ses deux extrémités, limité à 1,5 × la distance à vol d'oiseau + 500 m. Sur une 2×2 voies, la chaussée opposée n'a pas de chemin court de `from` à `to`, ce qui donne le sens sans dépendre des libellés cardinaux ;
- « deux sens » : chemin dans les deux ordres ; sens inconnu : les deux, confiance `LOW` ;
- un événement ponctuel couvre les deux sens du tronçon le plus proche ;
- une station de comptage sans sens (point seul) est ignorée pour les vitesses.

Non fait : l'implémentation de `RoadGraphView` au-dessus du moteur C++ (recherche des tronçons proches et chemin orienté via JNI). C'est le point de jonction avec le fil Routing Engine 2.0. Les codes ALERT-C ne sont pas exploités : la table de localisation française n'a pas été trouvée en accès libre, et les coordonnées suffisent.

### 4.4 Fraîcheur, cache, hors ligne

| Seuil | Événements | Vitesses |
|---|---|---|
| Périmé (affiché pour info, pas fiable pour le routage) | 30 min | 15 min |
| Expiré (supprimé, retour à `NO_DATA`) | 6 h | 30 min |

- L'âge vient de l'heure de **téléchargement**, conservée dans le cache disque. Une donnée relue hors ligne garde son âge réel et n'est jamais présentée comme fraîche (testé).
- Un `304` confirme la copie locale et remet son heure à jour ; une erreur réseau renvoie la copie locale (`FROM_CACHE`) ; sans copie : `UNAVAILABLE` (testés).
- Horodatage dans le futur de plus de 5 min (horloge du téléphone reculée) : traité comme périmé (testé).
- Un téléchargement plus ancien arrivé en retard ne remplace pas un plus récent (testé).
- L'âge d'un instantané est celui du plus ancien des deux fichiers (événements, vitesses).

### 4.5 Contrat `EdgeTraffic`

- `NO_DATA` : aucune information. **Jamais assimilé à fluide** ; le routage garde son modèle hors ligne. Les travaux ou accidents frais sans mesure laissent aussi `NO_DATA` (ils ne disent rien du débit) mais sont listés dans `events`.
- `FREE_FLOW` / `SLOW` / `CONGESTED` : seulement avec une vitesse mesurée fraîche (ratio à la vitesse libre ≥ 0,8 / ≥ 0,5 / < 0,5), ou un bouchon certain publié comme événement.
- `CLOSED` + `ClosureState.CONFIRMED` : fermeture fraîche, certaine, appariée avec une confiance haute ou moyenne. C'est le booléen qu'attend l'hystérésis du routage pour recalculer immédiatement.
- `ClosureState.UNCONFIRMED` : fermeture probable, mal appariée ou périmée : à proposer au conducteur, pas à imposer.
- `STALE` : données présentes mais trop vieilles.
- `sources` porte l'attribution à afficher.

## 5. Licences

| Élément | Licence | Compatibilité |
|---|---|---|
| Flux DIR ouverts (événements, QTV, stations) | Licence Ouverte 2.0 (Etalab) | Réutilisation commerciale permise, attribution obligatoire (source et date). Compatible avec une version payante de VoltNav. Attribution prévue dans `TrafficSource` ; l'écran qui l'affiche reste à faire |
| Extraits de flux dans `src/test/resources` | Licence Ouverte 2.0 | Redistribution permise avec mention, faite dans l'en-tête du test |
| Flux Action b / Action c | Licence Bison Futé dédiée, identifiants | Non utilisés ; conditions résumées au §3.3 |
| Code ajouté | Apache 2.0 | Aucune dépendance nouvelle : DOM `javax.xml` présent sur Android et la JVM |
| Projets libres étudiés (CoMaps, Navit/TraFF) | Non intégrés | Le [wiki OSM](https://wiki.openstreetmap.org/wiki/Traffic_data) indique un projet trafic CoMaps « en développement » et Organic Maps « en planification ». La licence de tout code repris sera à vérifier avant usage |

## 6. Comparaison des approches (trafic uniquement)

| Moteur | Approche trafic | Ce qu'on en retient |
|---|---|---|
| MAPS.ME / Organic Maps (déjà dans le dépôt) | `libs/traffic` : couleurs par tronçon (`SpeedGroup` G0–G5, `TempBlock`, `Unknown`) téléchargées par mwm ; `TrafficStash` les injecte dans `EdgeEstimator` | Le pipeline existe mais il est **désactivé** : `CreateTrafficStash` renvoie `nullptr` (`index_router.cpp:159`) et `TRAFFIC_DATA_BASE_URL` est vide (`private.h`). `EdgeEstimator` multiplie le **même** résultat par le facteur trafic puis par une pénalité fixe ×1,8, pour le coût comme pour l'ETA (`edge_estimator.cpp:477-488`) : cela mélange pénalité et temps réel, à séparer au rebranchement (convenu avec le fil routage). `SpeedGroup::Unknown` donne un facteur 1, ce qui revient à traiter l'absence de donnée comme fluide côté coût : acceptable pour le coût, mais l'interface affichage doit montrer « inconnu » |
| OSRM | Fichiers CSV de vitesses par paire de nœuds OSM, appliqués par `osrm-customize` (MLD) ([wiki](https://github-wiki-see.page/m/Project-OSRM/osrm-backend/wiki/Traffic)) | Mise à jour par lot côté serveur ; pas adapté à un graphe embarqué hors ligne mis à jour en direct |
| Valhalla | Tuiles de vitesse : historique compressé par tronçon et tuile trafic temps réel séparée lue à la requête ([doc](https://valhalla.github.io/valhalla/mjolnir/historical_traffic)) | Bonne idée à reprendre : séparer vitesse historique et vitesse temps réel, avec un âge par valeur |
| GraphHopper | Modèles personnalisés ; trafic via fichiers de vitesses ou intégration commerciale | Rien de spécifique pour le hors ligne mobile |
| BRouter | Pas de trafic temps réel | Confirme que le hors ligne pur se passe de trafic : le trafic doit rester une couche optionnelle |

Conclusion : réutiliser la structure MAPS.ME (`TrafficStash`, `RoadSegmentId`, `TempBlock`) côté C++ et l'alimenter depuis ce moteur Kotlin, plutôt que d'en créer une nouvelle. Rien ne justifie de remplacer le moteur.

## 7. Performances mesurées

Sur la JVM de l'environnement cloud (pas sur le téléphone), fichier national complet du 16/12 :

| Mesure | Valeur |
|---|---|
| Lecture des événements (2,38 Mo, 422 enregistrements gardés) | 253 ms à froid, 66 à 93 ms ensuite |
| Mémoire temporaire du DOM | 15 à 20 Mo |
| Vitesses + table des stations (1 206 mesures, 602 localisables) | 38 à 82 ms |

À mesurer sur le S26 Ultra avant branchement. Si la mémoire pose problème : lecteur en flux (`XmlPullParser`) ou filtrage par emprise autour de l'itinéraire.

## 8. Anomalies, limites et risques

- Couverture nulle sur les autoroutes Sanef et vitesses inutilisables dans le Nord (§3.2) : **risque principal**. L'interface devra dire « trafic non couvert sur cette section », jamais afficher du vert.
- `RoadGraphView` n'a pas d'implémentation réelle : le map-matching n'est validé que sur un graphe factice.
- Les noms de routes du graphe OSM (`ref=A 16;E 402`, refs multiples) devront passer par la même normalisation, y compris pour les refs multiples : à traiter dans l'implémentation C++.
- Les événements ponctuels sans numéro de route ou sans sens restent en confiance basse et ne ferment jamais une route automatiquement.
- Les périodes de validité internes (« uniquement de jour ») ne sont pas lues : l'événement est considéré actif sur toute sa période globale (prudent pour l'affichage ; pour une fermeture, le routage ne la traitera comme confirmée que si elle est fraîche).
- Seuils de fraîcheur à valider sur plusieurs jours de collecte.
- Le format du serveur peut changer (la licence Action c prévoit un préavis de 90 jours) : les tests sur extraits réels détecteront une rupture de format.

## 9. Prochaines étapes proposées

1. Fil Routing Engine 2.0 : implémenter `RoadGraphView` en C++/JNI et rebrancher `TrafficStash` en séparant ETA (vitesse observée) et coût (marge de prudence).
2. Côté app : `TrafficStore` sur fichiers, actualisation toutes les 5 min **seulement en navigation active** et sur réseau disponible, interrupteur dans les réglages, éteint par défaut tant que rien n'est essayé sur route.
3. Affichage : fermetures et travaux sur l'itinéraire, avec source et heure (« Bison Futé / DIR, info de 9 h 03 »), et mention « trafic non couvert » sur les sections hors réseau DIR.
4. Collecte de plusieurs jours de flux pour régler les seuils et mesurer le taux d'appariement réel (`TrafficOverlay.stats`).
5. Décision de Guillaume : demander ou non des identifiants Action b / Action c (gratuits, mais engagement de licence à son nom).
6. Plus tard : fournisseur communautaire VoltNav (vitesses agrégées anonymes, opt-in), ou commercial, derrière la même interface.
