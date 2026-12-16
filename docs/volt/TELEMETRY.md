# Télémétrie véhicule : contrat commun

Contrat entre les sources de données du véhicule (OBD2, saisie manuelle, simulateur, plus tard Android Auto) et leurs consommateurs (écrans du téléphone, Android Auto, notifications, voix, planificateur de recharge, futur moteur de routage). Code : `android/libs/ev` (Kotlin pur, testé en JVM). Tests de référence : `TelemetryContractTest`, `ManualAndPriorityTest`, `ObdProviderTest`.

## Point d'entrée unique

Tous les consommateurs lisent `VoltVehicle`, jamais une source directement :

| Besoin | Appel | Garantie |
|---|---|---|
| **Tout à la fois, cohérent** (recommandé) | `VoltVehicle.snapshot(remainingKm, remainingS, chargingStopsAhead, now)` → `VehicleTelemetry` | Une seule lecture du fournisseur : `battery`, `usable`, `status`, `origin`, `ageMs`, `measured`, `arrival`, `rangeKm` viennent de la même valeur. Objet immuable |
| Niveau utilisable pour un calcul | `VoltVehicle.freshBattery(now)` | `null` si aucune donnée, donnée périmée, ou source non autorisée aux calculs |
| Situation à afficher | `VoltVehicle.telemetryStatus(now)` | `NO_SOURCE`, `WAITING`, `LIVE_MEASURED`, `LIVE_SIMULATED`, `MANUAL`, `STALE` |
| Texte court (Android Auto, notification) | `VoltVehicle.shortLabel(arrival, now)` | « SIM » si simulé, « ✎ » si saisi, « ? » si inutilisable, pas d'arrivée affichée alors |
| Autonomie, SoC à l'arrivée | `rangeKm`, `arrivalSocPercent`, `arrivalEstimate` | Toujours des **estimations** ; `null` sans `freshBattery` |
| Lien du boîtier (UI OBD2) | `VoltSetup.obdProvider?.connectionState` | État du boîtier, pas de la saisie manuelle |
| Provenance détaillée (UI téléphone) | `VoltBatteryUi.provenanceLines(context, now)` | Source, âge, état, raison si OBD2 non validé |

Un écran qui affiche à la fois l'origine et l'estimation (texte d'arrivée Android Auto, notification) utilise `snapshot` : appeler `freshBattery` puis `arrivalEstimate` peut mélanger deux sources si la télémétrie change entre les deux lectures. Les fonctions séparées restent pour les usages simples.

Une estimation construite sur un niveau mesuré reste une estimation : afficher « ≈ » ou « estimé » pour l'arrivée et l'autonomie, quel que soit `telemetryStatus`.

## Origine et source

`BatteryState` porte deux étiquettes qu'il ne faut jamais confondre :

- `origin` (`DataOrigin`) : nature de la valeur. `MEASURED` (lue sur la voiture), `SIMULATED`, `MANUAL` (tapée par le conducteur), `ESTIMATED`.
- `source` (`TelemetrySource`) : qui l'a produite, avec sa durée de validité et son droit d'entrer dans les calculs.

| Source | Calculs | Validité | Remarque |
|---|---|---|---|
| `OBD2` | oui, **si la valeur est autorisée** (voir plus bas) | 2 min | |
| `MANUAL` | oui | 30 min à l'arrêt ; en roulant, le temps de consommer 5 % de la batterie (≈ 10 min pour une e-208 à 90 km/h) | Jamais rallongée après un trajet ; effacée au changement de véhicule |
| `SIMULATOR` | oui (essais), toujours étiquetée « SIM » | 2 min | |
| `CAR_HOST` | **non** | 2 min | Données batterie d'Android Auto (PR #7) : diagnostic seulement tant que non comparées au tableau de bord |
| `UNKNOWN` | **non** | 2 min | Source non déclarée : affichée, jamais calculée. Chaque fournisseur Volt déclare la sienne |

Une valeur OBD2 n'est publiée vers la navigation que si son profil la marque `VEHICLE_VALIDATED` ou, pour le SoC seulement, si le conducteur l'a validée dans le laboratoire OBD2 après comparaison au tableau de bord. Les autres valeurs restent dans le laboratoire. `CROSS_CHECKED` est un niveau documentaire, pas une validation.

## Fraîcheur et horloge

- `BatteryState.isStale(now)` : plus vieille que la validité de sa source, au-delà de `validUntilMs` (posé par la saisie manuelle en roulant), ou **datée dans le futur** de plus de 5 s (horloge reculée, horodatage incohérent). Une donnée dont l'âge n'est pas fiable n'est jamais « fraîche ».
- `usableAt(now)` = source autorisée aux calculs et non périmée. C'est ce que vérifie `freshBattery`.
- Une donnée périmée reste visible avec son âge et « ? » ; les estimations qui en dépendent disparaissent. Elle n'est jamais présentée comme actuelle.
- Le planificateur OBD2 relance tout de suite une requête dont l'échéance est plus lointaine que n'importe quel intervalle (horloge reculée).

## Choix de la source

`PriorityVehicleDataProvider` (chaîne de l'app : [OBD2, saisie manuelle]) :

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

## À faire

- Brancher Android Auto comme source `CAR_HOST` (PR #7) une fois les essais faits.
- Décompter la saisie manuelle par l'énergie estimée du trajet plutôt que par un budget de temps.
- Puissance de recharge et consommation instantanée comme valeurs dédiées, après validation du signe du courant.
