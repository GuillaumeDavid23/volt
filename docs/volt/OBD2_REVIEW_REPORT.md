# Rapport de contre-expertise : OBD2 et données du véhicule en direct

Branche `claude/project-thread-4wz4z6`, rédigé le 16/12/2026 pour une relecture indépendante (ChatGPT) avant le premier essai du 17/12 avec un Vgate iCar Pro BLE 4.0.

## 1. Résumé

VoltNav peut maintenant se connecter à un boîtier ELM327 en Bluetooth Low Energy (en plus du Bluetooth classique), choisir un profil de véhicule, lire la batterie en lecture seule et montrer dans un **Laboratoire OBD2** les réponses brutes, les valeurs décodées, leur niveau de confiance et un journal exportable anonymisé. Un simulateur complet (faux boîtier et fausse voiture) fait tourner toute la chaîne sans matériel. Depuis la 2e passe (préparation de l'APK unifié du 17/12), **aucune mesure OBD2 ne va à la navigation sans validation explicite** : il faut que le conducteur compare le SoC lu au tableau de bord et l'approuve dans le laboratoire (ou qu'un futur commit le marque `VEHICLE_VALIDATED` d'après les relevés). En attendant, la navigation garde ses estimations ou une saisie manuelle du niveau, valable 30 min. Chaque lecture est enregistrée horodatée dans un CSV exportable pour l'analyse après essai.

## 2. Statut, sans ambiguïté

| Élément | Implémenté | Testé (JVM) | Simulé | Vérifié par des documents | Validé sur une voiture |
|---|---|---|---|---|---|
| Garde-fou lecture seule | Oui | Oui (toutes les commandes de tous les profils, cycles complets enregistrés) | — | — | Non |
| File de requêtes, fréquences, délais, réponses invalides, veille, reconnexion | Oui | Oui | Oui (4 scénarios) | — | Non |
| Transport BLE (`BleObdTransport`) | Oui | Non (API Android) ; choix du canal GATT testé | Non | UUID du Vgate relevés sur Stack Overflow | **Non, jamais essayé** |
| Transport SPP (`BluetoothSppTransport`) | Oui (existant, purge ajoutée) | Non | Non | — | Non |
| Recherche BLE et permissions Android 12+ / ≤ 11 | Oui | Non | — | Documentation Android | Non |
| Profil e-208 2019-2023 : SoC | Oui | Oui (formules, échantillon GoingElectric) | Oui | Recoupé (3 sources) | Non |
| Profil e-208 : tension, courant, temp., énergie, SoH | Oui | Oui | Oui | 1 source | Non |
| Profil e-208 51 kWh 2023+ | Oui | Oui | Oui | **Aucune source** (supposé) | Non |
| Profil Kona 1re gén. | Oui | Oui (positions d'octets) | Oui (multi-trames) | Recoupé (3 sources) | Non |
| Profil Kona 2e gén. 48 kWh | Oui | Oui | Oui | **Aucune source pour la génération** (supposé) | Non |
| Laboratoire OBD2 | Oui | Non (UI) | Oui | — | Non |
| Journal anonymisé et export | Oui | Oui (anonymisation) | Oui | — | Non |
| Repli sur les estimations (donnée périmée > 2 min) | Oui (existant + `telemetryStatus`) | Oui | Oui | — | Non |
| Approbation du SoC par le conducteur (par profil, révocable) | Oui | Oui (rien avant approbation) | Oui | — | Non |
| Saisie manuelle du niveau (repli, périmée après 30 min) | Oui | Oui | — | — | Non |
| Provenance, âge et validité affichés (Véhicule, laboratoire) | Oui | Partiel (`telemetryStatus`) | Oui | — | Non |
| Relevés horodatés CSV (un fichier par jour, 30 jours) | Oui | Oui (format) | Oui | — | Non |
| Reconnexion au retour du Bluetooth, détection de déconnexion GATT immédiate | Oui | Non (API Android) | — | — | Non |
| Pause en arrière-plan sans navigation | Oui | Non | — | — | Non |
| Combinateur multi-sources (OBD2, Android Auto, manuel, simulateur) | Oui, branché pour OBD2 + manuel ; Android Auto non branché | Oui | — | — | Non |
| Android Auto | Inchangé : lit `VoltVehicle` comme avant | — | — | — | Non |

## 3. Choix et justifications

1. **Profils indépendants du boîtier.** `ObdVehicleProfile` décrit requêtes et formules ; `ObdTransport` transporte du texte ELM327. Ajouter une voiture ne touche pas au Bluetooth, ajouter un boîtier ne touche pas aux voitures.
2. **Niveaux de confiance codés dans les profils.** Quatre niveaux (`VEHICLE_VALIDATED`, `CROSS_CHECKED`, `SINGLE_SOURCE`, `ASSUMED`). `CROSS_CHECKED` n'est qu'une vérification documentaire : il ne suffit plus pour la navigation (voir point 16). Aucun n'est `VEHICLE_VALIDATED` et un test l'empêche tant qu'un essai réel n'est pas documenté.
3. **Rétrogradation de la tension e-208.** Le document du 15/12 la classait recoupée ; ses deux sources (profils WiCAN e-208 et Mokka-e) ont la même origine. Elle passe en `SINGLE_SOURCE`.
4. **Générations sans source = supposées.** La e-208 51 kWh et la Kona SX2 reçoivent les mêmes requêtes que leur aînée, mais marquées `ASSUMED`. Le laboratoire les affiche pour l'essai ; l'approbation reste possible mais le dialogue prévient que le décodage est supposé. Plutôt que d'inventer, le premier essai sur la voiture tranche.
5. **SoC de la Kona = SoC affiché (`0105`, octet 31)** et non le SoC BMS (`0101`, octet 4), pour coller à ce que voit le conducteur. Les deux sont lus.
6. **BLE par découverte + sonde `ATI`.** Les UUID connus sont essayés d'abord, puis tout service non standard ; le premier canal qui répond à `ATI` est gardé. Une erreur de disposition coûte quelques secondes et laisse une trace (`GATT: …`) suffisante pour corriger.
7. **Une seule requête en vol, un seul fil.** Un ELM327 ne sait pas entrelacer. Les écritures GATT attendent leur accusé pour ne jamais avoir deux opérations GATT simultanées (limite Android).
8. **Purge avant envoi.** Après un délai dépassé, la réponse tardive pourrait être lue comme la suivante : les deux transports vident l'entrée avant d'écrire.
9. **Veille.** Toutes les réponses `NO DATA` ou erreur de bus → `VEHICLE_ASLEEP`, une sonde (première requête seulement) toutes les 30 s pendant 60 s, puis arrêt complet (liaison fermée, plus rien d'envoyé) jusqu'à une navigation, la conduite détectée au GPS ou « Lire maintenant » ; au réveil, tout est relu immédiatement. La dernière mesure reste avec son âge et devient « périmée » après 2 min : « ? » à l'écran, estimations dépendantes masquées.
10. **Échecs.** Délai, `STOPPED`, `?`, réponse négative, valeur hors bornes physiques : journalisés et comptés, jamais publiés. Cinq échecs d'affilée rouvrent la liaison ; une perte de liaison relance avec un délai de 2 à 60 s.
11. **Courant jamais transmis.** Le signe n'est garanti par aucune source pour l'e-208 ni la Kona.
12. **Cycle de vie.** La source s'arrête quand l'app passe en arrière-plan sans navigation (`ProcessLifecycleOwner`) et reprend au premier plan ou au départ d'une navigation. Pas de service dédié : la navigation a déjà son service au premier plan.
13. **Journal en mémoire.** 2 000 lignes, rien n'est écrit sur disque sauf à l'export demandé. L'export masque adresses Bluetooth et motifs de VIN ; VoltNav ne demande jamais le VIN.
14. **Multi-sources.** `TelemetrySource` (OBD2, CAR_HOST, MANUAL, SIMULATOR) est ajouté à `BatteryState`. `PriorityVehicleDataProvider` prend la première source fraîche autorisée, sinon la plus récente (affichée périmée) ; `CAR_HOST` (données Android Auto, PR #7) n'est jamais transmis aux calculs, comme demandé. Dans l'app, la chaîne est [OBD2, manuel] ; Android Auto n'y est pas branché pour garder cette PR indépendante de la PR #7. Le combinateur ne publie qu'en cas de changement (pas de boucle avec les écrans qui l'écoutent) et se recalcule à chaque lecture (`refresh()`), pour qu'une source qui périme cède la place sans attendre un nouvel événement.
15. **Laboratoire séparé, une seule entrée.** La PR #8 refond les écrans Véhicule et Adaptateur OBD2. Pour ne pas créer d'écran concurrent ni de conflit, le laboratoire est une activité à part (`fr.hexoria.volt.app.obd.ObdLabActivity`) avec ses propres chaînes (`volt_obd_strings.xml`), et la seule modification d'un écran existant est un bouton « Laboratoire OBD2 » dans Véhicule électrique. Sur la branche d'intégration, ce déplacement est déjà fait (carte dans l'écran « Adaptateur OBD2 » de la PR #8) : cette PR ne le refait pas et reste indépendante.
16. **Validation explicite avant tout calcul (2e passe).** Demande de Guillaume : « ne branche pas les données expérimentales dans le calculateur principal sans validation explicite ». Une mesure OBD2 va à la navigation seulement si (a) son profil la marque `VEHICLE_VALIDATED` dans le code, ce qui suppose des relevés documentés, ou (b) le conducteur l'a approuvée dans le laboratoire pour ce profil, après avoir lu une valeur de moins de 30 s et l'avoir comparée au tableau de bord. L'approbation est datée, révocable, propre à chaque profil, et ne concerne que le SoC : les autres valeurs (tension, SoH…) restent hors calcul tant qu'elles ne sont pas `VEHICLE_VALIDATED`. Le simulateur passe toujours, étiqueté « SIM ».
17. **Saisie manuelle.** « Saisir le niveau » (écran Véhicule et laboratoire) crée une mesure `MANUAL`, affichée « ✎ », qui sert de repli quand l'OBD2 est absent, muet ou non approuvé. Elle est **périmée après 30 min** : au-delà, elle s'affiche avec « ? » et l'âge, et les estimations dépendantes sont masquées, comme une mesure OBD2 périmée. Une mesure OBD2 fraîche et autorisée reprend la main dès qu'elle arrive ; une mesure OBD2 périmée ne masque jamais une saisie manuelle fraîche.
18. **Provenance visible.** L'écran Véhicule et le laboratoire montrent, pour la batterie utilisée : la source (OBD2 mesuré, simulé, saisie manuelle), l'âge (« il y a 12 s »), l'état (en direct, en attente, périmé) et, si une mesure OBD2 existe mais n'est pas approuvée, la raison pour laquelle la navigation ne l'utilise pas.
19. **Relevés CSV.** Chaque lecture décodée et chaque événement de liaison (liaison établie, perdue, voiture en veille) sont ajoutés à `files/obd/voltnav-obd-AAAA-MM-JJ.csv` : `time_utc, epoch_ms, session, profile, kind, signal, value, unit, confidence, origin, request, feeds_navigation, detail`. Horodatage absolu (pour croiser avec le trajet), colonne `feeds_navigation` (la valeur a-t-elle servi au calcul ?), détail anonymisé. Export par le partage Android (plusieurs fichiers), effacement depuis le laboratoire, purge après 30 jours. Rien n'est envoyé nulle part sans action du conducteur.
20. **Robustesse de liaison.** Une déconnexion GATT réveille tout de suite la boucle (pas d'attente du délai de la requête) ; le retour du Bluetooth du téléphone relance la connexion ; une réponse négative isolée ne coupe pas la liaison, cinq échecs d'affilée la rouvrent ; le laboratoire affiche l'heure de la liaison, de la dernière réponse valide et le compteur de reconnexions.

## 4. Sécurité lecture seule

- Liste blanche : services `01`, `09`, `22` ; commandes `AT` limitées à une expression régulière (`Z`, `WS`, `E0`, `L0`, `S0`, `H0/H1`, `CAF1`, `SP6`, `AT1`, `DPN`, `RV`, `I`, `ST..`, `SH...`, `CRA...`, `FCSH...`, `FCSD..`, `FCSM1`).
- `requireAllowed` est appelé dans `ObdVehicleDataProvider.send`, seul chemin vers le transport. Les transports ne filtrent pas eux-mêmes : à garder en tête si un autre code appelait `exchange` directement (aucun aujourd'hui).
- Tests : refus de `04`, `10`, `11`, `14`, `27`, `2E`, `2F`, `31`, `3E`, `ATMA`, `ATBD`, `ATPP`, `ATCS` ; chaque commande d'initialisation et de requête de chaque profil est autorisée ; quatre profils rejoués trois cycles avec enregistrement de tout ce qui part.
- Point ouvert : `ATWS` réinitialise le boîtier (pas la voiture). `ATZ` reste autorisé (réinitialisation complète du boîtier), non utilisé.

## 5. Risques et limites connus

- **Rien n'a été essayé sur un vrai boîtier ni une vraie voiture.** Le code BLE n'est vérifié que par compilation et lint.
- Les UUID du Vgate viennent d'un seul témoignage ; le repli générique et la sonde `ATI` couvrent les variantes, sans garantie.
- `ATFCSM1` (contrôle de flux manuel) pourrait ne pas être pris en charge par le clone ; sans lui, les identifiants e-208 à une trame fonctionnent quand même, ce qui protège le SoC.
- Le suffixe « 1 » (`22D4101`) qui fait répondre l'ELM327 dès la première trame n'est pas utilisé pour les requêtes multi-trames de la Kona, par prudence.
- La pause en arrière-plan repose sur l'état « navigation en cours » ; si la navigation s'arrête depuis Android Auto alors que l'app est en arrière-plan, la pause intervient à ce moment (écouteur de navigation), ce qui est voulu.
- L'approbation repose sur la comparaison faite par le conducteur, à un seul niveau de batterie : elle ne remplace pas la validation à trois niveaux demandée par `OBD2.md` pour passer en `VEHICLE_VALIDATED`.
- La saisie manuelle n'est pas décrémentée pendant le trajet : elle sert de point de départ, puis périme après 30 min.
- Pas de recalcul des arrêts de recharge en cours de route : la télémétrie est prête, le recalcul reste à faire (limite déjà listée dans `DECISIONS.md`).
- Puissance de recharge et consommation instantanée : non implémentées comme valeurs dédiées.
- OBDb (CC BY-SA 4.0) demande d'être contacté avant la diffusion d'un produit utilisant ses données. Seuls des faits sont repris, mais un message à `obdb@clutch.engineering` avant une diffusion publique serait correct.

## 5 bis. Contre-expertise globale (section 5)

Traitée dans [`reviews/GLOBAL_REVIEW_PR9.md`](reviews/GLOBAL_REVIEW_PR9.md) : sessions GATT isolées, permission révoquée, profil jamais choisi d'office, instantanés et invalidation du hub, saisie manuelle raccourcie en roulant, horodatages dans le futur périmés, source `UNKNOWN` hors calculs. Contrat commun : [`TELEMETRY.md`](TELEMETRY.md).

## 6. Coexistence avec les autres chantiers (vérifiée par lecture des branches, pas en voiture)

- **PR #7 (Android Auto)** : ne touche ni `VoltVehicle`, ni `BatteryState`, ni `DataOrigin`. Les écrans AA lisent `VoltVehicle` comme avant ; ils verront la saisie manuelle et le SoC approuvé avec la même règle de fraîcheur. Les données batterie de la voiture lues par AA (`VoltCarDataProbe`) pourront entrer dans la chaîne comme source `CAR_HOST`, exclue des calculs.
- **PR #6 (voix)** : ajoute le focus audio et la voix de navigation ; aucun recouvrement Bluetooth ni batterie. L'OBD2 en BLE et l'audio Bluetooth de la voiture (A2DP/HFP) sont des profils distincts ; à confirmer en voiture.
- **PR #8 (UI 2.0)** : son écran « Véhicule électrique » (`VoltVehicleFragment`) lit `provider?.lastBattery` et ne distingue que `SIMULATED`. Avec cette PR, une saisie manuelle y apparaîtrait comme une mesure. À l'intégration, il doit afficher `VoltBatteryUi.provenanceLines(...)` (source, âge, état, approbation) et proposer `VoltBatteryUi.askManualLevel(...)` ; l'état de liaison vient de `VoltSetup.obdProvider?.connectionState`. Message envoyé au fil d'intégration.
- **Navigation** : la source OBD2 tourne sur son propre fil ; une perte de liaison ne fait qu'augmenter l'âge de la mesure, la navigation continue sur les estimations.
- **Android Auto + BLE** : AA filaire passe par l'USB, AA sans fil par le Wi-Fi ; le BLE de l'OBD2 ne devrait pas les gêner. Non vérifié.

## 7. Points à valider physiquement le 17/12

1. Le Vgate est trouvé par la recherche et un canal GATT répond à `ATI` (sinon : ligne `GATT:` du journal).
2. Initialisation acceptée, en particulier `ATFCSM1`.
3. SoC lu = SoC du tableau de bord à ±1 point, puis approbation dans le laboratoire.
4. Signe du courant (chauffage à fond) ; SoH, tension, température, énergie plausibles.
5. Veille et réveil ; Bluetooth du téléphone coupé puis rallumé → reconnexion seule.
6. Saisie manuelle prise puis remplacée par l'OBD2 approuvé.
7. Export CSV lisible dans un tableur, colonne `feeds_navigation` cohérente.
8. Avec Android Auto et la voix actifs : pas de coupure audio ni de déconnexion OBD2 (si l'essai se fait en roulant plus tard).
9. Aucune alerte au tableau de bord pendant toute la session.

## 8. Tests

`./gradlew :libs:ev:testDebugUnitTest` : 110 tests JVM, tous verts, dont 40 sur l'OBD2 et la télémétrie :

- `Elm327Test` (7) : garde-fou, commandes des profils, trames simples et multiples, réponses négatives, classification.
- `ObdProfilesTest` (7) : aucune validation revendiquée, documenté ≠ validé, sources présentes, formules e-CMP, positions d'octets Kona d'après les trois sources.
- `ObdProviderTest` (9) : cycle e-208 et Kona complet via simulateur, rien vers la navigation avant approbation (même pour un profil supposé), lignes CSV bien formées, seules des lectures partent, veille et réveil, réponses peu fiables, pertes de liaison, boucle sur fil réel.
- `ManualAndPriorityTest` (3) : saisie manuelle périmée après 30 min, OBD2 frais qui reprend la main sans boucle, repli « ✎ 55 % » puis « ✎ 55 % ? ».
- `TelemetryContractTest` (6) : sources `UNKNOWN`/`CAR_HOST` hors calculs, horodatage futur, saisie manuelle en roulant, hub arrêté, hub sans source, accès concurrents.
- `BleSerialProfilesTest` (4), `ObdLogTest` (3), `PriorityVehicleDataProviderTest` (1).

`ktlintCheck` et `detektCheck` passent sur `:libs:ev` et `:app` ; `:app:compileGoogleDebugKotlin` passe (2e passe) ; `compileGoogleDebugJavaWithJavac` passait en 1re passe. L'APK arm64 est construit par la CI.

## 9. Fichiers

- Nouveaux (ev) : `obd/ObdModel.kt`, `obd/ObdVehicleProfile.kt`, `obd/ObdLog.kt`, `obd/SimulatedElm327.kt`, `obd/BleSerialProfiles.kt`, `PriorityVehicleDataProvider.kt` ; supprimé : `obd/EcmpPids.kt` (remplacé par les profils).
- Modifiés (ev) : `obd/Elm327.kt` (classification), `obd/ObdVehicleDataProvider.kt` (réécrit), `BatteryState.kt` (`TelemetrySource`), `VehicleProfile.kt` (e-208 51 kWh, Kona SX2), `VoltVehicle.kt` (`telemetryStatus`), `VehicleDataProvider.kt` (source du simulateur).
- App : `BleObdTransport.kt`, `obd/ObdLabActivity.kt`, `res/values*/volt_obd_strings.xml` (nouveaux) ; `VoltSetup.kt`, `BluetoothSppTransport.kt`, `VoltVehicleActivity.kt` (un bouton).
- 2e passe : `ManualVehicleDataProvider.kt`, `obd/ObdCsv.kt` (ev) ; `VoltBatteryUi.kt`, `obd/ObdReadingsStore.kt` (app) ; `ObdModel.kt` (`validatedOnVehicle`, `documentedOnly`), `ObdVehicleDataProvider.kt` (approbation, enregistreur), `PriorityVehicleDataProvider.kt`, `VoltVehicle.kt`, `BatteryState.kt` (`DataOrigin.MANUAL`), `VoltSetup.kt`, `VoltVehicleActivity.kt`, `ObdLabActivity.kt`, `BleObdTransport.kt`.
- Upstream : `AndroidManifest.xml` seulement (permissions `BLUETOOTH_SCAN` et `BLUETOOTH_ADMIN`, fonction BLE facultative, déclaration de l'activité).

## 10. Questions pour la contre-expertise

1. L'approbation par le conducteur après une seule comparaison au tableau de bord est-elle un seuil suffisant pour alimenter la navigation pendant la campagne d'essais, en attendant les trois niveaux qui feront passer le SoC en `VEHICLE_VALIDATED` ?
2. La pause en arrière-plan sans navigation est-elle la bonne politique, ou faut-il garder la liaison quelques minutes pour éviter une reconnexion BLE à chaque changement d'app ?
3. Faut-il retirer `ATZ` de la liste blanche puisqu'il n'est pas utilisé ?
4. La sonde `ATI` sur chaque canal GATT candidat est-elle acceptable, ou risque-t-elle d'envoyer du texte sur une caractéristique d'un autre usage si la recherche tombe sur un appareil qui n'est pas un boîtier OBD ?
5. 30 min pour la saisie manuelle : trop long en roulant, trop court à l'arrêt ?

## 11. Après l'essai du 17/12

Mettre à jour `OBD2.md` (résultats, niveaux de confiance), `ROADMAP.md` (statut honnête) et ce rapport, uniquement d'après les relevés et le journal exporté.
