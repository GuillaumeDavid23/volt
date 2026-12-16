# Rapport de contre-expertise : OBD2 et données du véhicule en direct

Branche `claude/project-thread-4wz4z6`, rédigé le 16/12/2026 pour une relecture indépendante (ChatGPT) avant le premier essai du 17/12 avec un Vgate iCar Pro BLE 4.0.

## 1. Résumé

VoltNav peut maintenant se connecter à un boîtier ELM327 en Bluetooth Low Energy (en plus du Bluetooth classique), choisir un profil de véhicule, lire la batterie en lecture seule et montrer dans un **Laboratoire OBD2** les réponses brutes, les valeurs décodées, leur niveau de confiance et un journal exportable anonymisé. Un simulateur complet (faux boîtier et fausse voiture) fait tourner toute la chaîne sans matériel. La navigation ne reçoit que le SoC dont le décodage est recoupé par plusieurs sources ; sinon elle garde ses estimations.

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
| Pause en arrière-plan sans navigation | Oui | Non | — | — | Non |
| Combinateur multi-sources (OBD2, Android Auto, manuel, simulateur) | Oui, **non branché** | Oui | — | — | Non |
| Android Auto | Inchangé : lit `VoltVehicle` comme avant | — | — | — | Non |

## 3. Choix et justifications

