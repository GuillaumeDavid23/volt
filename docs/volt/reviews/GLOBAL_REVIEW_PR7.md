# Revue PR #7 — Android Auto

**Branche** `claude/project-thread-8pigaj` · **PR** https://github.com/GuillaumeDavid23/volt/pull/7 · **Version auditée** `e686a40d` (code ; les commits suivants ne contiennent que de la documentation) · base `main` 3dff4b98 · audit précédent `d59026d0` (GO alpha expérimentale, contre-expertise du 16/12 matin, réponses au §« Deuxième contre-expertise ») · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : [`docs/volt/ANDROID_AUTO.md`](../ANDROID_AUTO.md) (état, méthodes de test, DHU), [`docs/volt/ANDROID_AUTO_REVIEW_REPORT.md`](../ANDROID_AUTO_REVIEW_REPORT.md) (audit, choix, protocole d'essai en voiture §5, première contre-expertise §7).

Aucune capture : Android Auto ne se rend pas sous Robolectric et le conteneur cloud n'a ni émulateur ni DHU (pas de KVM). Seul fait matériel, rapporté par Guillaume le 16/12 : l'APK debug de `main` installé avec King Installer apparaît avec son logo dans le lanceur Android Auto du S26 Ultra.

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Intégration Organic Maps conservée (service, session, carte sur surface, recherche, guidage, voix `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE`, notification `CarAppExtender`) | hérité | oui (CI verte e113befd) | tests upstream du module (15) | — | — | lanceur seulement (King Installer, `main`) | non |
| Batterie dans la barre d'actions « 62 % → ≈ 18 % » | oui | oui | `VoltVehicleTest`, `ArrivalEstimateTest` | — | — | non | non |
| Texte près de l'heure d'arrivée, long + court, « ≈ », préfixe SIM / ✎, une seule lecture de batterie | oui | oui | `CarTripTextTest` (7), `CarTripTextFromVehicleTest` (4), `VoltCarTripTest` (8, textes français réels) | — | — | non | non |
| Distance au prochain arrêt Volt le long de la route (approximation géographique) | oui | oui | `RouteCorridorAheadTest` (13 : parallèle, boucle, recalcul, arrêt passé, deux chaussées d'autoroute, borne au bord de l'autoroute atteinte par une route locale, échangeur, triple passage), `RouteProfileCacheTest` (4) | — | — | non | non |
| Disparition du texte quand la batterie est périmée, voiture immobile | oui | oui | `CarTripTextTest.textDisappearsOnceTheReadingIsStaleEvenWithoutMoving` | — | — | non | non |
| Diagnostic « Données fournies par la voiture » (CarInfo, `CAR_FUEL`), hors calculs | oui | oui | `CarReportedEnergyTest` (6), `VoltCarDataProbeTest` (10) | `CarInfo` simulé | — | non | non |
| Catégorie « Borne de recharge » (OSM) à la place du carburant | oui | oui | — | — | — | non | non |
| Couleurs VoltNav (bandeau marine, bouton Démarrer bleu), textes VoltNav sur l'écran voiture | oui | oui | — | — | — | non | non |

Tests reproductibles (cloud, sans NDK) : `cd android && ./gradlew :libs:ev:testDebugUnitTest :libs:car:testDebugUnitTest :app:compileGoogleDebugJavaWithJavac :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck` → 141 tests, 0 échec sur e686a40d ; mêmes tests verts sur une fusion locale e686a40d + PR #9 (4wz4z6, bbf0ca69). CI de la PR : voir la PR pour le commit de tête exact. Une CI verte n'est pas une validation sur écran de voiture.

