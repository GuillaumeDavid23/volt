# Anomalies Hesdin et Royan : enquête pour le chantier du moteur de navigation

18/12/2026. Enquête hors téléphone, sur le moteur réel : routeur C++ (`volt_routing_bench` avec `bench.patch`) et
`android/libs/ev` inchangée, compilée pour la JVM par le pipeline du démonstrateur. Commit moteur `1a628482`
(tête de `claude/project-thread-gm7j0x`, Alpha 4 intégrée ; mêmes sources de routage et de planification que
`89449aa6`, sur lequel les deux cas ont été vus). Cartes Organic Maps `261110`. Un départ rural (50,250 ; 2,040) est utilisé ici comme cas de test interne ; il n'apparaît plus sur le site public.

Rien n'a été modifié dans `libs/ev` ni dans le routeur : ce document est une recommandation.

## Synthèse

| Cas | Verdict | Cause | Correctif proposé |
|---|---|---|---|
| Hesdin, e-208, 20 %, hiver : recharge à ~2 km de l'arrivée | **Vrai défaut du moteur** (incohérence entre deux règles) | `EVRoutePlanner.withoutLastTopUp` retire le dernier « appoint » si l'arrivée garde la marge *de borne* (10 %) ; `PlanCheck` / `TripPreparation.settledWithoutStops` exigent la marge *de destination* (15 %). Deux relances relèvent les marges jusqu'à ce que l'appoint ne soit plus retiré, puis le plan recharge davantage (marges relevées) | Faire porter la décision par le plan (comme `lowFirstLeg`) et l'appliquer au contrôle ; test de non-régression ci-dessous |
| Royan : 711 km au banc contre une distance plus courte sur le téléphone | **Pas un artefact du banc ; pas de défaut établi du moteur.** La distance du téléphone ne se reproduisent avec aucune configuration depuis le départ rural | Le banc est conforme au rejeu sur émulateur (713 km, Alpha 3, Orne installée). La distance du téléphone viennent d'un départ « ma position » (pas le centre du village) avec le moteur Alpha 3 : à vérifier dans la trace du téléphone. Effet réel trouvé en chemin : **l'itinéraire dépend des cartes installées** (Amiens → Royan : 653 km par Paris avec l'Île-de-France, 702 km par Rouen sans) | Relire la trace S26 ; tests Royan synthétiques recalés sur un profil exporté du routeur ; téléchargement des cartes du couloir avant le calcul final |

Le même défaut Hesdin se produit **au départ d'Amiens** (5 résultats publiés sur 413, §1.4). Le cas Royan ne dépend
pas du point de départ mais des cartes chargées (§2.3).

## 1. Hesdin : recharge planifiée à ~2 km de l'arrivée

### 1.1 Constat

Départ rural → Hesdin (16,9 km, sans autoroute), départ 20 %, hiver (2 °C), les trois véhicules : un arrêt à
« Action – Sainte-Austreberthe », km 14,8, à ~2 km de l'arrivée ; e-208 (2020) 14,7 → 22 %, 7 min 13 s. L'été,
aucun arrêt (arrivée 15,6 %).

Journal de la préparation (`engineLog` du pilote, qui rejoue `VoltTripPrep`) :

```
plan on 16 km: feasible=true stops=0
route without stops planned again            ← settledWithoutStops : contrôle court, nouvelle tentative
plan on 16 km: feasible=true stops=0
route without stops planned again            ← deuxième relance (MAX_RETRIES = 2)
plan on 16 km: feasible=true stops=1
```

### 1.2 Reproduction (expérience jetable, hors dépôt)

`Experiment.kt` (dossier de travail `demo-work/exp`, jamais publié) charge l'itinéraire exporté par le routeur
(`hesdin-motorway.json`), configure le véhicule exactement comme le pilote (`VoltVehicle.use`,
`EnergyParamsCatalog.forProfile`, `LearnedConsumption()`, départ 15/01 9 h, météo 2 °C), puis enchaîne
`EVRoutePlanner.plan` et `PlanCheck.run` sans arrêt, avec les marges relevées comme `TripPreparation.raisedBy` :

```
gradle run --args="demo-work/run/routes/hesdin-motorway.json 20 2 peugeot-e208-2020 <assets/volt>"
attempt=0 legPct=5.609 spreadPct=0.623 arrMin=15.0 raise=0.0  | planner feasible stops=0 arr=14 | check arr=14.391 shortfall=0.609
attempt=1 legPct=5.609 spreadPct=0.623 arrMin=17.0 raise=2.0  | planner feasible stops=0 arr=14 | check arr=14.391 shortfall=2.609
attempt=2 legPct=5.609 spreadPct=0.623 arrMin=20.61 raise=5.61 | planner feasible stops=1 [14.8km 14.0->22.0] | check …
```

Sans aucune borne fournie au planificateur, il répond « infaisable » : le trajet direct exige
`ceil(5,61 + 15) = 21 %` au départ. Le plan « 0 arrêt, arrivée 14 % » n'est donc pas un trajet direct jugé
suffisant : c'est un plan **à un arrêt dont l'arrêt a été retiré** après la recherche.

### 1.3 Cause dans le code

1. `EVRoutePlanner.withoutLastTopUp` (EVRoutePlanner.kt) : un dernier arrêt qui ajoute moins de
   `TOP_UP_MAX_POINTS` (5 points) est retiré si l'arrivée sans lui reste au-dessus de
   `prefs.reservePercent(prefs.stationMinSocPercent, spread)` = max(10, 5 + 0,62) = **10 %**. C'est voulu (commentaire :
   « from 20 %: 15 to 16 % two kilometres before arriving »). Le plan rendu dit
   `feasible = true`, 0 arrêt, arrivée 14 %.
