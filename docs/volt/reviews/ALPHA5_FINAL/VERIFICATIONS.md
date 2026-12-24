# Vérifications fonctionnelles demandées (section 2 du 20/12 21h55)

Relecture du code et des tests, nuit du 20/12. Aucun essai sur téléphone ni en voiture cette nuit : chaque ligne dit
jusqu'où va la preuve. « Tests » = tests JVM/Robolectric verts sur la tête de branche (voir [TESTS.md](TESTS.md)).

| Point | Comportement dans le code | Preuve | Reste à prouver |
|---|---|---|---|
| Reconnexion automatique OBD2 | Reprise à chaque démarrage de la voiture, essais à 2, 5, 10, 20 puis 30 s, coupure d'une tentative bloquée par chien de garde, jamais deux connexions au même adaptateur, lien perdu signalé puis rouvert, permission et Bluetooth éteint distingués | `ObdLinkLifecycleTest` (13 tests, dont 20 cycles de contact sans fuite) ; essai Vgate 17/12 avant la reconnexion | Essai S26 des 9 étapes de `OBD2_RECONNECT_TEST_S26.md` ; cause du désappairage forcé (audit H1-H5) non tranchée |
| Reprise de trajet | Trajet, étapes et plan rendus après un arrêt d'Android (TripKeeper), plusieurs fois de suite | `TripResumeTest`, `TripResumeLifecycleTest` (12), `VoltTripResumeGlueTest` (5) ; émulateur Alpha 4.5 (3 arrêts successifs OK) | S26 après une vraie mise en veille longue |
| Confirmation avant arrêt du guidage, téléphone | Arrêter propose Continuer / Arrêter et garder la destination / Terminer, comme Retour (7f238cd4) | Tests du volet de guidage ; compilé | Visuel à l'émulateur |
| Confirmation avant arrêt, Android Auto | Arrêter propose Continuer / Terminer (1f10c620) ; l'arrêt demandé par l'hôte AA lui-même est inchangé | Tests `libs/car` ; compilé | DHU ou voiture. **Écart connu** : « garder la destination » n'existe que sur le téléphone |
| Destination conservée | « Arrêter et garder la destination » garde la destination et les étapes, sans guidage | Tests du choix d'arrêt | Visuel |
| Temps de recharge et heure d'arrivée | Le téléphone et Android Auto lisent le même résumé `VoltNavTrip.summary` → `NavTripSummary.compute` (temps restant routeur + recharges à venir + recharge en cours) | `ChargeEtaTest`, `ArrivalEstimateTest`, `CarTripTextTest`, `CarTripTextFromTelemetryTest` | Comparaison côte à côte téléphone / AA en roulant |
| Cohérence téléphone / Android Auto | Même source par construction (`AndroidAutoSession` branche `VoltCarTripSource` sur `VoltNavTrip.summary`) ; chaque chiffre de batterie marqué « ≈ » et rattaché à la source du niveau | Tests ci-dessus | Essai en voiture |
| Niveau batterie daté | Le niveau affiché dit l'heure de sa lecture (60624f87, bug « Ancien ») | Tests | S26 |

## Écart trouvé et non corrigé

- Android Auto n'offre pas « Arrêter et garder la destination ». L'écran d'erreur des modèles Android Auto
  n'accepte que deux boutons ; un troisième demanderait un autre modèle d'écran. Reporté, noté dans
  [PROBLEMES_CONNUS.md](PROBLEMES_CONNUS.md).

## Cycle de vie Android Auto (contre-expertise du 21/12)

Relu dans le code (`CarAppSessionBase`, `PlaceScreen`, `NavigationScreen`). Les tests de `libs/car` passent dans le cloud : 39 tests, 0 échec (Robolectric, `./gradlew :libs:car:testDebugUnitTest`). **Rien n'a été essayé sur DHU ni en voiture.**

| Cas | Ce que fait le code | Test automatique | À regarder sur DHU ou en voiture |
|---|---|---|---|
| Connexion pendant le chargement des cartes | Les intentions reçues sont mises en file, puis rejouées dans l'ordre une fois les cartes prêtes | `newIntentsWaitForReadinessAndKeepTheirDeliveryOrder`, `stoppedSessionWaitsUntilRestartedBeforeDeliveringItsIntents` | Démarrage à froid avec le téléphone verrouillé |
| Déconnexion USB puis reconnexion en plein guidage | La nouvelle session restaure le trajet (`onRestoreRoute`) : `PlaceScreen` voit un guidage voiture en cours et pousse aussitôt `NavigationScreen` (`showNavigation(true)`). Le guidage reprend, sans nouveau calcul | `stoppedSessionRestoresTheRouteOnlyAfterRestart` (restauration). Le passage de `PlaceScreen` à `NavigationScreen` n'a **pas** de test | Débrancher et rebrancher en roulant : le guidage doit revenir seul, sans « Démarrer » |
| Le téléphone reprend l'écran (bascule d'affichage) | Pas de restauration tant que le téléphone a l'écran ; la fiche de lieu en attente est abandonnée | `displayHandoffWhileMapsLoadStillDeliversQueuedIntents`, `routeIsNotRestoredAfterThePhoneTookTheDisplay`, `pendingPlaceIsNotShownAfterThePhoneTookTheDisplay` | Bascule aller-retour pendant un guidage |
| Changement de destination depuis le téléphone | Il passe par la bascule d'affichage : le téléphone reprend l'écran et planifie. Au retour sur la voiture, `onRestoreRoute` voit le nouveau trajet (guidage ou préparation) et affiche le bon écran. Un guidage annulé ferme `NavigationScreen` (`onNavigationCancelled`) | Couvert par les tests de bascule. Le cas complet (nouvelle destination puis retour à la voiture) n'a pas de test de bout en bout | **Cas prioritaire de l'essai** : changer de destination sur le téléphone en plein guidage AA |
| Arrêt du guidage depuis la voiture | Confirmation Continuer / Terminer (`1f10c620`). L'arrêt demandé par l'hôte AA lui-même est inchangé | `VoltNavigationStopTest` | Les deux boutons, plus l'arrêt par l'hôte |
| Arrêt du guidage depuis le téléphone | `onNavigationCancelled` ferme l'écran de guidage. Les positions arrivées après la reprise par le téléphone sont ignorées (`updateTrip`) | `queuedCarCallbacksLeaveThePhoneTrackAlone`, `destroyedCarScreenLeavesPhoneResultsAndNavigationServiceAlone` | Arrêter sur le téléphone, regarder l'écran AA |
| Trace du téléphone (piste suivie) | Reste au téléphone : seuls les écrans de trajet sont retirés de la voiture | `phoneTrackSessionDismissesOnlyRouteScreens`, `placeDuringAPhoneTrackSessionIsOnlyDeselected` | — |
| Défilement et zoom de la carte AA | `onScroll` / `onScale` vont au moteur de carte. Une carte dézoomée glissée au-delà d'un pôle arrêtait l'APK Debug ; c'est corrigé par `d1d358df` ([CRASH_NATIF_CAMERA.md](../CRASH_NATIF_CAMERA.md) §4 bis) | Banc caméra aléatoire, 800 000 commandes | Faire glisser la carte AA très dézoomée vers le nord |

Accès concurrents : les rappels du routeur et de la position arrivent sur le fil principal, et chaque écran vérifie son état (suivi de piste, écran détruit) avant d'agir. Aucun verrou supplémentaire n'est nécessaire. Le seul cas de concurrence réel déjà vu, le rappel d'un écran détruit, est couvert par `destroyedCarScreen…` et `rejectedCarScreenDoesNotEndNavigationLifecycle`.