### Corrections demandées (section 3) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| Variantes courtes : garder le caractère estimatif | « ≈ » dans toutes les formes longues et courtes, et dans la barre d'actions (« → ≈ 18 % ») | `VoltCarTrip.toCarText`, `VoltVehicle.arrivalSuffix` | `VoltCarTripTest.everyBatteryFigureIsMarkedAsAnEstimate`, `VoltVehicleTest`, `ArrivalEstimateTest` |
| Jamais une estimation comme mesure | Préfixe selon l'origine du niveau de départ : rien si mesuré, « SIM » si simulé, « ✎ » sinon ; le drapeau « simulé » de l'estimation l'emporte toujours | `CarTripText.OriginTag` | `CarTripTextTest.onlyAMeasureIsUntagged`, `simulatedDataStaysTagged` ; `VoltCarTripTest.manualOrEstimatedStartingLevelIsTagged` |
| Invalidation du cache de `VoltCarTrip` à chaque changement de trajet | Compteur de constructions d'itinéraire pour tout le processus (`RouteBuiltListener` existant, recalculs et arrêts ajoutés compris), quel que soit l'écran qui possède le routage ; filet : restant plus long que la route en cache. TTL de 60 s et `onBuiltRoute` de l'écran voiture retirés | `RouteProfileCache.kt`, `VoltCarTrip.java` | `RouteProfileCacheTest` (4) |
| Distance au prochain arrêt : parallèles, boucles, recalculs | **Approximation géographique** (échantillons tous les 1 km, tolérance 300 m, seuil hors route 3 km), pas une distance du moteur. Seuls les points encore devant comptent ; si plusieurs passages distincts près de l'arrêt sont à plus de 2 km l'un de l'autre sur la route, aucune distance n'est affichée (« ⚡ Recharge prévue ») plutôt qu'un chiffre peut-être faux ; aucun passage à moins de 3 km devant → arrêt dépassé | `RouteCorridor.kmAhead` | `RouteCorridorAheadTest` (8) |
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
- `androidx.car.app` 1.8.0-alpha02 ; 1.8.0-rc01 apporte un correctif de sécurité mais impose minSdk 23 : PR #12 (brouillon, indépendante).
- La distance au prochain arrêt reste approximative : elle ne gère pas tous les cas (route qui repasse à moins de 2 km d'écart, échantillonnage de 1 km). Un chiffre exact demande la distance du moteur à chaque point intermédiaire (fil Routing Engine 2.0).
- Catégorie « Borne de recharge » : résultats OSM (vélos compris), pas encore le pack IRVE.
- La permission `CAR_FUEL` absente de l'appareil s'afficherait « permission refusée ».

### Prochaines étapes

1. Guillaume : DHU puis voiture avec l'APK de la PR ou de la branche d'intégration (protocole rapport §5).
2. PR #12 « minSdk 23 + car-app 1.8.0-rc01 », à tester sur DHU avant fusion.
3. Si la e-208 transmet sa batterie par Android Auto : comparer au combiné, puis brancher une source `CAR_HOST` dans la télémétrie commune de la PR #9 (toujours hors calculs tant que non validée).
4. Bornes IRVE dans la recherche voiture (plan ci-dessous) ; arrêts de recharge comme destinations du `Trip` pour le tableau de bord.
5. Alertes de conduite (PR #10) sur l'écran voiture, avec le fil notifications, après ces points.

### Deuxième contre-expertise (16/12, sur a2f67b6a) : GO alpha expérimentale, réponses

| Remarque | Réponse | Où | Test |
|---|---|---|---|
| P1 distance : approximation géographique, ne pas prétendre gérer toutes les boucles | Formulation corrigée partout (« approximation »). Nouveau comportement : passages ambigus → pas de chiffre. Cas adversariaux ajoutés. Étude de la distance native : le moteur connaît la distance de chaque sous-itinéraire (un par point intermédiaire) ; il faut l'exposer par JNI (distance restante jusqu'au prochain point intermédiaire). Demandé au fil Routing Engine 2.0, qui touche déjà ce code ; `kmAhead` restera le repli | `RouteCorridor.kmAhead` | `RouteCorridorAheadTest` : `bothCarriagewaysOfAMotorwayAreAmbiguous`, `onceTheFirstCarriagewayIsBehindTheTrueStopIsFound`, `chargerBesideTheMotorwayReachedLaterByALocalRoadIsAmbiguous` (avant : 20 km faux, maintenant rien), `interchangeLoopNearTheStopStaysApproximate`, `routePassingTheSamePlaceThreeTimesIsAmbiguous` |
| P1 cohérence télémétrie | `CarTripText.fromVehicle` lit la batterie, calcule l'estimation, relit : si la lecture a changé (autre objet), rien n'est affiché ce coup-ci (rafraîchissement suivant ≤ 30 s). Jamais l'origine d'une lecture sur l'estimation d'une autre. La PR #9 apporte `VoltVehicle.snapshot()` (`VehicleTelemetry` immuable : lecture, origine, fraîcheur, estimation) : une fois #9 dans `main`, `fromVehicle` se réduit à un appel à `snapshot()` (tâche notée pour le fil d'intégration) | `CarTripText.fromVehicle`, `VoltCarTrip.createTripText` | `CarTripTextFromVehicleTest` (4), verts aussi fusionnés avec la PR #9 |
| P1 dépendance Android Auto | Notes Google vérifiées : 1.8.0-rc01 « includes a security fix », sans détail public ; pas de 1.7.x qui le porte ; minSdk 23 imposé depuis 1.8.0-alpha03. PR #12 indépendante (brouillon) : car-app 1.8.0-rc01 + minSdk 23. Appareils exclus : Android 5.0/5.1 (API 21-22), qui ne font de toute façon pas tourner Android Auto. Compilation et tests du module voiture OK dans le cloud | PR #12 | à tester sur DHU |
| P2 recherche IRVE commune téléphone + voiture | Plan (non codé, n'est pas bloquant pour l'alpha) : un seul `ChargerSearch` dans `libs/ev` sur le pack IRVE (déjà embarqué) : filtre par prises compatibles du profil véhicule (e-208 : Type 2 + CCS), puissance minimale, exclusion des points vélo/deux-roues (champ IRVE `type_prise`/accessibilité, plus filtre « bicycle » des résultats OSM), tri par distance ou par position sur l'itinéraire ; le téléphone et la grille « Borne de recharge » d'Android Auto (liste ≤ 6 lignes en roulant) appellent la même fonction. Disponibilité jamais présentée comme certaine (pas de données temps réel) | à faire, PR dédiée | — |
| Validation : CI du commit exact | Vérifiée après push sur la PR (voir PR #7) | — | — |
| Conflits avec #8 et #9 | Fusions d'essai : code sans conflit ; seuls `docs/volt/ROADMAP.md` (#8) et `docs/volt/ARCHITECTURE.md` (#9) entrent en conflit, à résoudre en gardant les deux listes | `git merge-tree` | tests ev + car verts sur la fusion avec #9 |
| Transitions téléphone ↔ voiture, lisibilité, heure d'arrivée conservée | Inchangé côté code ; reste dans le protocole voiture (rapport §5, essais 9, 12, 13) et à vérifier sur DHU 800×480 / 1280×720 / 1920×1080 | — | essais de Guillaume |

Aucune validation physique n'est déclarée : rien n'a encore tourné sur DHU, sur le téléphone avec cette PR, ni dans la Peugeot.
