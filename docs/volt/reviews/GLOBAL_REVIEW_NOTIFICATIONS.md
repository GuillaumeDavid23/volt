# Revue — Notifications et alertes de conduite (contre-expertise §6)

**Branche** `claude/project-thread-r8zzzo` · **PR** voir la PR ouverte depuis cette branche (la PR #4, notification de navigation, est fusionnée dans `main` : `de4afbad`) · **Version auditée** `749cc4ec` (code ; le commit qui ajoute ce fichier ne contient que de la documentation) · base `main` `3dff4b98` · ne pas fusionner sans accord de Guillaume.

Rapport détaillé : [`docs/volt/NOTIFICATIONS.md`](../NOTIFICATIONS.md) (§1-5 notification de navigation, §6 alertes de conduite).

### État par niveau de preuve

| Élément | Implémenté | Compilé | Testé auto | Simulé | Téléphone | Android Auto | Véhicule |
|---|---|---|---|---|---|---|---|
| Notification de navigation (icône VoltNav, manœuvre + distance + rue, arrivée/durée/distance, actions voix/ouvrir/arrêter, limitation des rafraîchissements) — PR #4 | oui | oui (CI de la PR #4 et de `main`) | 13 tests JVM `NavigationNotificationTest` | — | non | non | non |
| Live Update Android 16 (`ProgressStyle`, puce, Now Bar Samsung) | oui | oui | non (API système) | — | non | — | — |
| Moteur d'alertes `DrivingAlertEngine` (priorités, hystérésis, écart de 60 s, réarmement, horloge monotone, lecture datée dans le futur) | oui | oui | 13 tests JVM `DrivingAlertEngineTest` | — | non | — | non |
| Politique des données (`EvNotificationPolicy` : simulé masqué en production, périmé masqué, sortie de modèle « estimée ») | oui | oui | tests `NavigationNotificationTest` + `DrivingAlertEngineTest` | — | non | — | non |
| Livraison : notification unique (2 canaux), voix (hors 500 m d'une manœuvre), `DrivingAlertBoard` | oui | oui (local) | non (code Android) | — | non | non | non |
| Réglages `VoltAlertsActivity` (tout éteint par défaut, lien depuis les réglages de notification Android) | oui | oui (local) | non | — | non | — | — |
| Affichage des alertes dans Android Auto | **non** (tableau prêt, affichage = PR #7) | — | — | — | — | non | non |

« Compilé (local) » : `./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck :app:compileGoogleDebugKotlin :app:compileGoogleDebugJavaWithJavac` vert sur `749cc4ec` (cloud, sans NDK). Même résultat (`compileGoogleDebugKotlin`, `libs:ev:testDebugUnitTest`) après fusion locale dans la branche d'intégration `claude/project-thread-cy78aw` (`6629e892`), sans conflit Git. L'APK est compilé par la CI. Une CI verte ne vaut pas validation sur téléphone ou en voiture.

### Corrections demandées (contre-expertise §6) et faites

| Demande | Fait | Où | Test |
|---|---|---|---|
| Recenser les notifications | Audit (navigation, téléchargement, trace, Android Auto, montre) | `NOTIFICATIONS.md` §1 | — |
| Batterie faible | Faible ≤ 15 % (réserve du planificateur), critique ≤ 7 %, hystérésis 3 points | `libs/ev/.../alerts/DrivingAlerts.kt` | `lowBatteryAlertsOnceThenRearmsAfterCharging`, `criticalBypassesTheGapAndSuppressesLow` |
| Recharge nécessaire | Arrivée estimée < 0 % sans arrêt ⚡ prévu ; libellée « estimée » | idem | `chargeNeededIsEstimatedAndSilentWhenAStopIsPlanned`, `chargeNeededRearmsOnlyAfterStayingCleared` |
| Prochain arrêt de recharge | Étape ⚡ à < 2 km (vol d'oiseau), une fois par borne | idem + `app/.../alerts/DrivingAlertCenter.kt` | `chargerAheadOncePerStationAndNotTooSoonAfterAnotherAlert` |
| Déconnexion OBD2 qui impacte le trajet | Seulement si arrêt ⚡ prévu ou arrivée basse/insuffisante | idem | `telemetryLossOnlyMattersWhenTheTripDependsOnIt` |
| Arrivée à destination | < 50 m ; batterie seulement si montrable | idem | `arrivalCarriesTheBatteryOnlyWhenShowable` |
| Centraliser avec la voix et Android Auto | Un moteur, une livraison : notification + `TtsPlayer.speak` + `DrivingAlertBoard` (lisible par `libs/car`) | `DrivingAlertCenter.kt`, `DrivingAlertBoard` | `boardExpiresOldAlerts` |
| Priorités, anti-répétition | 3 niveaux ; une alerte par évaluation ; 60 s entre alertes non critiques ; réarmement conditionnel | `DrivingAlertEngine` | tests ci-dessus |
| Préférences utilisateur | Interrupteur général + 5 types + voix ; tout éteint par défaut | `DrivingAlertPrefs.kt`, `res/xml/volt_prefs_alerts.xml` | `disabledByDefault`, `preferencesFilterKinds` |
| Mesuré vs estimé | Étiquette sur chaque chiffre ; simulé jamais en production ; périmé ou daté dans le futur jamais | `EvNotificationPolicy`, `DrivingAlertText.kt` | `simulatedDataNeverAlertsInProduction`, `staleOrFutureReadingsNeverAlert` |
| Pas d'intrusion pendant la conduite | Infos silencieuses ; bandeau seulement en critique ; une seule notification remplacée ; voix éteinte par défaut, jamais près d'une manœuvre ; aucune notification d'alerte en surimpression dans Android Auto | `DrivingAlertNotifier.kt`, `DrivingAlertCenter.kt` | lecture du code ; à vérifier sur téléphone |

### Points qui dépendent d'autres fils

- **OBD2 / télémétrie (PR #9)** : aucune dépendance de code ; le moteur lit `VoltVehicle.provider.lastBattery` et `BatteryState.isStale`, qui appliquent la durée de chaque source après fusion de #9 (saisie manuelle 30 min). Une saisie manuelle est libellée « estimée » par la politique modifiée dans #9. La question de §5 sur `TelemetrySource.UNKNOWN` reste à #9 : les alertes suivent ce que `VoltVehicle` accepte.
- **Voix (PR #6)** : les alertes appellent `TtsPlayer.INSTANCE.speak`, donc passent par le délégué de #6 sans changement. Rien n'est dit si la voix est coupée dans l'app.
- **Android Auto (PR #7)** : afficher `DrivingAlertBoard.current(SystemClock.elapsedRealtime())` dans le template (texte d'arrivée ou `Alert`) pour que voiture et téléphone disent la même chose ; remplacer la distance à vol d'oiseau par `RouteCorridor.kmAhead` après fusion.
- **Interface 2.0 (PR #8) / intégration** : ajouter l'entrée `volt_nav_alerts` (catégorie voix ou navigation du hub) et `"volt_nav_alerts" to Intent(context, VoltAlertsActivity::class.java)` dans `VoltSettings.bind`. L'écran utilise les préférences standard, à habiller avec les styles `Volt.*` si souhaité.
- Fichiers partagés touchés : `AndroidManifest.xml` (une activité ajoutée), `VoltNavigationNotification.kt` (deux appels), docs `ARCHITECTURE.md`, `ROADMAP.md`, `NOTIFICATIONS.md`. Aucun fichier upstream Java modifié par ce lot.

### Anomalies et risques restants

- `TtsPlayer.speak` interrompt la phrase en cours ; la garde des 500 m limite le risque sans l'annuler.
- L'arrivée peut ne pas être signalée si le moteur termine l'itinéraire avant une mise à jour à moins de 50 m.
- La notification « Destination atteinte » peut rester jusqu'à 2 min après la fin.
- Canal « important » à importance haute : son par défaut du téléphone ; le conducteur peut le régler dans Android. À juger sur la route.
- Aucun essai sur téléphone, Android Auto ou véhicule.

### Prochaines étapes

1. Brancher l'entrée de réglage dans le hub (intégration) et l'affichage Android Auto (#7).
2. Essais téléphone `NOTIFICATIONS.md` §5 et §6 (validations physiques), batterie simulée puis saisie manuelle, puis OBD2 après le premier essai à l'arrêt du Vgate.
3. Distance sur la route vers la borne, points ⚡ sur la barre de progression du Live Update.
