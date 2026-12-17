# Revue — PR #11 : Traffic Engine (sources publiques et prototype)

Rapport destiné à la contre-expertise, mis à jour le 16/12/2026 après la revue ChatGPT du commit `698fc18d`.

| Version | Commit | Contenu |
|---|---|---|
| Première revue | `d824632b` (code), `698fc18d` (rapport) | Prototype initial |
| Deuxième revue | `ad139601` (code), `7d9387d0` (rapport, dossier d'accès) | Corrections P1/P2 de la revue |
| **Version à auditer** | commit qui contient ce paragraphe (voir la PR #11) | Décisions de Guillaume du 16/12 10 h 25 : licences flux par flux, demande au nom d'Hexoria (non envoyée), conception du relais VPS (non déployé), règles anti-détour, résumé de route « pas de données » |

Documents liés : dossier d'accès aux flux restreints [`pr11-acces-bison-fute.md`](pr11-acces-bison-fute.md), licences flux par flux [`pr11-licences-sources.md`](pr11-licences-sources.md), conception du relais [`pr11-relais-vps.md`](pr11-relais-vps.md), étude du chantier 5 « informations routières » (accidents, travaux, dangers, radars, communautaire) [`pr11-infos-routieres.md`](pr11-infos-routieres.md).

## 1. État réel

| Niveau | État |
|---|---|
| Implémenté | Oui : package `fr.hexoria.volt.ev.traffic` (9 fichiers, Kotlin pur) |
| Compilé | Oui, module `:libs:ev` |
| Testé automatiquement | Oui : 57 tests JVM pour le trafic (17 lecteur DATEX II + 40 moteur), ktlint et detekt verts. Suite complète de `libs/ev` relancée avant le push, ktlint et detekt verts |
| Simulé | Graphes routiers factices uniquement (`FakeRoadGraph`) |
| Testé sur téléphone | **Non**. Rien n'est branché dans l'application |
| Testé dans Android Auto | **Non** |
| Validé sur véhicule réel | **Non** |

Aucun fichier Organic Maps ni aucun code de l'application n'est modifié. L'alpha n'est pas touchée. Le trafic reste expérimental, désactivé, et **aucune fermeture automatique n'est branchée dans le routage** (NO GO de la revue respecté).

## 2. Corrections demandées par la revue du 16/12 et réponses

| Point | Demande | Fait | Où | Tests |
|---|---|---|---|---|
| P1 Fraîcheur | Séparer publication, mesure, téléchargement, vérification HTTP | `FeedTimes(publishedAtMs, changedAtMs, checkedAtMs)` ; la fraîcheur suit `referenceMs` = publication du producteur, plafonnée à notre téléchargement. `checkedAtMs` ne sert qu'au diagnostic | `TrafficModel.kt` | `blockedPublicationIsStaleEvenIfTheServerAnswers`, `publicationTimeLaterThanDownloadIsCapped` |
| | Un 304 ne rajeunit pas une publication bloquée | 304 et « mêmes octets » mettent à jour `checkedAtMs` seulement | `TrafficProvider.kt` | `revalidationDoesNotRejuvenateAnOldPublication`, `sameBytesAgainDoNotRejuvenate` |
| | Fraîcheur indépendante événements / vitesses | `TrafficSnapshot.eventsFeed` et `speedsFeed` séparés ; vitesses jugées sur l'heure de chaque mesure | `TrafficModel.kt`, `TrafficOverlay.kt` | `measuredSpeedsAndTheirAge` |
| | Serveur joignable mais contenu figé | Couvert par les deux tests ci-dessus (304 et 200 identiques pendant 1 à 2 h) | | idem |
| P1 Map-matching | Ne plus choisir le chemin au nombre de segments | Score : écart longueur / vol d'oiseau + distance des ancres + cap du premier tronçon (événements < 500 m) + part du chemin portant le numéro | `TrafficMatcher.score` | `directedEventStaysOnItsCarriageway` |
| | Vérifier les tronçons intermédiaires | Chemin rejeté si plus de 10 % de sa longueur est sur une route d'un autre numéro, ou moins de 60 % sur le bon numéro ; bretelles sans numéro acceptées | idem | `pathLeavingTheRoadIsRejected`, `unnumberedSlipRoadIsAcceptedInsideAPath` |
| | Refs OSM multiples, échangeurs, chaussées de même numéro | `EdgeCandidate.refs` (ensemble, `A 16;E 402` → `A16`, `E402`), `isLink` ; chaussées séparées départagées par le chemin orienté | idem | `multipleOsmRefsMatchEitherNumber`, `bothDirectionsCoverBothCarriageways` |
| | Événements ponctuels | Filtre par cap si le flux donne un sens cardinal ; plusieurs routes à moins de 15 m → LOW ; **un point n'est jamais HIGH** | `matchPoint` | `pointEventWithoutHeading…`, `pointEventWithHeading…` |
| | Ambiguïté significative | Un second chemin sur d'autres tronçons à moins de 0,15 de score → LOW | `isAmbiguous` | `withoutRoadNumberAParallelRoadPreventsHigh` |
| | Confiance moyenne insuffisante pour fermer | Fermeture confirmée seulement avec HIGH | `TrafficOverlay.isConfirmed` | `uncertainOrProbableOrPoorlyMatchedClosuresAreNotConfirmed` |
| P1 Validité | Interpréter les périodes internes | Fenêtre horaire quotidienne + jours (`recurringTimePeriodOfDay`, `applicableDay`), heure de Paris, passage de minuit géré. Tout le reste (plusieurs périodes, exceptions, sous-périodes datées, nom seul) → `Uninterpretable` | `Datex2Parser.schedule`, `ValiditySchedule` | `recurringScheduleIsInterpretedInParisTime`, `exceptionPeriodMakesTheScheduleUninterpretable` |
| | Non interprétable → jamais confirmé | `Validity.UNCERTAIN` : événement affiché, fermeture `UNCONFIRMED` | `TrafficOverlay` | `uninterpretableScheduleNeverConfirms` |
| | Validité à l'heure de passage | `edgeTraffic(…, passageMs)` : validité jugée à l'heure de passage, fraîcheur à l'heure actuelle | idem | `validityIsJudgedAtTheTimeOfPassage` |
| P1 Certitude | État UNKNOWN, politique restrictive | `EventCertainty.UNKNOWN` si absent ou inconnu ; seul `CERTAIN` peut confirmer | `Datex2Parser` | `missingOrUnknownProbabilityIsUnknownNotCertain` |
| | Fraîcheur individuelle des bouchons | Un bouchon n'est actuel que si sa propre observation a moins de 20 min | `FreshnessPolicy.isCurrentObservation` | `oldQueueInAFreshFileIsNotCurrent` |
| P1 Cache | Valider avant de remplacer | Fichier analysé avant d'être stocké ; sinon dernière copie valide gardée avec son âge réel | `BisonFuteDirProvider.handle` | `invalidDownloadKeepsTheLastValidCopy` (page HTML, XML tronqué, 500, 302) |
| | Formats, XML tronqué, mauvais type de publication | `TrafficFormatException` (XML invalide, mauvaise publication, en-tête CSV inattendu) | `Datex2Parser`, `DirSiteTable.parseStrict` | `truncatedFileIsRejected`, `wrongPublicationTypeIsRejected`, `htmlErrorPageIsRejected` |
| | Cache disque atomique | `FileTrafficStore` : fichier temporaire, `fd.sync()`, renommage ; fichier illisible ignoré | `TrafficCache.kt` | `fileStoreRoundTripAndCorruption` |
| P2 Sécurité | XXE sans ignorer les erreurs de configuration | Tout `DOCTYPE`/`ENTITY` refusé **avant** l'analyse (protection indépendante du parseur ; le parseur Android ne connaît pas les options Xerces). Les options sûres sont posées en plus quand elles existent | `Datex2Parser.checkInput` | `externalEntitiesAreRefused` |
| | Taille limitée, y compris après décompression | 8 Mo, comptés sur le flux décompressé | `UrlConnectionHttpFetcher.readCapped`, `Datex2Parser.MAX_BYTES` | `cappedReaderStopsGzipBombs`, `oversizedInputIsRefused` |
| | Délais réseau, reprise | Connexion 10 s, lecture 30 s, HTTPS seul, pas de redirection ; reprise = prochaine actualisation, cache en attendant | `UrlConnectionHttpFetcher` | non testé (réseau) |
| P2 Performances | Ne pas multiplier les recherches de chemin | Au plus 3 × 3 recherches par sens | `maxAnchors` | `pathSearchesAreBounded` |
| | Mesurer sur un graphe réel | **Pas fait** : pas de `RoadGraphView` réel (étape 3 du fil routage) | | |
| P2 Fournisseurs | Sélection par confiance, fraîcheur, provenance | Meilleure confiance, puis mesure la plus récente, puis priorité configurée ; vitesses de toutes les sources gardées | `TrafficOverlay.bestSpeed` | `twoProvidersNewestOfSameConfidenceWinsAndConflictIsFlagged` |
| | Contradictions | `EdgeTraffic.conflicting` ; vitesse mesurée > 20 km/h sur une route « fermée » → fermeture non confirmée | idem | `movingTrafficContradictsAClosure` |
| Routage | EdgeKey versionné, invalidation après mise à jour des cartes | La version de la mwm fait partie de la clé : après mise à jour, plus aucun appariement | `EdgeKey` | `trafficIsDroppedAfterAMapUpdate` |
| | Instantané immuable pendant un calcul | `TrafficOverlay` immuable + `TrafficOverlayHolder` (lecture unique au début du calcul) | `TrafficOverlay.kt` | `holderGivesAStableInstanceToACalculation` |
| Accès Bison Futé | Étudier Action b / c, dossier, relais VPS | Dossier, projet de message non envoyé, architecture relais | [`pr11-acces-bison-fute.md`](pr11-acces-bison-fute.md) | — |

Les points de philosophie de routage (grands axes, pas de détour par de petites routes, alternatives avec ou sans péage) relèvent du fil Routing Engine 2.0. Le contrat de trafic ne fournit que des observations et ne peut pas, à lui seul, provoquer de détour.

## 3. Sources publiques françaises : constats mesurés

Téléchargements faits le 16/12/2026 vers 9 h 30 (heure de Paris) depuis l'environnement cloud.

### 3.1 Flux ouverts (sans identifiant)

Publiés par les DIR (Directions interdépartementales des routes) sur le serveur Bison Futé « tipi », référencés par transport.data.gouv.fr. Licence Ouverte 2.0 ([événements](https://www.data.gouv.fr/datasets/62558686864eeafd3af07eac), [état de circulation](https://www.data.gouv.fr/datasets/626113a9e7a3010e25422e7f), [page Bison Futé](https://www.bison-fute.gouv.fr/imprimer,article11219.html)).

| Flux | URL (HTTPS) | Format | Brut / gzip | Cadence annoncée | Constat |
|---|---|---|---|---|---|
| Événements DIR | `…/Evenementiel-DIR/grt/RRN/content.xml` | DATEX II 2.0, SOAP, `SituationPublication` | 2,38 Mo / 116 Ko | temps réel (agrégat) | 248 situations, 428 enregistrements ; publication 9 min avant le téléchargement |
| Vitesses et débits | `…/QTV-DIR/qtvDir.xml` | DATEX II 2.0, `MeasuredDataPublication` | 1,2-1,4 Mo / 27 Ko | 6 min | 1 366 stations |
| Table des stations | `…/QTV-DIR/refDir.csv` | CSV `;`, Lambert-93 | 90-113 Ko | rare | anomalies §3.2 |
| Traficolor | `…/TRAFICOLOR-DIR/` | par agglomération | — | 1-6 min | non exploité ; 21 agglomérations dont Calais et Lille, ni Amiens ni Arras |

Préfixe : `https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR`. `ETag`/`Last-Modified` présents, `304` vérifié, gzip divise le volume par 20.

Contenu des événements (fichier complet, lu par le parseur corrigé) :

- 422 enregistrements retenus (6 `suspended` écartés). Types : travaux 168, restrictions de voies 111 dont 19 fermetures, obstacles 44, limitations de vitesse 25, déviations 26, accidents 7, bouchons 7, météo 7.
- Certitude : `certain` 400, `probable` 19, `riskOf` 3, aucune absente ce jour-là.
- Périodes internes : 342 continues, **80 non interprétables** (uniquement des noms : « Uniquement de jour » 67, « week-end et jours fériés » 28 en exception, « Uniquement de nuit » 14). Aucune période structurée (`recurringTimePeriodOfDay`) n'a été vue ce jour-là : le code les gère, mais pas d'exemple réel.
- Sens : 198 orientés, 96 deux sens, 128 inconnus. Parmi les événements linéaires avec sens cardinal, **12 sur 198 (6 %) ont un sens cardinal contraire au vecteur from→to** : ils sont classés « inconnu » plutôt que devinés.
- Fermetures : 19, toutes `certain` et continues ; 8 linéaires avec sens connu (seules candidates à HIGH), 11 ponctuelles (jamais confirmées automatiquement).
- Localisation : coordonnées WGS84 toujours présentes, numéro de route pour 100 % des événements lus, code ALERT-C (table France n° 32 v11.0) pour 395 enregistrements (non exploité).
- Validité : 274 enregistrements sur 428 ont une date de fin ; les autres se terminent en disparaissant du flux. Des fermetures datent de 2024.

### 3.2 Couverture : ce qui manque, surtout dans la Somme et le Pas-de-Calais

1. **Autoroutes concédées absentes des flux ouverts** (Sanef A1, A16 au sud de Boulogne, A26, A29). Couvert : A16 Boulogne–Belgique, A25, A21, A23, N25, N1, N29, N31…
2. **Aucune vitesse plaçable dans le Nord** : les 163 stations DIR Nord et 104 DIR Nord-Ouest n'ont ni coordonnées ni numéro. National : 734 stations localisées sur 1 366, 511 avec un sens.
3. **Anomalie de format** : lignes de 19 champs pour un en-tête de 20 (alignement à droite, testé). Fichier HTTPS (1 166 lignes) différent de celui servi via data.gouv.fr (1 366 lignes).
4. 10 événements dans la zone Nord-Pas-de-Calais–Somme le 16/12 (A16, A21, A23, A25, N27, N356). Aucun temps de parcours publié.

Pour les trajets de Guillaume, l'information utile se limitera d'abord aux **fermetures, travaux et accidents du réseau DIR**.

### 3.3 Flux à accès restreint

Voir [`pr11-acces-bison-fute.md`](pr11-acces-bison-fute.md) : démarche, licences, projet de message non envoyé et relais VPS. Rien n'a été demandé ni accepté.

## 4. Architecture

### 4.1 Fichiers

| Fichier | Rôle |
|---|---|
| `TrafficModel.kt` | `TrafficEvent` (certitude, validité, observation), `TrafficLocation` (cap éventuel), `ValiditySchedule`, `SpeedObservation`, `FeedTimes`, `TrafficSnapshot`, `TrafficSource` |
| `Datex2Parser.kt` | DATEX II 2.x, refus DOCTYPE, taille max, type de publication vérifié, périodes internes, cohérence des sens |
| `DirSiteTable.kt` | Table des stations, Lambert-93 → WGS84, validation stricte de l'en-tête |
| `TrafficProvider.kt` | Interface fournisseur, `BisonFuteDirProvider` (validation avant stockage, 304, contenu identique, repli) |
| `UrlConnectionHttpFetcher.kt` | HTTPS, gzip, délais, taille plafonnée après décompression |
| `TrafficCache.kt` | `FreshnessPolicy`, `TrafficStore`, `FileTrafficStore` atomique |
| `TrafficMatcher.kt` | `EdgeKey`, `RoadGraphView`, appariement par score |
| `TrafficOverlay.kt` | Contrat `EdgeTraffic`, multi-fournisseurs, `TrafficOverlayHolder` |
| `RouteTrafficSummary.kt` | Résumé d'un itinéraire : longueurs fluide / ralenti / bouchon / fermé / **inconnu**, couverture, fermetures confirmées ou non |

```
HttpFetcher ─> TrafficProvider (Bison Futé ; demain relais VPS, TomTom/HERE, communauté)
                   │ TrafficSnapshot (événements + vitesses, FeedTimes séparés, attribution)
                   ▼
              TrafficStore (dernière copie VALIDE, changedAt / checkedAt, écriture atomique)
                   │
                   ▼
              TrafficOverlay.build(…, TrafficMatcher(RoadGraphView = moteur C++ via JNI, à faire))
                   │  immuable, publié par TrafficOverlayHolder
                   ▼
              edgeTraffic(EdgeKey, now, vitesseLibre, heureDePassage) -> EdgeTraffic
                   ▼
              Routing Engine 2.0 (coût, ETA, hystérésis) — autre fil
```

### 4.2 Contrat transmis au fil Routing Engine 2.0

- Clé : `EdgeKey(mwmName, mwmVersion, featureId, segmentIdx, forward)`. Une mise à jour de carte invalide tout le trafic de cette carte.
- Lecture : `holder.current` une seule fois au début d'un calcul, puis `edgeTraffic(key, nowMs, freeFlowKmh, passageMs)` pour chaque tronçon.
- `NO_DATA` n'est jamais fluide. Le routage garde son modèle hors ligne.
- `ClosureState.CONFIRMED` (seul déclencheur de recalcul immédiat) exige : flux frais (< 30 min depuis la publication), `CERTAIN`, validité `ACTIVE` à l'heure de passage, appariement HIGH (linéaire, numéro confirmé, non ambigu), et aucune vitesse mesurée > 20 km/h sur le tronçon.
- `UNCONFIRMED` : proposition au conducteur seulement.
- `observedSpeedKmh` : vitesse mesurée fraîche (< 15 min) et bien appariée, sinon `null`. À utiliser pour l'ETA. Toute marge de prudence va dans le coût, jamais dans le temps affiché.
- `conflicting` : sources en désaccord, à traiter comme incertain.
- Le trafic ne fournit aucune pénalité : il ne peut pas, à lui seul, pousser vers de petites routes. La décision appartient au routage.

### 4.3 Règles anti-détour (pas d'effet Waze) et « pas de données »

Demande de Guillaume du 16/12 : le trafic doit améliorer les itinéraires sans détourner massivement vers les petites routes résidentielles ou rurales pour gagner quelques minutes. Règles proposées au fil Routing Engine 2.0 (PR #13), qui possède le coût :

1. **Le trafic ne rend jamais une route plus attractive que son modèle hors ligne.** Dans le coût, la vitesse retenue est `min(vitesse observée, vitesse du modèle)`. Une vitesse observée plus haute ne sert qu'à l'ETA.
2. **Les facteurs anti-raccourcis de la PR #13 s'appliquent après le trafic** (résidentielle, desserte, non classée, service, chemin). Un bouchon sur une nationale augmente son coût, mais une rue résidentielle garde son facteur ≥ 1,3 : elle n'est prise que si le gain est réel.
3. **Seuil de changement d'itinéraire en route** : une nouvelle route qui ajoute plus de 500 m de petites routes n'est **proposée** que si elle fait gagner au moins `max(5 min, 10 % du temps restant)`. En dessous, on reste sur la route actuelle. Seule une fermeture `CONFIRMED` sur la route actuelle impose un recalcul immédiat.
4. **Pas de données = modèle hors ligne**, sans bonus ni malus. Une petite route sans donnée n'est jamais considérée comme fluide, donc jamais préférée parce qu'elle « n'a pas de bouchon ».
5. **Affichage** : `RouteTrafficSummary` sépare la longueur mesurée fluide (`freeFlowM`) de la longueur inconnue (`unknownM`). Sous 50 % de couverture (`isMostlyUnknown`), l'interface dit « trafic inconnu sur l'essentiel du trajet » et ne colore rien en vert.

Réponse du fil Routing Engine 2.0 (16/12, 10 h 32) : les cinq règles sont acceptées, sans conflit avec son code. Au-delà de 500 m de petites routes en plus, le seuil retenu sera le plus élevé de max(5 min, 10 %) et du seuil existant de `DecideSwitch` (max(3 min, 8 %), doublé si la route coûte ≥ 5 % d'énergie en plus). `RouteOption.TrafficInfo.Observed` portera `RouteTrafficSummary`, et l'écran affichera « trafic inconnu » plutôt qu'une durée corrigée quand `isMostlyUnknown` est vrai. Rien ne sera codé côté routage pendant le gel de stabilisation.

Ces valeurs (500 m, 5 min, 10 %, 50 %) sont des points de départ, à régler par le benchmark du fil routage et par les essais.

### 4.4 Fraîcheur

| Seuil | Événements (depuis la publication) | Vitesses (depuis la mesure) | Bouchon (depuis l'observation) |
|---|---|---|---|
| Frais | ≤ 30 min | ≤ 15 min | ≤ 20 min |
| Périmé (info seulement) | 30 min à 6 h | 15 à 30 min | — |
| Expiré (supprimé) | > 6 h | > 30 min | — |

Une heure dans le futur de plus de 5 min est traitée comme périmée. La publication déclarée est plafonnée à l'heure de notre téléchargement.

## 5. Licences

| Élément | Licence | Compatibilité |
|---|---|---|
| Détail flux par flux | — | [`pr11-licences-sources.md`](pr11-licences-sources.md) : trois jeux trafic sur transport.data.gouv.fr, tous en Licence Ouverte 2.0 (événements DIR, vitesses DIR, DiaLog) |
| Flux DIR ouverts | Licence Ouverte 2.0 | Réutilisation commerciale permise, attribution (source, date) obligatoire. Attribution portée par `TrafficSource` et `FeedTimes` ; l'écran qui l'affiche reste à faire |
| Extraits dans `src/test/resources` | Licence Ouverte 2.0 | Mention dans l'en-tête du test |
| Flux Action b / c | Licences Bison Futé dédiées | Non utilisées ; résumé et conséquences dans le dossier d'accès |
| Code ajouté | Apache 2.0 | Aucune dépendance nouvelle (`javax.xml`, `java.net`, `java.util` : présents sur Android et la JVM) |

## 6. Comparaison des approches (trafic)

| Moteur | Approche | Ce qu'on en retient |
|---|---|---|
| MAPS.ME / Organic Maps (dans le dépôt) | `libs/traffic` : `SpeedGroup` par tronçon, `TempBlock`, `TrafficStash` injecté dans `EdgeEstimator` | Pipeline **désactivé** (`CreateTrafficStash` renvoie `nullptr`, `index_router.cpp:159` ; `TRAFFIC_DATA_BASE_URL` vide). `EdgeEstimator` multiplie le même résultat par le facteur trafic puis ×1,8, pour le coût comme pour l'ETA (`edge_estimator.cpp:477-488`) : à séparer au rebranchement (convenu avec le fil routage) |
| OSRM | CSV de vitesses par paire de nœuds, `osrm-customize` ([wiki](https://github-wiki-see.page/m/Project-OSRM/osrm-backend/wiki/Traffic)) | Mise à jour par lot côté serveur ; inadapté à l'embarqué |
| Valhalla | Vitesses historiques compressées + tuile temps réel séparée ([doc](https://valhalla.github.io/valhalla/mjolnir/historical_traffic)) | À reprendre : séparer historique et temps réel, âge par valeur |
| GraphHopper | Modèles personnalisés, fichiers de vitesses | Rien de spécifique au hors ligne mobile |
| BRouter | Pas de trafic | Le trafic doit rester une couche optionnelle |
| CoMaps / Navit (TraFF) | Projet trafic CoMaps « en développement », Organic Maps « en planification » ([wiki OSM](https://wiki.openstreetmap.org/wiki/Traffic_data)) | Licence de tout code repris à vérifier avant usage |

## 7. Performances mesurées

Sur la JVM de l'environnement cloud, **pas sur le téléphone** :

| Mesure | Valeur |
|---|---|
| Lecture des événements (2,38 Mo, 422 enregistrements) | 265 ms à froid, 78 à 100 ms ensuite |
| Mémoire temporaire du DOM | 15 à 20 Mo (mesure de la première version, parseur inchangé sur ce point) |
| Vitesses + table des stations | 38 à 82 ms |
| Recherches de chemin par événement | ≤ 9 par sens (borne testée) |

Non mesuré : appariement sur un graphe réel, consommation mobile réelle, temps sur le S26 Ultra.

## 8. Limites, risques et désaccords argumentés

- **Couverture** : rien sur les autoroutes Sanef, aucune vitesse plaçable dans le Nord. Risque principal pour les trajets de Guillaume. L'interface devra dire « trafic non couvert », jamais afficher du vert.
- **`RoadGraphView` n'existe pas encore côté moteur** : tout l'appariement est validé sur des graphes factices. Le fil routage l'a inscrit comme étape 3 de son plan.
- Les périodes structurées DATEX II sont gérées, mais le flux du 16/12 n'en contient aucune : les 80 événements à période nommée resteront incertains. C'est voulu (politique restrictive), même si cela empêche de confirmer des fermetures « de nuit ».
- Les jours fériés ne sont pas modélisés. Une période qui en dépend est non interprétable.
- Désaccord partiel sur « résolution des contradictions » : sans référence terrain, je ne départage pas deux vitesses contradictoires sur leur valeur. Je choisis la plus fiable, puis la plus récente, et je signale le conflit au routage. Une moyenne pondérée ou un vote demanderait des données pour la calibrer.
- Filtrage côté relais : permis par la Licence Ouverte 2.0 (transformation autorisée) pour les flux ouverts et DiaLog. Pour d'éventuels flux Action b/c, à confirmer auprès de Bison Futé (question 3 de la demande préparée). Le relais v1 ne filtre que DiaLog et envoie le paquet national entier, ce qui évite toute position côté serveur.
- Fichier des événements DIR non régénéré pendant au moins 37 min le 16/12 (10 h 24 → 11 h 01) : avec le seuil de 30 min, ses fermetures deviennent périmées et ne sont jamais confirmées. Comportement prudent, mais à mesurer sur plusieurs jours avant de régler le seuil (fiche par flux : `pr11-licences-sources.md` §0 bis). Aucune demande d'accès n'est nécessaire pour les trois flux ouverts.
- DiaLog (87 Mo, DATEX II 3, pas d'ETag) n'est pas lu par l'application : il faut le relais et un lecteur DATEX II 3. Non commencé.
- Le DOM reste chargé en entier (≈ 20 Mo). Acceptable pour un prototype ; à remplacer par un lecteur en flux si la mesure sur téléphone le justifie.

## 9. Prochaines étapes

1. Fil Routing Engine 2.0 (PR #13, en pause pendant la stabilisation) : `RoadGraphView` en C++/JNI, rebranchement du `TrafficStash` (ETA = vitesse observée, marge seulement dans le coût), règles du §4.3. Mesure de l'appariement sur la carte réelle de la Somme et du Pas-de-Calais.
2. App : `FileTrafficStore` dans le répertoire de l'app, actualisation toutes les 5 min **seulement en navigation active**, interrupteur éteint par défaut.
3. Affichage : fermetures et travaux sur l'itinéraire avec source et heure, « trafic inconnu » via `RouteTrafficSummary`, écran des sources (Licence Ouverte).
4. Relais : collecteur Kotlin réutilisant `libs/ev`, lecteur DATEX II 3 pour DiaLog. Rien à déployer avant l'accord de Guillaume.
5. Décisions de Guillaume : envoi de la demande Bison Futé (prête, au nom d'Hexoria), licences Action b/c, déploiement du relais, signature des paquets.

## 10. Affichage dans l'app (Alpha 2, mode DISPLAY_ONLY)

Code : `ev/traffic/TrafficAlongRoute.kt` (placement géométrique, 3 tests JVM) et `app/traffic/TrafficCenter.kt`. Entrées : réglage « Infos trafic (expérimental) », **éteint par défaut**, dans l'écran des alertes de conduite (`volt_traffic_enabled`) ; bandeau `volt_nav_traffic` du panneau de navigation.

- Quand le réglage est allumé et qu'on navigue, le fichier national DIR est téléchargé toutes les 6 min (1 min après un échec), avec ETag et cache disque. Aucune position n'est envoyée.
- Les événements actifs situés à moins de 100 m du tracé sont placés sur l'itinéraire par géométrie seule. Le prochain dans les 30 km s'affiche : type, distance, route, « Bison Futé » et l'heure de la donnée (« Fermeture signalée dans 12 km · N25 · Bison Futé 10:24 · +2 »).
- Sans appariement au graphe, un événement peut se trouver sur une route qui croise le tracé ou sur l'autre chaussée. D'où le libellé « signalé », et aucun effet sur l'itinéraire : `TrafficRoutingGate` reste OFF dans le routage.
- Si le fichier a plus de 6 h, rien n'est affiché. Quand aucun événement n'est affiché, le réglage rappelle que l'absence d'événement ne veut pas dire l'absence de bouchon, et précise la couverture DIR.
- Hors périmètre de l'Alpha 2 : Android Auto (le texte de trajet sert déjà à la batterie et aux zones de danger), annonce vocale, couche trafic sur la carte, vitesses mesurées.
- Rien n'a été essayé sur téléphone.

## 11. Licences Action B et C (17/12/2026)

Analyse intégrale : [traffic-licences-action-bc.md](traffic-licences-action-bc.md). Plan d'évolution (flux officiels, attribution par producteur, sécurité d'abord, purge sans archive, déviations officielles, mode dégradé, relais) : [../TRAFFIC_EVOLUTION.md](../TRAFFIC_EVOLUTION.md). Socle préparé dans `ev/traffic` (`LicenceTerms`, `SafetyCategory`, `TrafficPresentation`), pas encore branché dans l'app.
