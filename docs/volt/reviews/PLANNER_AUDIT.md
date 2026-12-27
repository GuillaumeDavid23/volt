# Audit du planificateur de recharges : Amiens → Annecy et démonstrateur

19/12/2026. Audit indépendant demandé par Guillaume le 19/12 à 9 h (Paris). Aucune correction intégrée au moteur :
les correctifs sont mesurés dans une copie isolée du pipeline du démonstrateur, rien n'est fusionné ni déployé.

## 1. Résumé

L'été d'Amiens → Annecy (6 recharges, une arrivée à 35 %, des arrivées vers 30 % à chaque borne, une dernière
recharge à 69 %, et des échecs à 20, 40, 60 et 100 % alors que 80 % passe) ne vient **pas** d'une optimisation
insuffisante des derniers arrêts. C'est un enchaînement de trois défauts du moteur :

1. **Aires de l'autre sens.** Le planificateur estime le détour d'une borne à vol d'oiseau, perpendiculairement à
   l'itinéraire. Une aire d'autoroute du sens opposé est à 50-90 m du tracé mais coûte en réalité 25 à 77 km
   (demi-tour à l'échangeur suivant). Exemple : le *Relais de Creux Moreau* sur l'A6, détour estimé à 0,4 km et réel
   à 77,1 km.
2. **Détours vérifiés une seule fois par calcul.** Après avoir écarté une mauvaise borne, le plan de remplacement
   n'est plus vérifié (`VoltTripPrep.badDetours`, `detourReplanFor == gen`). Ce second plan contenait justement le
   Relais de Creux Moreau.
3. **Relèvement global des marges.** Quand le contrôle d'énergie trouve une étape courte (ici −3 %, à cause de ce
   détour), `TripPreparation.retryOrFinish` relève **toutes** les marges (`PlannerPreferences.raisedBy`) : +19 points
   à chaque borne et à l'arrivée, puis +40 points au second essai. Il ne corrige jamais la borne fautive. D'où des
   arrivées à 29 % à chaque borne, 34 % visés à l'arrivée et 6 arrêts. Après deux relèvements, le trajet est déclaré
   impossible (`ROUTE_CHECK_FAILED`). À 80 %, le second plan a évité par hasard les aires d'en face : c'est le seul
   niveau qui aboutissait.

Correctif générique mesuré (détours revérifiés après chaque nouveau plan, rien de propre à Annecy) :

| e-208 2020, Amiens → Annecy, 80 %, autoroutes | Moteur actuel | Corrigé |
|---|---|---|
| Été | 6 arrêts, arrivée 35 %, 10 h 17, 72 € aux bornes | **4 arrêts, arrivée 15 %, 9 h 17, 65 €** |
| Hiver | 5 arrêts, arrivée 15 %, 9 h 44, 81 € | 5 arrêts, arrivée 15 %, 9 h 44, 81 € (inchangé) |
| Été 20 / 40 / 60 / 100 % | échec / échec / échec / échec | 5 / 5 / 5 / 4 arrêts, arrivée 15 % |

Sur les 420 combinaisons du démonstrateur (7 destinations × 2 variantes × 3 véhicules × 5 niveaux × 2 saisons), les
échecs passent de 13 à 5. Les 5 restants ont une autre cause (défaut 4). Les plans à marges relevées passent de 16 à
4 (3 en écartant en plus la borne de l'étape courte), Annecy gagne 5 min en moyenne (jusqu'à 1 h), et aucun trajet ne s'allonge de plus de 5 min.

Après correction, l'écart été/hiver est physique : 4 arrêts en été contre 5 en hiver, les deux à 15 % à l'arrivée.
L'hiver consomme 170 kWh contre 146 kWh en été (+17 %).

## 2. Méthode et fidélité

- Moteur : `libs/ev` de la tête 4.5.1 (`2f73a5d3`, code `f1b90fe8`), routeur C++ `volt_routing_bench` avec
  `website/tools/demo-pipeline/bench.patch`, cartes Organic Maps `261110` (39 cartes, liste de `DEMO_PIPELINE.md`
  §3.1), paquet IRVE du 15/12 et tarifs QualiCharge du 17/12 embarqués. Hypothèses du démonstrateur : départ à la gare
  d'Amiens, 28 °C ou 2 °C constants, vent nul, réserve de 15 % à l'arrivée, 10 % en borne, recharge à 90 % au plus,
  bornes de 40 kW et plus, 5 min de branchement par arrêt.
