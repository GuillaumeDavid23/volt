# Réserve à l'arrivée : souhaitée ou stricte, choix de la courte recharge (Hesdin)

18/12/2026, après la contre-expertise du correctif Hesdin (441218a4).

## Règle

- Chaque véhicule a une **réserve à l'arrivée** (Garage > préférences de recharge ; 15 % par défaut, au plus 50 %) et un réglage **réserve stricte** (éteint par défaut). La marge à une borne (10 %) ne dépasse jamais la réserve choisie. Code : `ChargeChoicePrefs.arrivalReservePercent` / `strictReserve`, `PlannerPreferences.of`.
- Le planificateur peut retirer un dernier arrêt qui ajoute **moins de 5 points**, si l'arrivée sans lui garde la **marge de borne** (10 %, ou plus si l'incertitude l'exige) (`EVRoutePlanner.withoutLastTopUp`).
- Quand cet arrêt est à **5 km ou moins** de l'arrivée (`TopUpChoice.NEAR_ARRIVAL_KM`) :
  - réserve **souhaitée** : le plan donne les deux issues (`ChargePlan.topUp` / `TopUpChoice`). Le volet de préparation affiche « Arrivée à 14 %, sous ta réserve de 15 % » avec deux boutons : « Continuer sans recharger · arrivée 14 % » (choix par défaut) et « Garder la recharge à … · +7 min · arrivée 15 % ». Le temps ajouté compte la charge, le branchement et le détour. Le choix vaut pour la destination en cours (`VoltTopUp`) ;
  - réserve **stricte** : l'arrêt est toujours gardé, sans question.
- Plus loin que 5 km (27/12/2026) : un arrêt qui ajoute **moins de 3 points** est retiré par défaut aussi, avec le même choix ; de 3 à 15 points il est gardé par défaut et dit facultatif. Avant, un arrêt d'un seul point y était imposé. Une réserve stricte garde toujours l'arrêt. Règle unique : `TopUpChoice.skipped`.
- La même règle vaut sur la **route réellement construite** (`StopPruning`) : une route plus courte que prévu pouvait transformer une vraie recharge en recharge d'un point, affichée sans choix.
- Sous la marge de borne sans lui, l'arrêt reste toujours et l'app dit qu'il est nécessaire.
- « Pouvez-vous recharger sur place ? » est demandé dès que l'arrivée tombe sous la réserve sans qu'un arrêt soit vraiment nécessaire. Avant, il fallait un écart de 5 points, donc la question ne venait pas pour un petit manque. Un oui abaisse la réserve à 10 % (plus si la borne publique la plus proche est loin), y compris une réserve choisie par le conducteur quand cela évite le seul arrêt ; jamais une réserve stricte (`DestinationCharge`).
- Le verdict affiché (« sous ta réserve ») est toujours jugé sur la réserve configurée, jamais sur la marge relâchée.

## Tests

`ReserveChoiceTest` : les deux issues avec temps et niveaux ; garder la recharge (statut « dans la réserve ») ; réserve stricte ; limite 5,0 / 5,1 km ; limites 5 points et 10 % parcourues sur tous les niveaux de départ de 10 à 22 % ; réserve personnalisée 20 % et 8 %. `HesdinTopUpTest`, `Campagne4A5Test`, `GarageFileTest` (aller-retour des deux réglages). `AmiensScenarioTest` et `DestinationChargeTest` : arrêt d'un point retiré sur la route construite, question posée, vrai manque gardé. Capture Robolectric `74-prep-hesdin-topup` (données d'exemple).

## Non vérifié

Rien sur appareil : à contrôler dans la campagne PC (H1/H2) puis en voiture.

## A stop made for safety only

On a long road the estimate alone can reach the destination while its prudent side does not. The charge cannot be skipped then (`TopUpChoice.optional` false), but the needs of the next leg are met with nothing added: the plan said « 45 to 45 % », or 18 to 19 %. `EVRoutePlanner` raises such a last charge to 10 points (`ChargeStop.atLeastPoints`, up to the usual limit), and `PlanCheck` keeps it on the route really built. A stop the built route no longer needs is still taken off.

## Margin on arrival

`ArrivalMargin` (vehicle, « Recharge ») writes the existing « Battery wanted on arrival »: Quick 12 %, Balanced 22 %, Peace of mind 35 %, or a level of one's own. The default stays 15 %: measured on 24 trips of 205 to 220 km (e-208, Kona 48 and 65 kWh, SIMULATED), 22 % adds 3 to 5 min to a charge already planned and one stop in 2 trips of 24; 35 % adds one in 8. The form says that a higher margin can add a charge.

## Sites that declare a fast charge and a Type 2 socket only

423 sites of the national file (27/12/2026) declare more than 43 kW and no CCS nor CHAdeMO. Some do have CCS, but nobody declared it: `ChargingStation.powerForKw` counts the car's own AC charger there, so none is planned as a fast charge.

## Conseils sur la recharge

État : règles et tests dans `libs/ev`. La borne de secours et la vitesse conseillée sont affichées à la préparation (la liste ne signale que l'absence de secours, la borne trouvée est dans la fiche de l'arrêt) (tests sur ordinateur, jamais essayées sur téléphone). La durée de charge conseillée ne l'est pas ici : elle appartient au suivi de la recharge.

- `ChargeCompromise.advise` compare plusieurs durées de charge et conseille la meilleure : un arrêt de moins sans arriver plus tard, sinon 10 % à l'arrivée dans le cas prudent, sinon plus d'autonomie tant que chaque minute rapporte au moins 1 point. Au plus 10 minutes de plus pour les deux derniers. Cas de référence, Kona 48 kWh : 14, 19, 24 ou 29 min donnent 15, 24, 33 ou 37 % ; le conseil est 24 min (+18 points).
- `SlowerDrive.advise` refait le plan à 120 puis 110 km/h et ne parle que si une charge est évitée sans arriver plus tard.
- `BackupChargers` cherche, après chaque recharge prévue, la borne suivante encore à portée avec le niveau d'arrivée prévu, sans recharger. S'il n'y en a pas, l'écran le dit.

Pertes de recharge (7 % entre la borne et la batterie) : `ChargingCurve.storedKw` les retire une seule fois, de la puissance de la **borne**. Les courbes des véhicules sont déjà celles de la batterie.

Les seuils sont des choix de VoltNav, à régler après des essais réels. Le plan ne change jamais seul.
