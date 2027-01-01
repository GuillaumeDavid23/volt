# Audit sécurité et confidentialité Google Play : VoltNav googleRelease

- Date : 18/12/2026
- Code audité : branche `claude/project-thread-gm7j0x` (candidate Alpha 4.5), commit `89449aa6`. Variante `googleRelease` (saveur `google`, type `release`). Le type `beta` (signature release, suffixe `.beta`) a les mêmes réglages réseau et les mêmes interrupteurs `BuildConfig`, sauf Firebase et Wear (voir §4).
- Méthode : lecture du code (Kotlin, Java, C++, Gradle, manifeste, `private.h`), recherche systématique des appels réseau (`HttpURLConnection`, OkHttp `HttpClient.java`, `platform::HttpClient` C++, WebView), vérification des points d'entrée dans l'interface VoltNav, contrôle des URL depuis le cloud (toutes répondent en HTTPS sans redirection vers HTTP).
- Non fait : aucune capture réseau sur téléphone (mitmproxy) et aucune compilation `googleRelease`. Les conclusions viennent du code. Une capture réseau sur le S26 avant la soumission confirmerait l'inventaire.
- Version initiale : aucune modification, propositions en §6. **Mise à jour du 18/12 (soir)** : Guillaume a validé P1, P2, P3 et P4 (18/12, 19h39). Ils sont appliqués sur la branche `claude/project-thread-tq7v16` (issue de l'Alpha 4.5 `1a628482`). L'état réel après corrections est en §0 ; les sections 1 à 6 décrivent le code **avant** corrections et sont gardées pour la contre-expertise. Guillaume a ensuite validé P5 et P6 (18/12, 20h15) : appliqués sur la même branche (§0.2). Preuves et limites : §0.3 et §0.4.

## 0. État après corrections (P1 à P6)

### 0.1 P1 à P4

| # | Ce qui a été fait | Où |
|---|---|---|
| P1 | Éditeur OpenStreetMap retiré de l'app : entrées Plus > Ajouter un lieu, « Lieu introuvable ? > Ajouter », fiche lieu (modifier, ajouter une organisation, ajouter un lieu), Réglages > Profil OSM ; activités `EditorActivity`, `FeatureCategoryActivity`, `OsmLoginActivity`, `ProfileActivity` supprimées du manifeste et du code ; envoi en arrière-plan `OsmUploadWork` supprimé ; lien de retour OAuth `om://oauth2` ignoré ; identifiants OAuth d'Organic Maps vidés dans `private.h`. Au démarrage, d'éventuels jetons OSM d'une ancienne installation sont effacés sans rien envoyer. La carte, le moteur, les données OSM et les attributions « © OpenStreetMap » restent. La bibliothèque C++ `editor` reste compilée (dépendance du cœur) mais n'a plus aucun point d'entrée. | `MwmActivity.java`, `PlacePageView.java`, `SearchFragment.java`, `VoltSearchNotFoundView.kt`, `SettingsPrefsFragment.java`, `prefs_main.xml`, `intent/Factory.java`, `MwmApplication.java`, `AndroidManifest.xml`, `private.h` |
| P2 | HTTPS imposé pour tous les hôtes et les WebView (`cleartextTrafficPermitted="false"`, exception Organic Maps retirée, ancres de certificats gardées). Fond satellite : seules les URL `https://` sont acceptées, avec un message dédié. Commandes de débogage de la recherche (`?…`, dont `?map-download-server`) : ignorées dans les compilations natives non `DEBUG` (release, beta, profileable) et cachées côté Java hors outils de développement (`VoltDevTools`). | `network_security_config.xml`, `framework.cpp`, `storage.cpp`, `BgTilesSettingsFragment.kt`, `SearchFragment.java` |
| P3 | Réponse du métaserveur Organic Maps : seule la **liste des serveurs de cartes** est utilisée. Les réglages poussés (`settings` : lien de dons, promo Nouvel An) et `productsConfig` (encart produits) sont ignorés, et les valeurs déjà reçues sont effacées. L'en-tête `Accept-Language` n'est plus envoyé. Les téléchargements de cartes existants ne changent pas (mêmes serveurs, mêmes fichiers). | `map_files_downloader.cpp` |
| P4 | Interrupteur **Réglages > Confidentialité > Météo en ligne** (allumé par défaut), avec l'explication de son intérêt pour la précision énergétique. Éteint : aucune requête à MET Norway, prévisions gardées effacées, et le calcul utilise la température extérieure lue en OBD2 si elle est fiable (mesurée, entre -35 et 50 °C, moins de 10 min), sinon une estimation saisonnière. La source utilisée est affichée dans le volet du trajet (prévision, prévision en cache, voiture, voiture extrapolée, saison ; « météo en ligne désactivée » quand c'est le cas). | `VoltWeather.kt`, `VoltSettings.kt`, `VoltTripSheetView.kt`, `VoltTripPanel.kt`, `volt_privacy_strings.xml` |