1. **Profils indépendants du boîtier.** `ObdVehicleProfile` décrit requêtes et formules ; `ObdTransport` transporte du texte ELM327. Ajouter une voiture ne touche pas au Bluetooth, ajouter un boîtier ne touche pas aux voitures.
2. **Niveaux de confiance codés dans les profils.** Quatre niveaux (`VEHICLE_VALIDATED`, `CROSS_CHECKED`, `SINGLE_SOURCE`, `ASSUMED`). Seuls les deux premiers vont à la navigation. Aucun n'est `VEHICLE_VALIDATED` et un test l'empêche tant qu'un essai réel n'est pas documenté.
3. **Rétrogradation de la tension e-208.** Le document du 15/12 la classait recoupée ; ses deux sources (profils WiCAN e-208 et Mokka-e) ont la même origine. Elle passe en `SINGLE_SOURCE` et ne va plus à la navigation (elle n'y servait qu'à l'affichage).
4. **Générations sans source = supposées.** La e-208 51 kWh et la Kona SX2 reçoivent les mêmes requêtes que leur aînée, mais marquées `ASSUMED`. Le laboratoire les affiche pour l'essai ; la navigation les ignore. Plutôt que d'inventer, le premier essai sur la voiture tranche.
5. **SoC de la Kona = SoC affiché (`0105`, octet 31)** et non le SoC BMS (`0101`, octet 4), pour coller à ce que voit le conducteur. Les deux sont lus.
6. **BLE par découverte + sonde `ATI`.** Les UUID connus sont essayés d'abord, puis tout service non standard ; le premier canal qui répond à `ATI` est gardé. Une erreur de disposition coûte quelques secondes et laisse une trace (`GATT: …`) suffisante pour corriger.
7. **Une seule requête en vol, un seul fil.** Un ELM327 ne sait pas entrelacer. Les écritures GATT attendent leur accusé pour ne jamais avoir deux opérations GATT simultanées (limite Android).
8. **Purge avant envoi.** Après un délai dépassé, la réponse tardive pourrait être lue comme la suivante : les deux transports vident l'entrée avant d'écrire.
9. **Veille.** Toutes les réponses `NO DATA` ou erreur de bus → `VEHICLE_ASLEEP`, une sonde (première requête seulement) toutes les 30 s ; au réveil, tout est relu immédiatement. La dernière mesure reste avec son âge et devient « périmée » après 2 min : « ? » à l'écran, estimations dépendantes masquées.
10. **Échecs.** Délai, `STOPPED`, `?`, réponse négative, valeur hors bornes physiques : journalisés et comptés, jamais publiés. Cinq échecs d'affilée rouvrent la liaison ; une perte de liaison relance avec un délai de 2 à 60 s.
11. **Courant jamais transmis.** Le signe n'est garanti par aucune source pour l'e-208 ni la Kona.
12. **Cycle de vie.** La source s'arrête quand l'app passe en arrière-plan sans navigation (`ProcessLifecycleOwner`) et reprend au premier plan ou au départ d'une navigation. Pas de service dédié : la navigation a déjà son service au premier plan.
13. **Journal en mémoire.** 2 000 lignes, rien n'est écrit sur disque sauf à l'export demandé. L'export masque adresses Bluetooth et motifs de VIN ; VoltNav ne demande jamais le VIN.
14. **Multi-sources.** `TelemetrySource` (OBD2, CAR_HOST, MANUAL, SIMULATOR) est ajouté à `BatteryState`. `PriorityVehicleDataProvider` prend la première source fraîche autorisée ; `CAR_HOST` (données Android Auto, PR #7) n'est jamais transmis aux calculs, comme demandé. Non branché dans l'app pour garder cette PR indépendante de la PR #7.
15. **Laboratoire séparé, une seule entrée.** La PR #8 refond les écrans Véhicule et Adaptateur OBD2. Pour ne pas créer d'écran concurrent ni de conflit, le laboratoire est une activité à part (`fr.hexoria.volt.app.obd.ObdLabActivity`) avec ses propres chaînes (`volt_obd_strings.xml`), et la seule modification d'un écran existant est un bouton « Laboratoire OBD2 » dans Véhicule électrique. À l'intégration avec la PR #8, ce bouton passe dans son écran « Adaptateur OBD2 » et le laboratoire adopte ses styles `Volt.*`.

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
- Pas de recalcul des arrêts de recharge en cours de route : la télémétrie est prête, le recalcul reste à faire (limite déjà listée dans `DECISIONS.md`).
- Puissance de recharge et consommation instantanée : non implémentées comme valeurs dédiées.
- OBDb (CC BY-SA 4.0) demande d'être contacté avant la diffusion d'un produit utilisant ses données. Seuls des faits sont repris, mais un message à `obdb@clutch.engineering` avant une diffusion publique serait correct.

## 6. Tests

`./gradlew :libs:ev:testDebugUnitTest` : 100 tests JVM, tous verts, dont 30 sur l'OBD2 :

- `Elm327Test` (7) : garde-fou, commandes des profils, trames simples et multiples, réponses négatives, classification.
- `ObdProfilesTest` (7) : aucune validation revendiquée, sources présentes, règles de navigation par génération, formules e-CMP, positions d'octets Kona d'après les trois sources.
- `ObdProviderTest` (8) : cycle e-208 et Kona complet via simulateur, seules des lectures partent, génération non vérifiée tenue hors navigation, veille et réveil, réponses peu fiables, pertes de liaison, boucle sur fil réel.
- `BleSerialProfilesTest` (4), `ObdLogTest` (3), `PriorityVehicleDataProviderTest` (1).

`ktlintCheck` et `detektCheck` passent sur `:libs:ev` et `:app` ; `:app:compileGoogleDebugKotlin` et `compileGoogleDebugJavaWithJavac` passent. L'APK arm64 est construit par la CI.

## 7. Fichiers

- Nouveaux (ev) : `obd/ObdModel.kt`, `obd/ObdVehicleProfile.kt`, `obd/ObdLog.kt`, `obd/SimulatedElm327.kt`, `obd/BleSerialProfiles.kt`, `PriorityVehicleDataProvider.kt` ; supprimé : `obd/EcmpPids.kt` (remplacé par les profils).
- Modifiés (ev) : `obd/Elm327.kt` (classification), `obd/ObdVehicleDataProvider.kt` (réécrit), `BatteryState.kt` (`TelemetrySource`), `VehicleProfile.kt` (e-208 51 kWh, Kona SX2), `VoltVehicle.kt` (`telemetryStatus`), `VehicleDataProvider.kt` (source du simulateur).
- App : `BleObdTransport.kt`, `obd/ObdLabActivity.kt`, `res/values*/volt_obd_strings.xml` (nouveaux) ; `VoltSetup.kt`, `BluetoothSppTransport.kt`, `VoltVehicleActivity.kt` (un bouton).
- Upstream : `AndroidManifest.xml` seulement (permissions `BLUETOOTH_SCAN` et `BLUETOOTH_ADMIN`, fonction BLE facultative, déclaration de l'activité).

## 8. Questions pour la contre-expertise

1. Le seuil « deux sources indépendantes » suffit-il pour donner le SoC à la navigation avant l'essai réel, sachant qu'il est marqué « mesuré » mais que l'essai n'a pas eu lieu ?
2. La pause en arrière-plan sans navigation est-elle la bonne politique, ou faut-il garder la liaison quelques minutes pour éviter une reconnexion BLE à chaque changement d'app ?
3. Faut-il retirer `ATZ` de la liste blanche puisqu'il n'est pas utilisé ?
4. La sonde `ATI` sur chaque canal GATT candidat est-elle acceptable, ou risque-t-elle d'envoyer du texte sur une caractéristique d'un autre usage si la recherche tombe sur un appareil qui n'est pas un boîtier OBD ?

## 9. Après l'essai du 17/12

Mettre à jour `OBD2.md` (résultats, niveaux de confiance), `ROADMAP.md` (statut honnête) et ce rapport, uniquement d'après les relevés et le journal exporté.
