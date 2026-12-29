# Peugeot e-208 (2020) : paramètres, sources et précision du moteur

Profil `VehicleProfile.PEUGEOT_E208_2020` (`peugeot-e208-2020`, « Peugeot e-208 (2020) ») et paramètres physiques
`EnergyParamsCatalog.PEUGEOT_E208_2020`, origine `PUBLISHED` (incertitude modèle 10 %). Plateforme e-CMP, 50 kWh
bruts, 100 kW, années-modèles 2020-2021 (ev-database « MY20-21 ») ; la voiture de Guillaume. Mis à jour le 18/12/2026.

Statuts : **publié** (chiffre d'une source pour ce modèle), **mesuré** (mesuré sur une voiture : par un tiers, ou par
OBD2 sur la voiture de Guillaume), **estimé** (calcul VoltNav ou estimation d'un tiers), **défaut moteur** (valeur
commune à tous les véhicules, ordre de grandeur de la littérature, `VehicleEnergyParams`).

## 1. Paramètres du profil

| Paramètre | Valeur | Statut | Source |
|---|---|---|---|
| Batterie utile | 46,3 kWh | publié | ev-database car 1168 ; evkx.net (« Battery net 46.3 kWh ») |
| État de santé lu | 90,56 % (D860), le 17/12/2026 | mesuré (OBD2) | `ENERGY_MODEL.md` §9 ; n'est appliqué qu'une fois validé par `EnergyCheck` |
| Courbe DC | 100 kW crête, ≈ 76 kW de 21 à 48 %, ≈ 27 kW de 74 à 84 % | mesuré (tiers) | essai Fastned rapporté par InsideEVs (`VehicleProfile.kt`, `docs/volt/OBD2.md`) |
| AC | 7,4 kW (11 kW en option) | publié | ev-database car 1168 |
| Prises | CCS, Type 2 | publié | ev-database car 1168 |
| Masse | 1 530 kg (UE, conducteur de 75 kg compris) | publié | ev-database car 1168 ; evkx : 1 455 kg à vide + 75 kg |
| Consommation de référence (ancien modèle) | 160 Wh/km à 90 km/h | estimé | sert seulement au modèle historique sans physique |

## 2. Paramètres physiques (`VehicleEnergyParams`)

| Paramètre | Valeur | Statut | Source, hypothèse et effet |
|---|---|---|---|
| Masse | 1 530 kg | publié | ci-dessus |
| Charge utile | 0 kg | hypothèse | conducteur seul (déjà dans la masse UE). Un passager de 75 kg : environ +1 % à 110 km/h, +3 % en ville |
| Cd | 0,33 | publié (tiers) | evkx.net, fiche « E-208 50 kWh (GEN1) » ; aucune fiche Peugeot retrouvée |
| Surface frontale | 2,25 m² | publié (tiers) | evkx.net, même fiche |
| Cd·A | 0,74 m² | calcul | 0,33 × 2,25 ; c'est le paramètre le plus influent au-delà de 90 km/h (≈ 70 % du travail aux roues à 110 km/h) |
| Crr | 0,009 | défaut moteur | étiquettes pneus B-C (0,007-0,010) ; pneus 195/55 R16 ou 205/45 R17 selon finition (evkx), classe non relevée. +0,001 ≈ +5 % à 50 km/h, +3 % à 110 km/h |
| Rendement traction | 0,85 | défaut moteur | batterie → roue, 85-90 % pour les VE actuels ; prudent |
| Rendement récupération | 0,70 | défaut moteur | roue → batterie |
| Récupération max | 50 kW | défaut moteur | non publiée ; ne joue qu'en longue descente |
| Auxiliaires de base | 0,25 kW | défaut moteur | 12 V, électronique, pompes |
| Chauffage | pompe à chaleur | publié | ev-database car 1168 (« Heat pump: yes », de série) ; **à confirmer sur la voiture de Guillaume** |
| Chauffage max, pertes habitacle, mise en température | 5 kW, 0,08 kW/°C, 0,025 kWh/°C | défaut moteur | ordres de grandeur pour une compacte (`ENERGY_MODEL.md` §3.3) |