2. `TripPreparation.planned` passe à `Ready` (0 arrêt), puis `VoltTripPrep.settleWithoutStops` lance
   `PlanCheck.run` sans arrêt : la destination y est jugée avec `arrivalMinSocPercent` = **15 %** ;
   14,39 < 15 → `comfortable = false`, `shortfall = 0,61`.
3. `settledWithoutStops` → `retryOrFinish` : marges relevées (`raisedBy`) de 2 points (arrivée 17, borne 12),
   nouveau plan. La marge de borne (12 %) reste sous 14,39 : l'appoint est encore retiré, le contrôle échoue encore
   (manque 2,6 points).
4. Deuxième relance : +3,6 points (arrivée 20,6, borne 15,6). Cette fois 14,39 < 15,6 : l'appoint est gardé, et
   comme la marge d'arrivée vaut maintenant 20,6 %, le plan recharge jusqu'à 22 %. Résultat affiché : un arrêt de
   7 min à 2 km de l'arrivée, plus long que l'appoint initial, sur le seul trajet où l'on voulait justement l'éviter.

Les deux règles se contredisent : le planificateur accepte une arrivée à la marge de borne, le contrôle exige la
marge de destination ; la boucle de relance (prévue pour des écarts de détour, pas pour cette règle) tranche dans le
pire sens.

### 1.4 Au départ d'Amiens