- Pipeline : celui du site (`website/tools/demo-pipeline`, PR 71), qui rejoue `VoltTripPrep` étape par étape. Les
  ajouts d'audit sont dans `planner-audit/audit-pipeline.patch` : journal des marges, des tentatives et des détours
  réels par borne, et trois interrupteurs (`AUDIT_DETOUR_PASSES`, `AUDIT_TOLERANCE`, `AUDIT_EXCLUDE_SHORT`) qui
  simulent les correctifs **dans le pilote**, sans toucher à `libs/ev`. `AUDIT_STOP_PENALTY_S` donne la variante
  « le moins d'arrêts possible » et `AUDIT_SUBSETS` toutes les combinaisons d'arrêts.
- Fidélité : 398 des 420 résultats sont identiques à `demo.json` (moteur `be8d2328`). Les 22 autres ont le même
  nombre d'arrêts et un point d'arrivée d'écart d'arrondi. Le moteur reproduit donc bien ce que le site affiche.
- Limites : simulation hors téléphone, pas de trafic ni de disponibilité réelle des bornes. Les durées de recharge
  viennent de la courbe du catalogue. La comparaison des combinaisons d'arrêts (§4) garde la géométrie de l'itinéraire
  complet : les arrêts retirés sont « traversés », leur petit détour reste compté.

## 3. Amiens → Annecy, arrêt par arrêt (e-208 2020, 80 %, autoroutes)

« Moy. utile » est la puissance moyenne réellement absorbée (kWh stockés / temps de charge hors branchement). La
borne n'est presque jamais le facteur limitant : la courbe de l'e-208 2020 donne 99 kW jusqu'à 20 %, 76 kW jusqu'à
48 %, 50 kW jusqu'à 65 %, 43 kW jusqu'à 71 % puis 27 kW de 74 à 84 % (Fastned, voir `VehicleProfile`). Une borne de
375 kW n'apporte rien de plus qu'une de 100 kW à cette voiture.

### 3.1 Moteur actuel, été (ce qu'affiche le site)

Journal du moteur : plan 1 à 4 arrêts (arrivée 15 %). Une borne au détour réel de 27 km est écartée. Le plan 2
choisit le Relais de Creux Moreau (A6, sens opposé) : itinéraire de 801 km au lieu de 718, étape à −3 %. Les marges
sont relevées de 19 points et le plan 3, affiché, compte 6 arrêts.

| # | km | Borne | Étape | Borne kW | Moy. utile | Arrivée → départ | Recharge | Coût |
|---|---|---|---|---|---|---|---|---|
| 1 | 100 | Izivia Max, Buffalo Grill, L'Isle-Adam | 100 km | 150 | 48 kW | 36 → 80 % | 31 min | 13,27 € |
| 2 | 237 | Burger King Nemours | 136 km | 200 | 61 kW | 30 → 68 % | 23 min | 11,45 € |
| 3 | 320 | Lidl (Monéteau) | 83 km | 375 | 50 kW | 29 → 80 % | 33 min | 11,77 € |
| 4 | 423 | e-Vadea, Gissey-le-Vieil, A6 Chien Blanc | 103 km | 300 | 58 kW | 30 → 72 % | 25 min | 12,56 € |
| 5 | 525 | Lidl (Tournus) | 102 km | 180 | 40 kW | 30 → 88 % | 45 min | 13,56 € |
| 6 | 650 | Lidl (Nantua) | 125 km | 120 | 60 kW | 31 → 69 % | 23 min | 8,92 € |
| | 739 | Annecy | 89 km | | | 69 → **35 %** | | |

