# Télémétrie véhicule : contrat commun

Contrat entre les sources de données du véhicule (OBD2, saisie manuelle, simulateur, plus tard Android Auto) et leurs consommateurs (écrans du téléphone, Android Auto, notifications, voix, planificateur de recharge, futur moteur de routage). Code : `android/libs/ev` (Kotlin pur, testé en JVM). Tests de référence : `TelemetryContractTest`, `ManualAndPriorityTest`, `ObdProviderTest`.

## Point d'entrée unique

Tous les consommateurs lisent `VoltVehicle`, jamais une source directement :

| Besoin | Appel | Garantie |
|---|---|---|
| **Tout à la fois, cohérent** (recommandé) | `VoltVehicle.snapshot(remainingKm, remainingS, chargingStopsAhead, now)` → `VehicleTelemetry` | Une seule lecture du fournisseur (état de liaison et batterie publiés ensemble) et un seul modèle de véhicule. Champs : `status`, `connection`, `battery` (niveau, horodatage), `usable`, `source`, `origin`, `trust`, `ageMs`, `uncertaintyPoints`, `confidence` (HIGH, MEDIUM, LOW, NONE), `measured`, `vehicle` (profil de consommation), `rangeKm`, `arrival`. Objet immuable |
| Niveau utilisable pour un calcul | `VoltVehicle.freshBattery(now)` | `null` si aucune donnée, donnée périmée, ou source non autorisée aux calculs |
| Situation à afficher | `VoltVehicle.telemetryStatus(now)` | `NO_SOURCE`, `WAITING`, `LIVE_MEASURED`, `LIVE_SIMULATED`, `MANUAL`, `STALE` |
| Texte court (Android Auto, notification) | `VoltVehicle.shortLabelOf(snapshot)` (ou `shortLabel(arrival, now)`) | « SIM » si simulé, « ✎ » si saisi, « ≈ » si estimé, « ? » si inutilisable, pas d'arrivée affichée alors |
| Autonomie, SoC à l'arrivée | `rangeKm`, `arrivalSocPercent`, `arrivalEstimate` | Toujours des **estimations** ; `null` sans `freshBattery` |
| Lien du boîtier (UI OBD2) | `VoltSetup.obdProvider?.connectionState` | État du boîtier, pas de la saisie manuelle |
| Provenance détaillée (UI téléphone) | `VoltBatteryUi.provenanceLines(context, now)` | Source, âge, état, raison si OBD2 non validé |

État des consommateurs (16/12) : sur la branche d'intégration, écran Véhicule, panneau de navigation, préparation d'itinéraire, Android Auto (`VoltCarUi`, `CarTripText`) et alertes (`DrivingAlertCenter`) lisent `snapshot` ; la PR #9 convertit aussi `VoltNavBattery`, `VoltRouteCharging` et `VoltCarUi`.

