# Réserve à l'arrivée : souhaitée ou stricte, choix de la courte recharge (Hesdin)

18/12/2026, après la contre-expertise du correctif Hesdin (441218a4).

## Règle

- Chaque véhicule a une **réserve à l'arrivée** (Garage > préférences de recharge ; 15 % par défaut, au plus 50 %) et un réglage **réserve stricte** (éteint par défaut). La marge à une borne (10 %) ne dépasse jamais la réserve choisie. Code : `ChargeChoicePrefs.arrivalReservePercent` / `strictReserve`, `PlannerPreferences.of`.
- Le planificateur peut retirer un dernier arrêt qui ajoute **moins de 5 points**, si l'arrivée sans lui garde la **marge de borne** (10 %, ou plus si l'incertitude l'exige) (`EVRoutePlanner.withoutLastTopUp`).
- Quand cet arrêt est à **5 km ou moins** de l'arrivée (`TOP_UP_NEAR_ARRIVAL_KM`) :
  - réserve **souhaitée** : le plan donne les deux issues (`ChargePlan.topUp` / `TopUpChoice`). Le volet de préparation affiche « Arrivée à 14 %, sous ta réserve de 15 % » avec deux boutons : « Continuer sans recharger · arrivée 14 % » (choix par défaut) et « Garder la recharge à … · +7 min · arrivée 15 % ». Le temps ajouté compte la charge, le branchement et le détour. Le choix vaut pour la destination en cours (`VoltTopUp`) ;
  - réserve **stricte** : l'arrêt est toujours gardé, sans question.
- Plus loin que 5 km : la réserve impose l'arrêt (contrôle du plan, campagne 4 A5), comme avant.
- Le verdict affiché (« sous ta réserve ») est toujours jugé sur la réserve configurée, jamais sur la marge relâchée.

## Tests

`ReserveChoiceTest` : les deux issues avec temps et niveaux ; garder la recharge (statut « dans la réserve ») ; réserve stricte ; limite 5,0 / 5,1 km ; limites 5 points et 10 % parcourues sur tous les niveaux de départ de 10 à 22 % ; réserve personnalisée 20 % et 8 %. `HesdinTopUpTest`, `Campagne4A5Test`, `GarageFileTest` (aller-retour des deux réglages). Capture Robolectric `74-prep-hesdin-topup` (données d'exemple).

## Non vérifié

Rien sur appareil : à contrôler dans la campagne PC (H1/H2) puis en voiture.
