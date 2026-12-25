# OBD2 : lecture de la batterie

Recherche du 15/12/2026, complétée le 16/12/2026 pour le Vgate iCar Pro BLE 4.0 et la Hyundai Kona électrique. **Rien de ce document n'a encore été validé sur une voiture.** Le premier essai est décrit dans [OBD2_FIRST_TEST.md](OBD2_FIRST_TEST.md).

## Règles

- VoltNav n'envoie que des lectures : service UDS `0x22`, service standard `0x01` pour les voitures à carburant (`0x09` est autorisé par le garde-fou mais inutilisé) et des commandes `AT` locales à l'adaptateur. `Elm327.isAllowed` refuse tout le reste avant l'envoi, y compris `0x04` (effacement des défauts), `0x10`, `0x11`, `0x14`, `0x27`, `0x2E`, `0x2F`, `0x31`, `0x3E`, et les commandes `AT` non listées (`ATMA`, `ATBD`, `ATPP`, `ATCS`…). Un test vérifie que chaque commande de chaque profil passe ce garde-fou, et un autre rejoue des cycles complets avec le simulateur en enregistrant tout ce qui part vers l'adaptateur.
- Pas de balayage d'ECU, pas de lecture ni d'effacement de défauts, pas de VIN. Sur des Stellantis récents (Combo Life 2024, e-Doblò, e-2008 récent), des balayages ont déclenché des alertes ADAS/ESP au tableau de bord.
- Fréquences : SoC toutes les 10 s, tension et courant toutes les 20 s, température et énergie toutes les 60 s, SoH toutes les 10 min (e-CMP). Kona : deux requêtes multi-trames toutes les 10 s. Voiture en veille : une seule sonde toutes les 30 s pendant 60 s, puis plus aucune requête jusqu'à une navigation, la conduite ou « Lire maintenant ».
- Aucun PID ni formule sans source écrite ci-dessous. Chaque valeur porte un niveau de confiance (`PidConfidence`) :
  - `VEHICLE_VALIDATED` : comparée au tableau de bord sur la voiture de Guillaume (aucune pour l'instant, un test l'interdit tant que ce document ne le dit pas) ;
  - `CROSS_CHECKED` : même requête et même formule dans au moins deux sources publiques indépendantes ;
  - `SINGLE_SOURCE` : une seule source, ou plusieurs copiées d'une même origine ;
  - `ASSUMED` : aucune source pour cette génération, reprise de la génération voisine.
