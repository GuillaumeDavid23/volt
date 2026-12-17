# Audit de l'autonomie et chantier OBD2 simplifié (Alpha 4)

Rédigé le 17/12/2026 à partir du premier essai réel (Peugeot e-208 2020, Vgate iCar Pro BLE). Ce chantier est indépendant de l'Alpha 3 et **ne sera pas fusionné avant l'analyse des premiers essais de Guillaume**.

Rien de ce qui suit n'a été validé sur la voiture. Les calculs sont vérifiés par des tests unitaires. Les écrans sont vérifiés par des captures Robolectric, ni sur téléphone ni dans Android Auto.

## 1. Constat

| Donnée | Valeur |
|---|---|
| Niveau de batterie VoltNav (D410) | 38 % |
| Autonomie VoltNav (Alpha 3) | 123 km |
| Autonomie du tableau de bord Peugeot | 80 km |
| Énergie disponible lue (D865) | 13,52 kWh |
| SOH lu (D860) | 90,56 % |
| Compteur | 148 286 km |

VoltNav annonce 54 % de plus que le compteur.

## 2. Origine de l'écart dans le code (Alpha 3)

`VoltVehicle.Model.range` calculait `BatteryState.availableEnergyKwh(46,3) / conso(80 km/h) × 100` :

1. **Énergie : +30 %.** `BatteryState.energyKwh` et `sohPercent` restent `null` tant que le PID n'est pas `VEHICLE_VALIDATED` (`ObdVehicleDataProvider.navigationBattery`). D865 et D860 sont `SINGLE_SOURCE`, donc l'énergie était 38 % × 46,3 kWh (capacité utile d'une batterie **neuve**) = 17,6 kWh, au lieu des 13,52 kWh lus.
2. **Consommation : +19 %.** Le profil `PEUGEOT_E208_2020` donne 160 Wh/km à 90 km/h. La courbe de vitesse du modèle (45 % de pertes fixes, 55 % aérodynamiques en v²) donne 141,5 Wh/km à 80 km/h, sans température ni chauffage : c'est une valeur de temps doux. ev-database donne pour cette voiture 149 Wh/km en mixte par temps doux et 201 Wh/km par temps froid ([car 1168](https://ev-database.org/car/1168/Peugeot-e-208)). Avec 13,52 kWh, les 80 km du compteur correspondent à 169 Wh/km.
3. **Apprentissage trop lent pour corriger seul.** `ConsumptionLearner` n'agit qu'après 2 trajets et 40 km, chaque fenêtre ne déplace le facteur que de 30 % au plus, et le facteur était plafonné à 1,4. Il comptait l'énergie en % × capacité neuve : avec un SOH appliqué ailleurs, l'usure aurait été comptée deux fois.

17,6 / 13,52 × 169 / 141,5 = 1,55 : les deux hypothèses expliquent l'écart observé (1,54) sans autre cause.

Ce qui n'est pas en cause : la capacité utile du profil (46,3 kWh, ev-database), le décodage du niveau (38 % identique au tableau de bord), la vitesse de référence.

Point ouvert : 13,52 kWh pour 38 % donne 35,6 kWh pour une batterie pleine, alors que 46,3 kWh × 90,56 % donnent 41,9 kWh. Soit D865 exclut une réserve basse, soit le SOH ne décrit pas la même grandeur. Une seule mesure ne permet pas de trancher : c'est l'objet de la vérification à 3 niveaux (§3.2).

## 3. Corrections (branche Alpha 4)

Aucun coefficient n'est ajusté pour retrouver les 80 km de Peugeot, et aucune consommation hivernale fixe n'est appliquée (consignes de Guillaume du 17/12).

### 3.1 `RangeEstimator` (libs/ev, `range/RangeEstimator.kt`)

- **Énergie**, par ordre de préférence : énergie lue et vérifiée sur ce véhicule (`MEASURED_ENERGY`), sinon niveau × capacité × SOH validé (`SOC_AND_HEALTH`), sinon niveau × capacité neuve (`SOC_AND_NEW_CAPACITY`). Le SOH n'est **jamais** appliqué en plus d'une énergie mesurée, qui l'inclut déjà.
- **Consommation** : le modèle à 80 km/h, avec le facteur appris sur les trajets de ce véhicule, et la température extérieure seulement quand elle est lue. Le résultat est une plage dont la largeur dit ce que VoltNav sait : ±10 % avec une consommation apprise, ±15 % avec une température connue, ±20 % avec le modèle seul. Le chiffre affiché est le centre.
- `VehicleTelemetry.range` porte le chiffre, la plage et les deux bases. `rangeKm` reste disponible pour Android Auto et les notifications.
- L'arrivée estimée convertit les kWh en points avec la même capacité que la lecture (`RangeEstimator.capacityKwh`).

### 3.2 Vérification automatique de l'énergie à 3 niveaux (`obd/EnergyCheck.kt`)

Choix validé par Guillaume le 17/12. Sur la voiture réelle uniquement (jamais avec le simulateur), chaque lecture de D865 est associée au niveau lu dans les 20 s. VoltNav garde un couple par tranche de 5 points. L'énergie entre dans les calculs quand toutes ces conditions sont réunies :

- au moins 3 niveaux, étalés sur 20 points ou plus ;
- une droite énergie = a × niveau + b passe à moins de max(0,5 kWh ; 1,5 % de la capacité) de chaque point ;
- l'énergie d'une batterie pleine (a × 100) est comprise entre 50 % et 105 % de la capacité utile neuve, et |b| ≤ 15 % de cette capacité.

Un couple suivant qui casse la droite retire aussitôt l'énergie des calculs. La vérification est liée à l'empreinte du profil et à l'adaptateur, comme l'approbation du niveau, et elle est conservée d'un jour à l'autre (`volt_obd_energy_check_<profil>`). Elle ne transforme pas le PID en `VEHICLE_VALIDATED` pour toutes les voitures.

Le SOH et la température batterie restent hors calcul et masqués dans le tableau de bord : leur décodage n'a qu'une source et aucun relevé physique ne les confirme.

### 3.3 Apprentissage (`ConsumptionLearner`)

- L'énergie d'un tronçon est comptée comme l'autonomie la compte (`RangeEstimator.energyKwh`). Un tronçon dont les deux bouts ne sont pas comptés pareil (énergie mesurée d'un côté, % × capacité de l'autre) est ignoré.
- Le facteur maximal passe de 1,4 à 1,6. Le froid réel d'une citadine dépasse 1,4 fois le modèle à 80 km/h : 201 contre 141 Wh/km pour la e-208.
- Inchangé : 20 km et 8 points minimum par fenêtre, poids au plus 30 %, actif après 2 fenêtres et 40 km.

### 3.4 Planification prudente des recharges

`VoltVehicle.planningProfile()` donne au planificateur (préparation du trajet, itinéraires comparés, nouveau calcul après une recharge) la capacité réelle de la batterie lue quand elle est **plus basse** que celle d'une batterie neuve. Elle n'est jamais plus haute. Les réserves du planificateur (arrivée, borne) sont inchangées.

### 3.5 Autonomie de la voiture

Ni OBDb ni les sources de `OBD2.md` ne documentent de PID d'autonomie pour la e-208. L'autonomie de la voiture n'est donc pas lue, et l'écran le dit (« Autonomie calculée par VoltNav, pas celle affichée par la voiture »). Android Auto peut fournir une autonomie (`CarReportedEnergy`, affichage seulement), mais cela n'a pas été essayé sur la e-208.

## 4. Connexion simplifiée

- **Assistant en 3 étapes** (`ObdSetupActivity`, logique dans `obd/ObdSetup.kt`) :
  - brancher l'adaptateur et mettre le contact ;
  - recherche BLE et Bluetooth Classic, adaptateurs probables en tête, sans adresse affichée ;
  - vérification réelle avec la voiture.

  Les autorisations, l'activation du Bluetooth et l'appairage (Classic) sont gérés par l'assistant. Le transport SPP ou BLE se déduit du type d'appareil. Chaque échec a un message et une solution : voiture éteinte, adaptateur muet, injoignable, modèle non lu, véhicule absent. Le profil OBD2 est associé seul quand un seul convient au modèle du garage.
- **Validation du niveau** : la question « le tableau de bord affiche-t-il aussi 38 % ? » n'est posée qu'une fois, dans l'assistant. Le garde-fou des profils expérimentaux est conservé : sans ce « oui », le niveau n'alimente pas la navigation.
- **Adaptateur par véhicule** : chaque adaptateur configuré garde son transport et son nom. En sélectionnant un autre véhicule du garage, VoltNav reprend l'adaptateur de ce véhicule (`followVehicleAdapter`).
- **Inchangé et conservé** : lecture seule, liste blanche, arrêt complet après 60 s de voiture muette, reprise seulement en navigation ou en roulage, données périmées affichées avec leur âge et retirées des calculs, fonctionnement sans OBD2 (saisie manuelle, estimation).
- **Configuration avancée** : le choix manuel d'un adaptateur appairé et le Laboratoire OBD2 restent accessibles depuis l'assistant et le tableau de bord.

## 5. Tableau de bord « Véhicule électrique »

Il affiche le véhicule sélectionné, l'état de connexion (Connecté, Voiture éteinte, Connexion perdue, Sans OBD2, Simulation), le niveau, la provenance en une ligne, l'autonomie VoltNav avec sa plage et sa base, et l'énergie restante avec sa base. Le SOH et la température batterie n'apparaissent qu'une fois validés ; la puissance instantanée est absente tant que le signe du courant n'est pas vérifié. La saisie manuelle du niveau et le bouton de recharge disparaissent quand un niveau est lu en direct (le bouton reste pour rouvrir une recharge en cours). La simulation et le laboratoire sont rangés dans « Paramètres avancés ». Captures : `alpha4/captures/` (Robolectric, données d'exemple).

## 6. Outils de collecte pour les essais

Dans le Laboratoire OBD2, le bouton « Noter les valeurs du tableau de bord » enregistre ce que la voiture affiche (niveau, autonomie, température extérieure). Chaque saisie est stockée avec toutes les valeurs OBD2 de l'instant (même celles hors calcul), leur âge, l'autonomie VoltNav et ses bases, et l'état de la vérification d'énergie. Le fichier `files/obd/voltnav-releves-tableau-de-bord.csv` est exporté avec les relevés et ne contient ni position ni adresse. Le journal de diagnostic et les relevés horodatés existants sont inchangés.

## 7. Tests

Les tests unitaires de libs/ev passent tous, y compris les nouveaux : `RangeAuditTest` (non-régression du constat réel), `EnergyCheckTest`, `ObdSetupTest` et `FieldRecordTest`. ktlint et detekt passent pour ev et app, et l'app compile. Les captures Robolectric du tableau de bord et de l'assistant sont dans `alpha4/captures/`.

Les scénarios couverts par ces tests :

- avec et sans adaptateur ;
- énergie vérifiée et non vérifiée ;
- énergie incohérente (constante, courbe, unité ou échelle fausse) ;
- vérification retirée par une lecture suivante ;
- simulateur exclu de la vérification ;
- fusion des appareils trouvés par la recherche et des appareils appairés ;
- verdicts de l'assistant (voiture éteinte, adaptateur muet, injoignable, modèle non lu, sans profil) ;
- changement de véhicule : l'apprentissage repart à zéro, et l'adaptateur suit le véhicule.

## 8. Essais physiques nécessaires (ordre conseillé)

1. Assistant complet avec le Vgate iCar Pro sur la e-208 : recherche, connexion, question sur le niveau, puis reconnexion automatique au démarrage suivant.
2. Niveaux à au moins 3 moments espacés de 20 points ou plus (par exemple 80 %, 55 %, 30 %) : à chaque fois, « Noter les valeurs du tableau de bord » (niveau et autonomie Peugeot), puis export des relevés. Ces relevés diront si D865 suit le niveau (vérification automatique) et si son décodage /64 en kWh est juste.
3. Un trajet de 40 km ou plus avec l'OBD2, pour activer l'apprentissage, puis comparaison de l'autonomie VoltNav avec celle du compteur.
4. Écran éteint et Android Auto pendant la navigation : la reconnexion et l'absence de mesures périmées n'ont jamais été vérifiées sur téléphone.
5. Voiture garée : vérifier dans le journal que l'arrêt après 60 s de silence se produit toujours.

## 9. Hypothèses restantes

- D865 est l'énergie restante en kWh (source WiCAN Mokka-e et OBDb e-208, de même origine possible). La vérification à 3 niveaux confirme qu'elle suit le niveau, pas son unité exacte ; la borne « 50 à 105 % de la capacité » écarte les erreurs d'échelle grossières.
- La largeur des plages (10, 15 et 20 %) est un choix d'affichage, documenté ici, à revoir avec les relevés.
- La température extérieure n'est pas lue : D434 (ECU 6A2, OBDb) l'est peut-être, mais l'ajouter changerait l'empreinte du profil et annulerait l'approbation du niveau donnée par Guillaume. Ce sera fait après ses relevés, avec la mise à jour des niveaux de confiance.
- Le modèle apprend un facteur unique par véhicule. Une consommation par vitesse et par température est l'étape suivante, une fois des trajets mesurés disponibles.
