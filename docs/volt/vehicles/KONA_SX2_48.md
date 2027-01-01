# Hyundai Kona Electric 48 kWh (2e génération, 2023+) : paramètres, sources et précision du moteur

Profil `VehicleProfile.HYUNDAI_KONA_SX2_48` (`hyundai-kona-sx2-48`, « Hyundai Kona Electric 48 kWh (2023+) ») et
paramètres physiques `EnergyParamsCatalog.HYUNDAI_KONA_SX2_48`, origine `PARTLY_PUBLISHED` (incertitude modèle 14 %).
Les entrées du catalogue ouvert `openev:hyundai/kona_electric/2023..2025/kona_electric` reçoivent les mêmes paramètres.
Enquête d'origine : `project-files/site/moteur/KONA_PARAMETRES.md`. Mis à jour le 18/12/2026.

Statuts : **publié** (chiffre d'une source pour ce modèle), **mesuré** (mesuré sur une voiture par un tiers),
**estimé** (calcul VoltNav ou estimation d'un tiers), **défaut moteur** (valeur commune à tous les véhicules, ordre de
grandeur de la littérature, `VehicleEnergyParams`). Rien n'a encore été mesuré sur le Kona de Guillaume.

## 1. Paramètres du profil

| Paramètre | Valeur | Statut | Source |
|---|---|---|---|
| Batterie utile | 48,4 kWh (51,0 brut) | publié | communiqué Hyundai « All-new Kona » (07/03/2023) ; ev-database car 1829 |
| Courbe DC | 50 kW constants jusqu'à 80 %, 20 kW à 81-90 %, 7 kW puis 3 kW | estimé (prudent) | moyenne de 10 → 80 % en 41 min (Hyundai) / 43 min (ev-database). Crête publiée 75 kW (ev-database) ; la seule courbe détaillée trouvée (evkx.net, 75 kW de 6 à 12 %, 60 kW à 80 %) est une estimation, pas une mesure. Effet : recharges probablement trop longues de 30 à 40 % (`KONA_PARAMETRES.md` §4) |
| AC | 11 kW (7,2 kW selon pays) | publié | ev-database car 1829 |
| Prises | CCS, Type 2 | publié | ev-database car 1829 |
| Masse | 1 690 kg (UE, conducteur compris) ; PTAC 2 110 kg | publié | ev-database car 1829 |
| Consommation de référence (ancien modèle) | 141 Wh/km à 90 km/h | estimé | 179 Wh/km d'ev-database ramenés de 110 à 90 km/h par le modèle VoltNav ; sert seulement au modèle historique |

## 2. Paramètres physiques (`VehicleEnergyParams`)

| Paramètre | Valeur | Statut | Source, hypothèse et effet |
|---|---|---|---|
| Masse | 1 690 kg | publié | ci-dessus |
| Charge utile | 0 kg | hypothèse | conducteur seul. Un passager de 75 kg : environ +1 % à 110 km/h, +3 % en ville |
| Cd | 0,27 | publié | communiqué Hyundai du 07/03/2023 : « With a drag coefficient of just 0.27 » |
| Surface frontale | 2,44 m² | **estimé** | aucune valeur publiée trouvée : largeur 1,825 m × hauteur 1,575 m (ev-database, Hyundai) × 0,85 (taux de remplissage usuel d'une silhouette). ±5 % sur la surface ≈ ±3 % à 110 km/h |
| Cd·A | 0,66 m² | estimé | 0,27 × 2,44 ; défaut de classe 0,72 |
| Crr | 0,009 | défaut moteur | aucune valeur publiée ; pneus 215/60 R17 (48 kWh, Hyundai mentionne des roues 17"/19"). +0,001 ≈ +5 % à 50 km/h, +3 % à 110 km/h |
| Rendement traction / récupération | 0,85 / 0,70 | défaut moteur | ordres de grandeur ; prudents |
| Récupération max | 50 kW | défaut moteur | non publiée |
| Auxiliaires de base | 0,25 kW | défaut moteur | |
| Chauffage | **résistif** | hypothèse prudente | ev-database : pompe à chaleur « Varies by country » ; le communiqué Hyundai n'en parle pas. Tant que le conducteur ne peut pas le dire, le cas prudent. Effet : à 12 °C et 90 km/h, +5 Wh/km (+3 %) contre une pompe à chaleur ; à −10 °C en ville, l'essentiel de l'écart du §4 |
| Chauffage max, pertes habitacle, mise en température | 5 kW, 0,08 kW/°C, 0,025 kWh/°C | défaut moteur | ordres de grandeur pour une compacte ; le Kona est un peu plus grand |

Origine `PARTLY_PUBLISHED` parce que la surface frontale et le chauffage ne sont pas publiés. Les autres constantes du
modèle sont communes à tous les véhicules (`ENERGY_MODEL.md` §3).

## 3. Références de consommation

Toutes les valeurs sont **côté batterie**.

| Réf. | Source | Conditions | Valeurs (Wh/km) | Nature |
|---|---|---|---|---|
| A | ev-database.org, car 1829 (Kona Electric 48 kWh MY24-25), « Real Range » | autoroute : 110 km/h constants ; doux : 23 °C sans clim ; froid : −10 °C avec chauffage | autoroute 179 doux / 236 froid ; ville 111 / 167 ; mixte 142 / 198 | **estimation** du modèle d'ev-database, pas une mesure. Côté batterie : 48,4 kWh ÷ 270 km = 179 ; WLTP 128 Wh/km véhicule, 146 au réseau |
| B | fdrive.cz, « Zaostřeno na spotřebu », Kona **65 kWh** 2023, jantes 19" (publié le 18/12/2023) | 8 à 14 °C (≈ 13 °C sur la boucle), chaque vitesse dans les deux sens et moyennée, ordinateur de bord | 146,5 (90 km/h), 181,5 (110), 218,5 (130) ; ville 162 | **mesuré** (affichage de la voiture). Même carrosserie que le 48 kWh, mais 1 773 kg (ev-database car 1830) et jantes 19" : comparé avec la masse 1 773 kg |
| C | Caradisiac, Kona **48 kWh** 2023 | 16 °C, presque sans vent, habitacle à 20 °C, limiteur | 210 (120 km/h), 230 (130) ; route à 80 km/h 158 au plus, ville 140 | **mesuré** (méthode de lecture non précisée) |

Non retenus : les essais de Bjørn Nyland sur le Kona (133 / 189 Wh/km à 90 / 120 km/h l'été, 195 / 256 l'hiver,
tbtp-ev.github.io) portent sur la **1re génération** 64 kWh (autre carrosserie, Cd non confirmé) : pas comparables.
La référence C (29/12/2026) est le seul essai trouvé du Kona 48 kWh de 2e génération : le modèle y est à moins de
5 % sur autoroute.

## 4. Modèle contre références

Modèle **tel quel** (aucun paramètre ajusté), tronçon plat **SYNTHÉTIQUE** de 10 km à vitesse constante, sans vent,
route sèche, habitacle déjà chaud. Test `ReferenceConsumptionTest` (tolérance ±12 %, ±6 % pour les chiffres autoroute
d'ev-database).

| Réf. | Vitesse | Temp. | Masse | Référence | Modèle | Écart |
|---|---|---|---|---|---|---|
| A | 110 km/h | 23 °C | 1 690 kg | 179 | 176 | −1,5 % |
| A | 110 km/h | −10 °C | 1 690 kg | 236 | 248 | +5,1 % |
| B | 90 km/h | 12 °C | 1 773 kg | 146,5 | 167 | **+13,9 % (hors ±12 %)** |
| B | 110 km/h | 12 °C | 1 773 kg | 181,5 | 195 | +7,6 % |
| B | 130 km/h | 12 °C | 1 773 kg | 218,5 | 244 | +11,7 % |

**Écart documenté : Kona 65 kWh à 90 km/h et 12 °C, +13,9 %.** Le test l'accepte dans une bande dédiée (−12 % à
+18 %) et vérifie que c'est le seul cas hors ±12 % (`onlyTheDocumentedCaseNeedsAWiderBand`). Rien n'a été modifié
pour le faire passer. Lecture :

- L'écart est **du côté prudent** (le modèle consomme plus que la voiture) et ne suit pas la vitesse de façon
  régulière (+20, +14, +26 Wh/km) : pas de signe net d'un Cd·A estimé trop fort ; un terme fixe dans le temps
  (chauffage, auxiliaires) pèse davantage par kilomètre à 90 km/h.
- Une partie est le **chauffage résistif supposé** : à 12 °C le modèle chauffe (0,72 kW). Avec une pompe à chaleur,
  probable sur le Kona 65 kWh essayé en Tchéquie, l'écart tombe à +10 % (test `theKonaGapAt90IsPartlyTheCautiousHeater`).
- Le reste peut venir des rendements par défaut (0,85, prudents pour un moteur synchrone récent), du Crr par défaut, ou
  d'un affichage de bord optimiste (sur l'essai complet, l'ordinateur de bord affichait 17,3 kWh/100 km et la recharge
  19,8 au réseau, soit des pertes de charge plausibles de 13 % : l'affichage n'est pas manifestement faux).
- Les jantes 19" devraient au contraire augmenter la consommation réelle : l'écart sur le 48 kWh en 17" pourrait être
  un peu plus grand.

Chiffres d'ev-database (autoroute) : proches (−2 à +5 %), mais c'est un modèle contre un modèle. Ordres vérifiés :
130 > 110 > 90 km/h et −10 °C > −2 °C > 23 °C ; le froid à 110 km/h coûte +41 % dans le modèle, +32 % chez
ev-database.

Non comparés (pas de profil de vitesse publié) : ville et mixte d'ev-database. À titre indicatif, à 23 °C le modèle
donne 110 à 128 Wh/km entre 30 et 50 km/h (ev-database ville doux : 111) ; à −10 °C, 212 à 221 Wh/km contre **167**
(ville froid), soit **+27 à +33 %**. En ville par grand froid le chauffage domine (2,5 kW résistifs dans le modèle) :
c'est l'effet attendu de l'hypothèse « chauffage résistif », à lever dès que le conducteur peut indiquer la pompe à
chaleur.

## 5. Ce qui reste à mesurer

1. Présence d'une pompe à chaleur sur le Kona de Guillaume (garage).
2. Trajets OBD2 à vitesse stable (90, 110, 130 km/h) par températures différentes, phase C du protocole OBD2 : ils
   trancheront l'écart à 90 km/h et la surface frontale estimée.
3. Courbe DC mesurée (session de recharge enregistrée) pour remplacer le plateau prudent à 50 kW.
4. Pneus montés et leur classe de résistance au roulement.

## Sources

- Hyundai Europe, communiqué « All-new KONA upscaled multiplayer accelerates Hyundai's electrification vision »
  (07/03/2023) : Cd 0,27, batteries 48,4 et 65,4 kWh, 10-80 % en 41 min, roues 17"/19" :
  https://www.hyundai.news/eu/articles/press-releases/all-new-kona-upscaled-multiplayer-accelerates-hyundais-electrification-vision.html
- ev-database.org, Hyundai Kona Electric 48 kWh (MY24-25), car 1829 : https://ev-database.org/car/1829/Hyundai-Kona-Electric-48-kWh
  (masse, dimensions, pompe à chaleur selon pays, « Real Range » ; notes : −10 °C avec chauffage, 23 °C sans clim,
  autoroute à 110 km/h constants ; « Vehicle Consumption » = énergie batterie)
- ev-database.org, Hyundai Kona Electric 65 kWh (MY24-25), car 1830 : https://ev-database.org/car/1830/Hyundai-Kona-Electric-65-kWh (masse 1 773 kg)
- fdrive.cz, essai Kona 65 kWh (18/12/2023) :
  https://fdrive.cz/clanky/test-realna-spotreba-elektromobilu-hyundai-kona-electric-zaostreno-na-spotrebu-11634
- Caradisiac, mesures d'autonomie du Kona 48 kWh 2023 : https://www.caradisiac.com/hyundai-kona-48-kwh-2023-nos-mesures-d-autonomie-la-ville-son-dada-205406.htm
- evkx.net, courbe de charge Kona Standard Range (estimation) : https://evkx.net/es/models/hyundai/kona/kona_standard_range/chargingcurve/
- TBTP (essais Bjørn Nyland), Kona 1re génération, non comparable : https://tbtp-ev.github.io/hyundai-kona.html