**Séparation Alpha et publique.** Elle repose sur `BuildConfig`, fixé à la compilation et non modifiable par l'utilisateur : `VOLT_TELEMETRY_ALLOWED` et `VOLT_DEV_TOOLS` valent `true` seulement en `debug` (les APK Alpha), `false` en `release`, `beta` et `profileable`, et l'URL de télémétrie est vide hors `debug`. La télémétrie privée reste donc disponible pour les Alpha et absente de la version publique. Aucun historique de trajet n'est envoyé sans geste explicite de l'utilisateur (partage volontaire vers l'app de son choix). La navigation hors ligne ne dépend d'aucun des flux réseau ci-dessus (cartes déjà téléchargées).

**Tests.** Contrôles Volt (`ev` tests, ktlint, detekt) verts ; tests Robolectric ciblés : arbre des réglages (plus de profil OSM, interrupteur météo présent dans Confidentialité), état « Lieu introuvable ? » sans bouton Ajouter, météo en ligne allumée par défaut et effacement des prévisions à l'extinction ; test `ev` de la chaîne de température sans météo en ligne.

### 0.2 P5 et P6

| # | Ce qui a été fait | Où |
|---|---|---|
| P5 | `VoltTelemetryActivity` n'est plus déclarée que dans le manifeste **debug** (APK Alpha). Les APK release, beta et profileable ne la contiennent plus. La télémétrie privée Alpha est conservée telle quelle (code, serveur, consentement, URL en debug). Garde-fous : test JVM `PublicBuildSeparationTest` (manifestes source et `VOLT_TELEMETRY_ALLOWED=true` dans le seul bloc `debug`) et contrôle Gradle `check<Variante>PublicApkManifest`, lancé automatiquement après chaque `assemble` non debug, qui lit le manifeste **réellement empaqueté** dans l'APK (`aapt2`) et échoue s'il y trouve la télémétrie, `omaps.app` ou `ge0.me`. | `app/src/debug/AndroidManifest.xml`, `groovy/volt-public-apk-check.gradle`, `app/build.gradle` |
| P6 | Les deux filtres d'intention qui revendiquaient `omaps.app` et `ge0.me` sont **supprimés** (pas seulement l'`autoVerify`), ainsi que la ressource `autoVerify`. Conservés : `geo:` (VIEW et NAVIGATE, y compris la commande vocale), `geo.offline`, `geo.action`, liens `www.openstreetmap.org`, schémas `ge0://` et `om://`, réception de fichiers et de partages. Liens sortants : un lieu partagé contient désormais un lien neutre `https://www.openstreetmap.org/?mlat=…&mlon=…#map=…` (qui se rouvre dans VoltNav), les coordonnées et un lien `geo:` ; plus de lien `omaps.app` ni de « Télécharger Organic Maps », et plus de « sur Organic Maps » dans le texte (anglais et français neutres, autres langues : repli anglais). Le lien d'aide TTS vers le site Organic Maps est masqué. | `AndroidManifest.xml`, `libs/map/share.cpp`, `sdk/src/main/res/values*/strings.xml`, `VoiceInstructionsSettingsFragment.java` |

Étude complémentaire (liens VoltNav sur volt.hexoria.fr, sans stockage des destinations) : `docs/volt/reviews/APP_LINKS_VOLTNAV.md`, transmise au chantier du site.

### 0.3 Vérifications faites dans le cloud (18/12, sur `a1734271`)