Total : 739 km, 7 h 17 de conduite, 3 h de recharge, **10 h 17** porte-à-porte, 71,53 € aux bornes. Chaque arrêt
est utile au sens des marges relevées (29 % en borne, 34 % à l'arrivée), mais ces marges n'ont aucune raison
d'être : elles servaient à compenser une borne qui n'est plus dans le plan.

### 3.2 Corrigé, été

| # | km | Borne | Étape | Borne kW | Moy. utile | Arrivée → départ | Recharge | Coût |
|---|---|---|---|---|---|---|---|---|
| 1 | 169 | Lidl (48,77 ; 2,35) | 169 km | 120 | 56 kW | 13 → 79 % | 38 min | 15,40 € |
| 2 | 321 | Lidl (Monéteau) | 152 km | 375 | 53 kW | 13 → 84 % | 43 min | 16,65 € |
| 3 | 477 | Izivia Fast, McDonald's Beaune-Levernois | 156 km | 150 | 67 kW | 13 → 67 % | 27 min | 16,15 € |
| 4 | 600 | e-Vadea, Jasseron, A40 Teyssonge | 123 km | 300 | 66 kW | 11 → 69 % | 29 min | 17,26 € |
| | 730 | Annecy | 130 km | | | 69 → **15 %** | | |

Total : 730 km, 7 h 00 de conduite, 2 h 17 de recharge, **9 h 17**, 65,46 € aux bornes. Arrivée prudente 9,1 % :
au-dessus du plancher de 5 %. Les détours réels mesurés valent tous moins de 3 km (4,4 km au premier Lidl, qui est
estimé à 4,5 km).

### 3.3 Hiver (identique avant et après correction)

| # | km | Borne | Étape | Borne kW | Moy. utile | Arrivée → départ | Recharge | Coût |
|---|---|---|---|---|---|---|---|---|
| 1 | 137 | Metropolis Express, Le Blanc-Mesnil | 137 km | 150 | 74 kW | 13 → 55 % | 21 min | 12,51 € |
| 2 | 237 | IONITY « Orléans Nord » (point situé à Nemours) | 100 km | 350 | 58 kW | 10 → 78 % | 37 min | 20,30 € |
| 3 | 355 | Atlante, Nitry, Auberge La Beursaudière | 118 km | 150 | 62 kW | 13 → 74 % | 32 min | 18,32 € |
| 4 | 475 | e-Totem, Campanile Beaune | 121 km | 150 | 54 kW | 12 → 82 % | 41 min | 13,57 € |
| 5 | 606 | Tesla, Tossiat | 130 km | 250 | 61 kW | 13 → 75 % | 33 min | 16,61 € |
| | 730 | Annecy | 124 km | | | 75 → **15,2 %** | | |

Total : 730 km, 6 h 59 de conduite, 2 h 45 de recharge, **9 h 44**, 81,31 € aux bornes. Le nom « IONITY Orléans
Nord » vient de la base IRVE, mais ses coordonnées sont à Nemours : la commune affichée par le site est la bonne.
Un Superchargeur Tesla ouvert à toutes les marques n'est pas garanti : rien n'en dit la disponibilité réelle.

### 3.4 Pourquoi 4 arrêts en été et 5 en hiver

L'hiver demande 24,6 kWh de plus (chauffage, densité de l'air ; contributions du moteur dans `results.json`). Avec
46,3 kWh utiles et une recharge plafonnée à 90 %, une étape d'été couvre environ 150-170 km, une étape d'hiver
environ 120-135 km. Les deux plans arrivent à 15 %, comme demandé.

## 4. Les alternatives demandées

Toutes les combinaisons d'arrêts du plan, contrôlées avec les marges normales (`AUDIT_SUBSETS`) :

- **Supprimer un arrêt** : impossible dans les trois plans. Plan corrigé d'été : 15 combinaisons sur 16 sont
  infaisables. Plan d'hiver : 31 sur 32. Plan actuel d'été à 6 arrêts : 63 sur 64. Retirer un arrêt allonge
  l'étape suivante au-delà de ce que 90 % de batterie permet (étapes de 200 à 260 km).
- **Prolonger une recharge précédente** pour en sauter une : borné par le plafond de 90 %. La courbe tombe aussi à
  27 kW au-delà de 74 %. La variante « le moins d'arrêts possible » (pénalité d'arrêt de 3 h) le confirme : sur
  Annecy, un arrêt de moins coûte **+4 à +45 min** (e-208 2020, été, 40 % : 4 arrêts en 10 h 23 contre 5 en
  9 h 38). Avec cette voiture, plusieurs recharges courtes à bas niveau sont plus rapides. Le planificateur arbitre
  déjà ce point avec sa pénalité de 20 min par arrêt.
- **Réduire la dernière recharge** : le contrôle charge déjà « juste ce qu'il faut ». Avec les **mêmes 6 bornes**
  que le plan actuel et les marges normales, la recharge totale tombe de 180 à **127 min** (−53 min), l'arrivée de
  35 à 16 %, et la dernière recharge s'arrête vers 50 % au lieu de 69 % (estimation par différence). Le plan corrigé à 4 arrêts fait encore
  mieux : 137 min de recharge et 9 h 17, au lieu de 9 h 25 pour les 6 bornes ramenées aux marges normales.
- **Coût** : 65 € aux bornes pour le plan corrigé d'été, contre 72 € pour le plan actuel (moins d'énergie chargée
  pour rien). L'hiver coûte 81 € (plus d'énergie, bornes IONITY et Atlante plus chères). Ce sont des tarifs à l'acte
  QualiCharge à 9 h, ou 0,60 €/kWh indicatif quand la borne n'en publie pas.
- **Réserve** : tous les plans corrigés arrivent entre 15 et 16 % (prudente 8,7 à 9,1 %, au-dessus du plancher de
  5 %).

## 5. Les 7 destinations et les 3 véhicules