- `CROSS_CHECKED`, `SINGLE_SOURCE` et `ASSUMED` sont des niveaux **documentaires**. Une mesure OBD2 ne va à la navigation (autonomie, planificateur, SoC à l'arrivée, Android Auto) que si elle est `VEHICLE_VALIDATED`, ou, pour le SoC seulement, si le conducteur l'a approuvée dans le laboratoire après comparaison au tableau de bord (par profil, daté, révocable). Le reste s'affiche dans le laboratoire avec son étiquette.
- Repli : estimations classiques, ou saisie manuelle du niveau (`DataOrigin.MANUAL`, « ✎ »), périmée après 30 min. Une mesure périmée s'affiche avec son âge et « ? », jamais comme actuelle.
- Relevés : chaque lecture et événement de liaison va dans `files/obd/voltnav-obd-AAAA-MM-JJ.csv` (horodatage UTC, confiance, origine, `feeds_navigation`), exportable depuis le laboratoire.
- Le courant n'est jamais transmis à la navigation tant que son signe n'a pas été vérifié (roulage contre recharge).

## Architecture

```
Boîtier ELM327 ─BLE GATT─> BleObdTransport ─┐
               ─SPP──────> BluetoothSppTransport ─┤─> ObdVehicleDataProvider ─> VoltVehicle ─> navigation, AA
SimulatedElm327 (faux boîtier + fausse voiture) ──┘     (profil, file, garde-fou,      │
                                                          veille, reconnexion, ObdLog) └─> Laboratoire OBD2
```

- `ObdTransport` (ev) : lien texte vers un ELM327, indépendant du fabricant. Implémentations : `BleObdTransport` et `BluetoothSppTransport` (app), `SimulatedElm327` (ev).
- `ObdVehicleProfile` / `ObdProfiles` (ev) : ce qu'on demande à une famille de voitures et comment on décode, indépendamment du boîtier. Ajouter une voiture = ajouter un profil et sa section sourcée ici.
- `ObdVehicleDataProvider` (ev) : une requête à la fois sur un seul fil, chacune à sa fréquence ; délais par requête (2 s, 4 s en multi-trames) ; réponses classées (`Elm327.classify`) ; un refus de la voiture (`7F`) est une réponse et garde la liaison ; « réponse en attente » (`7F … 78`, ISO 14229-1) n'efface plus la vraie réponse qui suit ; trames multiples lues dans l'ordre seulement (ISO 15765-2) ; boîtier redémarré seul (il répète la commande) → nouvelle initialisation ; 5 échecs consécutifs rouvrent la liaison ; perte de liaison → reconnexion de 2 s à 60 s ; voiture muette → `VEHICLE_ASLEEP` et sonde lente ; dernière mesure gardée avec son âge.
- `ObdLog` (ev) : journal en mémoire (2 000 lignes) des commandes, réponses brutes, octets et valeurs décodées. Export anonymisé : adresses Bluetooth et tout ce qui ressemble à un VIN masqués, temps relatifs.
- `TelemetrySource` et `PriorityVehicleDataProvider` (ev) : prévus pour plusieurs sources (OBD2, données de la voiture via Android Auto, saisie manuelle, simulateur). Les données Android Auto (`CAR_HOST`) ne sont jamais transmises aux calculs tant qu'elles ne sont pas validées. Dans l'app, la chaîne branchée est [OBD2, saisie manuelle] ; Android Auto n'y entre pas encore.
- Cycle de vie (app, `VoltSetup`) : la source s'arrête quand l'app passe en arrière-plan sans navigation et reprend au retour ou au démarrage d'une navigation. L'OBD2 reste facultatif : sans boîtier ni simulateur, rien ne tourne.

## Adaptateur BLE (Vgate iCar Pro Bluetooth 4.0)

Il n'existe pas de service série BLE standard : chaque fabricant de puce choisit ses UUID. `BleSerialProfiles` essaie dans l'ordre :

| Canal | Service | Notification | Écriture | Source |
|---|---|---|---|---|
| Vgate/vLinker | `e7810a71-73ae-499d-8c15-faa9aef0c3f2` | `bef8d6c9-9c21-4c9e-b632-bd58c1009f9f` | même caractéristique | Stack Overflow #61427535 (relevé sur un Vgate iCar Pro BLE) |
| Vgate 18F0 | `0x18F0` | `0x2AF0` | `0x2AF1` | même source |
| Clones ELM327 BLE | `0xFFF0` | `0xFFF1` | `0xFFF2` | disposition courante des clones (non vérifiée sur le Vgate) |
| Style HM-10 | `0xFFE0` | `0xFFE1` | `0xFFE1` | idem |
| Générique | tout service non standard | première caractéristique notifiante | même caractéristique ou première inscriptible | repli |

Chaque candidat est sondé avec `ATI` (3 s). Le premier qui répond est gardé ; les essais apparaissent dans le journal (`GATT: …`, `BLE channel: …`). La réponse de la page Stack Overflow conseille justement de découvrir les caractéristiques à l'exécution plutôt que de coder des UUID en dur.

Le Vgate iCar Pro BLE ne s'appaire pas dans les réglages Android : on le trouve par la recherche du laboratoire. Permissions : `BLUETOOTH_SCAN` (avec `neverForLocation`) et `BLUETOOTH_CONNECT` depuis Android 12 ; localisation précise avant.

Commandes ELM327 utilisées : `ATWS` (réinitialisation douce), `ATE0`, `ATL0`, `ATS0`, `ATH1`, `ATCAF1`, `ATSP6` (CAN 11 bits 500 kbit/s), `ATAT1`, `ATST96`, `ATFCSD…`/`ATFCSM1`/`ATFCSH…` (contrôle de flux e-CMP), `ATSH`/`ATCRA` (choix de l'ECU), `ATRV` (tension 12 V lue par le boîtier, sans requête à la voiture). Le Vgate annonce un ELM327 v2.x ; la prise en charge de `ATFCSM1` par ce clone n'est pas vérifiée : le journal montrera `?` si elle manque.

## Profils

| Profil | Génération | Énergie VoltNav | SoC pour la navigation |
|---|---|---|---|
| Peugeot e-208 50 kWh 136 ch (2019-2023) | e-CMP, voiture de Guillaume | `PEUGEOT_E208_2020` | Après approbation (décodage recoupé) |
| Peugeot e-208 51 kWh 156 ch (2023+) | e-CMP, batterie et moteur nouveaux | `PEUGEOT_E208_2023` | Après approbation seulement (PID supposés identiques, aucune source) |
| Hyundai Kona Electric 2e gén. 48 kWh (2023+) | SX2 | `HYUNDAI_KONA_SX2_48` | Après approbation seulement (PID supposés identiques à la 1re génération) |
| Hyundai Kona Electric 1re gén. 39/64 kWh (2018-2023) | OS | aucun (la navigation garde le véhicule précédent) | Après approbation (décodage recoupé) |

### Peugeot e-208 (e-CMP), BMS 6B4 → 694

Le mode `01` standard répond `NO DATA` (EVNotify #205). Tout passe par l'UDS `0x22` en CAN 11 bits 500 kbit/s. La BMS ne répond que voiture allumée (READY) ; voiture éteinte, même en charge, elle se tait (WiCAN #543). Premiers modèles 2020-2021 : le CAN diagnostic était parfois sur les broches 3/8 au lieu de 6/14, corrigé par une mise à jour de l'infotainment (OVMS).

Initialisation : `ATWS ATE0 ATL0 ATS0 ATH1 ATCAF1 ATSP6 ATAT1 ATFCSD300000 ATFCSM1`, puis `ATSH6B4 ATFCSH6B4 ATCRA694`. Les octets A, B, C suivent `62 DID DID`.

| Donnée | Requête | Formule | Confiance | Sources |
|---|---|---|---|---|
| SoC affiché | `22 D410` | (A·256+B)/512 % | `CROSS_CHECKED` | GoingElectric, WiCAN e-208, EVNotify #205 |
| Tension pack | `22 D815` | (A·256+B)/16 V | `SINGLE_SOURCE` (deux profils WiCAN de même origine ; classé « recoupé » à tort le 15/12) | WiCAN e-208, Mokka-e |
| Courant pack | `22 D816` | 32 bits /64 − 1200 A, signe inconnu | `SINGLE_SOURCE` | WiCAN Mokka-e |
| Température moyenne | `22 D877` | A − 40 °C (un octet) | `SINGLE_SOURCE` | OBDb Peugeot-e-208 (`208_BAT_AVG_T`) ; relevé e-208 du 17/12/2026 (`30` = 8 °C). La formule WiCAN Mokka-e sur deux octets ne correspond pas à la e-208 |
| Énergie disponible | `22 D865` | raw/64, unité probable kWh | `SINGLE_SOURCE` (code inchangé, voir note) | WiCAN Mokka-e ; OBDb Peugeot-e-208 (`208_HVBAT_KWH`, /64 kWh) |
| SoH | `22 D860` | (B·256+C)/16 % | `SINGLE_SOURCE` (code inchangé, voir note) | WiCAN e-208 ; OBDb Peugeot-e-208 (`208_HVBAT_SOH`, bix 8, /16 %) |

Note Alpha 4 (17/12/2026) : OBDb (github.com/OBDb/Peugeot-e-208, `signalsets/v3/default.json`, CC BY-SA) donne les mêmes
formules pour `D865` et `D860`. Les niveaux de confiance du profil **ne sont pas relevés** dans le code : changer un niveau
modifie l'empreinte du profil et annulerait la validation déjà donnée par le conducteur. L'énergie `D865` n'entre dans les
calculs qu'après le contrôle automatique à trois niveaux (`EnergyCheck`, voir `RANGE_AUDIT.md`). OBDb documente aussi
`D434` (température extérieure, ECU 6A2 → 682) et `D49C` (compteur) : non ajoutés pour la même raison, à faire avec la
prochaine version du décodeur. Aucune source ne documente l'autonomie affichée par la voiture.

Premier relevé réel (17/12/2026, e-208 2020, Vgate iCar Pro en SPP « Android-Vlink », ELM327 v2.3, voiture garée) :
D410 = 37,57 % (confirmé par le conducteur sur le tableau de bord), D815 = 390,9 V, D816 = 0,84 A, D865 = 13,52 kWh,
D860 = 90,56 %, D877 = 8 °C. `ATFCSM1` répond « ? » sur ce boîtier : le contrôle de flux manuel est retiré de
l'initialisation e-CMP (toutes les lectures tiennent en une trame). Décodeur e-CMP passé en version 2 : la validation
du niveau donnée avec l'Alpha 3 est à refaire une fois. Réponses brutes gardées en test : `ObdE208RealReadingTest`.

Non trouvés en UDS : état de charge en cours, puissance de charge. OVMS travaille sur des trames diffusées (0x462, 0x522) sans décodage stable pour l'e-208.

### Hyundai Kona Electric, BMS 7E4 → 7EC

Initialisation : `ATWS ATE0 ATL0 ATS0 ATH1 ATCAF1 ATSP6 ATAT1 ATST96`, puis `ATSH7E4 ATFCSH7E4 ATCRA7EC`. Réponses multi-trames ISO-TP. Indice 0 = premier octet après `62 01 01` (lettre `a` de JejuSoul, `bix 0` d'OBDb). Les trois sources donnent les mêmes positions une fois leurs conventions d'indexation alignées (WiCAN compte aussi les octets d'en-tête de trame : `B10` = indice 4).

| Donnée | Requête | Octets | Formule | Sources concordantes |
|---|---|---|---|---|
| SoC BMS | `22 0101` | 4 | x/2 % | JejuSoul (`e/2`), OBDb (`bix 32`), WiCAN (`B10/2`) |
| Courant pack | `22 0101` | 10-11 signés | x/10 A, signe non précisé | JejuSoul (`K`,`L`), OBDb (`bix 80`), WiCAN (`S17`,`B18`) |
| Tension pack | `22 0101` | 12-13 | x/10 V | JejuSoul (`m`,`n`), OBDb (`bix 96`), WiCAN (`B19:B20`) |
| Température max | `22 0101` | 14 signé | °C | JejuSoul (`O`), OBDb (`bix 112`), WiCAN (`S21`) |
| Température min | `22 0101` | 15 signé | °C | JejuSoul (`P`), OBDb (`bix 120`), WiCAN (`S22`) |
| SoH | `22 0105` | 25-26 | x/10 % | JejuSoul (`z`,`aa`), OBDb (`bix 200`), WiCAN (`B34:B35`) |
| SoC affiché | `22 0105` | 31 | x/2 % | JejuSoul (`af/2`), OBDb (`bix 248`), WiCAN (`B41/2`) |

Ces sources ont été écrites pour la 1re génération (et la plateforme E-GMP pour WiCAN). OBDb applique ces lectures à toutes les années depuis 2021 sans distinguer les générations, et le profil WiCAN « Hyundai: Kona » ne précise pas la génération : rien ne prouve que la Kona SX2 48 kWh réponde pareil. D'où `ASSUMED` pour ce profil.

Pas encore lus : indicateurs de charge (`0101` octet 7, bits 5 à 7 selon JejuSoul), énergie cumulée. Prévus après validation des bases.

### Voitures essence, diesel et hybrides : paramètres standard (service `01`), moteur 7E0 → 7E8

Profil `standard-fuel` (`StandardObd`), Alpha 6. Les formules sont les mêmes pour toutes les marques (SAE J1979, ISO 15031-5), mais chaque voiture choisit ce qu'elle fournit.

| Donnée | Requête | Formule | Fréquence |
|---|---|---|---|
| Paramètres disponibles | `01 00`, `01 20`, `01 40` | 4 octets, un bit par paramètre, bit de poids fort en premier | 30 s (`00`), 10 min |
| Niveau du réservoir | `01 2F` | 100/255 × A, en % | 30 s |
| Débit de carburant | `01 5E` | (256 A + B)/20, en L/h | 2 s |
| Type de carburant | `01 51` | code : 1 essence, 4 diesel | 10 min |

- Source : tableau SAE J1979 publié par Wikipédia, https://en.wikipedia.org/wiki/OBD-II_PIDs (`SINGLE_SOURCE`). **Aucune voiture à carburant n'a encore été lue : simulateur seulement.**
- La voiture est interrogée d'abord sur ce qu'elle fournit. Un paramètre qu'elle ne déclare pas n'est jamais demandé, et rien ne le remplace : pas de débit déduit de l'air admis (`01 10`), faux pour un diesel et approximatif pour une essence.
- Seul le CAN 11 bits à 500 kbit/s est lu (`ATSP6`). Les voitures plus anciennes ou en CAN 29 bits restent sans lecture ; la saisie manuelle fonctionne.
- Le niveau ne sert qu'après une question unique au conducteur (« La jauge de carburant indique-t-elle aussi environ N % ? »), par véhicule et par adaptateur, et avec un adaptateur associé à ce véhicule. Si le code carburant contredit le véhicule, les lectures sont ignorées : l'adaptateur est dans une autre voiture.
- Litres = pourcentage × capacité du réservoir, sur la médiane des 7 dernières lectures (`FuelMeter`). Sans capacité connue, aucun litre n'est affiché. Le niveau est marqué « mesuré » à l'arrêt et redevient « estimé » dès que la voiture roule sans nouvelle lecture.
- Apprentissage de la consommation, propre au véhicule : par le débit tous les 25 km suivis de bout en bout, sinon par une baisse d'au moins un quart de réservoir sans interruption. Jamais pour un hybride rechargeable, dont la part électrique passerait pour un moteur sobre.

## Données demandées et état

| Donnée | e-208 2020 | Kona 1re gén. | Comment |
|---|---|---|---|
| SoC réel | Lu, recoupé | Lu (BMS et affiché), recoupé | Navigation après approbation |
| SoH | Lu, 1 source | Lu, recoupé | Laboratoire (navigation une fois `VEHICLE_VALIDATED`) |
| Température batterie | Lue (moyenne), 1 source | Lue (min/max), recoupée | Laboratoire |
| Tension, courant | Lus, 1 source | Lus, recoupés | Laboratoire (navigation une fois `VEHICLE_VALIDATED`) |
| Puissance instantanée, énergie consommée et récupérée | Calculées (U×I intégré, `MeasuredEnergyIntegrator`), signe du courant inconnu tant qu'aucun relevé en roulage ou en charge ne l'établit | idem | Laboratoire énergétique seulement, étiquetées « calculées » ; jamais transmises à la navigation |
| Consommation réelle | Déduite des baisses de SoC mesuré par `TripEnergyMonitor` en navigation | idem | Pas de consommation instantanée |
| Puissance de recharge | Non disponible voiture éteinte ; voiture allumée, U×I | idem | Non implémenté comme valeur dédiée |
| Capacité utile estimée | Énergie ÷ SoC dans le laboratoire | Non (pas de PID énergie lu) | Estimation affichée comme telle |

## Mesures dérivées et qualité de liaison (Alpha 4, 17/12/2026)

Aucun PID ni formule nouvelle : tout ce qui suit est calculé à partir des valeurs déjà décodées.

- **Puissance et énergie** (`obd/MeasuredEnergy.kt`). Une puissance P = U × I n'est formée que si la tension (D815) et
  l'intensité (D816) ont été lues à 2 s d'écart au plus (`MAX_SKEW_MS`) ; chaque lecture ne sert qu'une fois. Deux
  puissances successives à 45 s au plus (`MAX_GAP_MS`, un peu plus de deux périodes de 20 s) sont reliées par un
  trapèze, coupé au passage par zéro. Au-delà, ou après une perte de liaison, un arrêt ou une mise en veille, le temps
  est compté en trou (`EnergyMeter.gapS`) et rien n'est extrapolé. Seules les lectures `MEASURED` comptent : le
  simulateur ne produit jamais de compteur. Ces valeurs sont **calculées** par VoltNav, jamais présentées comme
  fournies par la voiture, et n'alimentent pas la navigation.
- **Signe du courant D816**. Inconnu dans les sources (WiCAN Mokka-e). Le seul relevé réel (17/12/2026) est voiture
  garée contact mis : +0,55 à +0,91 A, soit 200 à 350 W, ce qui *ressemble* à la consommation des auxiliaires avec un
  courant de décharge positif, mais ne prouve rien (un décalage de zéro donnerait la même chose). `CurrentSign.UNKNOWN`
  reste donc la valeur du profil. `CurrentSignDetector` établit le signe sur un trajet quand le niveau baisse (ou monte)
  d'au moins 2 points pendant qu'au moins 1 Ah a été intégré sur 5 min ou plus ; le résultat est affiché dans le
  laboratoire énergétique avec sa justification, sans être écrit dans le profil. Tant que le signe est inconnu, seules
  les énergies par polarité (courant positif / négatif) sont montrées.
- **Liaison** (`obd/LinkQuality.kt`). Chaque perte d'une liaison *ouverte* est classée : `NORMAL` (arrêt de la source,
  veille de la voiture après 60 s de silence, erreur Bluetooth voiture à l'arrêt, échecs de requêtes alors que la
  voiture était déjà muette) ou `ABNORMAL` (erreur Bluetooth pendant la navigation ou le roulage, échecs de requêtes
  voiture allumée). Une tentative de réouverture qui échoue n'est **pas** une perte : elle est comptée à part, ce qui
  évite de gonfler les compteurs quand la voiture est garée. Le temps de reconnexion est mesuré. Le journal porte une
  ligne `link loss kind=… reason=… moving=…` par perte et chaque export commence par un bloc `# summary` (échanges,
  valeurs décodées et rejetées par signal, commandes refusées « ? », erreurs par type, pertes par classe).
- **Filtrage des appareils** (`DeviceFilter`, `ObdSetup`). Classe Bluetooth majeure (audio/vidéo, objet connecté,
  téléphone, ordinateur…) et noms d'écouteurs, casques, montres : ces appareils ne sont jamais présélectionnés ni
  listés par défaut dans l'assistant, l'écran de l'adaptateur et le laboratoire OBD2 ; « Afficher tout » les montre
  avec une confirmation explicite.

## Batterie et charge

| Élément | e-208 2020 | e-208 51 kWh | Kona SX2 48 kWh | Source |
|---|---|---|---|---|
| Utile | 46,3 kWh | 48,1 kWh | 48,4 kWh | ev-database (1168, 1836, 1829) |
| DC | ≈ 100 kW, courbe Fastned | 100 kW, courbe 2020 reprise | 75 kW crête, 50 kW en moyenne 10→80 % (43 min) | ev-database, InsideEVs |
| AC | 7,4 kW (11 kW en option) | 11 kW | 11 kW (7,2 kW selon pays) | ev-database |
| Consommation de référence | 160 Wh/km à 90 km/h | idem 2020 (supposé) | 141 Wh/km à 90 km/h, ramené de 179 Wh/km autoroute | ev-database + modèle VoltNav |

La courbe de la Kona SX2 n'est pas publiée : VoltNav suppose 50 kW constants jusqu'à 80 %, puis 20 kW et 7 kW. C'est une approximation prudente, corrigée par l'apprentissage sur trajets réels.

## Licences

VoltNav reste sous Apache 2.0. Aucun fichier ni code des projets ci-dessous n'est copié : seuls des faits techniques (identifiants, positions d'octets, facteurs d'échelle) sont repris, réécrits et cités.

| Source | Licence | Usage |
|---|---|---|
| WiCAN (meatpiHQ/wican-fw) | GPL-3.0 | Faits seulement, pas de code ni de fichier JSON copié |
| OBDb Hyundai-Kona | CC BY-SA 4.0 | Faits seulement, cités. OBDb demande d'être prévenu avant la diffusion d'un produit utilisant ses données : à faire par Guillaume avant une diffusion publique |
| JejuSoul OBD-PIDs-for-HKMC-EVs | non précisée dans le dépôt | Faits seulement, cités |
| EVNotify, OVMS | GPL / MIT selon les modules | Comportement de la voiture seulement |
| GoingElectric, Stack Overflow | contenus de forum | Faits seulement, cités |

## Sources

- GoingElectric, PID et init e-CMP : https://www.goingelectric.de/forum/viewtopic.php?p=1514148
- OVMS #719 : https://github.com/openvehicles/Open-Vehicle-Monitoring-System-3/issues/719
- EVNotify #205 : https://github.com/EVNotify/EVNotify/issues/205
- WiCAN e-208 : https://raw.githubusercontent.com/meatpiHQ/wican-fw/main/vehicle_profiles/peugeot/e-208.json
- WiCAN Mokka-e : https://raw.githubusercontent.com/meatpiHQ/wican-fw/main/vehicle_profiles/opel/mokka-e.json
- WiCAN Kona : https://raw.githubusercontent.com/meatpiHQ/wican-fw/main/vehicle_profiles/hyundai/kona.json (étend `ioniq5-6.json`)
- WiCAN #543 (sommeil de la BMS) : https://github.com/meatpiHQ/wican-fw/issues/543
- JejuSoul, BMS Kona/Niro : https://github.com/JejuSoul/OBD-PIDs-for-HKMC-EVs/blob/master/Hyundai%20Kona%20EV%20&%20Kia%20Niro%20EV/extendedpids/003_Kona&Niro_EV_BMS.csv
- OBDb Hyundai-Kona : https://github.com/OBDb/Hyundai-Kona (signalsets/v3/default.json)
- Vgate iCar Pro BLE, UUID GATT : https://stackoverflow.com/questions/61427535
- OVMS, broches : https://www.openvehicles.com/node/2505
- ABRP, alertes tableau de bord : https://abrp.featurebase.app/p/obd-connection-triggers-safety-warnings-on-dashboard-on-vauxhall-combo
- ev-database : https://ev-database.org/car/1168/Peugeot-e-208 , https://ev-database.org/car/1836/Peugeot-e-208-51-kWh , https://ev-database.org/car/1829/Hyundai-Kona-Electric-48-kWh
- InsideEVs / Fastned : https://insideevs.com/news/463106/peugeot-e208-dc-charging-test/
