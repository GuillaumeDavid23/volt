# Revue PR #7 — Android Auto

**Branche** `claude/project-thread-8pigaj` · **PR** https://github.com/GuillaumeDavid23/volt/pull/7 · **Version auditée** `d59026d0` (code ; le commit qui ajoute ce fichier ne contient que de la documentation) · base `main` 3dff4b98 · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : [`docs/volt/ANDROID_AUTO.md`](../ANDROID_AUTO.md) (état, méthodes de test, DHU), [`docs/volt/ANDROID_AUTO_REVIEW_REPORT.md`](../ANDROID_AUTO_REVIEW_REPORT.md) (audit, choix, protocole d'essai en voiture §5, première contre-expertise §7).

Aucune capture : Android Auto ne se rend pas sous Robolectric et le conteneur cloud n'a ni émulateur ni DHU (pas de KVM). Seul fait matériel, rapporté par Guillaume le 16/12 : l'APK debug de `main` installé avec King Installer apparaît avec son logo dans le lanceur Android Auto du S26 Ultra.

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Intégration Organic Maps conservée (service, session, carte sur surface, recherche, guidage, voix `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, notification `CarAppExtender`) | hérité | oui (CI verte e113befd) | tests upstream du module (15) | — | — | lanceur seulement (King Installer, `main`) | non |
| Batterie dans la barre d'actions « 62 % → ≈ 18 % » | oui | oui | `VoltVehicleTest`, `ArrivalEstimateTest` | — | — | non | non |
| Texte près de l'heure d'arrivée, long + court, « ≈ », préfixe SIM / ✎ | oui | oui | `CarTripTextTest` (7), `VoltCarTripTest` (8, textes français réels) | — | — | non | non |
| Distance au prochain arrêt Volt le long de la route | oui | oui | `RouteCorridorAheadTest` (8 : parallèle, boucle, recalcul, arrêt passé), `RouteProfileCacheTest` (4) | — | — | non | non |
| Disparition du texte quand la batterie est périmée, voiture immobile | oui | oui | `CarTripTextTest.textDisappearsOnceTheReadingIsStaleEvenWithoutMoving` | — | — | non | non |
| Diagnostic « Données fournies par la voiture » (CarInfo, `CAR_FUEL`), hors calculs | oui | oui | `CarReportedEnergyTest` (6), `VoltCarDataProbeTest` (10) | `CarInfo` simulé | — | non | non |
| Catégorie « Borne de recharge » (OSM) à la place du carburant | oui | oui | — | — | — | non | non |
| Couleurs VoltNav (bandeau marine, bouton Démarrer bleu), textes VoltNav sur l'écran voiture | oui | oui | — | — | — | non | non |

Tests reproductibles (cloud, sans NDK) : `cd android && ./gradlew :libs:ev:testDebugUnitTest :libs:car:testDebugUnitTest :app:compileGoogleDebugJavaWithJavac :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck` → 132 tests, 0 échec sur d59026d0. CI de la PR : verte sur e113befd (APK arm64 + tests Android Auto) ; celle de la tête 22e9921a+ (code d59026d0) en cours à l’écriture. Une CI verte n'est pas une validation sur écran de voiture.

### Corrections demandées (section 3) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| Variantes courtes : garder le caractère estimatif | « ≈ » dans toutes les formes longues et courtes, et dans la barre d'actions (« → ≈ 18 % ») | `VoltCarTrip.toCarText`, `VoltVehicle.arrivalSuffix` | `VoltCarTripTest.everyBatteryFigureIsMarkedAsAnEstimate`, `VoltVehicleTest`, `ArrivalEstimateTest` |
| Jamais une estimation comme mesure | Préfixe selon l'origine du niveau de départ : rien si mesuré, « SIM » si simulé, « ✎ » sinon ; le drapeau « simulé » de l'estimation l'emporte toujours | `CarTripText.OriginTag` | `CarTripTextTest.onlyAMeasureIsUntagged`, `simulatedDataStaysTagged` ; `VoltCarTripTest.manualOrEstimatedStartingLevelIsTagged` |
| Invalidation du cache de `VoltCarTrip` à chaque changement de trajet | Compteur de constructions d'itinéraire pour tout le processus (`RouteBuiltListener` existant, recalculs et arrêts ajoutés compris), quel que soit l'écran qui possède le routage ; filet : restant plus long que la route en cache. TTL de 60 s et `onBuiltRoute` de l'écran voiture retirés | `RouteProfileCache.kt`, `VoltCarTrip.java` | `RouteProfileCacheTest` (4) |
| Distance au prochain arrêt : parallèles, boucles, recalculs | Seuls les points de route encore devant comptent ; si la route passe plusieurs fois près de l'arrêt, le premier passage à 300 m près du plus proche l'emporte ; aucun passage à moins de 3 km devant → arrêt dépassé, texte générique « ⚡ Recharge prévue » | `RouteCorridor.kmAhead` | `RouteCorridorAheadTest` (8) |
| Même source de vérité téléphone / Android Auto | Déjà le cas : les deux lisent `VoltVehicle` (`freshBattery`, `arrivalEstimate`, `shortLabel`). Avec la PR #9, `VoltVehicle.provider` devient le `PriorityVehicleDataProvider` : Android Auto en hérite sans code de plus | lecture du code des deux branches | — |
| États manuel, simulé, mesuré, périmé, indisponible (PR #9) | Mesuré : sans préfixe. Simulé : « SIM ». Manuel : « ✎ » (`DataOrigin.MANUAL` tombe dans `NOT_MEASURED` sans dépendre de la PR #9). Périmé (selon `TelemetrySource.maxAgeMs` de la PR #9) ou indisponible : pas de texte d'arrivée, « ? » dans la barre d'actions. `CAR_HOST` n'est jamais transmis aux calculs (règle de la PR #9) ; le diagnostic de la PR #7 n'alimente rien | `CarTripText`, `VoltVehicle` | `CarTripTextTest` ; intégration à vérifier sur la branche commune (voir dépendances) |
| Formats d'écran | Variante courte ≤ 14 caractères, « SIM ⚠ ≈ −35 % » compris ; l'hôte choisit. Ligne de diagnostic : 2 lignes de texte (maximum d'une ligne de liste) | `VoltCarTrip`, `HelpScreen` | `VoltCarTripTest.shortFormsFitSmallScreens` ; rendu réel à voir sur DHU 800×480, 1280×720, 1920×1080 et sur la Peugeot |
| Contraintes de la Car App Library | Barre d'actions de navigation : 4 actions max, inchangé. Texte de trajet : seul texte libre prévu près de l'heure d'arrivée. Grille de catégories tronquée à la limite de l'hôte, bornes en tête. Aucun écran nouveau, pas de contournement des restrictions en roulant | `NavigationScreen`, `CategoriesScreen` | lecture du code + `ActionsConstraints` de la bibliothèque 1.8.0-alpha02 |
| Transitions téléphone ↔ Android Auto sans perte de navigation | Code upstream conservé (`DisplayManager`, `MapPlaceholderScreen`, reprise du guidage) ; aucune modification Volt sur ce chemin | — | tests upstream `CarAppSessionReadinessTest`, `RoutingControllerCarLifecycleTest` ; essai en voiture n° 12 et 13 |
| Voix expérimentale (PR #6) dans Android Auto | Rien à brancher côté voiture : la voix passe par `TtsPlayer` et le focus audio commun. Si la voix PR #6 garde `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, la voiture la diffuse | — | essai n° 8 sur la branche d'intégration |
| Notifications sans doublon | La PR #7 n'ajoute aucune notification. Celle de navigation (PR #4) garde son `CarAppExtender` à importance minimale : pas d'alerte en surimpression pendant le guidage Android Auto | `CarAppServiceBase.buildCarNotificationExtender` | à vérifier en voiture |
| King Installer | Présenté comme expérimental, aucune dépendance dans le code ; voie officielle : partage interne Play | `ANDROID_AUTO.md` §3 et §4 | — |
| Tests DHU et voiture | Procédure DHU (Windows), commande `AUTO_DRIVE`, protocole voiture en 15 points | `ANDROID_AUTO.md`, rapport §5 | à faire par Guillaume |
| Textes encore « Organic Maps » signalés par la PR #8 | Écran voiture : écran pris par le téléphone, demande de localisation, erreur de stockage → textes VoltNav (en, fr). Côté téléphone, `car_used_on_the_car_screen` (`MapPlaceholderActivity`, fichier modifié par la PR #8) laissé à la PR #8 pour éviter un conflit | `MapPlaceholderScreen`, `RequestPermissionsScreenWithNotification`, `AndroidAutoSession`, `libs/car/.../volt_strings.xml` | compilation |

### Points qui dépendent d'autres fils

- **OBD2 (PR #9)** : aucune dépendance de code. Conflits textuels possibles : `VoltVehicle.kt` (la PR #7 ne change que `arrivalSuffix`, la PR #9 change `shortLabel` juste au-dessus), `app/build.gradle` (liste `allowedPermissions` : `CAR_FUEL` ici, Bluetooth là), `docs/volt/ARCHITECTURE.md`, `ROADMAP.md`. Après intégration, vérifier que `shortLabel` donne « ✎ 62 % → ≈ 18 % » pour une saisie manuelle.
- **UI 2.0 (PR #8)** : `car_used_on_the_car_screen` sur le téléphone ; `VoltNavBattery.look()` et `chargingStopsAheadCount()` pourraient remplacer `VoltCarUi.chargingStopsAhead()` une fois la PR #8 fusionnée (même source).
- **Voix (PR #6)** : aucun fichier commun.
- Fichiers upstream touchés par la PR #7 : `NavigationScreen.java`, `CategoriesScreen.java`, `HelpScreen.java`, `Colors.java`, `RequestPermissionsScreenWithApi.java`, `RequestPermissionsScreenWithNotification.java`, `MapPlaceholderScreen.java`, `AndroidAutoSession.java`, `RoutingUtils.java`, `libs/car/build.gradle`, `libs/car/src/main/AndroidManifest.xml`, `app/build.gradle`, `activity_request_permissions.xml`.

### Anomalies et risques restants

- Rien n'a été vu sur DHU ni sur l'écran de la Peugeot ; le lanceur seul ne valide rien.
- L'hôte Peugeot peut afficher le texte de trajet à la place de l'heure d'arrivée : à juger à l'essai n° 9.
- Une voiture qui passe près d'un arrêt sans s'y arrêter (point non marqué « passé ») garde « ⚡ Recharge prévue » jusqu'au recalcul suivant.
- `androidx.car.app` 1.8.0-alpha02 ; 1.8.0-rc01 apporte un correctif de sécurité mais impose minSdk 23 : PR séparée proposée.
- Catégorie « Borne de recharge » : résultats OSM (vélos compris), pas encore le pack IRVE.
- La permission `CAR_FUEL` absente de l'appareil s'afficherait « permission refusée ».

### Prochaines étapes

1. Guillaume : DHU puis voiture avec l'APK de la PR ou de la branche d'intégration (protocole rapport §5).
2. PR séparée « minSdk 23 + car-app 1.8.0-rc01 », testée sur DHU.
3. Si la e-208 transmet sa batterie par Android Auto : comparer au combiné, puis brancher une source `CAR_HOST` dans la télémétrie commune de la PR #9 (toujours hors calculs tant que non validée).
4. Bornes IRVE dans la recherche voiture ; arrêts de recharge comme destinations du `Trip` pour le tableau de bord.
