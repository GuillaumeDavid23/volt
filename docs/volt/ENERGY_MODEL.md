# Moteur énergétique `energy-2.1` (Alpha 4.5.3, depuis `energy-2.0` de l'Alpha 4)

Rédigé le 17/12/2026 après l'essai d'un trajet court vers la ville voisine. Branche `alpha4/energy`.

**Statut honnête.** Tout ce qui suit est vérifié par des tests JVM sur des **scénarios synthétiques** (routes construites à la main, conditions choisies). **Rien n'est validé sur route**, ni sur téléphone, ni dans Android Auto. L'objectif d'un écart de 1 à 2 points de batterie à l'arrivée après calibration est un **objectif**, pas un résultat. Aucun coefficient n'a été ajusté pour retrouver un trajet.

## 1. Audit de l'essai : trajet court vers la ville voisine

### 1.1 Les faits

| Donnée | Valeur | Source |
|---|---|---|
| Voiture | Peugeot e-208 2020, 50 kWh bruts, 46,3 kWh utiles, 100 kW | ev-database car 1168 |
| SOH lu (D860) | 90,56 % | OBD2, décodage à une seule source |
| Départ / prévu / réel | 37 % / 34 % / ≈ 30 % | Guillaume |
| Points consommés | 7 affichés, donc **6 à 8** (chaque niveau est arrondi à ± 0,5) | |
| Distance | **≈ 15 km**, pas 25-30 km (voir 1.3) | coordonnées des tests existants |
| Météo | soir d'hiver ; MET Norway donnait 5,8 °C, vent 3,9 m/s ; « 3 °C » d'après la consigne | prévision capturée (`metno_compact_sample.json`) |

### 1.2 D'où venaient les « 3 points »

Pendant la navigation, l'arrivée était calculée par `VoltVehicle.Model.arrivalSoc` : **un seul tronçon** de la distance restante à la **vitesse moyenne** du routeur, avec `EnergyConsumptionEstimator` version `energy-1` :

- consommation = 160 Wh/km (profil `PEUGEOT_E208_2020`, à 90 km/h) × (0,45 + 0,55 × (v/90)²) ; à 60 km/h environ : 0,69 × 160 ≈ 111 Wh/km ; à la vitesse moyenne de la route synthétique (60,5 km/h) ≈ 112 Wh/km ;
- **aucune température** (`TripConditions()` vide : l'arrivée n'en passait jamais), **aucun chauffage**, **aucun dénivelé** (un seul tronçon plat), aucun arrêt ;
- conversion en points avec `RangeEstimator.capacityKwh` : le SOH n'étant pas validé, 46,3 kWh (batterie neuve), 0,463 kWh par point.

Sur 15,5 km : 1,73 kWh / 0,463 = **3,7 points**, affiché 37 → 34 %. Le test `WinterTownTripTest.theLegacyModelReproducesTheOptimisticPrediction` le reproduit.

Le préparateur de trajet (planificateur) utilisait le même modèle avec des tronçons de 1 km (dénivelé compris, coefficient de récupération 60 %) mais lui non plus sans température (`TripConditions()` par défaut dans `VoltTripPrep`).

### 1.3 La distance

Les tests existants placent le départ et la borne d'arrivée à **12,6 km à vol d'oiseau** : la route fait environ 15 km. Le modèle Alpha 3 aurait donné **6,8 points** sur 28 km, pas 3 : la prévision « 34 % » n'est cohérente qu'avec ≈ 15 km. **La distance de 25-30 km de la consigne est donc probablement fausse** ; à confirmer avec le compteur kilométrique du trajet.

### 1.4 Ce que les 7 points réels impliquent

| Énergie d'un point | kWh pour 7 points (6-8) | Wh/km sur 15,5 km |
|---|---|---|
| 46,3 × 0,9056 / 100 = 0,419 kWh (SOH lu) | 2,93 (2,52-3,35) | 189 (163-216) |
| 46,3 / 100 = 0,463 kWh (batterie neuve) | 3,24 (2,78-3,70) | 209 |
| 13,52 / 38 = 0,356 kWh (énergie D865 lue au 1er essai) | 2,49 (2,14-2,85) | 161 |

Soit une consommation **d'hiver** (ev-database : 171 Wh/km en ville par temps froid, 201 en mixte), de 1,5 à 1,9 fois ce que le modèle Alpha 3 supposait.

### 1.5 Capacités e-208 et ce que l'app choisit

| Génération | Brute | Utile | Moteur | Profil VoltNav |
|---|---|---|---|---|
| 2019-2023 (e-CMP) | 50 kWh | 46,3 kWh | 100 kW | `PEUGEOT_E208_2020` (« Peugeot e-208 (2020) ») |
| 2023+ | 51 kWh | 48,1 kWh | 115 kW | `PEUGEOT_E208_2023` (« Peugeot e-208 51 kWh (2023+) ») |

Le garage préremplit avec `GarageVehicle.fromProfile` (id et `catalogId` = id du profil) ; la migration d'avant le garage retient `PEUGEOT_E208_2020`. Le catalogue ouvert propose aussi des entrées OpenEV/ADEME dont la consommation est estimée (WLTP × 1,2) : un véhicule ajouté par ce chemin n'a pas les paramètres physiques publiés et reçoit les **valeurs par défaut de classe** (§3.3). Guillaume doit vérifier dans « Mes véhicules » que sa voiture est bien « Peugeot e-208 (2020) ».

SOH : appliqué seulement s'il est validé (`RangeEstimator.energyKwh`), jamais en plus d'une énergie mesurée. D860 n'est pas validé : l'app compte encore 0,463 kWh par point, ce qui sous-estime de 10 % les points consommés si le SOH lu est juste. Rien n'a changé ici (couche OBD2 hors périmètre).

## 2. Ce qui change

- Nouveau paquet `android/libs/ev/.../energy/` (Kotlin pur, testé en JVM) : `PhysicsEnergyModel`, `VehicleEnergyParams` + `EnergyParamsCatalog`, `EnergyEnvironment`, `EnergyUncertainty`, `Weather.kt` (MET Norway, cache, échantillonnage, défauts saisonniers), `InTripEnergy` (+ `ObservedEnergySource`), `EnergyReport` / `EnergyPrediction`.
- `EnergyConsumptionEstimator` porte deux moteurs : `energy-2.0` quand des paramètres physiques sont donnés, `energy-1` sinon (tests du planificateur, repli). `engineVersion` est exposé.
- `RouteSegment` gagne `headingDeg`, `startS`, `lat`, `lon` (remplis par `RouteCorridor`, valeurs par défaut neutres).
- Le planificateur (`RouteProfile`, `PlanCheck`, détours) compte l'énergie **centrale** et transforme l'écart prudent (`planningMarginKwh`) en marge d'arrivée : `PlannerPreferences.reservePercent` = max(minimum habituel, 5 % + écart de la portion). Un seul mécanisme de prudence (correction après le rejeu de la candidate 2, voir §5).
- `ArrivalEstimate.of(..., prudentSoc)` : le pourcentage affiché reste le central, l'avertissement « arrivée basse » se lève dès que le prudent passe sous la réserve.
- App : `VoltSetup` active le moteur physique (`VoltVehicle.useEnergyModel`), branche la route restante (`VoltVehicle.routeAhead`), l'état de navigation (`setNavigating`), la météo du point courant pour l'apprentissage ; `VoltTripPrep` fixe l'heure de départ et lance la météo ; `VoltWeather.kt` (nouveau) fait les appels réseau ; `DrivingAlertCenter` applique le rapport observé/prévu du trajet. Attribution MET Norway dans « À propos ».
- **Aucun nouveau JNI, aucun fichier amont modifié** : altitude et temps par tronçon viennent de `nativeGetRouteEnergyProfile` (existant, `libs/routing/volt_route_profile.cpp`).