| Vérification | Résultat | Preuve |
|---|---|---|
| Manifestes fusionnés release, beta, profileable, debug | Télémétrie : 0, 0, 0, **1** (debug seulement). `omaps.app`, `ge0.me`, `autoVerify`, `usesCleartextTraffic` : 0 partout. `geo` : 4 filtres partout, openstreetmap.org : 1. | `preuves/manifestes_fusionnes.txt` |
| APK profileable réellement compilée (C++ compris, réglages release) | Contrôle automatique passé. Manifeste binaire : aucune trace de télémétrie, d'éditeur OSM (`EditorActivity`, `OsmLoginActivity`, `ProfileActivity`), d'`omaps.app` ni de `ge0.me`. `network_security_config` : `cleartextTrafficPermitted=false`, aucune exception de domaine. Code dex : 0 occurrence de `volt.hexoria.fr/telemetrie`, `omaps.app`, `oauth2`, `openstreetmap.org/api` ; `api.met.no` présent (météo). | `preuves/apk_profileable_contenu.txt`, `apk/VoltNav-PRIVACY-profileable-a1734271.apk` (SHA-256 `6321cac6…9094`) |
| Météo en ligne éteinte | Test `VoltWeatherOnlineTest.noForecastIsRequestedWhenItIsOff` : 0 requête sur un trajet Amiens → Paris quand le réglage est éteint, et des requêtes sur le même trajet quand il est allumé (le test sait donc détecter un appel). Les prévisions gardées sont effacées à l'extinction. | tests app |
| Partage | `share_tests` (8 tests, dont le lien partagé qui se rouvre dans l'app) et `ge0_tests` verts sur bureau. | `preuves/tests_cpp_partage.txt` |
| Communications au démarrage et en arrière-plan, d'après le code | Version publique : **aucune requête VoltNav au démarrage ni en arrière-plan**. Télémétrie : hôte jamais démarré (`VOLT_TELEMETRY_ALLOWED=false`, URL vide). Météo : seulement à la planification d'un trajet, et si le réglage est allumé. Bornes, disponibilités, voix Natural : sur action de l'utilisateur. Trafic : éteint par défaut, toutes les 6 min en navigation s'il est allumé. Cartes : métaserveur et CDN Organic Maps seulement lors d'un téléchargement de carte. Seul travail planifié : `NaturalInstallWorker`, lancé par l'utilisateur. Hors app : Google Play services (position fusionnée) et le système Android. | lecture du code (§3) |

### 0.4 Limites restantes

- **Capture réseau réelle : pas encore faite, obligatoire avant de valider le formulaire Play.** Le cloud n'a pas d'accélération matérielle pour un émulateur. Elle est demandée sur le PC (démarrage à froid sans geste, 5 min en arrière-plan, téléchargement d'une carte, trajet météo allumée puis éteinte, navigation en mode avion), avec l'APK ci-dessus. Les résultats « démarrage et arrière-plan » ci-dessus viennent du code et des tests, pas d'une mesure.
- L'APK profileable est signée avec la clé debug et son écran À propos affiche `fa09cea1` (compilée avant le commit `a1734271`, même contenu). Ce n'est pas l'APK de production : la version Play sera signée par Google.
- Les cartes viennent toujours des serveurs Organic Maps (`meta.omaps.app`, `cdn*.organicmaps.app`), avec la licence de données qui va avec : à déclarer dans la politique tant que l'infrastructure n'est pas remplacée.
- Les fichiers KML exportés gardent l'espace de noms `https://omaps.app` et des liens d'icônes `https://omaps.app/placemarks/…` (format du fichier, rien n'est envoyé par l'app ; un logiciel qui ouvre ce fichier peut télécharger ces icônes).
- La bibliothèque C++ de l'éditeur OSM reste compilée (`api.openstreetmap.org` présent dans le binaire) mais n'a plus aucun point d'entrée ni identifiant.
- Les schémas `ge0://` et `om://` restent acceptés en entrée (compatibilité) : si Organic Maps est aussi installé, Android propose de choisir.
- La mention « © Organic Maps » avec lien reste dans À propos : elle est imposée par la licence des fichiers de cartes.

## 1. Synthèse

| Sujet | Verdict |
|---|---|
| Trafic en clair (`network_security_config.xml`) | **Confirmé.** HTTP est autorisé partout, plus une exception explicite pour `organicmaps.app` et `omaps.app`. Aucun flux VoltNav ni Organic Maps actuel n'en a besoin : tous les serveurs appelés sont en HTTPS. Seuls deux réglages saisis à la main (serveur satellite, commande de débogage du serveur de cartes) acceptent encore `http://`. On peut passer en HTTPS intégral. |
| Connexion et inscription OpenStreetMap (`OsmLoginFragment`) | **Confirmé et accessible dans googleRelease.** On y arrive par Plus > Ajouter un lieu, par la recherche sans résultat > Ajouter, par la fiche d'un lieu (modifier, ajouter) et par Réglages > Confidentialité > Profil OSM. Le flux utilise **les identifiants OAuth de l'application Organic Maps** (`private.h`) et signe les modifications « created_by = Organic Maps ». C'est **bloquant** pour une publication sous le nom VoltNav. Il propose aussi une connexion par mot de passe saisi dans l'app. |
| Télémétrie VoltNav | **Absente de googleRelease et de beta** (`VOLT_TELEMETRY_ALLOWED=false`, seul `debug` l'active). Les plantages restent sur le téléphone et ne partent que si le conducteur les partage lui-même. |
| Firebase, Crashlytics, publicité, mesure d'audience | **Absents** de googleRelease. Firebase ne s'active que pour `beta`, et seulement si `google-services.json` existe, ce qui n'est pas le cas. |
| Données personnelles transmises par VoltNav en fonctionnement normal | Une seule : **position approximative** (centres de mailles de 0,1°) envoyée à **MET Norway** pour la météo, automatiquement à chaque planification de trajet. Tout le reste (bornes, trafic, voix) télécharge des fichiers nationaux sans position. |
| Services hérités d'Organic Maps | Cartes (`meta.omaps.app`, `cdn*.organicmaps.app`), **configuration à distance** poussée par leur serveur (réglages, dons, encart « produits » dans la fiche lieu), éditeur OSM, commandes de débogage, liens d'aide et réseaux sociaux Organic Maps (déjà invisibles). |

## 2. Point 1 : `network_security_config.xml`

Fichier `android/app/src/main/res/xml/network_security_config.xml`, déclaré dans `AndroidManifest.xml:101` pour toutes les variantes :

- `<base-config cleartextTrafficPermitted="true">` : **HTTP est autorisé vers n'importe quel hôte**, y compris dans les WebView (Android 8 et plus).
- `<domain-config cleartextTrafficPermitted="true">` pour `organicmaps.app` et `omaps.app` (sous-domaines compris). C'est un reste d'Organic Maps, aujourd'hui redondant avec la ligne au-dessus.
- Ancres de confiance : les racines Let's Encrypt (ISRG X1), GlobalSign R4 et Google Trust Services R1 à R4 sont embarquées pour Android 6 et 7 (minSdk 23), en plus des certificats système. Les autorités ajoutées par l'utilisateur ne sont pas acceptées. **C'est sain et c'est à garder.**

Utilisation réelle du HTTP :

| Flux | Schéma réel | A besoin de HTTP ? |
|---|---|---|
| Métaserveur et CDN de cartes Organic Maps | HTTPS (`private.h` ; la réponse vérifiée du métaserveur ne liste que des serveurs `https://`) | Non |
| Tous les flux VoltNav (§3.2) | HTTPS codé en dur ; la voix Natural refuse explicitement tout ce qui n'est pas HTTPS (`NaturalVoice.kt:105`) | Non |
| API OpenStreetMap | HTTPS (`osm_auth.cpp:126-127`) | Non |
| Fonds satellite (Réglages > Calques, URL saisie par l'utilisateur, vide par défaut) | `http://` ou `https://` acceptés (`framework.cpp:3144`) | Seulement si l'utilisateur saisit une URL HTTP |
| Commande cachée `?map-download-server:` dans la recherche | `http://` ou `https://` acceptés (`framework.cpp:3618`, `map_files_downloader.cpp:23-45`), **active aussi en release** | Seulement pour un développeur |
| WebView (Wikipédia hors ligne, notes, aide horaires) | Contenu local (`file:///android_asset`, HTML embarqué) | Non. Une éventuelle image `http://` dans un article ne s'afficherait plus. |

**Conclusion : le passage intégral en HTTPS est possible sans perte fonctionnelle**, à condition de limiter le fond satellite aux URL `https://` et de retirer (ou restreindre au debug) la commande du serveur de cartes.

## 3. Inventaire des flux réseau de googleRelease

Toutes les requêtes passent par HTTPS (TLS du système, ou OkHttp pour le C++). Aucune requête n'ajoute d'identifiant d'appareil, d'identifiant publicitaire ni de compte VoltNav (il n'existe pas de compte VoltNav). Chaque destinataire voit au minimum **l'adresse IP** et l'heure.

### 3.1 Flux hérités d'Organic Maps (cœur C++)

| # | Flux | Destinataire | Données transmises | Déclenchement | Code |
|---|---|---|---|---|---|
| O1 | Métaserveur (liste des serveurs de cartes **et configuration à distance**) | Organic Maps, `meta.omaps.app` | IP, en-têtes `X-OM-AppVersion` (version de l'app, suffixe `-Google`), `X-OM-DataVersion`, `X-OM-TerrainDataVersion`, `Accept-Language` (langue du téléphone) | Au premier téléchargement ou mise à jour de carte de la session | `map_files_downloader.cpp:247-275` |
| O2 | Test de latence des miroirs | Organic Maps, `cdn*.organicmaps.app` | IP | Avant un téléchargement de cartes | `pinger.cpp` |
| O3 | Cartes `.mwm`, relief `.twm`, `countries.txt` | Organic Maps (CDN Pays-Bas, Royaume-Uni, principal) | IP, **noms des régions demandées** (ils révèlent une zone d'intérêt, par exemple « France_Picardie ») | Action de l'utilisateur (Téléchargements, Cartes autour de vous, cartes manquantes sur un itinéraire). Le téléchargement automatique est **coupé par défaut** dans VoltNav. | `storage.cpp`, `http_map_files_downloader.cpp` |
| O4 | Fonds satellite | Serveur choisi par l'utilisateur | IP, coordonnées de tuiles z/x/y de la zone affichée | Seulement si l'utilisateur saisit une URL et active le calque | `raster_tile_provider.cpp` |
| O5 | Éditeur OpenStreetMap (voir §5) | Fondation OpenStreetMap, `www.openstreetmap.org` et `api.openstreetmap.org` | Identifiants de connexion, jeton OAuth, nom d'utilisateur, modifications de lieux (position, nom, horaires, etc.), notes, commentaire de changeset, `created_by`, `bundle_id` | Connexion, puis envoi en arrière-plan (WorkManager, au démarrage et dès qu'il y a du réseau) des modifications en attente | `osm_auth.cpp`, `Editor.cpp:310-314`, `OsmUploadWork.kt`, `MwmApplication.java:247` |
| O6 | Photo de profil et nombre de modifications OSM | OSM | Jeton OAuth | Ouverture du profil OSM | `OsmOAuth.java`, `ProfileFragment.java` |
| — | Trafic Organic Maps, géolocalisation par cartes, diffs | — | — | **Désactivés** (URL vides dans `private.h`) | `traffic_info.cpp:63` |

La **configuration à distance** (O1) est à noter : la réponse du métaserveur peut écrire des réglages dans l'app (`settings::Update`, `map_files_downloader.cpp:91`), dont l'adresse de don, et une configuration « produits » qui affiche un encart de soutien dans la fiche lieu (`PlacePageProductsFragment`, `PlacePageView.java:507`). Aujourd'hui le serveur ne renvoie que la liste des CDN pour notre version, mais **Organic Maps garde la main** sur ce canal.

### 3.2 Flux propres à VoltNav (Kotlin)

| # | Flux | Destinataire | Données transmises | Déclenchement | Code |
|---|---|---|---|---|---|
| V1 | Météo du modèle d'énergie | **MET Norway** (institut météorologique norvégien), `api.met.no` | IP, User-Agent `VoltNav/<version> github.com/GuillaumeDavid23/volt`, **latitude/longitude du centre de mailles de 0,1°** (environ 11 × 7 km, soit environ 80 km² en France) le long de l'itinéraire, jusqu'à 20 mailles par trajet | **Automatique** à chaque planification de trajet, sans interrupteur. Cache disque par maille et par heure. | `VoltWeather.kt`, `Weather.kt:103-109`, `VoltTripPrep.kt:362` |
| V2 | Base nationale des bornes (IRVE consolidée) | transport.data.gouv.fr (État français, DINUM) | IP | Bouton de mise à jour dans Véhicule > Recharge | `IrvePackStore.kt:35,166` |
| V3 | État des bornes en temps réel (fichier national réduit, environ 300 ko) | Serveur VoltNav, `volt.hexoria.fr/bornes/` | IP (même fichier pour tous, **aucune position, borne ni identifiant**) | **Automatique** quand un trajet avec recharge est préparé ou suivi, au plus toutes les 5 minutes | `VoltChargeAvailability.kt`, `tools/volt/chargers_live` |
| V3 bis | Même chose, fichier QualiCharge (environ 7 Mo) | proxy.transport.data.gouv.fr | IP | Bouton dans le volet du trajet, seulement si le serveur VoltNav ne répond pas | `VoltChargeAvailability.kt` |
| V4 | Infos trafic Bison Futé / DIR | tipi.bison-fute.gouv.fr (ministère des Transports) | IP (fichier national, **aucune position**) | Seulement si « Afficher les infos trafic » est activé (**éteint par défaut**), toutes les 6 min pendant la navigation | `TrafficCenter.kt:34,103`, `TrafficProvider.kt:217` |
| V5 | Voix VoltNav Natural (modèles) | Hugging Face (Kyutai) et GitHub (release `voltnav-natural-fr6-1`) | IP | Téléchargement demandé par l'utilisateur dans Voix (fonction **éteinte par défaut**) | `NaturalPacks.kt:13-17`, `NaturalVoice.kt:104-111` |
| V6 | Télémétrie de test | `volt.hexoria.fr` | — | **Inexistant en googleRelease et beta** : ligne retirée des réglages, hôte jamais démarré (`VoltTelemetryHost.kt:93-98`, `VoltSettings.kt:73`) | — |

### 3.3 Échanges qui ne sont pas des collectes VoltNav

- **Position GPS** : calculée sur le téléphone par Android ou par le Fused Location Provider de Google Play services (saveur `google`, interrupteur Réglages > Confidentialité > « Services Google Play »). VoltNav ne l'envoie à aucun serveur, sauf la maille météo V1. Google ne publie pas de fiche Data safety pour `play-services-location`. Ce qu'en fait Google Play services relève de Google : **point à confirmer** avant la soumission.
- **OBD2** : Bluetooth local, en lecture seule. Les mesures, dont le VIN éventuel (service 09), restent sur le téléphone.
- **Android Auto** : échanges locaux avec l'hôte AA (`androidx.car.app`, permission `CAR_FUEL` lue sur place, version debug seulement).
- **Reconnaissance vocale de la recherche** et **synthèse vocale** : moteurs du système (Google, Samsung…) appelés par intent, hors de l'app.
- **Partages volontaires** : rapports de plantage (`VoltDiagnostics.share`), retour de trajet, partage de position, export de traces. L'utilisateur choisit l'app de destination, ce qui correspond à l'exemption « transfert initié par l'utilisateur ».
- **Sauvegarde Android** (`allowBackup`) : `bookmarks/` (Mes lieux, donc éventuellement Domicile et Travail) et `settings.ini` partent dans la sauvegarde Google du compte de l'utilisateur. Le jeton OSM (SharedPreferences) n'en fait pas partie. Il n'y a pas de collecte par le développeur, mais il faut le mentionner dans la politique. **Changé dans la 6.1 : `settings.ini` n'est plus sauvegardé** (dernières recherches et dernière zone affichée).
- **Liens externes** (osm.org, Wikipédia, sites des lieux, f-droid…) : ils s'ouvrent dans le navigateur.

### 3.4 SDK et bibliothèques tierces embarqués dans googleRelease

| Bibliothèque | Rôle | Réseau ou collecte |
|---|---|---|
| `play-services-location` 21.3.0 | Position fusionnée | Voir §3.3 (à confirmer côté Google) |
| AndroidX (core, appcompat, car-app, work, preference…), Material | Interface, Android Auto, tâches | Aucun |
| OkHttp 5.5.1 (`:sdk`) | Client HTTP du cœur C++ | Transport seulement |
| ONNX Runtime 1.28 (MIT) | Inférence locale de la voix Natural | Aucun sur Android |
| MPAndroidChart | Graphiques | Aucun |
| Firebase Crashlytics, App Distribution | — | **Non inclus** (beta et `google-services.json` seulement) |
| `play-services-wearable` | — | **Non inclus** (debug et beta seulement) |

Aucun SDK de publicité, d'analyse d'audience, d'attribution ou de paiement.

## 4. Différences entre variantes à garder en tête

- `debug` : télémétrie proposable (éteinte tant que le testeur ne l'active pas), outils de développement (laboratoires OBD2 et énergie, simulateur). **Interdit sur Play** (APK débogable).
- `beta` : comme release, mais Firebase Crashlytics s'activerait automatiquement si un `google-services.json` était ajouté. Il faudra refaire le formulaire dans ce cas (Crash logs, Diagnostics, Device IDs).
- `googleRelease` : configuration auditée ci-dessus.

## 5. Point 2 : `OsmLoginFragment` et éditeur OpenStreetMap

**Accessibilité dans googleRelease : oui, par au moins cinq chemins.**

1. Menu Plus > « Ajouter un lieu » (`MwmActivity.java:2246`)
2. Recherche sans résultat > Ajouter (`VoltSearchNotFoundView.kt:44`)
3. Fiche d'un lieu > modifier, ajouter une entreprise ou un lieu (`PlacePageView.java:843-848`, `EditorHostFragment.java:387-398`)
4. Réglages > Confidentialité > Profil OpenStreetMap (`SettingsPrefsFragment.java:136-138`)
5. Au démarrage, la boîte de dialogue de migration OAuth1 (`MwmActivity.java:339-347`), pour les anciens jetons seulement

**Ce que fait le flux :**

- « S'inscrire » et « Mot de passe oublié » ouvrent `openstreetmap.org` dans le navigateur (`OsmLoginFragment.java:62,77`). Rien n'est envoyé par l'app.
- **Connexion par mot de passe dans l'app** (`OsmLoginFragment.java:117`, `osm_auth.cpp:147-204`) : l'app reçoit l'identifiant (ou l'e-mail) et le mot de passe OSM, puis remplit elle-même le formulaire web de connexion d'openstreetmap.org (cookies et jeton CSRF récupérés), avant d'échanger la session contre un jeton OAuth2.
- **Connexion OAuth2 dans le navigateur** (`OsmLoginFragment.java:135`) : retour sur `om://oauth2/osm/callback`. C'est le schéma d'Organic Maps : si Organic Maps est installé sur le même téléphone, le code peut arriver dans **leur** app.
- Les identifiants client OAuth (ID et **secret**) de `private.h` sont **ceux de l'application Organic Maps** enregistrée chez OSM. Il n'y a pas de PKCE.
- Chaque envoi signe le changeset `created_by = "Organic Maps android <version>"` et `bundle_id = fr.hexoria.volt` (`Editor.cpp:312-313`).
- Le jeton OAuth2 et le nom d'utilisateur sont stockés en clair dans les SharedPreferences (hors sauvegarde Android).

**Risques pour Google Play :**

- **Usurpation d'identité** : VoltNav se présente auprès d'OSM comme Organic Maps, avec leur client OAuth. Cela contredit la politique Play sur l'usurpation et les conditions d'OSM, et c'est incompatible avec l'indépendance vis-à-vis d'Organic Maps déjà décidée pour les cartes.
- Collecte de mots de passe tiers dans l'app (déclaration et sécurité).
- Ce flux impose une déclaration lourde : e-mail ou identifiant, contenu généré, positions de lieux, partage public avec la Fondation OSM sous ODbL. Il pose aussi la question de la suppression de compte, puisque l'app propose de créer un compte (même via le navigateur).
- Aucun intérêt pour la navigation électrique.

## 6. Propositions (rien n'est appliqué)

Par ordre de priorité :

| # | Proposition | Effet confidentialité et Play | Effort |
|---|---|---|---|
| P1 | **Retirer l'éditeur OSM** de l'interface et du build : entrées Plus, recherche, fiche lieu, réglages, connexion, profil, `OsmUploadWork`, schéma `om://oauth2`, et vider `OSM_*` dans `private.h`. Remplacement possible : « Signaler une erreur sur OpenStreetMap », qui ouvre `openstreetmap.org/note/new#map=…` dans le navigateur (sans compte dans l'app). | Supprime O5 et O6, l'usurpation, le mot de passe tiers et la question du compte | Moyen (beaucoup de points d'entrée, le cœur C++ reste compilé) |
| P2 | **Passer en HTTPS intégral** : `base-config cleartextTrafficPermitted="false"`, supprimer le `domain-config` Organic Maps, garder les ancres de certificats. Limiter le fond satellite à `https://` (C++ et message d'erreur) et retirer `?map-download-server` hors debug. | Permet de répondre « oui » sans réserve à « chiffrées en transit » | Petit |
| P3 | **Couper la configuration à distance d'Organic Maps** : ignorer `settings` et `productsConfig` de la réponse du métaserveur, ne garder que la liste des serveurs. Retirer l'encart produits, les dons, le promo de Nouvel An et le code d'aide Organic Maps mort (`HelpActivity`, liens Facebook, Telegram, etc.). | Plus aucun contenu ni réglage piloté par un tiers | Petit |
| P4 | **Interrupteur « Météo en ligne »** (allumé par défaut, avec une phrase claire), et mention dans l'écran d'accueil ou la politique | La position approximative devient « optionnelle » dans le formulaire | Petit |
| P5 | Retirer `VoltTelemetryActivity` et la télémétrie du manifeste release (déjà inactifs) | Moins de surface d'attaque, revue plus simple | Petit |
| P6 | Retirer l'`autoVerify` sur `omaps.app` et `ge0.me` (liens d'application revendiquant les domaines Organic Maps) | Cohérence de marque, aucune vérification possible de toute façon | Petit |
| P7 | Hors périmètre ici, déjà connu : remplacer les serveurs de cartes Organic Maps (licence de données, voir l'étude cartes). Une fois fait, O1 à O3 pointeront vers une infrastructure Hexoria. **La politique devra alors être mise à jour.** | — | — |

## 7. Réponses au formulaire Sécurité des données (googleRelease, après P1 à P6 ; d'après le code et l'APK, à confirmer par la capture réseau)

Réévaluation du 18/12 au soir, sans minimiser : la météo est allumée par défaut, donc la position approximative est bien collectée et partagée pour la plupart des utilisateurs, même si elle est optionnelle. Le contenu d'un partage (lieu, position) n'est pas une collecte : c'est l'utilisateur qui l'envoie lui-même, vers l'app de son choix.

Le formulaire est obligatoire dès le test fermé. Le test interne seul en est dispensé, mais **une politique de confidentialité reste exigée** pour remplir le formulaire.

**Collecte et partage**

- L'app collecte-t-elle ou partage-t-elle des types de données requis ? **Oui** (position approximative, flux V1).
- Toutes les données collectées sont-elles chiffrées en transit ? **Oui** (P2 appliqué : HTTP refusé par la configuration réseau).
- Proposez-vous un moyen de demander la suppression des données ? **Non applicable ou Non** : aucun compte, rien n'est conservé par Hexoria. On peut aussi répondre Oui avec une adresse de contact (à toi de choisir).

| Catégorie > type | Collecté | Partagé | Traitement éphémère | Obligatoire ou optionnel | Finalité |
|---|---|---|---|---|---|
| Position > Position approximative | Oui | **Oui** (MET Norway, tiers : ce n'est pas un sous-traitant agissant pour Hexoria) | Côté VoltNav oui, mais MET Norway peut journaliser : **ne pas cocher « éphémère »** | **Optionnel** (P4 appliqué ; allumé par défaut, donc à déclarer) | Fonctionnalités de l'app |
| Position > Position précise | Non | Non | — | — | — |
| Informations personnelles, Identifiants, Contenu généré | Non (après P1) | Non | — | — | — |
| Infos et performances de l'app (plantages, diagnostics) | Non (stockés localement, partage volontaire = exemption) | Non | — | — | — |
| Identifiants de l'appareil | Non | Non | — | — | — |

Sur l'adresse IP et la langue envoyées aux serveurs de cartes et aux services publics : Google ne la classe pas comme un type de donnée en soi. On doit la déclarer seulement si elle sert à déduire une position ou autre chose. VoltNav n'en fait rien, donc **pas de déclaration dans le formulaire, mais mention obligatoire dans la politique** (destinataires tiers).

**Si l'éditeur OSM était gardé (P1 refusé)**, il faudrait ajouter : Informations personnelles > Adresse e-mail (connexion par e-mail) et Identifiants utilisateur (nom OSM), Contenu généré par l'utilisateur (modifications et notes), tous collectés **et partagés** (Fondation OSM, publication publique), optionnels, finalité Fonctionnalités. Il faudrait aussi traiter l'exigence de suppression de compte et, surtout, créer un client OAuth VoltNav.

**Pratiques de sécurité** : examen de sécurité indépendant : Non. Engagement Familles : Non.

## 8. Éléments pour la politique de confidentialité

Plan proposé (à rédiger au nom d'Hexoria, avec un contact) :

1. **Responsable** : Hexoria, contact (adresse à compléter). Il n'y a pas de compte VoltNav.
2. **Principe** : la navigation, le calcul d'énergie, la recherche, les cartes téléchargées, l'historique, Mes lieux, le garage, les mesures OBD2 et les diagnostics restent sur le téléphone. Hexoria ne reçoit aucune donnée d'utilisation dans la version publique.
3. **Position** : utilisée sur l'appareil pour la carte et le guidage (Google Play services peut fournir la position fusionnée, avec un interrupteur dans les réglages). Pour la météo, seules des zones d'environ 10 km le long du trajet sont envoyées à MET Norway (api.met.no), sans identifiant, avec mise en cache. Ce service est allumé par défaut et se coupe dans Réglages > Confidentialité > Météo en ligne ; éteint, VoltNav utilise la température extérieure lue en OBD2 si elle est fiable, sinon une moyenne de saison, et affiche la source utilisée.
4. **Téléchargements de données publiques** sans position : bornes (transport.data.gouv.fr, QualiCharge), trafic (Bison Futé, si activé), voix Natural (Hugging Face, GitHub, si téléchargée), cartes (serveurs Organic Maps aujourd'hui : version de l'app, langue, régions demandées). Chaque serveur reçoit l'adresse IP selon sa propre politique (liens).
5. **OBD2 et Android Auto** : données du véhicule lues localement, jamais transmises.
6. **Partages volontaires** : rapports de plantage, retours de trajet, position, traces. Ils sont envoyés seulement par l'utilisateur, vers l'app de son choix. Un lieu partagé contient ses coordonnées et un lien openstreetmap.org, visibles par les destinataires.
6 bis. **Versions de test (Alpha)** : seules les versions de test distribuées aux testeurs peuvent proposer une télémétrie privée vers un serveur Hexoria, désactivée par défaut et soumise à consentement ; elle n'existe pas dans la version publique.
7. **Sauvegarde Android** : Mes lieux (sans les réglages depuis la 6.1) peuvent être inclus dans la sauvegarde Google de l'utilisateur. On peut la désactiver dans Android.
8. **Sécurité** : HTTPS pour toutes les connexions (après P2), aucune publicité, aucun traceur, aucune revente.
9. **Conservation et suppression** : les données sont sur l'appareil ; les effacer depuis Android ou désinstaller l'app les supprime.
10. **Mineurs, droits RGPD, modifications de la politique, date.**

## 9. À décider par Guillaume

1. ~~P1 à P6~~ : validés le 18/12 et appliqués (§0).
2. Suite de l'étude App Links (domaine retenu le 18/12 : volt.hexoria.fr).
3. ~~Météo optionnelle~~ : oui (P4).
4. Suppression des données : répondre « Non applicable » ou donner une adresse de contact.
5. Une capture réseau sur le S26 avec l'APK googleRelease après les corrections, pour confirmer l'inventaire avant la soumission.

Sources Google : [Data safety, aide Play Console](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en), [Divulgations Google Play services](https://developers.google.com/android/guides/play-data-disclosure).
