# OBD2 : Peugeot e-208 2020 (plateforme e-CMP)

Recherche du 15/12/2026. Rien de ce document n'a encore été validé sur la voiture de Guillaume.

## Règles

- Volt n'envoie que des lectures : services `0x01`, `0x09`, `0x22` et des commandes `AT` locales à l'adaptateur. Le garde-fou `Elm327.isAllowed` (`android/libs/ev/.../obd/Elm327.kt`) refuse tout le reste avant l'envoi. Les tests vérifient `0x10`, `0x11`, `0x14`, `0x27`, `0x2E`, `0x2F`, `0x31` et `0x3E`.
- Pas de balayage d'ECU, pas de lecture de défauts. Sur des Stellantis récents (Combo Life 2024, e-Doblò, e-2008 récent), ces balayages ont déclenché des alertes ADAS/ESP au tableau de bord.
- Une interrogation toutes les 10 s par défaut (`ObdVehicleDataProvider.pollIntervalMs`).

## Ce que la voiture accepte

- Le mode `01` standard répond `NO DATA` (EVNotify #205). Tout passe par l'UDS `0x22`, adressé à un ECU, en CAN 11 bits 500 kbit/s (`ATSP6`).
- La BMS ne répond que voiture allumée (READY). Voiture éteinte, même en charge, elle se tait. Volt passe alors en `VEHICLE_ASLEEP` et garde la dernière mesure avec son âge.
- Premiers modèles 2020-2021 : le CAN diagnostic était parfois sur les broches 3/8 au lieu de 6/14. Une mise à jour de l'infotainment a corrigé ce câblage. Si l'adaptateur ne voit rien, il faut vérifier ce point avant de soupçonner le code.

## Initialisation de l'adaptateur

```
ATWS ATE0 ATL0 ATS0 ATH1 ATCAF1 ATSP6 ATAT1 ATFCSD300000 ATFCSM1
ATSH6B4 ATFCSH6B4 ATCRA694        (sélection de la BMS)
```

## PID utilisés

Les octets A, B, C suivent `62 DID DID` dans la réponse.

| Donnée | ECU tx→rx | Requête | Formule | Confiance | Exposé à l'UI |
|---|---|---|---|---|---|
| SoC affiché | 6B4→694 | `22 D410` | (A·256+B)/512 % | Recoupé par plusieurs mesures | Oui |
| Tension pack | 6B4→694 | `22 D815` | (A·256+B)/16 V | Deux profils WiCAN + fil HA, même origine | Oui |
| SoH | 6B4→694 | `22 D860` | (B·256+C)/16 % | Source unique | Non, à valider |
| Courant pack | 6B4→694 | `22 D816` | 32 bits /64 − 1200 A, signe inconnu | Source unique | Non |
| Énergie dispo | 6B4→694 | `22 D865` | raw/64, unité probable kWh | Source unique | Non |
| Température pack moy. | 6B4→694 | `22 D877` | (A·256+B)/10 − 40 °C | Source unique | Non |

Non trouvés en UDS : état de charge en cours, puissance de charge. OVMS travaille sur des trames diffusées (0x462, 0x522), sans décodage stable pour l'e-208.

La puissance instantanée vaudra U × I une fois le signe du courant validé.

## Validation sur la voiture (à faire)

1. Voiture en READY, adaptateur branché, Volt en mode journal.
2. Comparer le SoC lu au SoC du combiné à 3 niveaux différents.
3. Pour chaque PID « source unique », comparer à une valeur connue : SoH (diagnostic concession ou app MyPeugeot), température (froid matinal contre après autoroute), signe du courant (roulage contre recharge).
4. Passer le PID en `CONFIRMED` et l'exposer à l'UI seulement après cette comparaison.

## Batterie et charge

| Élément | Valeur | Source |
|---|---|---|
| Capacité brute / utile | 50 / 46,3 kWh | ev-database MY20-21 (pas de chiffre constructeur explicite) |
| DC max | ≈ 100 kW CCS, 10→80 % en 28 min annoncés | ev-database |
| Courbe DC | 99 kW de pointe vers 12 %, 76 kW de 21 à 48 %, 50 kW de 52 à 65 %, 27 kW de 74 à 84 %, 10 kW au-delà | Fastned via InsideEVs |
| AC | 7,4 kW mono de série, 11 kW tri en option | ev-database |

Avec cette courbe, le modèle calcule environ 34 min pour 10→80 %, contre 28 min annoncées. L'écart vient des paliers prudents du test Fastned. Volt restera donc pessimiste tant que la courbe n'aura pas été mesurée sur la voiture.

La voiture de Guillaume a-t-elle l'option 11 kW ? À vérifier sur la carte grise ou la facture. Le profil suppose 7,4 kW.

## Adaptateurs

Aucun retour précis « e-208 2020 + adaptateur BLE X » n'a été trouvé. Les retours positifs concernent WiCAN (Wi-Fi/BLE), le dongle Power Cruise Control et Car Scanner sur e-2008/Corsa-e. Choix proposé pour démarrer : un adaptateur Bluetooth classique (SPP) de bonne qualité type OBDLink MX+ ou vLinker MC+, parce que le SPP se gère sans GATT spécifique à chaque fabricant et qu'Android Auto en USB ne gêne pas le Bluetooth. À confirmer en conditions réelles.

## Sources

- GoingElectric, PID et init : https://www.goingelectric.de/forum/viewtopic.php?p=1514148
- OVMS #719 : https://github.com/openvehicles/Open-Vehicle-Monitoring-System-3/issues/719
- EVNotify #205 : https://github.com/EVNotify/EVNotify/issues/205
- WiCAN e-208 : https://raw.githubusercontent.com/meatpiHQ/wican-fw/main/vehicle_profiles/peugeot/e-208.json
- WiCAN Mokka-e : https://raw.githubusercontent.com/meatpiHQ/wican-fw/main/vehicle_profiles/opel/mokka-e.json
- WiCAN #543 (sommeil de la BMS) : https://github.com/meatpiHQ/wican-fw/issues/543
- OVMS, broches : https://www.openvehicles.com/node/2505
- ABRP, alertes tableau de bord : https://abrp.featurebase.app/p/obd-connection-triggers-safety-warnings-on-dashboard-on-vauxhall-combo
- ev-database : https://ev-database.org/car/1168/Peugeot-e-208
- InsideEVs / Fastned : https://insideevs.com/news/463106/peugeot-e208-dc-charging-test/