Un écran qui affiche à la fois l'origine et l'estimation (texte d'arrivée Android Auto, notification) utilise `snapshot` : appeler `freshBattery` puis `arrivalEstimate` peut mélanger deux sources si la télémétrie change entre les deux lectures. Les fonctions séparées restent pour les usages simples.

Une estimation construite sur un niveau mesuré reste une estimation : afficher « ≈ » ou « estimé » pour l'arrivée et l'autonomie, quel que soit `telemetryStatus`.

## Origine et source

`BatteryState` porte deux étiquettes qu'il ne faut jamais confondre :

- `origin` (`DataOrigin`) : nature de la valeur. `MEASURED` (lue sur la voiture), `SIMULATED`, `MANUAL` (tapée par le conducteur), `ESTIMATED`.
- `source` (`TelemetrySource`) : qui l'a produite, avec sa durée de validité et son droit d'entrer dans les calculs.

| Source | Calculs | Validité | Remarque |
|---|---|---|---|
| `OBD2` | oui, **si la valeur est autorisée** (voir plus bas) | 2 min | |
| `MANUAL` | oui | 30 min à l'arrêt ; en roulant (navigation, ou vitesse GPS > 15 km/h sur 3 points, arrêt après 3 min immobile), le temps de consommer 1 % de la batterie (≈ 2 min pour une e-208 à 90 km/h), puis l'estimation prend la suite | Jamais rallongée : ni après un trajet, ni au redémarrage (heure et fin de validité sauvegardées) ; effacée au changement de véhicule |
| `SIMULATOR` | oui (essais), toujours étiquetée « SIM » | 2 min | |
| `ESTIMATE` | oui, tant que l'incertitude due au temps sans GPS ou garé reste ≤ 8 points ; une conduite suivie par GPS ne la périme jamais | jusqu'à 6 h, en pratique fin par incertitude | `SocEstimator` : dernier niveau fiable moins l'énergie de la distance GPS parcourue depuis, avec ou sans navigation ; recalé à chaque mesure ou saisie ; « ≈ » |
| `CAR_HOST` | **non** | 2 min | Données batterie d'Android Auto (PR #7) : diagnostic seulement tant que non comparées au tableau de bord |
| `UNKNOWN` | **non** | 2 min | Source non déclarée : affichée, jamais calculée. Chaque fournisseur Volt déclare la sienne |

Une valeur OBD2 n'est publiée vers la navigation que si son profil la marque `VEHICLE_VALIDATED` ou, pour le SoC seulement, si le conducteur l'a validée dans le laboratoire OBD2 après comparaison au tableau de bord. Les autres valeurs restent dans le laboratoire. `CROSS_CHECKED` est un niveau documentaire, pas une validation.

## Niveau de confiance (`DataTrust`)

| Valeur | Sens | Affichage |
|---|---|---|
| `VALIDATED_ON_VEHICLE` | Décodage `VEHICLE_VALIDATED`, relevés documentés | « mesure OBD2 » |
| `APPROVED_BY_DRIVER` | Le conducteur a comparé au tableau de bord dans le labo ; **provisoire** | « mesure OBD2 validée par vous (provisoire) » |
| `TYPED_BY_DRIVER` | Saisie manuelle | « ✎ », « saisi par vous » |
| `SIMULATED` | Simulateur | « SIM » |
| `ESTIMATED` | Calculé par VoltNav, avec `uncertaintyPoints` | « ≈ », « estimation », « ±N points » |
| `UNVERIFIED` | Rien de vérifié | jamais dans un calcul |

Statuts (`TelemetryStatus`) : `LIVE_MEASURED`, `LIVE_SIMULATED`, `MANUAL`, `ESTIMATED`, `STALE` (dernière valeur connue, trop vieille ou trop incertaine), `WAITING`, `NO_SOURCE`.

Dégradation de la confiance : une estimation part de l'incertitude de sa base (1 point mesure validée, 1,5 validée par le conducteur, 2 saisie) et grandit de 15 % de l'énergie estimée (la part que compte déjà la préparation, pour que l'arrivée prudente reste stable en roulant), de 0,5 point par minute sans GPS (la voiture peut rouler sans qu'on le voie) et de 0,5 point par heure garée. Au-delà de 8 points pour la part sans GPS ou garée, elle devient `STALE`. La part due à la conduite suivie par GPS ne la périme pas : un départ à 100 % perdait son niveau vers 17 %, et le guidage revenait aux chiffres du plan. Si le niveau est perdu en route, le guidage n'affiche plus aucun niveau prévu.

La validation du conducteur (`ObdApproval`) ne vaut que pour l'**empreinte** du profil (commandes, octets, niveaux de confiance, `decoderVersion`) et le **boîtier** avec lesquels elle a été donnée ; elle liste les niveaux comparés. Changer de boîtier, modifier une requête ou une formule (la `decoderVersion` doit alors être incrémentée) l'annule : le labo demande une nouvelle comparaison. La révoquer retire **immédiatement** la valeur publiée (pas d'attente d'expiration). `BatteryState.vehicleId` = profil + empreinte de la configuration qui a produit la valeur.

## Fraîcheur et horloge

- `BatteryState.isStale(now)` : plus vieille que la validité de sa source, au-delà de `validUntilMs` (posé par la saisie manuelle en roulant), ou **datée dans le futur** de plus de 5 s (horloge reculée, horodatage incohérent). Une donnée dont l'âge n'est pas fiable n'est jamais « fraîche ».
- `usableAt(now)` = source autorisée aux calculs et non périmée. C'est ce que vérifie `freshBattery`.
- Une donnée périmée reste visible avec son âge et « ? » ; les estimations qui en dépendent disparaissent. Elle n'est jamais présentée comme actuelle.
- Le planificateur OBD2 relance tout de suite une requête dont l'échéance est plus lointaine que n'importe quel intervalle (horloge reculée).

## Choix de la source

`PriorityVehicleDataProvider` (chaîne de l'app : [OBD2, saisie manuelle, estimation]) :

1. Lit **une fois** la dernière valeur de chaque source (instantané), écarte celles qui n'ont pas droit aux calculs.
2. Prend la première fraîche dans l'ordre ; sinon la plus récente, publiée pour affichage (périmée).
3. Si aucune source n'a de valeur (véhicule changé, saisie effacée), publie l'absence au lieu de garder l'ancienne.
4. Arrêté, il oublie sa valeur et ignore les `refresh()` jusqu'au prochain `start()`.
5. Publie seulement en cas de changement (pas de boucle avec les écrans qui l'écoutent) ; `refresh()` est appelé à chaque lecture de `VoltVehicle`, ce qui suffit pour qu'une source qui périme cède la place.

État et batterie sont publiés ensemble (`BaseVehicleDataProvider.snapshot`, un seul champ `@Volatile`) : un lecteur ne voit jamais l'état d'une mise à jour avec la batterie d'une autre.

## Pour chaque consommateur

- **Android Auto (PR #7)** : lire `VoltVehicle` comme le téléphone ; « SIM », « ✎ » et « ? » de `shortLabel` doivent rester visibles dans toutes les variantes courtes ; l'arrivée est toujours une estimation. Les données `CarInfo` entrent, si besoin, comme source `CAR_HOST` (affichage diagnostic seulement).
- **Interface (PR #8)** : l'écran Véhicule affiche `VoltBatteryUi.provenanceLines` et propose `VoltBatteryUi.askManualLevel` ; ne pas déduire « mesuré » de `origin != SIMULATED`.
- **Notifications et voix** : alerter sur un niveau seulement avec `freshBattery` non nul ; dire « estimé » pour l'arrivée ; une perte OBD2 ne mérite une alerte que si elle fait perdre la dernière source utilisable pendant un trajet (`telemetryStatus` passe à `STALE` ou `WAITING`), une seule fois, sans répétition.
- **Planificateur, routage** : n'utiliser que `freshBattery` ; sans valeur, garder les hypothèses du profil et le dire. Aucune donnée `CAR_HOST`, `UNKNOWN` ou non validée n'entre dans un calcul.

## Échanges ELM327

Une seule requête en vol. Après un délai dépassé ou un `STOPPED`, le transport est **resynchronisé** (`ObdTransport.drain` : tout ce qui arrive jusqu'au prochain `>` est jeté, 500 ms au plus). Chaque réponse doit venir de l'en-tête CAN attendu et porter `62` + l'identifiant demandé : une réponse en retard à une autre requête est rejetée, jamais décodée. Sans resynchronisation possible, cinq rejets d'affilée rouvrent la liaison (scénario simulé `LATE`, `ObdRobustnessTest`). Un SoC qui saute de plus de 5 points en moins d'une minute est retenu jusqu'à ce qu'une seconde lecture le confirme.

Voiture muette (veille ou éteinte) : une sonde toutes les 30 s pendant 60 s (3 sondes), puis **arrêt complet** : liaison fermée, plus aucune trame envoyée (`ObdVehicleDataProvider.dormancy`). Reprise seulement au départ d'une navigation, quand le GPS voit le téléphone rouler (`active`), ou sur « Lire maintenant » dans le laboratoire ; si la voiture est toujours muette, nouvel arrêt après 60 s. Boîtier injoignable hors navigation et hors conduite : arrêt après 5 tentatives, reprise au retour du Bluetooth. App en arrière-plan sans navigation : la source OBD2 s'arrête complètement. Interrupteur « Utiliser l'OBD2 » dans le laboratoire : éteint, aucune source OBD2 n'est créée et la navigation continue avec la saisie et l'estimation.

## À faire

- Brancher Android Auto comme source `CAR_HOST` (PR #7) une fois les essais faits.
- Estimation : prendre en compte dénivelé et température quand ils seront disponibles en dehors d'un itinéraire.
- Puissance de recharge et consommation instantanée comme valeurs dédiées, après validation du signe du courant.