| Destination (420 combinaisons) | Aboutis : actuel → corrigé | Marges relevées : actuel → corrigé | Écart moyen de durée |
|---|---|---|---|
| Abbeville, Beauvais, Saint-Valery, Lille, Paris | 296 → 296 | 0 → 0 | 0 |
| Royan | 60 → 60 | 1 → 3 | −1,8 min (8 mieux, 2 pires de 1 à 5 min) |
| Annecy | 51 → 59 | 15 → 0 | −5,1 min (11 mieux, jusqu'à −60 min) |
| **Total** | **407 → 415** | **16 → 3** | |

Départ à 80 %, autoroutes autorisées (arrêts, arrivée, porte-à-porte, payé aux bornes) : voir
`planner-audit/destinations-80.md`. Points notables :

- **Kona 48, Annecy, été** : même défaut que l'e-208 2020. On passe de 6 arrêts et 42 % à l'arrivée en 10 h 37 à
  4 arrêts, 16 % et 9 h 40.
- **e-208 2023, Annecy, hiver** : on passe de 6 arrêts et 18 % en 10 h 11 à 5 arrêts, 15 % et 9 h 35. L'e-208 2023
  n'avait l'air « normal » en été que parce que ses plans évitaient les aires d'en face. Il est touché aussi.
- **Royan** : les aires de l'autre sens existent aussi sur l'A10 (Relais Tours Val de Loire +36 km, Relais Orléans
  Gidy +30 km, Aire de la Dauneuse +23 km). L'e-208 2020 à 60 % en été gagne 31 min.
- **Trajets courts** (Abbeville, Beauvais, Saint-Valery, Lille, Paris) : aucun changement. Deux cas de « petite
  recharge » restent discutables (défaut 5) : Paris en hiver (e-208 2020, 80 %), arrêt de 7 min à Saint-Denis pour
  arriver à 19 % au lieu de 12 % sans arrêt ; Lille en hiver, arrêt de 7 min à 15 km de l'arrivée pour 7 points.
- **Kona** : courbe DC supposée plate à 50 kW (aucune courbe publiée). Ses temps de recharge sont les plus incertains
  du jeu.

## 6. Défauts structurels

| # | Défaut | Où | Preuve | Correctif générique proposé | Mesuré |
|---|---|---|---|---|---|
| D1 | Détour estimé à vol d'oiseau : les aires du sens opposé paraissent à 0,1-1 km | `RouteCorridor.stationsAlong` (`detourKm`) | 12 bornes à plus de 15 km de détour réel sur Annecy et Royan, dont 9 à moins de 150 m **à gauche** d'une route à 90 km/h ou plus | Pré-filtre : borne à gauche d'un tronçon rapide (< 150 m) = « détour inconnu », pénalisée ou vérifiée en priorité (9 vrais positifs, 2 faux, 3 manqués sur 156 bornes). Mieux : sens d'accès lu dans la carte (aire reliée à la chaussée du trajet), côté C++ | heuristique seulement |
| D2 | Détours réels vérifiés une seule fois par calcul | `VoltTripPrep.badDetours` (et le pipeline qui la recopie) | Annecy : le remplaçant (Creux Moreau, +77 km) n'est jamais contrôlé | Revérifier après chaque nouveau plan, borné (5 passes) | **oui** : 13 → 5 échecs, 16 → 4 relèvements |
| D3 | Une étape courte fait relever **toutes** les marges, de façon cumulative, et la borne fautive n'est jamais écartée | `TripPreparation.retryOrFinish`, `PlannerPreferences.raisedBy` | +19 puis +40 points ; arrivées de 29 à 55 % en borne | Corriger la cause (D2, D4) d'abord ; relever seulement la marge des étapes en cause (réserve par tronçon dans `EVRoutePlanner`) ; jamais de cumul au-delà d'un plafond | partiel (D2 + tolérance) ; la réserve par tronçon n'est pas mesurée |
| D4 | Borne injoignable sans autoroute : le trajet entier est abandonné | `VoltTripPrep.onRouteFailed` (une seule nouvelle tentative, identique) | Les 5 échecs restants (`ROUTE_FAILED`) : toujours Burger King Amiens Sud en variante « sans autoroute » | Sur `RouteNotFound` par les bornes, écarter la borne la plus suspecte (atteinte seulement par autoroute) et replanifier, au lieu de rendre le trajet impossible | non |
| D5 | Règles d'arrivée contradictoires : le planificateur retire un petit appoint si l'on arrive au-dessus de la marge **en borne** (10 %), le contrôle exige la réserve **de destination** (15 %) au-delà de 5 km | `EVRoutePlanner.withoutLastTopUp` / `TripPreparation.settledWithoutStops` | Paris en hiver : sans arrêt on arrive à 12 %, le contrôle relève les marges de 3,3 points, et le plan final ajoute un arrêt de 7 min pour arriver à 19 %. Saint-Valery (Kona, 40 %, été) : deux relèvements, puis un arrêt au km 2 pour arriver à 22 % | Une seule règle partagée : l'appoint retiré l'est aussi pour le contrôle (comme le correctif Hesdin à 5 km), ou il est proposé au conducteur (TopUpChoice) quelle que soit la distance | fait : gardé par défaut au-delà de 5 km, et le conducteur peut continuer sans cet arrêt (moins de 8 points, `ReserveChoiceTest`) |
| D6 | Aucune tolérance : le moindre manque relève toutes les marges d'au moins 2 points | `raisedBy` (`max(manque, 1) + 1`) | Annecy hiver 100 % : 0,06 point de manque, arrivée finale 17 % au lieu de 15 %. Mais l'arrivée prudente de la première étape y est au plancher de 5 %, donc ce relèvement-là est légitime | Tolérance d'arrondi (0,5 point) quand le plan reste au-dessus du plancher | aucun cas mesurable sur ces 420 trajets (garde-fou) |
| D7 | Le plan est fait sur l'itinéraire sans arrêt, puis contrôlé sur un autre chemin (les points de passage changent la route) | `VoltTripPrep` (plan sur `planCorridor`) | Royan sans autoroute : itinéraire par les bornes 10 km plus court mais plus énergivore ; étape de 266 km pour un plan prévu juste | Replanifier sur l'itinéraire réellement construit quand il diffère nettement, avant de relever des marges | non |

Autres constats, sans effet mesuré sur ces trajets :

- La courbe de l'e-208 2023 (51 kWh) reprend celle de 2020. Celle du Kona est une hypothèse plate à 50 kW. Un
  profil de charge publié par véhicule améliorerait les durées.
- Aucune perte de recharge dans la durée (kWh stockés divisés par la puissance de la courbe) : si la courbe Fastned
  est mesurée côté borne, les durées sont un peu optimistes (pertes DC de l'ordre de 5 à 7 %, non vérifié).
- Le tri des bornes par fenêtre de 2 km (`prune`) ne regarde que la puissance utile et le détour estimé. Il hérite
  donc de D1.
- Coût du correctif D2 sur téléphone : en moyenne 1,26 calcul d'itinéraire par les bornes au lieu de 1,17, au plus 6
  au lieu de 4. Le temps de ce calcul sur téléphone n'est pas mesuré ici.

## 7. Recommandations, par ordre

1. **D2** (petit, sûr, mesuré) : vérifier les détours après chaque plan, en 5 passes au plus. `VoltTripPrep` plus un
   test de non-régression qui rejoue le cas Creux Moreau.
2. **D6** : tolérance de 0,5 point avant tout relèvement.
3. **D3** : remplacer le relèvement global par une réserve par tronçon. C'est un vrai changement d'algorithme, à
   valider avant de le coder.
4. **D5** : une règle unique pour la petite recharge finale. Elle touche le choix Hesdin déjà validé : à arbitrer
   par Guillaume (appoint proposé au conducteur au-delà de 5 km, ou retiré aussi pour le contrôle).
5. **D4** puis **D1** (aires d'en face) : D1 traite la cause à la source, mais demande soit une heuristique
   géométrique, soit une donnée tirée de la carte côté C++.
6. Ajouter à la non-régression du pipeline (`trips.internal.json` ou un jeu dédié) Amiens → Annecy et → Royan, été
   et hiver, aux 3 véhicules, avec un garde-fou : aucune arrivée au-dessus de 20 % quand le trajet a des recharges,
   et aucun relèvement de marge non expliqué.

L'algorithme est gelé pendant la finition 4.5.1. Rien de ce qui précède n'est codé dans `libs/ev` ni dans
l'application. Le cas du terre-plein en sortie de village est traité par le fil cartes et
routage (PR 70 : demi-tour en bout de terre-plein désormais pénalisé de 2 min). Il n'est pas repris ici.

## 8. Fichiers

- `planner-audit/audit-pipeline.patch` : ajouts d'audit au pilote du démonstrateur (à appliquer sur la PR 71).
- `planner-audit/*.py` : comparaisons (`compare.py`, `global.py`), arrêts (`stops.py`, `tables.py`), combinaisons
  (`subsets.py`), côté des bornes (`side.py`) ; `trips.annecy.json` (jeu réduit).
- `planner-audit/destinations-80.md` : tableau des 7 destinations à 80 %.
- Résultats bruts (avant, correctif 1, correctif 2, variantes) : `/mnt/project-files/audit-planificateur/`.

## 9. Intégration de D2 et D6 (19/12, choix de Guillaume)

Guillaume a choisi d'intégrer D2 et D6 dans la 4.5.1 avant les essais.

- `TripPreparation.detourCheckAllowed` / `detourReplanned` (au plus `MAX_DETOUR_PASSES` = 5 replanifications par
  calcul) remplacent le `detourReplanFor` de `VoltTripPrep`. Chaque nouveau plan voit ses détours réels contrôlés.
- `TripPreparation.holds` : un contrôle faisable à 0,5 point ou moins des marges garde le plan
  (`SHORTFALL_TOLERANCE_PERCENT`), dans la préparation comme dans les cartes d'itinéraires (`RouteValidation`). Un
  tel écart n'est pas affiché « sous la réserve ».
- Tests : 4 nouveaux tests dans `TripPreparationTest` ; 1 039 tests `libs/ev` verts, ktlint et detekt `libs/ev` et
  `app` OK, `app` compilée.
- Vérification sur le vrai moteur (pipeline relié aux nouvelles fonctions, Amiens → Annecy, 60 combinaisons) :
  aboutis 51 → 59, plans à marges relevées 15 → 1, aucune arrivée au-dessus de 20 % avec recharge (6 avant),
  −5,1 min en moyenne, aucun trajet plus long. L'e-208 2020 en été à 80 % donne 4 arrêts, 15 % et 9 h 17. Le relèvement
  restant (hiver, 100 %) respecte le plancher prudent, comme expliqué en D6.
- Non testé sur téléphone ni en voiture. Le coût du contrôle supplémentaire (un itinéraire par les bornes de plus
  quand une borne est écartée) n'est pas mesuré sur le S26.

## 10. D4 dans l'Alpha 5 (20/12)

- Quand l'itinéraire par les bornes ne se construit pas, même après la reconstruction à blanc, VoltNav écarte la borne
  la plus suspecte et replanifie, au plus `TripPreparation.MAX_UNREACHABLE_PASSES` = 3 fois par calcul, avant de
  déclarer le trajet impossible (`ROUTE_FAILED`). Le routeur ne dit pas quel point il n'atteint pas : la première
  écartée est la borne la plus éloignée de l'itinéraire selon l'estimation du planificateur (`UnreachableStop`).
  Les étapes du conducteur et les bornes qu'il a choisies ne sont jamais écartées ; une borne écartée revient si aucun
  plan faisable ne s'en passe (`ExclusionRescue`). Chaque nouveau plan a droit à sa propre reconstruction à blanc.
- Code : `libs/ev` `UnreachableStop`, `TripPreparation.leaveOutUnreachable` (2 tests) ; app `VoltUnreachableStops` ;
  pilote du démonstrateur aligné.
- **Non mesuré sur les cas d'échec** : les 5 cas `ROUTE_FAILED` (Beauvais, Paris, Annecy sans autoroute) demandent des
  itinéraires entre plusieurs cartes, que le banc du conteneur cloud ne construit plus (`RouteNotFound` même sans
  borne). Non-régression vérifiée sur Abbeville (60 combinaisons, toutes abouties, D4 jamais déclenché). À rejouer sur
  le PC avec les 39 cartes du démonstrateur, puis sur le S26.

## 11. D7 dans l'Alpha 5 (20/12)

- Le contrôle étape par étape portait déjà sur l'itinéraire réellement construit par les bornes. Ce qui manquait :
  quand ce contrôle échouait, le nouveau plan était refait sur l'ancien itinéraire sans arrêt, avec des marges
  relevées. Désormais, si l'itinéraire par les bornes ne suit pas la route planifiée (écart de longueur, détours
  estimés des arrêts déduits, au-delà de 2 km ou 2 %, `TripPreparation.onOtherRoad`), le trajet est d'abord
  replanifié **sur l'itinéraire construit, avec les mêmes marges**, une fois par calcul. Le relèvement des marges
  ne vient qu'ensuite.
- Le corridor de planification suit chaque nouveau plan (`planCorridor` posé par `plan`), donc le contrôle des détours
  et les reprises comparent toujours au bon itinéraire. Le contrôle des détours et D4 sont regroupés dans
  `VoltStopChecks`.
- Tests : 1 test `TripPreparationTest` ; pilote du démonstrateur aligné ; Abbeville 60 combinaisons strictement
  identiques avant/après (D7 jamais déclenché). Le cas Royan sans autoroute reste à rejouer sur le PC (cartes
  multiples), puis sur le S26.

## 12. D1 dans l'Alpha 5 (20/12)

- `RouteCorridor.stationsAlong` marque `farSide` une borne à 150 m au plus d'un tronçon que le routeur parcourt à
  90 km/h ou plus, du côté de la circulation opposée (à gauche en France ; à droite si `drivesOnRight = false`, pour
  l'Europe). La mesure se fait sur les points du routeur, pas sur les échantillons de 1 km dont les cordes coupent les
  courbes de plus de 150 m. C'est la règle du §6 (9 vrais positifs, 2 faux, 3 manqués sur 156 bornes d'Annecy et
  Royan).
- Le planificateur ne la rend pas inaccessible : elle passe après les autres dans le tri par fenêtre de 2 km et coûte
  15 min de pénalité de choix (`FAR_SIDE_PENALTY_S`), jamais du temps de conduite. Une borne du bon côté gagne donc,
  sauf si elle coûte plus d'un quart d'heure ; le contrôle des détours réels (D2) mesure ensuite la borne retenue.
- Tests : `RouteCorridorFarSideTest` (côté, distance, route lente, circulation à gauche), 1 136 tests `libs/ev` verts.
  Abbeville (60 combinaisons) identique. L'effet sur Annecy et Royan reste à mesurer sur le PC (cartes multiples).

## 13. D3 et D5 dans l'Alpha 5 (20/12)

- **D3** : le contrôle dit maintenant quelle arrivée manque sa marge (`Shortfalls` : à une borne, à la première borne,
  à la destination) et `PlannerPreferences.raisedFor` relève **seulement** cette marge, jusqu'au besoin de l'étape plus
  le manque et un point, jamais au-delà de 30 % (`MAX_RAISED_MARGIN_PERCENT`). Une dernière étape courte ne relève
  plus les marges de toutes les bornes, et une étape vers une borne ne relève plus la réserve de destination. Même
  règle pour l'itinéraire affiché (`TripPreparation`) et les cartes d'itinéraires (`RouteValidation`). Au-delà du
  plafond, le plan est montré serré (au-dessus du plancher) ou le trajet impossible, jamais relâché en silence.
- **D5, règle retenue** : la réserve de destination fait foi pour le planificateur comme pour le contrôle. Une petite
  recharge finale n'est retirée (avec le choix proposé au conducteur) qu'à 5 km ou moins de l'arrivée, la règle
  Hesdin déjà validée. Plus loin, le planificateur la garde au lieu de la retirer puis de la voir revenir plus longue
  après un relèvement de marges (Paris en hiver : 7 min pour arriver à 19 %). La réserve choisie par le conducteur
  est donc respectée et rien n'est relâché sans qu'il le voie. L'autre lecture (proposer le choix à toute distance)
  contredit la campagne 4 (A5 Amiens 30 %) et n'est pas retenue.
- Tests : `Campagne4A5Test` (relèvement par marge, plafond), `ReserveChoiceTest` et `HesdinTopUpTest` inchangés et
  verts, 1 137 tests `libs/ev`. Abbeville identique. Paris hiver et les trajets longs : à rejouer sur le PC.

## 13 bis. D1 par les accès réels (20/12 soir)

- Moteur (fil Maps, 65f2fb1f repris) : `routing::volt::ComputeAccess` route du vrai tronçon amont de l'itinéraire,
  sur la chaussée parcourue, jusqu'à la borne puis de la borne vers l'aval ; détour = aller + retour − itinéraire
  direct. Mesures banc Maps (cartes 261218) : A1 aire Cœur des Hauts-de-France côté Est 95 s, côté Ouest 1 066 s ;
  A16 Vignacourt Est 86 s, Ouest 1 442 s ; 0,1 à 0,2 s par borne.
- Application : `RoutingManager::RequestVoltAccess` / `TakeVoltAccess` (libs/map) calculent sur un **routeur et un
  fil à part**, créés pour le lot : la construction d'itinéraire n'attend jamais, et le routeur principal (non sûr en
  parallèle) n'est pas touché. Le JNI ne fait que convertir. `StationAccess` (libs/ev) n'interroge que les bornes à
  300 m au plus d'un tronçon ≥ 90 km/h, des deux côtés (24 au plus, 3 s pour le lot) ; une réponse trouvée remplace
  le détour estimé (km et temps) et lève le soupçon `farSide` ; sans réponse (trop loin, inaccessible, hors délai)
  l'estimation et la règle des 150 m restent. Seule la préparation du trajet l'utilise ; remplacement de borne,
  cartes d'itinéraires et replanification en route gardent l'estimation (étape suivante si la mesure le justifie).
- Niveaux : développé ; testé automatiquement (`StationAccessTest` dont le choix du planificateur qui suit les
  détours mesurés, 1 140+ tests `libs/ev` verts, C++ compilé hors NDK) ; **pas encore compilé dans une APK, ni mesuré
  sur cartes réelles ni en voiture**. Le journal `VoltNav access: N asked, {statuts}, X ms` donne le surcoût de calcul.
- Cas ouvert (Maps) : un point urbain (50,1065 ; 1,837) rend « inaccessible », non analysé ; sans effet ici (pas de
  route rapide, donc pas interrogé).

## 14. Validation finale demandée par Guillaume (20/12, 17h50 Paris)

À faire avant de valider l'Alpha 5, sur le PC (cartes complètes du démonstrateur), sans bloquer les autres chantiers.
Niveaux distingués partout : développé · testé automatiquement · validé sur cartes réelles · validé en voiture.

| Vérification | État |
|---|---|
| Rejouer les 5 anciens `ROUTE_FAILED` (Beauvais ×2, Paris ×2, Annecy, sans autoroute) | fait au banc (§14.1) : Beauvais et Paris passent ; Annecy sans autoroute aussi avec la PR 211 |
| Avant/après sur Annecy, Royan, Paris, Beauvais, Amiens (arrêts, durée, arrivée, relèvements, échecs) | fait au banc (§14.1) |
| Détours vérifiés dans les deux sens de circulation (aller et retour, aires des deux chaussées) | à voir sur l'émulateur : le banc ne vérifie pas l'accès routier des bornes |
| Surcoût de calcul des nouvelles tentatives (D4, D7 : nombre de plans et de routes par calcul, temps) | nouvelles routes comptées au banc (6 → 11 sur 386 calculs) ; temps à mesurer sur le S26 |
| Pas de recharge inutile ni de trajet trop prudent (arrivée > 20 % avec recharge, marges relevées sans cause) | fait au banc (§14.1) : aucune arrivée au-dessus de 20 % après une recharge |
| D1 par la topologie routière et les accès automobiles réels des bornes (au lieu du côté de la route) | développé + testé auto (§13 bis) ; à mesurer sur le PC (APK, Annecy/Royan, journal `access`) |

### 14.1 Banc des longs trajets (25/12)

420 calculs par moteur (les 7 trajets du démonstrateur, avec et sans autoroute, plusieurs voitures, niveaux et
saisons), mêmes cartes 261223. Le moteur de la 4.5.1 avec le routeur d'avant, puis celui de la 6.1 avec le correctif
des sauts entre cartes (PR 211, pas encore intégrée). Banc sur ordinateur : ni téléphone, ni voiture, ni contrôle de
l'accès routier des bornes, que seule l'app fait.

| | 4.5.1 | 6.1, routeur d'avant | 6.1, PR 211 |
|---|---|---|---|
| Calculs aboutis | 386 | 390 | 420 |
| Échecs | 34 | 30, tous Annecy sans autoroute | 0 |
| Arrivée au-dessus de 20 % après une recharge | 2 sur 196 (26 % au plus) | 0 sur 206 | 0 sur 235 (16 % au plus) |
| Arrivée la plus basse à destination | 13,1 % | 12,4 % | 12,4 % |
| Arrivée la plus basse à une borne | 10,1 % | 10,0 % | 10,0 % |
| Arrêts au plus | 7 | 7 | 7 |

Sur les 386 calculs communs, 242 durées sont à moins d'une minute l'une de l'autre et l'écart moyen est de +1,4 min.
18 trajets gagnent un arrêt, aucun n'en perd. Le plus net est Royan sans autoroute (726 → 740 min en moyenne, jusqu'à
+43 min) : le moteur 6.1 compte plus d'énergie sur les routes lentes, comme les trajets réels l'avaient montré. Annecy
et Royan par l'autoroute ne bougent pas (598,7 → 598,3 min et 538,5 → 540,9 min). Annecy sans autoroute : 675 km,
770 min et 2 à 4 arrêts en moyenne, 52 s de calcul par itinéraire avec bornes sur ordinateur (76 s au plus), donc
encore lent. Le correctif du routeur ne change aucun des 390 autres résultats.

Trois défauts trouvés par ce banc et corrigés :

- un arrêt sans lequel il manquait moins d'un demi-point à l'arrivée était gardé (`StopPruning.holds`, même tolérance
  que `TripPreparation.holds`) ;
- une borne inaccessible présente dans chaque plan refusé restait, parce que la plus éloignée de la route était
  toujours accusée à sa place, jusqu'à l'abandon du trajet : la borne commune aux refus part maintenant en premier
  (`UnreachableStop.suspect`) ;
- le banc lui-même ne finissait pas un trajet dont la vérification retirait le seul arrêt (l'app, si).

## 15. Détour réel des bornes hors voie rapide (27/12/2026)

L'accès routier n'était vérifié que près d'une voie rapide. Une borne en ville, près d'une sortie d'autoroute, gardait son estimation à vol d'oiseau : 2,2 km estimés, 6 km et 11 min en réalité. `StationAccess.toAskAgain` fait aussi vérifier la borne choisie quand elle est à 1 km ou plus de détour, puis le plan est refait avec la réponse (3 tours au plus, donc 3 demandes de plus au routeur au maximum).

Mesure SIMULÉE avec le vrai routeur, accès près des voies rapides mesurés comme dans l'app (e-208 et Kona 48 kWh, 144 calculs de 205 à 220 km, 0 à 10,5 °C, départ à 60, 80, 90 et 100 %) : 21 plus courts, 5 plus longs (3 min quatre fois, 10 min une fois), 1 égal, le reste inchangé ; gain total 102 min. À faire avant de l'intégrer : comprendre les 5 plans plus longs. Temps ajouté au calcul sur téléphone : non mesuré.
