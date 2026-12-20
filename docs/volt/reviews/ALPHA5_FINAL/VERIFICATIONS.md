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