Les autres constantes (pneus froids, batterie froide, densité de l'air, ralentissements par type de route) sont
communes à tous les véhicules et décrites dans `ENERGY_MODEL.md` §3.

## 3. Références de consommation

Toutes les valeurs sont **côté batterie** (énergie sortie de la batterie, pertes de charge exclues).

| Réf. | Source | Conditions | Valeurs (Wh/km) | Nature |
|---|---|---|---|---|
| A | ev-database.org, car 1168, « Real Range » | autoroute : 110 km/h constants ; doux : 23 °C sans clim ; froid : −10 °C avec chauffage | autoroute 189 doux / 244 froid ; ville 114 / 171 ; mixte 149 / 201 | **estimation** du modèle d'ev-database, pas une mesure. Côté batterie : 46,3 kWh ÷ 245 km = 189 |
| B | Bjørn Nyland, e-208 GT, mai 2020 (rapporté par elektrowoz.pl et zerofy.net) | ≈ 15 °C (« kilkanaście stopni »), 90 et 120 km/h, autonomie complète | 154 (90 km/h, 292 km) ; 241 (120 km/h, 187 km) | **mesuré** ; Wh/km = 45 kWh utiles mesurés par Nyland ÷ distance (avec 46,3 kWh : 159 et 248) |
| C | fdrive.cz, « Zaostřeno na spotřebu », e-208 GT, hiver 2020-2021 | ≈ −2 °C (2 à −5 °C), chaque vitesse dans les deux sens et moyennée, ordinateur de bord | 204 (90 km/h), 240 (110), 296 (130) ; ville 256 | **mesuré** (affichage de la voiture) ; chauffage non précisé |
| D | Automobile Propre (bevolt.com), Supertest e-208 46 kWh, septembre 2022 | 22 °C, sans vent, vitesses constantes | 171 (110 km/h), 221 (130) ; route 144, voie rapide 181 | **mesuré** |
| E | L'Argus, e-208 46,2 kWh, 2022 | entre 10 et 30 °C, vent jusqu'à 20 km/h | 233 (130 km/h) ; route 149 | **mesuré** |

Non comparée : la e-208 GT 156 ch de 48,1 kWh (171 à 110 km/h et 222 à 130, 14 °C, Supertest 2024), autre moteur et autre batterie.

## 4. Modèle contre références

Modèle **tel quel** (aucun paramètre ajusté), tronçon plat **SYNTHÉTIQUE** de 10 km à vitesse constante, sans vent,
route sèche, habitacle déjà chaud. Test `ReferenceConsumptionTest` (tolérance ±12 %, ±6 % pour les chiffres autoroute
d'ev-database).

| Réf. | Vitesse | Temp. | Référence | Modèle | Écart |
|---|---|---|---|---|---|
| A | 110 km/h | 23 °C | 189 | 186 | −1,4 % |
| A | 110 km/h | −10 °C | 244 | 255 | +4,6 % |
| B | 90 km/h | 15 °C | 154 | 158 | +2,3 % |
| B | 120 km/h | 15 °C | 241 | 220 | **−8,9 %** |
| C | 90 km/h | −2 °C | 204 | 191 | −6,2 % |
| C | 110 km/h | −2 °C | 240 | 231 | −3,8 % |
| C | 130 km/h | −2 °C | 296 | 293 | −1,2 % |

Tous les cas tiennent dans ±12 %. Lecture :

- **Autoroute (ev-database)** : très proche (−1 à +5 %), mais c'est un modèle contre un modèle.
- **120 km/h par temps doux (Nyland)** : le modèle sous-estime de 9 % (de 11 % si l'on prend 46,3 kWh utiles).
  Nyland passe de 154 à 241 Wh/km entre 90 et 120 km/h (×1,56), le modèle de 158 à 220 (×1,39). Hypothèses : Cd·A
  réel plus élevé que 0,74 (finition GT, jantes 17"), vent ou température réelle sur l'essai, autonomie mesurée jusqu'à
  8 % seulement puis extrapolée. **C'est le seul écart du côté optimiste** : à surveiller avec les trajets mesurés
  par OBD2 à 120-130 km/h.
- **Hiver (fdrive)** : le modèle est un peu en dessous à 90 km/h (−6 %) et se rapproche à 130 km/h. L'affichage de
  bord d'un essai de quelques dizaines de kilomètres inclut probablement une part de chauffe de l'habitacle.
- **Ordres** : 130 > 110 > 90 km/h et −10 °C > −2 °C > 23 °C à chaque vitesse, comme toutes les références ; le
  froid à 110 km/h coûte +37 % dans le modèle, +29 % chez ev-database (test `theColdPenaltyAtHighwaySpeedIsOfTheRightSize`).

Non comparés (pas de profil de vitesse publié) : ville et mixte d'ev-database. À titre indicatif, le modèle donne 102
à 122 Wh/km entre 30 et 50 km/h à 23 °C (ev-database ville doux : 114), 192-193 Wh/km à −10 °C (ville froid : 171,
soit +12 %). La ville de fdrive (256 Wh/km à −2 °C) inclut la mise en température : non comparable à un tronçon chaud.

## 5. Ce qui reste à mesurer

1. Type de chauffage de la voiture de Guillaume (pompe à chaleur ou résistif : 6,0 contre 7,1 points sur départ rural →
   Hesdin, `ENERGY_MODEL.md` §8).
2. Trajets OBD2 à vitesse stable (90, 110, 130 km/h) par températures différentes : c'est la seule référence qui
   vaudra pour cette voiture et ses pneus.
3. Classe de résistance au roulement des pneus montés (étiquette européenne).

## Sources

- ev-database.org, Peugeot e-208 (MY20-21), car 1168 : https://ev-database.org/car/1168/Peugeot-e-208 (masse,
  batterie, pompe à chaleur, « Real Range » ; notes de bas de page : « Cold weather: worst-case based on -10°C and use
  of heating », « Mild weather: best-case based on 23°C and no use of A/C », « a constant speed of 110 km/h is
  assumed » pour l'autoroute)
- evkx.net, Peugeot E-208 50 kWh (GEN1), spécifications : https://evkx.net/models/peugeot/208/e-208_50_kwh_gen1/specifications/
  (Cd 0,33, surface frontale 2,25 m², pneus, masse à vide 1 455 kg)
- Bjørn Nyland, essai d'autonomie e-208 GT (mai 2020), rapporté par elektrowoz.pl :
  https://elektrowoz.pl/testy/peugeot-e-208-realny-zasieg-do-290-km-przy-90-km-h-ale-mniej-niz-190-km-przy-120-km-h-wideo/amp/
  et zerofy.net : https://www.zerofy.net/vehicles/Peugeot-Peugeot_e208.html
- fdrive.cz, essai d'hiver e-208 GT (publié le 26/06/2021) :
  https://fdrive.cz/clanky/test-otestovali-jsme-jaka-je-realna-zimni-spotreba-elektromobilu-peugeot-e-208-gt-zaostreno-na-spotrebu-7332
- Automobile Propre, Supertest e-208 2022 : https://www.bevolt.com/fr-fr/automobile/essais-et-tests/supertests-electrique/155393-supertest-peugeot-e-208-2022-les-consommations-autonomies-et-performances-mesurees/
- L'Argus, autonomies mesurées : https://www.largus.fr/actualite-automobile/autonomie-des-voitures-electriques-les-resultats-de-nos-tests-10283401.html
- Courbe DC : essai Fastned rapporté par InsideEVs, voir `docs/volt/OBD2.md` et `VehicleProfile.kt`
