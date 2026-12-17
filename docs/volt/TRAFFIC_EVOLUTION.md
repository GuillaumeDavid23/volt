# VoltNav Traffic : évolution pour les flux Bison Futé Action B et C

Rédigé le 17/12/2026. Ce document prépare l'évolution sans la lancer. Il ne touche ni à l'Alpha 3 ni au relais, rien n'est déployé et aucune licence n'est signée. Analyse juridique : [reviews/traffic-licences-action-bc.md](reviews/traffic-licences-action-bc.md). État du trafic avant cette étape : [reviews/GLOBAL_REVIEW_PR11.md](reviews/GLOBAL_REVIEW_PR11.md), avec le flux ouvert DIR en affichage seul, éteint par défaut.

## 0. Déjà fait dans cette étape (libs/ev, testé en JVM)

| Élément | Où | Pourquoi |
|---|---|---|
| `TrafficSource.terms` (`LicenceTerms.OPEN`, `BISON_FUTE_ACTION_B`, `BISON_FUTE_ACTION_C`) | `TrafficModel.kt` | Chaque source porte ses règles : conservation, sécurité d'abord, attribution au producteur |
| `TrafficEvent.producer` lu dans `sourceIdentification` (« DIR Nord », « APRR », « Gendarmerie – CORG ») | `Datex2Parser.kt` | « Information fournie par » + producteur (art. 5) |
| `TrafficEvent.safety` : les 7 catégories du règlement 886/2013, d'après l'enregistrement seul | `Datex2Parser.kt` | Les priorités de la licence C |
| `TrafficEvent.officialDiversion` (texte des `ReroutingManagement`) | `Datex2Parser.kt` | Base des déviations officielles |
| `TrafficPresentation.attribution`, `updatedAtMs`, `order` (sécurité d'abord), `mayKeep` (purge) | `TrafficPresentation.kt` | Règles communes au téléphone, à Android Auto, à un futur iOS et au relais |

Tests : `TrafficPresentationTest` (5) et 3 nouveaux tests dans `Datex2ParserTest`. Rien n'est encore branché dans l'app : le bandeau de l'Alpha 3 reste inchangé.

Mesure sur le flux ouvert du 17/12 à 10h24 : 13 producteurs distincts, surtout les DIR, plus la Gendarmerie (CORG) et APRR. Environ 50 événements relèvent d'une catégorie de sécurité (5 accidents, 23 véhicules arrêtés, 17 obstacles, 7 conditions météo). Aucun n'indique une durée de travaux (`roadworksDuration`), donc aucun « travaux courte durée » n'est reconnu dans ce flux. 24 déviations publiées, toutes **en texte** avec un point, aucune avec un tracé.

## 1. Les neuf besoins, un par un

### 1.1 Intégrer les flux officiels

- Nouveau `BisonFuteRestrictedProvider`, avec la même interface `TrafficProvider` et les mêmes parseurs DATEX II 2.0, plus DATEX II 3 si le fournisseur l'impose. Il prend des identifiants et ses `terms` = B ou C. Le moteur ne change pas, seul le fournisseur s'ajoute.
- Les **identifiants ne sont jamais dans l'APK** : seul le relais les détient (§1.9). Sans relais, le téléphone n'a que les flux ouverts.
- Flux visés : Action B DIR, QTV-SCA (volumes des autoroutes concédées), Action C (sécurité). La liste exacte dépend des réponses du fournisseur.

### 1.2 Exploiter événements et données de circulation

- Événements : déjà parsés (fermetures, voies, travaux, accidents, obstacles, ralentissements, limitations, météo).
- Données de circulation (B, annexe 3 : volumes, vitesses, bouchons, temps de parcours) : réutiliser `SpeedObservation` et le parseur `MeasuredDataPublication`. Les tables de localisation des stations SCA sont des **données statiques**, sous Licence Ouverte : à confirmer.
- Appariement au graphe : `TrafficMatcher` + `RoadGraphView` (JNI de l'étape 3 du routage) restent le prérequis pour toute influence sur l'itinéraire.

### 1.3 Perturbations dans le moteur d'itinéraires

Les règles déjà acceptées par le fil Routing restent valables (GLOBAL_REVIEW_PR11 §4.3) :

- `TrafficRoutingGate` OFF par défaut, puis DISPLAY_ONLY, ETA_ONLY, COST_AND_ETA ;
- une fermeture n'est appliquée que si elle est CONFIRMED ;
- anti-détour : au moins max(5 min, 10 %) de gain si l'on ajoute plus de 500 m de petites routes.

Ce qui change avec B/C :

- les événements de sécurité ne modifient jamais le coût : ils sont **affichés**, puisque la licence ne demande que l'information ;
- les déviations officielles suivent le §1.6 ;
- un événement que la licence interdit de garder (`mayKeep` faux) est retiré du `TrafficOverlay` au même moment.

### 1.4 Attribution du producteur et horodatage

- Bandeau, liste, Android Auto et notification : « Information fournie par DIR Nord · mise à jour 10:24 », via `TrafficPresentation.attribution` et `updatedAtMs`.
- Ne jamais écrire « Bison Futé confirme » ni utiliser le logo dans l'app sans réponse du fournisseur (question 8 du rapport juridique).
- Le texte d'origine de l'événement (`description`) reste consultable, pour ne pas dénaturer : l'événement est « cité et localisé ».

### 1.5 Expiration des événements

- Règle de licence : `mayKeep` donne faux après `endMs`, ou dès que l'événement disparaît ou change de version dans le dernier instantané. Le cache disque (`FileTrafficStore`) ne garde que **le dernier fichier valide**, jamais une série.
- Règle de fraîcheur, déjà en place : l'événement est périmé après 30 min sans renouvellement du fichier (il est affiché avec son heure, sans influence) et expiré après 6 h (il n'est plus affiché).
- Hors ligne, la dernière copie n'est utilisée que dans ces limites, et seulement pour des événements encore valides (§1.8).

### 1.6 Déviations officielles

- B, art. 6 : une déviation **géoréférencée** remplace nos itinéraires alternatifs, sauf si elle est congestionnée.
- Aujourd'hui, le flux ouvert ne publie que du texte. Le modèle garde donc `officialDiversion` (texte), affiché avec l'événement : « Déviation : sortie 1 vers D7 fermée… ».
- Quand un flux donnera un tracé (`itinerary` / `alternativeRoute` DATEX II), il faudra apparier ce tracé au graphe. La déviation devient alors l'alternative proposée en premier, et le contournement calculé par VoltNav n'est proposé que si la déviation est congestionnée (vitesses mesurées) ou impossible pour le véhicule.
- Prérequis : appariement validé sur la carte réelle, comme pour les fermetures.

### 1.7 Priorité des alertes de sécurité

- `TrafficPresentation.order` place les 7 catégories devant tout le reste, puis trie par position sur l'itinéraire.
- Voix : une alerte de sécurité sur l'itinéraire passe par `DriverAnnouncements`, en SECONDARY, avant toute info de trafic non liée à la sécurité. Le guidage garde la main sur les manœuvres. C'est à brancher, et à mesurer sur route avant de l'activer par défaut.
- **Gratuité** : ces alertes restent dans la version gratuite (C, art. 6). C'est noté pour le futur modèle Pro (`docs/volt/business`).

### 1.8 Mode dégradé hors ligne

Dans l'ordre :

1. relais (quand il existera) ;
2. flux ouverts directs ;
3. dernière copie valide sur le téléphone, dans les limites du §1.5 ;
4. rien.

Dans le dernier cas, l'app affiche « infos trafic indisponibles » et non « aucun bouchon ». La navigation ne dépend jamais du trafic : sans données, l'itinéraire reste celui du moteur.

### 1.9 Serveur mutualisé

La conception reste celle de `reviews/pr11-relais-vps.md` : paquet national + `manifest.json`, aucune position envoyée, collecteur Kotlin réutilisant `libs/ev`. Ajouts imposés par B/C (`pr11-relais-vps.md` §13) :

- les identifiants sont sur le serveur seulement ;
- le serveur purge à chaque cycle et ne garde **aucune archive** ;
- l'attribution par producteur et l'heure sont transmises dans le paquet ;
- les conditions de licence sont transmises aux utilisateurs (CGU) ;
- si le relais produisait un jour des données (vitesses agrégées de téléphones, signalements), elles devraient être publiées sur le point d'accès national.

Rien n'est déployé, aucune dépense n'est engagée.

## 2. Ce qui est interdit tant qu'il n'y a pas d'autorisation écrite

- Archiver des événements ou des vitesses B/C, même anonymisés, pour un trafic prédictif.
- Mettre les identifiants dans l'APK ou dans le dépôt.
- Signer une licence, déployer le relais, engager une dépense.
- Faire payer les alertes de sécurité.

## 3. Étapes proposées, après l'Alpha 3

| Étape | Contenu | Prérequis |
|---|---|---|
| T1 | Brancher `TrafficPresentation` dans le bandeau et dans Android Auto : producteur, heure, sécurité d'abord | Aucun |
| T2 | Alertes vocales de sécurité sur l'itinéraire, éteintes par défaut | Essai sur route |
| T3 | `BisonFuteRestrictedProvider` + tests sur extraits réels | Identifiants, licence signée |
| T4 | Relais (paquet national, purge, CGU) | Décision de Guillaume, VPS |
| T5 | Déviations géoréférencées dans le routage | Flux avec tracés + appariement validé |
| T6 | Influence sur l'itinéraire (ETA, puis coût) | Critères de couverture et de fraîcheur de `ALPHA2_PLAN.md` §4 |