## 3. Modèle physique par tronçon

Tronçons de 1 km (`RouteCorridor`), énergie côté batterie, en Wh, avec sa décomposition.

### 3.1 Équations

Pour un tronçon de longueur L, vitesse v (routeur), dénivelé Δh, durée t = L / v :

- roulement : F_r = m·g·Crr·(1 + 0,006·max(0, 20 − T))·k_pluie, k_pluie = 1,15 à partir de 0,2 mm/h de pluie, puis monte en ligne droite jusqu'à 1,8 à 8 mm/h (forte pluie), **nouveau en 2.2** ; 1,3 en neige. Source : bevolt.com, trois voitures à 110 km/h sur la même route, sèche puis sous une forte pluie, climatisation coupée : +39 à +41 Wh/km (17 à 22 %), contre environ +8 avec 1,15. L'intensité n'y est pas chiffrée : 8 mm/h est le seuil de la pluie forte, et l'entre-deux est une interpolation (https://www.bevolt.com/fr-fr/automobile/top-et-selections/223648-voiture-electrique-quelle-perte-dautonomie-sous-la-pluie/) ;
- air : F_a = ½·ρ(T)·Cd·A·(v + w)·|v + w|, ρ(T) = 101 325 / (287,05 × (T + 273,15)), w = composante du vent de face = 0,7 × vent à 10 m × cos(direction d'où vient le vent − cap) ;
- pente : m·g·Δh ;
- travail aux roues W = (F_r + F_a)·L + m·g·Δh ;
- pertes de transmission à faible charge (onduleur, moteur à vide, réducteur), **nouveau en 2.1** : P₀ × t, P₀ = `driveLossKw` (e-208 1,17 kW, Kona 0,75 kW, défaut de classe 1,17 kW), comptées dans `speed_wh` ;
- si W ≥ 0 : batterie = W / η (η = 0,89 en 2.1, 0,85 en 2.0) × (1 + pertes batterie froide), pertes = 0,5 %/°C sous 20 °C de batterie, 15 % au plus ;
- si W < 0 : batterie = W × η_r × d(T_batt) (η_r = 0,70, d = 1 − 2 %/°C sous 10 °C, ≥ 0,5), plafonné à P_regen_max × d × t ;
- ralentissements (le routeur ne donne pas les carrefours) selon la vitesse : nombre par km et vitesses haute/basse relatives à la moyenne (ville < 35 km/h : 2/km de 1,4 v à l'arrêt ; village < 55 : 1/km de 1,3 v à 0,3 v ; route < 75 : 0,4/km de 1,2 v à 0,5 v ; voie rapide < 95 : 0,15/km de 1,15 v à 0,5 v ; autoroute : 0,05/km de 1,1 v à 0,7 v). Énergie cinétique ½·1,05·m·(v_h² − v_b²) / η, dont 75 % du freinage récupéré à η_r ;
- auxiliaires : (0,25 kW + clim) × t ; chauffage sous 16 °C = min(P_max, 0,08 kW/°C × (21 − T)) / COP ; climatisation au-dessus de 24 °C = 0,12 kW/°C ; COP = 1 (résistif) ou 2,0 + 0,07·T borné à [1,3 ; 3] (pompe à chaleur) ; chauffage **inconnu** (2.1, e-208 : pompe à chaleur en option selon la finition) = moyenne des deux consommations électriques, COP = 2 / (1 + 1/COP_pac) ;
- mise en température de l'habitacle au départ (premier tronçon d'un trajet, voiture garée) : 0,025 kWh/°C × (21 − T) / COP ; en guidage, ce qui en reste est compté sur les 10 premières minutes (ordre de grandeur), pour que l'arrivée parte du chiffre de la préparation ;
- température batterie inconnue : air + 5 °C (la température D877 n'est pas validée).

### 3.2 Contributions (`EnergyContributions`, Wh)

`speed_wh` (roulement + air à 20 °C, sec, sans vent), `elevation_wh` (montées), `regen_wh` (descentes et freinages rendus, négatif), `aux_wh` (base, chauffage/clim, mise en température), `temp_wh` (air plus dense, pneus froids, pertes et récupération réduite de la batterie froide), `wind_wh`, `weather_wh` (pluie, neige), `urban_wh` (relances), `calibration_wh` (correction apprise). Leur somme est exactement le total (test `contributionsAddUpToTheTotal`).

### 3.3 Paramètres et sources

| Paramètre | e-208 2020 / 2023 | Source | Défaut de classe |
|---|---|---|---|
| Masse | 1530 kg (UE, conducteur compris) | ev-database 1168 / 1836 | masse du profil |
| Cd × A | 0,33 × 2,25 = 0,74 m² | evkx.net (e-208 50 kWh gen1) | 0,72 m² |
| Crr | 0,009 | ordre de grandeur des étiquettes pneus B-C | 0,010 |
| η traction / récupération | 0,89 / 0,70 (2.0 : 0,85) | 0,97 onduleur × 0,95 moteur × 0,97 réducteur, ordres de grandeur publiés | idem |
| Pertes à faible charge P₀ | 1,17 kW | **calée** pour retrouver la consommation WLTP officielle côté batterie (ev-database : 136 Wh/km TEL, 139 TEH) sur les quatre phases WLTC à 23 °C ; Kona 0,75 kW sur 128 Wh/km | 1,17 kW (prudent) |
| Récupération max | 50 kW | hypothèse prudente (non publiée) | 50 kW |
| Chauffage | **inconnu** (moyenne résistif / pompe) depuis la 2.1 | ev-database 1168 la dit « standard », fiches-auto.fr (e-208 2019) « en option » : les sources se contredisent — réglable par véhicule dans **Garage > Modifier** (« Chauffage de l'habitacle » : je ne sais pas / pompe à chaleur / sans pompe à chaleur, `GarageVehicle.heater`, null = valeur du catalogue) ; la e-208 de Guillaume n'en a pas (20/12) | résistif |
| Auxiliaires, pertes habitacle, mise en température | 0,25 kW, 0,08 kW/°C, 0,025 kWh/°C | ordres de grandeur, documentés dans `VehicleEnergyParams` | idem |

Fiches par véhicule (chaque paramètre avec sa source et son statut, hypothèses, modèle contre références par vitesse et température) : [`vehicles/PEUGEOT_E208_2020.md`](vehicles/PEUGEOT_E208_2020.md), [`vehicles/KONA_SX2_48.md`](vehicles/KONA_SX2_48.md). Test `ReferenceConsumptionTest`.

**Pourquoi la 2.1 (contre-expertise du 20/12)** : la 2.0 sous-estimait le cycle WLTP officiel de 15 % (e-208 : 116 Wh/km contre 136) et de 8 % (Kona), et la ville douce de 10 à 20 %, alors qu'elle tombait juste sur autoroute. Un écart qui grandit quand la vitesse baisse est la signature d'une perte proportionnelle au **temps**, pas à la distance : les pertes de l'électronique et du moteur à faible charge, absentes de la 2.0. P₀ est le seul paramètre calé, sur une donnée officielle (WLTP), jamais sur les trajets de Guillaume ; tous les contrôles d'autoroute et les mesures publiées (`ReferenceConsumptionTest`) restent dans leurs tolérances. Test `EnergyParamsWltpTest`.

Contrôle **sans ajustement** contre ev-database (e-208, 110 km/h, valeurs 2.0) : le modèle donne 188 Wh/km à 20 °C (ev-database : 189 en doux) et 255 Wh/km à −10 °C (244 en froid). Test `e208HighwayIsNearEvDatabaseWithoutFitting` (tolérances 8 et 12 %).

Consommation du modèle **2.0**, e-208, plat, trajet déjà commencé (Wh/km ; la 2.1 ajoute P₀/v, soit +39 Wh/km à 30 km/h, +23 à 50, +9 à 130, et retire environ 4,5 % par le rendement) :

| v (km/h) | −10 °C | 0 °C | 3 °C | 10 °C | 20 °C |
|---|---|---|---|---|---|
| 30 | 192 | 144 | 134 | 117 | 102 |
| 50 | 193 | 156 | 148 | 134 | 122 |
| 80 | 190 | 162 | 156 | 143 | 131 |
| 90 | 215 | 186 | 179 | 166 | 153 |
| 110 | 255 | 226 | 218 | 203 | 188 |
| 130 | 320 | 286 | 278 | 259 | 241 |

Pas de « facteur hiver » : la température vient d'une donnée (mesure de la voiture, prévision, ou défaut saisonnier marqué comme tel) et agit par la physique.

### 3.4 Résultat sur le trajet court vers la ville voisine (synthétique)

Route synthétique de 15,5 km (village, D-routes à 80-85 km/h sur le plateau entre Authie et Canche, +85 m / −90 m, village, rues de Hesdin), 3 °C, habitacle froid au départ, pompe à chaleur :

| Contribution | Wh |
|---|---|
| vitesse | 1 463 |
| montées | 417 |
| descentes et freinages rendus | −535 |
| auxiliaires (dont mise en température) | 434 |
| froid (air, pneus, batterie) | 224 |
| relances | 520 |
| **total** | **2 522**, soit **6,0 points** (0,419 kWh/point) ; prudent 2,80 kWh = 6,7 points |

Avec chauffage résistif : **7,1 points**. Avec 5,8 °C (prévision MET Norway) : 5,7 points. Sur 28 km : 10,5 points (ce qui confirme que 28 km ne correspond pas à l'observation).

Lecture honnête : la physique explique la plus grande partie de l'écart (3,7 → 6,0 points) sans coefficient de trajet, mais tombe **en bas** de la fourchette observée (6-8). Le point restant peut venir du type de chauffage, de vitesses réelles plus hautes que celles du routeur, de la batterie froide (D877 non validé), ou d'un point de SOC qui vaut plus que 0,419 kWh. Seuls des trajets mesurés (compteur d'énergie OBD2 de l'autre chantier) trancheront. Le modèle n'a **pas** été ajusté pour atteindre 7.

## 4. Altitude, vitesses et météo

- **Altitude** : `nativeGetRouteEnergyProfile` renvoie pour chaque point de route la distance, le temps et l'altitude des cartes hors ligne (`RouteSegment` d'Organic Maps). `RouteCorridor.hasAltitudes` dit si la carte en avait ; sans altitude, l'incertitude s'élargit.
- **Vitesses** : temps du routeur par tronçon (vitesses par segment d'OSM). La classe de route n'est pas exposée par le JNI : elle est **déduite de la vitesse**, honnêtement, pour les ralentissements et les bandes d'apprentissage. Trafic temps réel : non branché (le chantier trafic ne modifie pas les temps du routeur).
- **Météo** : MET Norway Locationforecast 2.0 *compact* (api.met.no), données CC BY 4.0, usage commercial permis avec attribution ; User-Agent `VoltNav/<version> github.com/GuillaumeDavid23/volt`, sans adresse e-mail.
  - points demandés : départ, puis un point tous les 50 km, et l'arrivée (`RouteWeatherPlan`) ; 15 points pour départ rural → Royan, 1 ou 2 pour un trajet local, 20 au plus ; **jamais un appel par tronçon** ;
  - chaque point est ramené au **centre d'une maille de 0,1°** (≈ 10 km) avant l'envoi : ni le départ ni l'arrivée exacts ne partent ;
  - cache disque `volt_weather_cache.txt` par maille et par heure, redemandé après 2 h, heures passées de plus de 6 h effacées ; réutilisé entre recalculs et trajets ;
  - lecture : température, vent (force, direction), pluie de l'heure suivante (ou des 6 h suivantes ÷ 6) ; heure de passage = départ + temps du routeur ; prévision à moins de 40 km et 3 h ;
  - hors ligne : dernière prévision gardée (`CACHED_FORECAST` au-delà de 3 h), sinon **défaut saisonnier** (normales mensuelles du nord de la France, −3 °C la nuit), marqué `SEASONAL_DEFAULT` dans le rapport et élargissant la marge ;
  - la navigation n'attend jamais la météo : le plan est calculé tout de suite (cache ou défaut), la prévision sert aux calculs suivants (arrivée en navigation, alertes, plan suivant).
- **Température lue sur la voiture** (règle du 17/12 soir, `energy/OutsideTemperature.kt`) : une lecture est **fiable et récente** quand elle vient de la voiture (`DataOrigin.MEASURED` : OBD2 ou hôte Android Auto ; jamais simulée, saisie ni estimée), qu'elle est comprise entre −35 et 50 °C (−40 °C est la valeur d'un capteur en défaut) et qu'elle a au plus **10 min** (et pas plus de 5 s dans le futur). Une lecture fiable l'emporte sur la prévision pour les tronçons parcourus dans les **30 min** qui suivent la lecture (≈ 30-60 km) ; au-delà, la prévision l'emporte ; sans prévision, la lecture est reportée et marquée `MEASURED_EXTRAPOLATED` (part d'incertitude 8 %, contre 5 % pour une mesure près de la voiture et 4 % pour une prévision fraîche), jamais présentée comme mesurée là-bas. Une lecture non fiable est ignorée partout (autonomie comprise : la bande reste « modèle seul »). Aujourd'hui **aucun producteur ne remplit `outsideTempC`** (le PID D434 n'est pas ajouté : il changerait l'empreinte du profil) : la règle est prête et testée (`OutsideTemperatureTest`), sans effet sur l'app tant qu'aucune source n'existe.

## 5. Incertitude, prudence et recalcul en trajet

- Part d'incertitude (≈ un écart-type, `EnergyUncertainty`) : paramètres publiés 10 %, défauts de classe 18 % (réduits par l'apprentissage en √(150 / (150 + km appris)), 4 % au moins), météo prévue 4 %, en cache 6 %, mesurée 5 %, défaut saisonnier 12 %, sans altitude 5 %, combinées en somme quadratique. Ces parts sont des **choix de VoltNav**, à revoir avec les trajets mesurés.
- Prévision prudente = centrale × (1 + part) ; l'écart (prudente − centrale) d'une portion entre deux recharges est sa **marge d'incertitude**.
- Planification : **un seul mécanisme de prudence**. Chaque portion compte l'énergie centrale ; la marge à l'arrivée (borne ou destination) est le plus grand de deux nombres : le minimum habituel (10 % à une borne, 15 % à la destination) ou 5 % plus l'écart de la portion. La candidate 2 additionnait les deux (énergie prudente **et** minimum complet) : sur un Royan synthétique de décembre (681 km, 118 km/h, défaut saisonnier), 5 recharges et 543 min, contre 4 et 499 min avec l'ancien moteur. Avec un seul mécanisme : 5 recharges et 512 min. Les 13 min restantes viennent du froid (233 Wh/km au centre contre 218) et d'un écart d'environ 16 points sur les portions de 130 km : c'est physique, pas un empilement. Non vérifié sur route. Un contrôle de route raté relève les deux nombres (`marginRaisePercent`), pour que la relance ait toujours un effet. Le plancher dur du contrôle (5 %) porte sur l'arrivée prudente (centrale − écart). Les niveaux affichés dans le plan sont maintenant les centraux.
- En navigation (`InTripEnergy`) : à chaque lecture, énergie réellement perdue contre énergie prévue pour la distance parcourue. **Partage de l'écart entre ses causes (Alpha 6)** : l'écart observé − prévu est réparti selon la taille attendue de trois causes. (a) Un biais durable de la prévision (20 % à 1 sigma) : seul prolongé au reste du trajet, et moins quand la suite n'est pas le même type de route (35 % du biais est supposé propre au type de route, déduit de la vitesse ; 80 % quand la voiture consomme **moins** que prévu, et ce qui a été économisé en ville ne compte pas pour l'autoroute parce qu'un peu d'autoroute a suivi : sinon un début lent faisait monter l'arrivée de 4 points avant l'autoroute, essai `aSlowStart` de la campagne). (b) Le bruit local (0,16 kWh par racine de kWh, mesuré au compteur U × I sur les cinq trajets du corpus : 0,14 à 0,17) : déjà dans la batterie, il ne se répète pas. (c) Le retard de la jauge (`GaugeBehaviour`, s'efface sur 3,25 points roulés) : le niveau affiché peut baisser trop lentement pendant les premières minutes puis rattraper ; ce qu'il cache encore est retiré de l'arrivée. **Propre à chaque voiture** : une voiture inconnue part d'un doute de 1 point dans un seul sens (niveau qui baisse trop lentement), que ses propres trajets mesurés remplacent ; un niveau qui baisse plus vite que prévu est compté comme une vraie dépense, sauf si les trajets de cette voiture ont montré l'inverse ([étude](reviews/BATTERIE_PAR_VEHICULE.md)). Ces tailles sont des ordres de grandeur, pas un réglage sur un trajet : les doubler ou les diviser change peu le rejeu. **Choix de la preuve selon son bruit réel (4.5.3)** : (1) niveau OBD2 fin (lu au centième, pas de 0,25 point vus : e-208) ; l'arrivée étant en points, la capacité s'annule presque (seule la part non prolongée la garde) ; (2) sinon compteur U × I s'il couvre 80 % du temps **et** que son incertitude d'échantillonnage (`sigmaKwh`, somme quadratique de |ΔP|·Δt/2 par intervalle) est sous 10 % de ce qu'il a compté + 0,05 kWh (sans retard de jauge ; multiplié par le facteur de niveau du §6 pour être comparé à la prévision) ; (3) sinon niveau entier ou saisi, avec 0,5 point de bruit de lecture en plus de sa propre erreur. U et I de la e-208 sont lus toutes les 2 s (20 s avant la 4.5.3 : ±0,6-0,75 kWh sur un trajet réel) ; borné à [0,7 ; 1,8]. Un nouvel itinéraire garde ce qui a été appris ; une recharge repart de zéro, reconnue par rapport au niveau **le plus bas** de la fenêtre (comparée au seul niveau de départ, partir à 100 % et quitter la borne à 90 % passait pour une économie d'énergie). L'apprentissage durable suit la même règle, et un niveau saisi pendant ou juste après une recharge n'apprend rien du trajet jusqu'à la borne. L'arrivée centrale et la prudente (marge de la préparation, réduite seulement quand les km observés en disent plus sur la suite : quelques km lents ne rendent pas l'autoroute certaine, plus l'erreur de lecture : 2 points pour un niveau saisi) sont recalculées à chaque lecture sur la **route restante** (pentes, vitesses, météo).
  **Surconsommation masquée, corrigée (23/12/2026).** Un quart de dépense en plus était visible à 72 % à mi-parcours, contre 86 % avec l'Alpha 5 (moyenne des cinq trajets d'origine, niveau fin ; 50 % : seule l'énergie déjà brûlée se voit). Cause principale : le doute sur la jauge jouait dans les deux sens, une vraie dépense passait en partie pour une erreur de jauge et était rendue à l'arrivée (seul, ce point ramène à 84 %). Cause secondaire : le bruit local, supposé plus fort que mesuré.

  | Cinq trajets d'origine, niveau fin | Alpha 5 | Alpha 6 figée | corrigée |
  |---|---|---|---|
  | Surconsommation de 25 % visible à mi-parcours | 86 % | 72 % | **88 %** |
  | Écart moyen en route (points) | 1,19 | 1,14 | 1,11 |
  | Pire écart affiché (points) | 4,37 | 2,78 | 2,83 |
  | Allers-retours (points) | 7,98 | 1,79 | 3,99 |

  Prix de la correction : l'affichage bouge plus que dans la version figée, deux fois moins que dans l'Alpha 5. Première annonce inchangée (2,6 points). Rejeu sur ordinateur, d'une seule voiture.
- **Changement d'itinéraire en trajet** : un itinéraire reconstruit (nouvelle destination, arrêt ajouté ou retiré, recalcul) est annoncé par l'app (`VoltVehicle.routeChanged()`, écouteur de route construite) ; la correction clôt alors sa fenêtre à la dernière lecture sur l'ancien itinéraire. Sans annonce, une énergie restante qui **baisse** de plus de 2 kWh et de plus de 3 fois ce que la batterie a perdu depuis la lecture précédente est aussi traitée comme un nouvel itinéraire (destination plus proche) ; avant, ces kWh comptaient comme roulés et écrasaient le rapport observé/prévu. Seule la portion roulée sur chaque itinéraire est comparée.
- **Affichage stable (4.5.3, `SteadyArrival`)** : en guidage, l'arrivée centrale et la prudente affichées ne changent que si elles bougent d'au moins 0,6 point ; une valeur proche de x,5 n'alterne plus entre deux chiffres, ni l'état « arrivée basse » à la réserve. Un nouvel itinéraire ou un nouveau trajet reprend le chiffre suivant tel quel ; les aperçus et comparaisons ne sont jamais retenus.
- **Même correction partout en trajet** : pendant le guidage, `VoltVehicle.planningEstimator` (suite du trajet après une recharge, niveau à viser, autre borne) applique le rapport observé du trajet, comme l'arrivée affichée. En préparation il vaut 1. Sans cela, le contrôle après recharge et le guidage annonçaient deux arrivées différentes.
- **Trajet interrompu** (`TripMemory`) : changer les arrêts, arrêter puis relancer le guidage ou fermer VoltNav n'efface plus la consommation observée. Elle compte pour la même voiture et la même destination pendant 2 h, et pour une autre destination pendant 10 min seulement si la voiture consomme plus que prévu. Avant, l'arrivée remontait au modèle seul (10 puis 16 % sur émulateur). Une recharge pendant le guidage la garde aussi (47 au lieu de 42 % sur émulateur) ; un niveau saisi qui remonte de 15 points au plus sans recharge suivie est une correction, et ce que l'ancien niveau montrait est oublié. Référence indépendante du moteur : `TripMemoryTest`.
- **Fourchette** : la prudente reste interne (alertes, planification). Aucune fourchette n'est affichée au conducteur en 4.5.3 : sa largeur (parts d'incertitude du §5) n'est pas encore calibrée sur assez de trajets mesurés pour être affichée comme une plage fiable.
- Si l'arrivée prudente passe sous la réserve : l'écran principal passe en « arrivée basse » (le pourcentage affiché reste le central) et les alertes de recharge existantes (`ChargeOutlook`, qui reçoivent maintenant le rapport observé/prévu) prennent le relais pour proposer une recharge. Les arrêts du conducteur ne sont jamais retirés ; aucun arrêt n'est modifié automatiquement en roulant.
- Écran secondaire : `VoltVehicle.energyReport(segments, elevationKnown)` renvoie un `EnergyReport` en lecture seule (prévision, contributions, sources et replis, état de calibration, version du moteur, correction en trajet). L'écran « labo » est à construire par un autre chantier.

**Niveau suivi sans OBD2 (29/12/2026)** : entre deux niveaux saisis, chaque tronçon parcouru est compté comme l'itinéraire le compte (`VoltVehicle.followedKwh`, `FollowedRoad`) : heure et lieu du passage, prévision et vent selon le cap, pente de l'itinéraire, chauffage du départ. Avant, il était compté sur route plate, sans vent, à la température habituelle de la saison. Les jours de vent de face, le niveau baissait donc moins vite que prévu, et l'arrivée prenait cet écart pour une voiture économe. L'apprentissage compare la consommation à cette même énergie. Un niveau saisi ou suivi ne réduit plus le doute de l'arrivée prudente : il vient du modèle, son accord avec le modèle ne prouve rien. **Limites** : à l'arrêt, le chauffage n'est pas compté ; sans itinéraire, les pentes sont ignorées. Tests `LeavingAChargerWithoutObdTest`.

**À l'arrêt en guidage (2.2)** : aux feux, dans une file ou à un péage, le chauffage ou la climatisation et l'électronique continuent. Le niveau suivi les compte (`VoltVehicle.standingKwh`) pour le temps que la distance n'explique pas à 5 km/h, soit environ 0,1 à 0,3 kWh pour 5 minutes par grand froid. Le compte s'arrête après 5 minutes sans rouler (voiture probablement coupée) et pendant une recharge. Une longue attente contact mis, chauffage allumé, n'est donc comptée que pour ses 5 premières minutes, et rien ne l'est hors guidage : VoltNav ne sait pas si la voiture est allumée. Un niveau saisi au départ corrige tout.

## 6. Apprentissage par véhicule

- Une fenêtre (entre deux niveaux fiables, ≥ 20 km et ≥ 8 points, comme avant) devient un `CalibrationSample` : rapport énergie réelle / modèle **brut** (sans correction), km, vitesse moyenne de roulage, température et pluie du moment (prévision au point courant).
- Facteur global = médiane pondérée par les km des fenêtres retenues, rétrécie vers le modèle physique : 1 + (médiane − 1) × km / (km + 100). Fenêtre aberrante (au-delà de 3 écarts absolus médians, dès 4 fenêtres ; ou rapport hors [0,6 ; 1,6]) ignorée. Pas de plus de 0,15 par fenêtre, facteur borné à [0,75 ; 1,6]. 40 fenêtres gardées.
- **Consommation et batterie froide apprises à part (Alpha 6)** : quand le compteur U × I couvre au moins 95 % du roulage de la fenêtre, le rapport se coupe en deux. *Consommation* = énergie mesurée / modèle : c'est elle qui alimente le facteur global et les bandes. *Facteur de niveau* = baisse du niveau / énergie mesurée : il dépend de la **température de la batterie** et s'apprend par véhicule (moyenne pondérée par les km et par la proximité de température, ± 6 °C, rétrécie vers 1 avec 30 km d'a priori, bornée à [0,8 ; 1,5]). Aucune pénalité de froid n'est codée en dur : sans fenêtre mesurée, le facteur vaut 1. Les fenêtres plus anciennes (sans compteur) sont divisées par le facteur de niveau de leur température, donc rien n'est compté deux fois. La température lue (D877) reste **non validée** : elle sert seulement à comparer entre eux les trajets d'une même voiture, jamais à l'affichage ni à la physique. Sans lecture : température extérieure + 5 °C.
- Bandes : vitesse (ville < 45, route < 75, voie rapide < 100, autoroute), température (< 2, < 10, < 20, au-delà), pluie ; chaque bande ajuste le facteur global avec un a priori plus fort (80 km) et seulement avec 30 km de données dans la bande. **Depuis la 4.5.3**, les bandes sont ajustées l'une après l'autre (vitesse, puis température sur ce que la vitesse n'explique pas, puis pluie) : un historique où les trajets froids étaient aussi les trajets de ville ne compte plus deux fois le même surplus (test `correlatedBandsAreNotCountedTwice`).
- **Confiance** (4.5.3, `LearnedConsumption.confidence`) : aucune tant que l'apprentissage n'est pas actif ; élevée si la médiane apprise pèse au moins 3/4 du facteur (300 km de fenêtres retenues) et que les fenêtres s'accordent à 8 % près en moyenne ; moyenne dès la moitié (100 km) ; faible sinon. Affichée dans Garage > Modifier, avec **Réinitialiser l'apprentissage** (confirmation, jamais automatique).
- **Version** : la 2.1 change le modèle ; un facteur appris contre la 2.0 compensait en partie les pertes que la 2.0 oubliait. Il est gardé en `legacyFactor` et **non appliqué** ; l'apprentissage repart du modèle 2.1.
- **Passage de 2.1 à 2.2** : avant la 6.2, une fenêtre sans adaptateur ou avec était comparée à une route plate, sans vent, à la température de saison. Elle l'est maintenant à la route vraiment parcourue. Rien n'est effacé : les anciennes fenêtres restent dans le garage (`earlier`) et s'en vont à mesure que de nouvelles arrivent.
  - La baisse du niveau par batterie froide, mesurée par U × I, ne dépend pas du moteur : elle continue de s'appliquer.
  - Une consommation apprise **supérieure** au modèle sert de point de départ, qui s'efface avec les km comme le chiffre du tableau de bord. Les fenêtres roulées sous la pluie n'y comptent pas : la 2.1 comptait trop peu la pluie, la 2.2 la compte, et elle y serait deux fois.
  - Une consommation apprise **inférieure** n'est pas appliquée : elle pouvait venir du vent dans le dos ou d'une descente. La voiture réapprend en 2 fenêtres et 40 km.
- **Capacité** : le facteur appris porte sur l'énergie par point de niveau (capacité × consommation) ; c'est ce que l'arrivée en points utilise, une capacité fausse est donc absorbée sans biais. Aucune capacité n'est apprise séparément en 4.5.3 : l'énergie restante OBD2 reste bloquée (décision du 19/12) et la capacité par U × I ne sera recoupée qu'avec plusieurs fenêtres à 2 s concordantes.
- Sans OBD2 : les niveaux saisis au départ, aux arrêts et à l'arrivée alimentent l'apprentissage comme avant, marqués « estimé ».
- **Exclusions** (`ConsumptionLearner`, tests `CalibrationExclusionTest`) : une fenêtre compare l'énergie réellement perdue à l'énergie du modèle **pour la distance que le GPS a vue**, jamais à une prévision de trajet : une navigation annulée ou une destination changée ne la biaise pas (comparaison sur la seule portion roulée). Elle est écartée quand un niveau n'est pas fiable (estimé, simulé, non vérifié), quand la voiture a chargé, quand un tronçon a roulé plus de 5 min sans GPS, quand le GPS a manqué **plus de 10 % du temps** de la fenêtre (petits trous additionnés, nouveau), ou quand le rapport est absurde. Les fenêtres ne vivent qu'en mémoire : un arrêt forcé du processus clôt la fenêtre ouverte (le premier niveau après redémarrage en ouvre une nouvelle ; une estimation reprise n'en termine jamais une).
- **Pas de surcorrection** (vérifié par test) : un seul trajet, même à +55 %, déplace le facteur de 0,15 au plus et n'est **pas appliqué** (actif après 2 fenêtres et 40 km) ; ensuite médiane pondérée rétrécie vers la physique, aberrants écartés, facteur borné à [0,75 ; 1,6].
- Persistance : `volt_garage.json`, clé `learned` versionnée (`engine`, `samples`, `legacyFactor`). **Migration** : un facteur appris contre `energy-1` est gardé en `legacyFactor`, **non appliqué** (il compensait le froid, le chauffage et les pentes que le nouveau modèle compte déjà) ; l'apprentissage repart du modèle physique. Le facteur global d'avant le garage (Alpha 2) suit le même chemin.

## 7. Tests (tous synthétiques)

Nouveaux tests JVM (`libs/ev/src/test/.../energy/`) : physique (somme des contributions, ev-database sans ajustement, hiver, 130 km/h, ville, pentes, vent de face et arrière, pluie et neige, batterie froide, mise en température, pompe à chaleur, défauts de classe), trajet court vers la ville voisine, météo sur la réponse MET Norway capturée le 17/12 (lecture, cache, échantillonnage, défauts), calibration (rétrécissement, aberrants, bandes, migration, fichier garage), recalcul en trajet (consommation plus forte, arrondi, nouvel itinéraire, recharge, compteur), planification (prudence, Amiens, Royan sur le pack IRVE réel, hiver ≥ doux en arrêts), `VoltVehicle` en moteur physique (route restante, SOH 80 %, niveau saisi sans OBD2). Les tests existants (Amiens, Royan, planificateur, apprentissage, audit d'autonomie) restent verts. Précision par véhicule (`ReferenceConsumptionTest`, 18/12) : e-208 2020 et Kona contre ev-database (modélisé) et des essais mesurés à 90-130 km/h et −10 à 23 °C, sur tronçons plats synthétiques, détail dans `vehicles/`.

## 8. Points ouverts

1. Confirmer la distance réelle du trajet court vers la ville voisine et ~~le type de chauffage de la e-208 de Guillaume~~ : résistif (sans pompe à chaleur, réponse du 20/12, réglé dans le Garage).
2. Valider sur route : relever pour chaque trajet départ, arrivée, distance, température ; comparer avec `EnergyReport`.
3. ~~Brancher le compteur d'énergie OBD2~~ fait le 17/12 : `MeasuredEnergySource` (énergie dérivée U × I, nulle tant que le signe du courant est inconnu) est posé sur `VoltVehicle.tripEnergy.meter` par `VoltSetup` quand l'OBD2 est actif. Le signe n'étant établi qu'en cours de trajet (`CurrentSignDetector`, 2 points de baisse et 5 min de mesure), le premier tronçon se compte toujours sur la baisse de SOC ; dès que le compteur répond (couverture ≥ 80 %), ce tronçon est clos et le compteur prend le relais (`InTripEnergy`, test `MeasuredEnergyInTripTest`). Le rapport du moteur alimente le laboratoire énergétique (`EnergyLabViews`). Non essayé en voiture.
4. La prévision météo n'arrive qu'après le premier plan d'un itinéraire jamais vu : le plan suivant (ou le recalcul en navigation) l'utilise. Replanifier à l'arrivée de la météo reste à décider (risque de clignotement).
5. Paramètres sans source spécifique : Crr, rendements, récupération max, auxiliaires, pertes habitacle. À calibrer par les trajets mesurés, jamais par un trajet isolé.
6. Kona Electric 48 kWh (2e génération) : paramètres sourcés depuis le 18/12 (`EnergyParamsCatalog.HYUNDAI_KONA_SX2_48`, origine `PARTLY_PUBLISHED`, incertitude 14 % au lieu de 18 %). Masse 1 690 kg et dimensions 1 825 × 1 575 mm (ev-database car 1829), Cd 0,27 (communiqué Hyundai « All-new Kona », 2023). Aucune surface frontale publiée : 1,825 × 1,575 × 0,85 = 2,44 m² est une **estimation** (Cd·A ≈ 0,66 au lieu de 0,72). Pompe à chaleur selon pays et finition : chauffage résistif (cas prudent) tant que le conducteur ne peut pas le dire. Contrôle : 186 Wh/km à 110 km/h et 15 °C contre 179 publiés par ev-database (défauts de classe : 202). Courbe DC inchangée (50 kW moyens jusqu'à 80 %, alignée sur 10-80 % en 41-43 min de Hyundai et ev-database) : la seule courbe détaillée trouvée (evkx.net, 75 kW crête) est une estimation, pas une mesure. Les autres véhicules du catalogue ouvert gardent les défauts de classe. Tests `KonaParamsTest` et `ReferenceConsumptionTest`, enquête `project-files/site/moteur/KONA_PARAMETRES.md`, fiche [`vehicles/KONA_SX2_48.md`](vehicles/KONA_SX2_48.md) (sources, hypothèses, écarts : ±12 % partout sauf Kona 65 kWh à 90 km/h et 12 °C, +14 % du côté prudent). À valider sur le Kona de Guillaume (phase C du protocole OBD2).
7. La température batterie (D877) et le SOH (D860) restent hors du modèle physique et de l'affichage tant que leur décodage n'est pas validé ; D877 ne sert qu'à ranger les fenêtres d'apprentissage (§6).
8. Aucune source de température extérieure n'alimente encore `BatteryState.outsideTempC` (§4).

## 9. Une seule capacité (`BatteryCapacity`)

`android/libs/ev/.../BatteryCapacity.kt`. Toutes les conversions kWh ↔ points passent par `BatteryCapacity.of(capacité utile nominale, lecture)` :

| Grandeur | Champ | Source |
|---|---|---|
| Capacité brute | `grossKwh` | catalogue, affichage seulement, jamais dans un calcul (nulle aujourd'hui : non renseignée dans les profils) |
| Capacité utile nominale | `nominalUsableKwh` | catalogue (`VehicleProfile.usableCapacityKwh`, batterie neuve) |
| Capacité effective validée | `effectiveKwh` | énergie lue et vérifiée (`EnergyCheck`) ÷ niveau × 100 → `MEASURED_ENERGY` (« measured ») ; sinon nominale × SOH validé → `SOC_AND_HEALTH` (« validated_soh ») ; sinon nominale → `SOC_AND_NEW_CAPACITY` (« catalogue »). **Jamais au-dessus de la nominale.** |
| SOH | `appliedSohPercent` | renseigné seulement quand il a servi (`SOC_AND_HEALTH`). Jamais appliqué sur une énergie mesurée, jamais transmis aux consommateurs (ils reçoivent `effectiveKwh`) |
| Énergie disponible | `availableKwh(lecture)` | niveau × effective (l'énergie vérifiée elle-même quand la lecture en a une) |

Une estimation de `SocEstimator` porte la capacité de la lecture fiable d'où elle part (`BatteryState.capacity`), si bien que ses points valent les mêmes kWh que ceux de l'autonomie et de l'arrivée.

| Consommateur | Avant | Après |
|---|---|---|
| Autonomie (`RangeEstimator`, tableau de bord) | énergie mesurée / niveau × nominale × SOH / niveau × nominale, sans plafond | `BatteryCapacity.availableKwh` (mêmes règles, effective plafonnée à la nominale) |
| Niveau estimé (`SocEstimator`) | **nominale** (écart du §6.5 de la contre-expertise) | effective de la lecture d'ancrage, portée par l'estimation |
| Apprentissage (`ConsumptionLearner`) | `RangeEstimator.energyKwh` (nominale × SOH ou mesurée) | `BatteryCapacity` (identique, plafond compris) |
| Arrivée en navigation (`VoltVehicle`, `InTripEnergy`) | `RangeEstimator.capacityKwh`, sans plafond | effective |
| Labo énergétique (`EnergyReport.kwhPerPoint`) | `capacityKwh`, sans plafond | effective |
| Planificateur, contrôle de route, recalcul après recharge, itinéraires comparés, remplacement de borne | `planningProfile()` = min(capacityKwh, nominale) | `planningProfile()` = effective (inchangé en valeur) |
| Première borne (`VoltTripInputs` → `FirstCharger`) | nominale | effective (`planningProfile`) |
| Alertes de recharge (`DrivingAlertCenter` → `ChargeOutlook`) | nominale | effective (`planningProfile`) |
| kWh des arrêts pour le coût (`VoltChargeOffer`) | nominale | capacité du plan (`profileOfPlan`) |
| Énergie de départ du coût (`VoltRouteCost`) | niveau × nominale | `VoltVehicle.capacity().energyAtKwh` |
| Durée de validité d'un niveau saisi en roulant | nominale | effective |
| Télémétrie `trip_start` | `usable_kwh` (nominale), `soh_pct` brut | en plus `effective_kwh`, `capacity_source`, `applied_soh_pct` |
| `EnergyCheck` (plausibilité 50-105 %) | nominale | nominale (voulu : référence catalogue) |
| Clé de trajet (`TripKey`), `session_start.usable_kwh`, ligne « base SOH » du labo OBD2 (D860 non validé, affichage) | nominale | inchangé (identité ou affichage, aucun calcul) |

Test `BatteryCapacityTest.noConsumerAppliesTheSohTwice` : avec un SOH validé de 80 %, le profil de planification, l'autonomie, l'arrivée, l'estimation reportée et l'apprentissage comptent tous 46,3 × 0,8 kWh, jamais × 0,8 une seconde fois ; il échoue si un consommateur réduit l'énergie deux fois. Le point réel de la e-208 (D865 13,52 kWh à 37,57 %, D860 90,56 %) donne une effective de 35,99 kWh **si** `EnergyCheck` valide un jour D865 ; tant qu'il ne l'a pas fait, la e-208 reste en « catalogue » (46,3 kWh) et rien ne change sur la voiture. La question 36 kWh contre 41,9 attendus reste ouverte : c'est `EnergyCheck` qui tranchera.

## 10. Arrivée par portion pour un trajet avec recharges

`PlanCheckResult.arrivals()` → `PlanArrivals` : pour chaque portion (départ → borne 1 → … → destination), niveau de départ, arrivée **centrale**, arrivée prudente (centrale − écart de la portion), niveau visé à la borne, kWh, distance. Chaque portion part du niveau visé à la borne précédente : si le conducteur charge plus ou moins, les portions suivantes changent, d'où une comparaison prévision / réalité **portion par portion**. Champs de télémétrie : `docs/volt/TEST_TELEMETRY.md`, « Trajets avec recharges ». Test : `PlanArrivalsTest`.

## 11. Prévision au départ contre batterie constatée à l'arrivée (laboratoire)

Comparaison **locale** (rien n'est envoyé ; la télémétrie de test garde ses propres enregistrements, inchangés). Builds debug seulement, comme le laboratoire énergétique. Règles : `fr.hexoria.volt.ev.energy.ArrivalCheck` et `ArrivalJournal` ; câblage `app/obd/ArrivalCheckRecorder` ; affichage dans le laboratoire (`ArrivalCheckSection`). Tests `ArrivalCheckTest` (JVM) et `ArrivalCheckRecorderTest` (Robolectric).

- **Départ** : au début du guidage (écouteur d'état de navigation), puis toutes les 15 s pendant au plus 5 min tant qu'il manque un niveau frais ou l'itinéraire. On garde : heure, destination (nom, jamais exporté), distance, niveau de départ et son origine (OBD2, saisi, estimé, simulé), arrivée **centrale** et **prudente**, nombre de recharges prévues, version du moteur, profil véhicule, température extérieure et sa source (capteur de la voiture, prévision, défaut saisonnier). Sans recharge : les chiffres de la navigation (`VoltVehicle.arrivalRange`). Avec recharges : l'arrivée finale du plan contrôlé (`PlanArrivals`), qui suppose chaque recharge faite au niveau visé.
- **Fourchette** : centrale ± (centrale − prudente). Le moteur ne publie que le côté bas ; la symétrie est une **hypothèse**. Ancien moteur (prudente = centrale) : pas de fourchette.
- **Arrivée** : au moment où le routeur termine le guidage à destination (`VoltArrival.onRouteFinished`, le même point que `VoltTripResume.onArrived`), lecture brute du niveau avec son origine et son heure.
- **Ce qui compte comme mesuré** : une lecture OBD2 de moins de 2 min à l'arrivée, ou un niveau **saisi à destination** (saisi au plus 10 min avant l'arrivée, ou dans le laboratoire au plus 30 min après, toujours étiqueté « saisi »). Un niveau estimé, OBD2 trop ancien, saisi plus tôt, simulé ou d'une source non vérifiée est conservé et affiché avec son étiquette, **sans écart**.
- **Écart** = niveau constaté − arrivée centrale prévue, en points ; « dans la fourchette » si une fourchette existe.
- **Non comptés dans la synthèse** (mais affichés avec l'écart et la raison) : trajets avec recharges (la recharge réelle à chaque arrêt n'est pas vérifiée), arrêts de recharge modifiés en route, niveau de départ simulé.
- **Pas de comparaison** : guidage arrêté avant la destination (abandon, pause à une borne, application fermée), autre destination en route (plus de 500 m d'écart), guidage relancé. Après une pause à une borne, le guidage repris est un nouveau trajet (borne → destination).
- **Synthèse** sur les trajets comptés seulement : écart moyen, écart absolu moyen, part dans la fourchette.
- **Stockage** : `files/volt/arrival_checks.jsonl`, une ligne JSON par trajet, 200 derniers trajets ; bouton de suppression dans le laboratoire. **Export** : ajouté à l'export CSV du laboratoire, anonymisé (ni destination ni position, heure de départ arrondie à l'heure).
- Non couvert : la recharge réelle aux arrêts (comparaison par portion, §10) ; pas encore vérifié sur la voiture.

## 12. Thermiques et hybrides (Alpha 6)

`FuelModel` calcule des litres, pas des kWh convertis. Il partage avec l'électrique ce que la route demande (`RoadLoad` : roulement, air, relief, pluie, vent, relances) et rien d'autre. `TripEnergyPlanner` rend un résultat unique, `TripEnergyOutlook`, avec une partie batterie, une partie carburant, ou les deux pour un hybride rechargeable. **Aucun essai sur une vraie voiture thermique ou hybride à ce jour.**

Moteur : litres = frottements du moteur (selon son régime et le temps passé) + litres par kWh utile × travail demandé, jamais sous zéro (coupure d'injection en descente). D'où une conduite lente coûteuse et un minimum vers 60 à 80 km/h. Le chauffage est gratuit (chaleur perdue), la climatisation non.

| Grandeur | Valeur | Source |
|---|---|---|
| Carburant par kWh utile | essence 0,264 L, gazole 0,220 L | Commission européenne, [décision (UE) 2019/314](https://eur-lex.europa.eu/eli/dec_impl/2019/314/oj/eng), tableau 2 |
| Rendement de l'alternateur | 67 % | même décision |
| Ralenti à vide, 2,0 L | essence 0,16 gal/h, diesel 0,17 gal/h | [US DOE / Argonne](https://www.energy.gov/node/1017831) |
| Énergie par litre | essence 32 MJ, gazole 36, E85 25, GPL 24 | directive (UE) 2018/2001, reprise par [prix-carburant.eu](https://prix-carburant.eu/article/equivalence-energetique-des-carburants) |
| Écart réel / WLTP | essence +23,7 %, diesel +18,1 % | [Commission européenne, voitures de 2021](https://climate.ec.europa.eu/news-other-reads/news/first-commission-report-real-world-co2-emissions-cars-and-vans-using-data-board-fuel-consumption-2024-03-18_en) |
| Distance de chauffe du moteur | 5,2 km | André et Joumard 2005, cités par [Reiter et Kockelman](http://caee.webhost.utexas.edu/prof/kockelman/public_html/TRB15coldstarts.pdf) |
| Surconsommation à froid | 0,05 L à 25 °C, +0,0033 L par °C en dessous | **estimée** par VoltNav pour retrouver les pertes en ville de [fueleconomy.gov](https://fueleconomy.gov/Feg/coldweather.shtml) |
| Régimes, transmission 0,92, hybride (réserve 0,6 kWh, récupération 60 %, moteur coupé sous 12 kW, pertes 25 %) | voir `FuelModel` | **estimés**, ordres de grandeur |

Le niveau vient toujours de la consommation du véhicule : le modèle est mis à l'échelle pour qu'un trajet mixte de référence (15 km, départ à froid, 12 °C) la redonne. Celle du conducteur est prise telle quelle, celle du catalogue (WLTP) est relevée de l'écart réel ci-dessus. **Sans consommation connue, aucun chiffre n'est donné.** Pour un hybride rechargeable, la valeur officielle est refusée (elle suppose une recharge quotidienne) : il faut la consommation batterie vide.

**Hybride rechargeable (23/12/2026)** : la batterie d'abord, jusqu'à 15 % (part que la voiture garde, choix de VoltNav), puis le moteur sur le reste de la route. Il faut la capacité, le niveau et la consommation batterie vide ; ce qui manque est demandé et le trajet est alors compté tout au carburant, dit à l'écran. La capacité n'est publiée nulle part dans nos sources : elle est estimée par autonomie électrique × consommation électrique officielles (ADEME), marquée « estimation », modifiable. Le niveau saisi est suivi au GPS et s'arrête à 15 % ; le réservoir ne baisse pas sur les kilomètres faits sur la batterie. Une arrivée ou une autonomie « batterie » n'est jamais affichée, aucune alerte de batterie faible, aucune recharge planifiée. L'électricité est comptée au prix de la maison. **Limites** : le conducteur peut choisir de garder sa batterie, et le moteur peut démarrer par grand froid ou forte demande ; VoltNav ne le voit pas sans lire le réservoir. Rien n'est appris sur un hybride rechargeable. Aucun essai sur une vraie voiture.

Le catalogue ADEME appelle « hybride » les hybrides légers aussi. `HybridKind` vient du conducteur, sinon du nom (« mild », « MHEV », « 48 V ») ; inconnu, le calcul prend la moyenne des deux.

Vérifications (`FuelModelTest`) : hausse avec la vitesse à moins de 0,12 des mesures ORNL de 50 à 80 mph ([fait 772 du DOE](https://www.energy.gov/node/802681), 74 voitures) ; pertes par grand froid dans les fourchettes de fueleconomy.gov (essence 10 à 20 % en ville, hybride 20 à 40 %) ; 16 scénarios à 15 °C, moteur chaud, en L/100 km (kWh/100 km pour l'électrique) :

| Véhicule | Ville 25 km/h | Campagne 70 | Autoroute 125 | Vallonné 70 |
|---|---|---|---|---|
| Essence, 6,5 en moyenne | 6,6 | 5,4 | 6,9 | 5,6 |
| Diesel, 5,5 | 6,0 | 4,5 | 5,5 | 4,6 |
| Hybride complet, 5,0 | 3,2 | 4,2 | 6,2 | 4,1 |
| Électrique (e-208) | 14,5 | 14,6 | 23,3 | 17,2 |

Apprentissage (`LearnedFuel`) : seulement des litres confirmés (lus sur la voiture ou plein à plein), par véhicule, actif après 100 km, médiane pondérée. Un niveau estimé par VoltNav n'y entre jamais.
