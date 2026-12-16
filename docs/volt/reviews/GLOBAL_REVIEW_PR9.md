# Revue PR #9 — OBD2 et télémétrie véhicule

**Branche** `claude/project-thread-4wz4z6` · **PR** https://github.com/GuillaumeDavid23/volt/pull/9 · **Version auditée** `3b6ed945` (code ; le commit qui ajoute ce fichier ne contient que de la documentation) · ne pas fusionner sans accord de Guillaume.

Rapports détaillés : [`docs/volt/OBD2_REVIEW_REPORT.md`](../OBD2_REVIEW_REPORT.md), [`docs/volt/OBD2.md`](../OBD2.md) (PID, sources, licences), [`docs/volt/TELEMETRY.md`](../TELEMETRY.md) (contrat commun pour AA, UI, notifications, routage). Procédure d'essai à l'arrêt : [`docs/volt/OBD2_FIRST_TEST.md`](../OBD2_FIRST_TEST.md).

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Garde-fou lecture seule (`Elm327.isAllowed` : services 01/09/22, AT listées) | oui | oui | oui (chaque commande de chaque profil, cycles enregistrés) | oui | non | — | non |
| Transport BLE (`BleObdTransport`), sessions GATT isolées | oui | oui (CI) | choix du canal GATT seulement | non | non | — | non |
| File de requêtes, délais, veille avec arrêt complet, reconnexion, saut d'horloge | oui | oui | oui | oui (5 scénarios) | non | — | non |
| Profils e-208 2019-2023, e-208 2023+, Kona 1re et 2e gén. | oui | oui | oui (formules, octets) | oui | non | — | non |
| Validation du SoC par le conducteur avant calcul | oui | oui | oui | oui | non | — | non |
| Saisie manuelle (30 min à l'arrêt, budget 5 % en roulant) | oui | oui | oui | — | non | non | — |
| Hub multi-sources (`PriorityVehicleDataProvider`, instantanés) | oui | oui | oui (dont accès concurrents) | — | non | non | — |
| Estimation continue (`SocEstimator`) | oui | oui | oui | — | non | non | non |
| Laboratoire OBD2, interrupteur OBD2, relevés CSV, journal de diagnostic complet sur disque | oui | oui | format CSV, format du journal, anonymisation | oui | non | — | non |
| Android Auto comme source (`CAR_HOST`) | non (contrat prêt, exclu des calculs) | — | `TelemetryContractTest` | — | — | non | — |

Vérifié sur `3b6ed945` dans l'environnement cloud : `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck :app:compileGoogleDebugJavaWithJavac :libs:car:compileDebugJavaWithJavac` vert, **128 tests JVM**. CI de la tête précédente `7759f752` verte (APK arm64 et tests EV) ; CI de cette tête : voir la PR. Aucune CI verte ne vaut validation matérielle : rien n'a tourné sur un téléphone, un boîtier ou la voiture.

### Corrections demandées (contre-expertise, section 5) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| Callbacks BLE tardifs, sessions GATT isolées | Chaque connexion a son callback et ses files (`Session`) ; un callback d'une connexion fermée tombe dans des files que plus personne ne lit ; `close()` réveille un lecteur en attente | `app/.../BleObdTransport.kt` l. 56-108, 287 | lecture du code (API Android, pas de test JVM) ; à observer à l'essai (coupure Bluetooth) |
| Courses, délais, interruptions, fermeture | Délais sur `System.nanoTime` (insensibles à l'horloge) ; une seule requête en vol, un seul fil ; purge avant écriture ; `close()` ne lève jamais | `BleObdTransport.kt`, `ObdVehicleDataProvider.loop` | `ObdProviderTest` (pertes de liaison, réponses peu fiables) |
| Permissions refusées ou révoquées | `SecurityException` traitée comme perte de liaison dans le transport (`bt { }`, l. 111) et dans la boucle (l. 148) ; sans permission, la source n'est pas créée | `BleObdTransport.kt`, `ObdVehicleDataProvider.kt`, `VoltSetup.createObdProvider` | lecture du code ; Android redémarre l'app quand on retire une permission |
| Une seule requête active | Inchangé : un fil, `send` seul chemin vers le transport | `ObdVehicleDataProvider.send` | `ObdProviderTest` (enregistrement de tout ce qui part) |
| Lecture seule, audit des commandes | Liste blanche inchangée ; aucune commande ajoutée | `ev/.../obd/Elm327.kt` l. 16-30 | `Elm327Test` (refus de 04, 10, 11, 14, 27, 2E, 2F, 31, 3E, ATMA, ATBD, ATPP, ATCS) |
| PID insuffisamment vérifiés au labo seulement | Seul un SoC `VEHICLE_VALIDATED` ou validé par le conducteur va aux calculs ; aucun profil n'est `VEHICLE_VALIDATED` | `ObdVehicleDataProvider.feedsNavigation` | `ObdProviderTest.measuredValuesNeedApprovalEvenForAssumedProfiles`, `ObdProfilesTest.documentedIsNotValidated` |
| Jamais de profil activé automatiquement | La voiture n'est interrogée qu'avec un profil choisi ; le labo propose « Choisir votre véhicule… » sans présélection ; le simulateur garde e-208 par défaut | `VoltSetup.selectedProfile` l. 230, `createObdProvider` l. 98, `ObdLabActivity.addProfileSection` | lecture du code |
| Hub : instantanés cohérents | État + batterie dans un seul champ `@Volatile` (`TelemetrySnapshot`) ; une lecture par source | `VehicleDataProvider.kt` l. 29-70, `PriorityVehicleDataProvider.recompute` l. 49 | `TelemetryContractTest.snapshotStaysConsistentUnderConcurrentSources` |
| Hub : invalidation (déconnexion, véhicule, arrêt) | Arrêt : valeur oubliée, `refresh()` ignoré ; plus aucune source : absence publiée ; changement de véhicule : saisie manuelle effacée ; déconnexion OBD2 : dernière valeur gardée **avec son âge**, périmée après 2 min | `PriorityVehicleDataProvider` l. 30, 63 ; `VoltSetup.saveProfile` l. 274 | `stoppedHubForgetsAndIgnoresRefresh`, `hubDropsReadingWhenSourcesHaveNone` |
| Saisie manuelle en roulant | Budget de dérive : le temps de consommer 5 % de la batterie au rythme estimé à 90 km/h (≈ 10 min e-208), jamais rallongé après le trajet | `ManualVehicleDataProvider.setDriving`, `VoltSetup` l. 193 | `manualEntryHoldsLessWhileDriving` |
| Changements d'heure, horodatages incohérents | Donnée datée de plus de 5 s dans le futur = périmée ; planificateur OBD2 relance une échéance plus lointaine que tout intervalle | `BatteryState.isStale` l. 65, `ObdVehicleDataProvider` l. 200 | `readingFromTheFutureIsStale` |
| `TelemetrySource.UNKNOWN` | Plus autorisée aux calculs ; `freshBattery` vérifie la source | `BatteryState.kt` l. 33, `VoltVehicle.freshBattery` | `unknownAndCarHostSourcesNeverReachCalculations` |
| Ne jamais confondre simulé, manuel, estimé, mesuré | « SIM », « ✎ », « ? » dans `shortLabel` ; provenance détaillée dans l'UI | `VoltVehicle`, `VoltBatteryUi` | `ManualAndPriorityTest`, `TelemetryContractTest` |
| Architecture commune de télémétrie | Contrat écrit pour AA, UI, notifications, routage | `docs/volt/TELEMETRY.md` | — |
| Instantané immuable (demande de la revue PR #7) | `VoltVehicle.snapshot(...)` → `VehicleTelemetry` : donnée, origine, fraîcheur, statut et estimations tirés d'une seule lecture | `ev/.../VehicleTelemetry.kt`, `VoltVehicle.snapshot` | `snapshotDerivesEverythingFromOneReading` |
| Android Auto diagnostique seulement | `CAR_HOST` exclu des calculs | `TelemetrySource` | `unknownAndCarHostSourcesNeverReachCalculations` |

### 2e contre-expertise (sur bbf0ca69) et corrections

| Demande | Fait | Où | Test |
|---|---|---|---|
| P1 Révocation immédiate | `navigationApproved = false` retire sous verrou la valeur publiée par validation (`DataTrust.APPROVED_BY_DRIVER`) ; la publication suivante prend le même verrou, donc pas de retour d'une valeur calculée juste avant | `ObdVehicleDataProvider.navigationApproved`, `updateState` | `ObdRobustnessTest.revocationWithdrawsThePublishedLevelAtOnce` (révocation pendant une estimation affichée), `revokingDoesNotTouchSimulatedOrManualLevels` |
| P1 Portée de la validation | `ObdApproval` : empreinte du profil (commandes, en-têtes, signaux, confiance, `decoderVersion`) + adresse du boîtier + niveaux comparés ; ancienne clé ignorée ; le labo dit quand la validation ne s'applique plus et propose « Ajouter une comparaison » | `ev/.../obd/ObdApproval.kt`, `ObdVehicleProfile.fingerprint`, `VoltSetup.isApproved/setApproved`, `ObdLabActivity.renderApproval` | `fingerprintTracksWhatTheApprovalWasGivenFor` |
| P1 Persistance de la saisie manuelle | Heure **et** fin de validité sauvegardées et restaurées ; jamais rallongée au redémarrage ; valeur expirée restaurée = périmée ; heure future = périmée | `ManualVehicleDataProvider.restore`, `VoltSetup.saveManual` | `DrivingAndRestoreTest.restartNeverLengthensATypedLevel` |
| P1 API commune d'instantané | `VehicleTelemetry` complété : état de liaison, source, origine, confiance, niveau, horodatage, âge, profil de consommation, autonomie et arrivée tirés d'une lecture et d'un seul modèle de véhicule ; l'UI du labo l'utilise | `VehicleTelemetry.kt`, `VoltVehicle.snapshot`, `VoltBatteryUi.provenanceLines` | `snapshotDerivesEverythingFromOneReading` |
| P2 BLE : réponses tardives, fragments, resynchronisation | `ObdTransport.drain` après délai ou `STOPPED` (BLE, SPP, simulateur) ; réponse acceptée seulement si en-tête et identifiant correspondent ; scénario simulé `LATE` (boîtier désynchronisé) | `BleObdTransport.drain`, `BluetoothSppTransport.drain`, `SimulatedElm327.late` | `lateAnswersAreDrainedAndNeverDecodedAsAnotherRequest` (avec et sans resynchronisation) |
| P2 Roulage sans navigation | `DrivingDetector` sur la vitesse GPS (3 points > 15 km/h, arrêt après 3 min immobile, feux et bouchons tolérés) ; ne voit que ce que voit la localisation du téléphone | `ev/.../DrivingDetector.kt`, `VoltSetup.installLifecycle` | `drivingNeedsSeveralFastFixesAndSurvivesTrafficLights`, `clockGoingBackEndsDriving` |
| Estimation énergétique continue | Non faite ; prévue comme `ESTIMATED`, jamais comme mesure | `TELEMETRY.md` « À faire » | — |

Le SoC OBD2 reste hors navigation tant que Guillaume ne l'a pas validé sur sa voiture ; la liste blanche lecture seule est inchangée.

### Finalisation (demande du 16/12, 10 h)

| Point demandé | État | Où | Test |
|---|---|---|---|
| Estimation continue, même sans navigation | Fait : `SocEstimator`, dernier niveau fiable moins l'énergie de la distance GPS (vitesse × temps, modèle de consommation) ; troisième source du hub | `ev/.../SocEstimator.kt`, `VoltSetup` (écouteur de localisation, temps monotone) | `SocEstimatorTest` (5) |
| Recalage dès qu'une mesure OBD2 valide arrive | Fait : chaque valeur fiable publiée par le hub ré-ancre l'estimation ; la mesure fraîche reprend la main | `VoltSetup.start` (écouteur du hub) | `aNewMeasureRecalibratesAtOnce`, `hubFallsBackToTheEstimateThenBackToTheMeasure` |
| Reconnexion après coupure Bluetooth | Fait (passes précédentes) : backoff 2-60 s, réveil au retour du Bluetooth, perte GATT détectée tout de suite | `ObdVehicleDataProvider.loop`, `VoltSetup` (récepteur), `BleObdTransport` | `linkLossThrowsAndReconnects` ; sur téléphone : essai A1 |
| Mesuré / estimé / manuel / dernière mesure connue | Fait : statuts `LIVE_MEASURED`, `ESTIMATED`, `MANUAL`, `STALE` ; étiquettes « ≈ », « ✎ », « SIM », « ? » ; `DataTrust` | `VoltVehicle`, `VehicleTelemetry`, `VoltBatteryUi` | `TelemetryContractTest`, `SocEstimatorTest` |
| Dégradation progressive de la confiance | Fait : `uncertaintyPoints` (énergie, temps sans GPS, temps garé) et `confidence` HIGH/MEDIUM/LOW/NONE ; au-delà de 8 points, `STALE` | `SocEstimator`, `VehicleTelemetry.confidence` | `confidenceFallsWithoutGpsUntilTheEstimateIsStale`, `parkedWithGpsDriftsSlowly` |
| Changement de véhicule, profils constructeurs | Profils e-CMP et Hyundai séparés, aucun d'office ; changement de véhicule = saisie et estimation effacées ; validation par empreinte de profil | `VoltSetup.saveProfile`, `ObdApproval` | `hubDropsReadingWhenSourcesHaveNone`, `fingerprintTracksWhatTheApprovalWasGivenFor` |
| Réponses invalides, incohérentes, retardées, incomplètes | En-tête + identifiant vérifiés, bornes physiques, multi-trames incomplètes rejetées, resynchronisation, **saut de SoC > 5 points retenu jusqu'à confirmation** | `ObdVehicleDataProvider.consistent`, `Elm327.parsePayload` | `aSuddenJumpIsHeldUntilASecondReadConfirmsIt`, `lateAnswers…`, `flakyAnswers…` |
| Lecture seule | Inchangé : liste blanche services 01/09/22 + AT listées | `Elm327.isAllowed` | `Elm327Test`, `onlyReadCommandsReachTheAdapter` |
| Arrêt intelligent des interrogations | Remplacé le 16/12 à 10 h 26 par un arrêt complet (section suivante) | — | — |
| Consommation en arrière-plan | Vérifiée par lecture du code seulement : pas de service ni de wakelock propres à l'OBD2 ; fil arrêté en arrière-plan hors navigation ; la localisation ne tourne que si l'app ou la navigation la demandent. **Non mesurée sur téléphone** | `VoltSetup.installLifecycle` | essai B7 (Réglages Android > Batterie) |
| Journal exportable depuis le laboratoire | Fait (journal anonymisé + CSV horodatés) | `ObdLabActivity` | `ObdLogTest`, `csvRowsAreWellFormed` |
| Tous les chantiers lisent l'instantané commun | Branche d'intégration : écran Véhicule, navigation, préparation d'itinéraire, Android Auto (`VoltCarUi`, `CarTripText`), alertes (`DrivingAlertCenter`) lisent `snapshot`. PR #9 convertit `VoltNavBattery`, `VoltRouteCharging`, `VoltCarUi` et ajoute `shortLabelOf` (même signature que l'intégration). PR #10 lit `provider.lastBattery` sur main et passera à `snapshot` après fusion (prévu par son fil) | `git grep` sur toutes les branches, 16/12 | — |
| Protocole e-208 et Kona | Fait | [`OBD2_TEST_PROTOCOL.md`](../OBD2_TEST_PROTOCOL.md), [`OBD2_FIRST_TEST.md`](../OBD2_FIRST_TEST.md) | — |

### Vérifications de sécurité avant intégration (demande du 16/12, 10 h 26)

| Point | Constat sur `7759f752` | Fait | Où | Test |
|---|---|---|---|---|
| Lecture seule stricte | Conforme : toute commande passe par `Elm327.requireAllowed` (services 01/09/22, AT listées, rien d'autre) juste avant l'envoi ; aucune saisie libre de commande dans le labo | Inchangé | `Elm327.isAllowed`, `ObdVehicleDataProvider.send` | `Elm327Test`, `onlyReadCommandsReachTheAdapter` |
| Arrêt complet voiture arrêtée ou endormie | **Insuffisant** : sondes espacées sans fin (30 s → 2 min → 10 min) | Voiture muette : 3 sondes en 60 s, puis liaison fermée et **plus aucune trame** (`dormancy`). Reprise seulement au départ d'une navigation, quand le GPS voit rouler, ou sur « Lire maintenant » ; nouvel arrêt après 60 s si toujours muette. App en arrière-plan sans navigation : source arrêtée (inchangé) | `ObdVehicleDataProvider.suspend/wake/active`, `VoltSetup.updateDriving` | `aSleepingCarIsNoLongerQueriedAtAllAfterTheGracePeriod` (0 commande pendant 2 h), `aWakeWithTheCarStillAsleepStopsAgainAfterOneGracePeriod` |
| Déconnexions et reconnexions Bluetooth | Conforme (backoff 2-60 s, sessions GATT isolées, permission révoquée = perte de liaison) ; mais retentatives sans fin boîtier absent | En navigation ou en roulant : retentatives sans limite. Sinon arrêt après 5 échecs, reprise au retour du Bluetooth, à la navigation ou en roulant | `onLinkLost`, récepteur Bluetooth de `VoltSetup` | `aMissingAdapterIsRetriedWhileDrivingButNotForeverWhenParked`, `linkLossThrowsAndReconnects` |
| Mesuré / estimé / manuel | Conforme : `DataTrust`, `TelemetryStatus`, étiquettes « ≈ », « ✎ », « SIM », « ? » | Inchangé | `VehicleTelemetry`, `VoltBatteryUi` | `TelemetryContractTest` |
| Unités, plages, fraîcheur | Conforme : unité par signal, bornes physiques par signal (SoC 0-100 %, tension e-208 150-450 V, courant ±600 A, températures -40/80 °C, énergie 0-60 kWh, SoH 50-105 %), valeur hors bornes journalisée et jamais publiée ; SoC du cycle en cours (< 90 s), source périmée après 2 min, horloge future = périmée, saut > 5 points retenu | Inchangé | `ObdSignalDef.plausible`, `BatteryState.isStale` | `ObdProfilesTest`, `TelemetryContractTest` |
| Aucun profil présenté comme compatible | Noms neutres, mais rien ne le disait dans la liste | Chaque profil sans SoC `VEHICLE_VALIDATED` s'affiche « (expérimental, non validé sur véhicule) » ; aucun profil choisi d'office | `ObdLabActivity.profileLabel` | lecture du code |
| Mode diagnostic exportable | Journal en mémoire limité à 2000 lignes, temps relatifs : perdait le début d'un long trajet | Journal de diagnostic complet sur le téléphone (allumé par défaut dans l'alpha, interrupteur dans le labo) : heure UTC + epoch, commande (dont `ATSH`, donc l'en-tête et le PID), réponse brute, décodage ou erreur, événements ; anonymisé ; 14 jours / 50 Mo ; export en un bouton | `ObdLog.sink/line`, `ObdDiagnosticJournal` | `sinkReceivesEveryEntryAsAnAbsoluteAnonymisedLine` |
| Désactivation intégrale de l'OBD2 | Possible seulement en oubliant le boîtier | Interrupteur « Utiliser l'OBD2 » : éteint, ni boîtier ni simulateur ouvert ; la navigation tourne sur la saisie et l'estimation, ou sans batterie | `VoltSetup.isObdEnabled`, `createObdProvider` | lecture du code ; essai A5 |

**Profil e-208 2020** (premier essai) : 6 identifiants UDS 0x22 sur 6B4/694 (SoC D410 `CROSS_CHECKED`, 3 sources ; les 5 autres `SINGLE_SOURCE`), contrôle de flux `ATFCSH6B4`/`ATFCSD300000`/`ATFCSM1` (à confirmer sur le Vgate : un `?` en réponse est prévu dans la procédure), voiture en READY obligatoire. Aucun n'est `VEHICLE_VALIDATED`. Procédure mise à jour : étapes 10-11 (arrêt complet puis « Lire maintenant »), export du journal complet.

**Kona 48 kWh** : profil prêt, tout `ASSUMED` ; phase C du protocole complétée (bornes du profil plutôt qu'une plage supposée, conduite à tenir si le port ne répond pas : rien forcer, aucune session diagnostique).

**Conséquence assumée** : à l'arrêt, voiture remise en READY sans navigation ni déplacement, l'OBD2 ne relit pas tout seul ; il faut « Lire maintenant » ou démarrer une navigation.

### Points qui dépendent d'autres fils

- **UI (PR #8)** : l'écran Véhicule (`VoltVehicleFragment`) lit `provider?.lastBattery` et ne distingue que `SIMULATED` ; il doit afficher `VoltBatteryUi.provenanceLines` et proposer `VoltBatteryUi.askManualLevel`. Le labo est déjà ouvert depuis `VoltObdFragment` sur la branche d'intégration ; garder la carte « Choisir votre véhicule » du labo comme seul choix de profil.
- **Android Auto (PR #7)** : `VoltCarTrip.createTripText` doit lire `VoltVehicle.snapshot(...)` une seule fois (`arrival`, `origin`, `trust`, `status`) au lieu de `arrivalEstimate` puis `freshBattery` ; garder « SIM », « ✎ », « ? » dans toutes les variantes courtes ; `VoltCarDataProbe` → source `CAR_HOST` plus tard.
- **Notifications, voix** : alerter seulement sur `freshBattery` ; une perte OBD2 n'alerte que si elle fait perdre la dernière source utilisable pendant un trajet.
- **Intégration** : `android/app/build.gradle` doit autoriser `BLUETOOTH_SCAN` (neverForLocation) et `BLUETOOTH_ADMIN` (maxSdk 30) dans la liste des permissions (commit `4b6a788e`). Fichiers en conflit probable : `VoltSetup.kt`, `VoltVehicleActivity.kt`, `AndroidManifest.xml`, `volt_obd_strings.xml`, docs `ARCHITECTURE`/`DECISIONS`/`ROADMAP`.

### Anomalies et risques restants

- Rien n'a été essayé sur le Vgate ni sur la voiture : UUID GATT (une seule source), prise en charge de `ATFCSM1`, signe du courant, PID e-208 51 kWh et Kona SX2 supposés.
- Les utilisateurs qui avaient un boîtier configuré sans profil (alpha.1) doivent choisir le profil dans le labo avant toute lecture.
- La validation par le conducteur repose sur une comparaison à un seul niveau de batterie ; `VEHICLE_VALIDATED` en demande trois.
- Budget de la saisie manuelle fondé sur le temps et une vitesse type, pas sur l'énergie réellement consommée ; sans localisation active (app fermée, pas de navigation), le roulage n'est pas détecté et la saisie garde ses 30 min.
- La validation suit le boîtier, pas la voiture : brancher le même boîtier sur une autre voiture du même profil garderait la validation. Le labo l'affiche ; VoltNav ne lit pas le VIN.
- `ATZ` reste autorisé (réinitialisation du boîtier, pas de la voiture), non utilisé.
- OBDb (CC BY-SA) demande à être prévenu avant une diffusion publique.

### Prochaines étapes

1. Essai à l'arrêt du 17/12 (procédure), puis niveaux de confiance mis à jour d'après les relevés seulement.
2. Source `CAR_HOST` depuis la PR #7, diagnostic seulement.
3. Décompte énergétique de la saisie manuelle ; puissance de recharge dédiée après validation du signe du courant.