Le jeu public (413 résultats) contient le même enchaînement (« route without stops planned again » puis un arrêt
court près de l'arrivée) :

| Trajet | Véhicule, départ, saison | Dernier arrêt | Charge |
|---|---|---|---|
| Amiens → Beauvais, autoroutes | Kona, 40 %, été | 1,2 km avant l'arrivée | 13 → 19 % |
| Amiens → Abbeville, autoroutes | Kona, 40 %, hiver | 3,7 km avant | 13,5 → 19 % |
| Amiens → Beauvais, autoroutes | e-208 (2020), 40 %, été | 4,0 km avant | 13,7 → 19 % |
| Amiens → Paris, autoroutes | e-208 (2020), 80 %, hiver | 10,6 km avant | 15,6 → 22 % |

(un cinquième, Lille e-208 51 kWh 80 % hiver, arrêt à 10,6 km, vient directement du planificateur sans relance.)
Ils sont publiés tels quels, comme sortie réelle du moteur.

### 1.5 Correctif proposé (chantier moteur)

Option recommandée : **une seule règle, décidée par le plan et appliquée au contrôle**, sur le modèle de
`lowFirstLeg` / `firstLegMinSocPercent` :

- `ChargePlan` gagne `relaxedArrivalPercent: Double?` (non nul quand `withoutLastTopUp` a retiré l'appoint) ;
- `TripPreparation.planned` copie cette valeur dans `prefs.arrivalMinSocPercent` (comme il le fait pour
  `firstLegMinSocPercent`), de sorte que `PlanCheck` juge l'arrivée avec la même marge que le planificateur ;
- l'option de trajet signale l'arrivée sous la réserve habituelle (`EnergyStatus.BelowReserve`, « arrivée 14 %,
  réserve 15 % ») : le conducteur voit la marge réduite au lieu d'un arrêt de 7 min à 2 km.

Alternative plus simple : supprimer la relance quand le seul manque vient d'un appoint retiré (comparer
`check.shortfallPercent` à `arrivalMin − stationMin`) et passer `Ready` avec le contrôle tel quel (même affichage
« marge réduite »). À éviter : relever les marges, qui transforme un appoint de 1 point en recharge de 7 points.

Test de non-régression (JVM, `trip/`) : route plate synthétique de 17 km, profil e-208 2020 au modèle physique,
2 °C, départ 20 %, une borne de 50 kW à 2 km de l'arrivée ; attendu : un seul plan (aucune relance), 0 arrêt,
`check.legs.last().socArrival` ≈ 14,4, état `Ready`, statut « sous la réserve ». Le même test avec la borne à 8 km
de l'arrivée et un départ à 18 % doit garder l'arrêt (manque réel). Ajouter les cas Amiens → Beauvais (Kona 40 %
été) au jeu de rejeu du banc.

## 2. Royan : 711 km au banc contre une distance plus courte sur le téléphone

### 2.1 Mesures (reproductibles)

Fichier `r.tsv` (format `--export_tsv`) ; commandes :

```bash
B=/home/user/engine/build-demo/volt_routing_bench
$B --data_path=WORK/maps/    --resources_path=WORK/res/ --profile=fast --export_tsv=r.tsv --export_dir=out-full
$B --data_path=WORK/maps-v1/ --resources_path=WORK/res/ --profile=fast --export_tsv=r.tsv --export_dir=out-v1
# idem avec --profile=intelligent|economic|comfort ; maps-v1 = les 17 cartes de l'Alpha 3, maps = 39 cartes
```

| Départ → Royan | Cartes | Options | Distance | Durée | Péage | Passe par |
|---|---|---|---|---|---|---|
| Départ rural | 17 (Alpha 3) | aucune | 710,7 km | 6 h 38 | 513,6 km | Rouen, A28, A10 |
| Départ rural | 39 (+ IdF, Loiret…) | aucune | 710,7 km | 6 h 38 | 513,6 km | Rouen, A28, A10 |
| Départ rural | 39 | éviter les péages | 667,1–667,5 km | 9 h 43 | 0 | nationales |
| Départ rural, forcé par Paris (A10 à Massy) | 39 | aucune | 715,3 km | 6 h 59 | 540,4 km | Paris, A10 |
| Départ rural, forcé par Beauvais | 39 | aucune | 710,3 km | 7 h 03 | 549,1 km | A16, Paris, A10 |
| Amiens (gare) | 17 | aucune | **702,2 km** | 6 h 30 | 571,1 km | Rouen, A28, A10 |
| Amiens (gare) | 39 | aucune | **652,8 km** | 6 h 10 | 524,2 km | A16, Paris, A10 |

Les quatre profils (`fast`, `intelligent`, `economic`, `comfort`) donnent exactement le même itinéraire sur ces
trajets. Référence de l'époque (ALPHA3_PLANNER_REVIEW §6, émulateur, 948d7d72, « Orne déjà installée ») : 713 km
depuis le départ rural ; « sans carte au départ » : 736 km.

### 2.2 Analyse

- **Le banc n'est pas en cause** : il lit la distance par `routing::volt::GetRouteSummary`, comme l'application
  (`nativeGetRouteSummary`), et retrouve à 2 km près le rejeu émulateur depuis le départ rural (713 km).
- **Ni les cartes, ni le profil, ni les péages n'expliquent la distance du téléphone** depuis le départ rural : avec ou sans
  l'Île-de-France, le meilleur temps passe par Rouen (710,7 km) ; le passage par Paris est plus long (710–715 km) ;
  sans péage, 667 km mais près de 10 h, ce que l'essai n'a pas affiché.
- **La distance du téléphone vient d'un autre point de départ** que celui du banc : les deux chiffres ne sont pas comparables tels quels.
  avec le moteur de l'Alpha 3 (avant les corrections de pondération et de couloir). Un départ de quelques kilomètres
  plus au sud-est, ou un itinéraire choisi avant la pose des cartes manquantes, suffit à un écart de 30 km. On ne peut
  pas conclure sans la trace du téléphone.
- Les tests `RoyanScenarioTest` et `RoyanPrudenceTest` sont **synthétiques**, mis à l'échelle de la distance du téléphone
  (points choisis à la main, 118 km/h) : ils ne disent rien de la distance réelle du routeur.

Verdict : comportement attendu du routeur sur les données du banc ; écart d'origine non établie, très probablement
départ différent et moteur Alpha 3. Pas un défaut prouvé.

### 2.3 Effet réel trouvé : l'itinéraire dépend des cartes installées

Amiens → Royan : 702 km par Rouen avec les 17 cartes de l'Alpha 3, **653 km et 20 min de moins par Paris** dès que
l'Île-de-France et le Loiret sont chargés. Le routeur ne peut emprunter que les cartes présentes : sur un téléphone
qui n'a pas ces cartes, le premier couloir (et donc le plan de recharge) est celui de Rouen. C'est la même famille que
la limite connue « 743 km au lieu de 721 km » (ROADMAP, Planification), mais de 49 km ici. À noter pour le
démonstrateur : le jeu public est calculé avec toutes les cartes du couloir.

### 2.4 Propositions

1. Relire la trace de l'essai S26 (`royan96-volt.txt`, ALPHA4_GLOBAL_REVIEW) : point de départ arrondi, version, liste
   des cartes installées, distance du premier itinéraire et de l'itinéraire final. Si le départ est connu, rejouer
   `--export_tsv` depuis ce point avec les deux jeux de cartes.
2. Recaler `RoyanScenarioTest`/`RoyanPrudenceTest` sur un profil exporté du routeur (départ rural → Royan, 711 km,
   `--export_tsv`, comme le démonstrateur), ou au moins documenter que cette distance est une mise à l'échelle.
3. Couloir : avant le calcul final, vérifier que les cartes du rectangle départ–arrivée élargi (ou des régions
   traversées par la meilleure alternative) sont installées, et proposer leur téléchargement ; test de banc :
   Amiens → Royan avec 17 puis 39 cartes, l'écart doit être signalé à l'utilisateur.

## 3. Autres constats du calcul du 18/12 (jeu public)

- **Annecy, autoroutes, e-208 (2020), été** : à 20, 40, 60 et 100 % le trajet finit `NO_FEASIBLE_PLAN` ou
  `ROUTE_CHECK_FAILED`, alors qu'à 80 % il passe et que l'hiver passe à tous les niveaux. Journal : « left out 1
  chargers with a long road detour », puis « route check short by 18,0 points », puis « short by 20,4 points ». Un
  écart de 18 points sur une portion signifie que l'itinéraire par les bornes diffère fortement du couloir planifié
  (borne de l'autre côté de l'A6/A40, ou point d'arrêt mal placé par `kmOfStops`). Non résolu ici ; reproduire avec
  `trips.public.json` (destination `annecy`) et le pilote, puis journaliser `PlanCheck.legs` de la tentative.
- **`ROUTE_FAILED` (RouteNotFound)** : Amiens → Beauvais sans autoroute et Amiens → Annecy sans autoroute, e-208
  51 kWh, 20 %, hiver : le routeur ne trouve aucun itinéraire passant par la borne choisie (deux essais). Une borne
  que le routeur ne peut pas atteindre devrait être exclue et le plan refait, plutôt que de déclarer le trajet
  impossible.
- Kona : valeurs physiques par défaut de classe, voir `KONA_PARAMETRES.md`.

## 4. Fichiers et données

- Itinéraires exportés : `demo-work/run/routes` (jeu « départ rural », 17 cartes), `demo-work/run-public/routes` (jeu
  public), `demo-work/royan-exp/` (tableau §2.1).
- Expérience Hesdin : `demo-work/exp/src/main/kotlin/fr/hexoria/volt/demo/Experiment.kt` (jetable, hors dépôt).
- Pilote : `website/tools/demo-pipeline/` ; jeu interne « départ rural » : `trips.internal.json`
  (`run.sh … internal`, jamais publié).
