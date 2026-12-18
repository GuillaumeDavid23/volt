# Alpha 4 : rapport de contre-expertise global (17/12/2026)

Ce rapport est destiné à une contre-expertise externe (ChatGPT). Il résume tout le travail fait sur l'Alpha 4 et
renvoie vers les rapports détaillés. Il distingue ce qui est **vérifié par des tests automatiques**, ce qui est
**vérifié sur émulateur** et ce qui **reste à valider sur téléphone, en voiture ou dans Android Auto**. Rien n'est
présenté comme validé en voiture.

## 1. Références à auditer

| Élément | Valeur |
|---|---|
| Dépôt | `GuillaumeDavid23/volt` |
| Branche | `claude/project-thread-0rzviz` |
| PR | 59, brouillon, vers `integration/alpha-3`. **Ne pas fusionner avant l'analyse des essais OBD2 réels** (consigne de Guillaume). |
| Base | Alpha 3 finale (`d74475fd`) + `integration/alpha-3` jusqu'à la PR 63 (`b1e41a3b`) incluse |
| SHA du code audité | `39e88c3f` (candidate 2) |
| APK candidate 2 | `alpha4/VoltNav-ALPHA4-candidate2-39e88c3f-arm64.apk`, versionCode 30505189, SHA-256 `dd964d08d53509a3d386f310a115eb418c99a8d0798dbd0dab7d9114e89605e8`, run CI 50144629192 (tests, style, contrôle de version, APK, démarrage sur émulateur : verts) |
| APK candidate 1 (obsolète) | `48b5f03a`, versionCode 30505000, SHA-256 `5bc1b2dd…840c7`, run 50103900344 : a servi à la campagne émulateur 1 |
| PR liées | 65 (télémétrie de test, fusionnée dans la branche), 66 (mode HTTPS public de la télémétrie, ouverte, base = cette branche) |

## 2. Rapports détaillés (à lire pour chaque domaine)

| Domaine | Document |
|---|---|
| Audit de l'autonomie (123 km affichés contre 80 km sur la voiture) | `docs/volt/RANGE_AUDIT.md` |
| Moteur énergétique energy-2.0, audit de Boufflers → Hesdin | `docs/volt/ENERGY_MODEL.md` |
| Mesure OBD2 (V×I, liaison, filtrage, laboratoire énergétique) | `reviews/ALPHA4_OBD2_MEASURE.md`, `docs/volt/OBD2.md` |
| Planificateur (arrêt inutile, modèle d'itinéraire unique, durées) | `reviews/ALPHA4_PLANNER.md` |
| Navigation (arrivée avec recharges, retour, panneau, notification) | `reviews/ALPHA4_NAVIGATION.md` |
| Volet de préparation, responsive, design system | `reviews/ALPHA4_UI.md` |
| Android Auto (Domicile/Travail, plantage, diagnostics) | `reviews/ALPHA4_ANDROID_AUTO.md` |
| Campagne émulateur 1 et corrections | `reviews/ALPHA4_CAMPAGNE1_FIXES.md` (rapport de campagne : project-files `alpha4/campagne1/`) |
| Télémétrie de test | `docs/volt/TEST_TELEMETRY.md` |
| Changements | `docs/volt/CHANGELOG_ALPHA4.md` |

## 3. Ce qui a été fait

### 3.1 OBD2 : premier export réel (e-208 2020, Vgate iCar Pro)
- Le Vgate se connecte en **Bluetooth classique SPP** (« Android-Vlink »), pas en BLE.
- `22 D877` (température batterie) : **un octet, valeur − 40** (source OBDb Peugeot-e-208). Les réponses `30`, `31` et `32` donnent 8, 9 et 10 °C. L'ancien décodage sur deux octets (formule Mokka-e) les rejetait toutes.
- `ATFCSM1` répond « ? » sur ce boîtier. Le contrôle de flux manuel est retiré, car toutes les lectures e-CMP tiennent en une trame.
- Le décodeur e-CMP passe en version 2. L'empreinte du profil change, donc la validation du niveau donnée par le conducteur est redemandée une fois (règle de sécurité existante).
- Les réponses brutes de l'export deviennent des tests (`ObdE208RealReadingTest`, `ObdRealJournalTest`).
- Aucun niveau de confiance n'est relevé sans relevés à trois niveaux. `Elm327.isAllowed` (lecture seule) est inchangé.

### 3.2 Autonomie et moteur énergétique
- **Audit** : l'écart de 123 km contre 80 km venait de l'énergie (SoC × 46,3 kWh, soit +30 % par rapport aux 13,52 kWh lus) et d'une consommation de référence trop basse pour l'hiver (+19 %).
- **Boufflers → Hesdin** (37 % → 30 % réels, 34 % prévus) : l'ancien moteur utilisait un seul segment plat, sans froid ni chauffage ni relief, et prévoyait 3,7 points. Un test le reproduit.
- **energy-2.0** : un modèle physique par segment de 1 km qui prend en compte :
  - le roulement, l'air (densité, vent dans l'axe) et la pente ;
  - la récupération plafonnée et réduite à froid ;
  - les ralentissements ;
  - le chauffage (pompe à chaleur ou résistif), la climatisation et les auxiliaires ;
  - les pertes d'une batterie froide.
- Sans aucun ajustement, il donne pour la e-208 188 Wh/km à 110 km/h et 20 °C (ev-database : 189) et 255 Wh/km à −10 °C (ev-database : 244).
- Sur Hesdin, il prévoit environ 6 points (7,1 avec un chauffage résistif). **Aucun coefficient n'a été ajusté pour obtenir 7.**
- **Météo** : MET Norway (CC BY 4.0, usage commercial autorisé avec attribution).
  - Au plus 20 points par itinéraire, envoyés au centre d'une maille de 0,1°, jamais à la position exacte.
  - Cache sur disque par maille et par heure.
  - Hors ligne, l'app utilise le dernier cache, puis une valeur saisonnière signalée comme telle.
- **Relief** : il vient des cartes hors ligne, par le JNI existant.
- **Prudence** : le moteur calcule une estimation centrale et une estimation prudente. La planification utilise la prudente, et l'alerte se déclenche dès que la prudente passe sous la réserve.
- **Apprentissage par véhicule** :
  - médiane pondérée par les km, rejet des valeurs aberrantes, pas de 0,15 au plus, rappel vers la physique ;
  - possible sans OBD2, par saisie manuelle du niveau ;
  - l'ancien facteur appris est conservé mais **non appliqué**.
- **SOH** : il n'est jamais appliqué deux fois. Il n'entre dans les calculs qu'une fois validé (D860 ne l'est pas encore).
- **Énergie OBD2 (D865)** : elle n'est utilisée qu'après un contrôle automatique sur trois niveaux de SoC (`EnergyCheck`, décision de Guillaume). La question reste ouverte : 13,52 kWh à 37,57 % donnent 36 kWh pour une batterie pleine, contre 41,9 attendus.

### 3.3 Mesure OBD2 et laboratoire énergétique
- **Puissance** : P = U × I seulement si les deux mesures ont au plus 2 s d'écart. L'énergie est intégrée par trapèzes, **sans extrapoler les trous** (au-delà de 45 s, le trou est compté à part).
- **Signe du courant de D816** : inconnu. Tant qu'il n'est pas établi sur un vrai trajet, l'énergie mesurée n'est pas utilisée. Ce sont des valeurs calculées, jamais présentées comme fournies par la voiture.
- **Pertes de liaison** : les pertes normales (arrêt, veille) sont séparées des pertes anormales (en roulant). Les réouvertures ratées ne comptent plus comme des pertes.
- **Filtrage** : les appareils audio et les montres sont exclus des trois sélecteurs d'adaptateur. C'est le laboratoire OBD2 qui avait choisi les écouteurs.
- **Laboratoire énergétique** (Réglages › Véhicule) : prévision et réalité, contributions par cause, sources et valeurs de repli, calibration, version du moteur. Export CSV anonymisé.

### 3.4 Planification, itinéraires, navigation (P0)
- **Amiens** : un arrêt automatique qui n'apporte pas d'énergie utile (moins de 3 points) est retiré et le trajet replanifié. Les arrêts ajoutés par le conducteur ne sont jamais retirés.
- **Modèle d'itinéraire unique** (`TripOption`) : le résumé, le comparateur, le coût et la navigation lisent la même source. Les résultats obsolètes sont ignorés. Les écarts sont calculés recharges comprises.
- **Royan** : l'heure d'arrivée et le temps restant en navigation comptent les recharges restantes (02:25 au lieu de 00:08).
- **Retour Android en navigation** : il ferme d'abord les panneaux, puis propose trois choix (continuer, arrêter et conserver, arrêter).

### 3.5 Interface
- **Volet de préparation** : un résumé lisible sans glisser, des cartes d'itinéraires comparables, une frise unique des étapes, les détails repliés, et « Remplacer » une borne parmi les bornes proches. Les noms de bornes sont remis en casse normale.
- **Panneau de navigation** : arrivée, temps et distance restants, batterie actuelle et à destination avec sa provenance, prochaine recharge concrète. Les boutons de carte restent au-dessus du panneau.
- **Notification enrichie.**
- **Écran Véhicule électrique** en tableau de bord, et assistant de connexion OBD2 en trois étapes.
- **Design system** : styles communs, dialogues Material, boutons Volt.

### 3.6 Android Auto (retour d'essai du 17/12, 18h52 : carte noire puis plantage)
- Domicile et Travail sont accessibles en un appui sur l'écran carte.
- **Bug corrigé** : `updateTrip` était appelé après l'arrêt de la navigation par l'hôte, ce qui fait planter l'app.
- **Journal des plantages** (Java, natif, ANR via ApplicationExitInfo) : local, partageable depuis les réglages.
- **Cause du plantage du 17/12 (18:11, Paris) : établie par la symbolisation du tombstone** (§8) : le point d'ancrage du guidage passait au-dessus de l'horizon de la vue 3D, la caméra partait au loin (carte noire) puis hors du monde, et `ScaleInto` faisait un `LOG(LERROR)` qui arrête l'app en Debug. Corrigé dans `my_position_controller.cpp`. La mise en page Android Auto qui a envoyé ce décalage n'est pas identifiée : un avertissement la nommera.

### 3.7 Télémétrie de test (fil dédié, PR 65 et 66)
- Elle est **éteinte par défaut**, demande un consentement explicite et n'est jamais nécessaire pour naviguer. Elle ne collecte pas de position précise par défaut et ne modifie jamais les paramètres énergétiques.
- **Données produites par l'Alpha 4** :
  - début et fin de trajet ;
  - prévision initiale, périodique et après recalcul (centrale et prudente) ;
  - contributions par cause, échantillons d'énergie, OBD2, liaison, météo et calibration.
- **Serveur** (PR 66) : https://volt.hexoria.fr/telemetrie/, derrière Caddy, pare-feu ufw actif. Les jetons sont gérés par Guillaume.

## 4. Tests

| Suite | Résultat (code `39e88c3f`) |
|---|---|
| `libs/ev` (JVM) | 799 tests, 0 échec. Tous les scénarios sont **synthétiques** (hiver, autoroute, ville, relief, vent, batterie dégradée, sans OBD2, Amiens, Royan, Hesdin). Les seules données réelles sont les réponses OBD2 de l'export. |
| App (Robolectric, Google debug arm64) | 246 tests, 0 échec ; 20 tests de captures sautés sans variable d'environnement |
| C++ `search_tests` | 100 tests verts, dont Royan et Le Mans (classement des localités) |
| Serveur de télémétrie (Python) | 14 tests verts |
| ktlint, detekt, compilation | verts |
| CI GitHub (run 50144629192) | verte, y compris le démarrage sur émulateur et le contrôle de version |

**Campagne émulateur 1** (APK candidate 1, PC de Guillaume) : aucun plantage ni ANR, la mise à niveau depuis l'Alpha 3 conserve le garage. Elle a relevé trois anomalies prioritaires (Amiens à 50 %, « Remplacer », recherche) et des défauts légers, tous corrigés dans la candidate 2 sauf ceux de la section 6. **Rejeu ciblé de la candidate 2** (`39e88c3f`, 17/12 soir) : corrigés et vérifiés sur émulateur : mise à niveau
(garage identique), A1 (Amiens 30 → 50 %), A2 (Remplacer une seule borne), A6 (carte de reprise), A7 (niveau par
véhicule), V1 à V3, panneau et notification, laboratoire énergétique, diagnostics, OBD2 simulé, télémétrie éteinte par
défaut. Android Auto non testable sur cet émulateur. **Anomalies restantes** (corrigées dans la candidate suivante,
voir §6 bis) : A5 toujours présent, Royan 96 % passé de 9 h 01 / 4 recharges à 10 h 14 / 5 recharges, reprise après
arrêt forcé qui replanifie tout et oublie la borne remplacée, « ±14979497 points » après une navigation interrompue,
`charge_tariffs.tsv.gz` absent de l'APK (prix de recharge par défaut). Les cinq sont corrigés dans le code (§6 bis),
sans rejeu sur émulateur pour l'instant.

## 5. Validé et non validé

| Fonction | Tests auto | Émulateur | Téléphone | Voiture / AA |
|---|---|---|---|---|
| Décodage OBD2 e-208 (SoC, U, I, énergie, SOH, température) | oui, réponses réelles | simulé | export réel garé | **non validé en roulant** |
| Contrôle d'énergie sur 3 niveaux | oui | non | non | **à faire** |
| Signe du courant et énergie mesurée | oui (synthétique) | non | non | **à faire** (trajet de 20 min et plus, puis une recharge) |
| Moteur energy-2.0 | oui (synthétique) | non | non | **à faire** |
| Planificateur (Amiens, Royan, Remplacer) | oui | candidate 2 : Amiens 50 % et Remplacer OK ; A5 et Royan KO, corrigés depuis (§6 bis), à rejouer | non | non |
| Retour en navigation, panneau, notification | oui | candidate 1 OK | non | non |
| Notification sur One UI (Now Bar, écran verrouillé) | non | non | **à faire** | — |
| Android Auto Domicile/Travail, correctif `updateTrip` | oui | non | non | **à faire** |
| Journal des plantages | oui | non | **à faire** (exporter après installation) | — |
| Télémétrie | oui | non | non | non |

## 6. Points ouverts et limites connues
1. **Énergie D865** : réserve basse exclue, autre base de capacité ou effet du froid ? Il faut des relevés à trois niveaux, idéalement à deux températures.
2. **Signe du courant D816** : inconnu tant qu'aucun trajet ne l'a établi.
3. **Hesdin** : la distance réelle (environ 15 km d'après les coordonnées, au lieu de 28) et le type de chauffage sont à confirmer.
4. **Paramètres physiques** : roulement, rendements, récupération et auxiliaires sont des ordres de grandeur documentés, pas des valeurs propres à la e-208. Les marges d'incertitude sont des choix VoltNav, à revoir avec des trajets mesurés. L'objectif de 1 à 2 points après calibration **n'est pas atteint**.
5. **Base de capacité** : `SocEstimator` et `ConsumptionLearner` utilisent la capacité nominale, le reste utilise la capacité validée. C'est identique tant que le SOH n'est pas validé.
6. **Température extérieure** : la prévision météo l'emporte sur la mesure de la voiture. C'est un choix à revoir.
7. **Télémétrie** : un trajet avec des recharges VoltNav n'a pas de prévision centrale à l'arrivée, donc pas de ligne d'erreur dans le tableau de bord.
8. **Écran** : chevauchement de la barre d'état en paysage (V3) ; « Tout mettre à jour (38 Mo) » après un téléchargement (cause probablement upstream, non vérifiée).
9. **Plantage Android Auto de 18h52** : cause non établie. Les exports OBD complets du 16 et du 17/12 (684 échanges) n'ont pas encore été fournis, donc les 34 erreurs Bluetooth ne sont pas reclassées.
10. **Licences** : MET Norway (CC BY 4.0, attribution dans « À propos »), OBDb (CC BY-SA, à prévenir avant une diffusion publique), ev-database utilisé seulement comme référence documentaire.

## 6 bis. Anomalies du rejeu de la candidate 2 : causes et corrections

Corrigées dans le code et couvertes par des tests JVM. **Rien n'est encore vérifié sur émulateur, téléphone ou voiture** : le rejeu ciblé est à refaire (preuves de la candidate 2 dans `alpha4/campagne2/`).

1. **A5, Amiens 30 %.**
   - Cause établie : la bascule automatique vers la route 1 reposait sur l'**estimation** du planificateur (1 h 02, sans recharge). Une fois construite, la route 1 demandait elle aussi une recharge (1 h 06). Le niveau de départ était limite : à 30 %, sur 52 km, l'arrivée était presque exactement à la réserve.
   - Cause établie aussi : la bascule était faite une seule fois par trajet et par niveau. Rien ne permettait donc de revenir à la route 0, et la carte de la route 1 gardait son estimation flatteuse.
   - Cause probable, non reproduite : la carte touchée était marquée « active ». Une estimation arrivée en retard pouvait porter l'ancien drapeau actif du routeur, et une carte active n'avait pas d'action au toucher.
   - Corrections :
     - `TripOptions` garde les chiffres **contrôlés** de chaque route déjà construite pour le même trajet, le même niveau et le même choix. La carte affiche ces chiffres au lieu de l'estimation.
     - `preferred()` préfère une route contrôlée.
     - `VoltTripPrep.considerPreferred` revient une fois à la route dont les chiffres contrôlés sont meilleurs.
     - Une seule route peut être affichée, et c'est la route contrôlée.
     - Toute carte autre que la route affichée réagit au toucher, avec la comparaison faite par identifiant.
     - L'étiquette « Fastest » se calcule toujours sur les totaux recharge comprise (`totalS`).
   - Tests : `TripOptionTest.amiens30AnAutomaticChoiceTheBuiltRouteDoesNotKeepIsUndone`, `aLateEstimateNeverMakesTwoShownRoutes`.
2. **Royan 96 %, 10 h 14 et 5 recharges.**
   - Cause : la prudence était comptée deux fois. Le moteur energy-2.0 planifiait sur l'énergie **prudente** (centrale + 10 à 16 % d'écart) et ajoutait en plus les marges complètes de 10 et 15 %. Les changements de la campagne 1 ne sont pas en cause : ils n'étaient pas dans la candidate 1, et le test les fait tourner avec les deux moteurs.
   - Correction : un seul mécanisme. L'énergie centrale est comptée, avec une marge égale à max(minimum, 5 % + écart de la portion). Le détail est dans `ENERGY_MODEL.md` §5.
   - Chiffres sur un Royan **synthétique** de décembre (681 km à 118 km/h, défaut saisonnier) :
     - ancien moteur : 4 recharges, 499 min ;
     - candidate 2 : 5 recharges, 543 min ;
     - correction : 5 recharges, 512 min.
   - La recharge supplémentaire et les 13 min restantes viennent du froid (233 Wh/km contre 218) et de l'écart sur les longues portions. Elles sont plausibles, mais non vérifiées sur route. Les 9 h 01 et 10 h 14 du téléphone ne sont pas reproduits exactement, car la route du test n'est pas celle du routeur.
   - Le contrôle de route raté qui relève les marges (« short by 1.9 points ») reste en place.
   - Test : `RoyanPrudenceTest`.
3. **Reprise après arrêt forcé.**
   - Cause : la reprise rendait au routeur les arrêts de VoltNav, puis la préparation les **planifiait à nouveau**. Les choix du conducteur (borne remplacée, bornes retirées) n'étaient pas sauvegardés.
   - Corrections :
     - `TripSnapshot` (version 2, lit aussi la version 1) sauvegarde les bornes choisies (`pinned`) et exclues.
     - `VoltTripResume.resume` les restaure (`VoltTripPrep.resumeFrom`).
     - La route reconstruite depuis la position actuelle passe par les arrêts restants. `ResumedStops` les retrouve et le **contrôle portion par portion** les valide. Le trajet n'est planifié à nouveau que si ce contrôle échoue, ou si une borne n'est plus sur la route, et les choix du conducteur sont alors gardés.
   - Tests : `TripResumeTest.theDriversChoicesSurviveAResume`, `theStopsLeftAreCheckedNotPlannedAgain`.
4. **« ±14979497 points » et niveau perdu.**
   - Cause : `SocEstimator` comparait l'heure des positions GPS (temps depuis le démarrage du téléphone, `elapsedRealtimeNanos`) à l'heure murale. L'écart d'environ 55 ans était compté comme du temps sans GPS, à 0,5 point par minute.
   - Correction : l'heure murale de la dernière position est gardée à part. Le temps entre deux positions utilise toujours l'horloge monotone. L'incertitude est bornée à 100 points, et l'écran aussi.
   - Niveau perdu : en roulant, le niveau saisi expire au bout de 5 % de batterie consommée. Au changement de véhicule, seule cette saisie expirée était gardée, puis elle était jetée. Désormais, le véhicule repart avec l'**estimation** tirée de cette saisie (`ManualLevels.leaving`), stockée comme estimation avec son incertitude. Au retour, elle est reprise par `SocEstimator.resume`, toujours affichée comme estimation et jamais comme saisie.
   - Tests : `SocEstimatorTest.monotonicFixTimesNeverMeetTheWallClock`, `anEstimateComesBackAsAnEstimate`, `ManualLevelsTest.aTypedLevelExpiredByDrivingLeavesAsItsEstimate`.
5. **`charge_tariffs.tsv.gz` introuvable.**
   - Cause vérifiée dans `build/intermediates/assets` : le plugin Gradle Android décompresse les assets `.gz` à la fusion et retire l'extension. L'APK contient donc `charge_tariffs.tsv` et `charge_points.tsv`, compressés par le zip de l'APK (ni `tsv` ni `gz` dans `noCompress`).
   - `charge_points.tsv.gz` avait le même défaut : la disponibilité des bornes n'a jamais pu se charger.
   - Correction : `PackedAsset.reader` ouvre le nom livré, puis le `.gz` à défaut. Les deux chargeurs l'utilisent. L'emballage n'a pas changé : le fichier livré est le `.tsv` compressé par l'APK, ce qui donne une taille proche.
   - Tests : `PackedAssetTest`, et `VoltPackedAssetsTest`, qui lit avec Robolectric les assets réellement fusionnés par la construction.
   - Conséquence pour A5 : le coût incohérent (2,47 € contre 3,72 € pour la seule recharge IZIVIA) venait sans doute des prix par défaut. C'est à revoir au rejeu.

## 6 ter. Énergie : capacité unique, température, calibration, arrivées par portion

Demande P1 du testeur (§4). Traité dans la branche `alpha4/fin-energy`, couvert par des tests JVM **synthétiques** ; rien n'est vérifié sur route, téléphone ou Android Auto. Détail : `docs/volt/ENERGY_MODEL.md` §4, §5, §6, §9 et §10.

**Ce qui change**
- **Une seule capacité** (`BatteryCapacity`) : brute (affichage), utile nominale (catalogue), effective (énergie vérifiée ÷ niveau, sinon nominale × SOH validé, sinon nominale ; jamais au-dessus de la nominale), SOH appliqué (seulement quand il a servi), énergie disponible. Provenance gardée (`measured`, `validated_soh`, `catalogue`). Tous les consommateurs passent par elle : autonomie, niveau estimé, apprentissage, arrivée en navigation, labo, planificateur, alertes, coût, télémétrie (tableau avant / après dans `ENERGY_MODEL.md` §9). Corrige l'écart du point 5 du §6 : `SocEstimator` comptait ses points sur la capacité nominale.
- **SOH jamais appliqué deux fois** : inventaire de chaque usage de `soh`/`sohPercent` (OBD2, simulateur, autonomie, apprentissage, labo, tableau de bord, télémétrie) ; seul `BatteryCapacity.of` l'applique, et jamais sur une énergie mesurée.
- **Température** (point 6 du §6) : la lecture de la voiture, si elle est fiable (lue sur la voiture, −35 à 50 °C, 10 min au plus), l'emporte sur la prévision pour les 30 min de route qui suivent ; au-delà la prévision ; sans prévision, la lecture est reportée et marquée `MEASURED_EXTRAPOLATED`. **Aucune source ne fournit encore la température extérieure** (D434 non ajouté) : la règle est sans effet sur l'app aujourd'hui.
- **Calibration** : nouvelle exclusion des fenêtres où le GPS a manqué plus de 10 % du temps ; un changement d'itinéraire (annoncé par l'app, ou une destination plus proche détectée) clôt la fenêtre de la correction en trajet, qui comparait sinon l'ancienne prévision à une autre route. L'apprentissage ne compare jamais une prévision de trajet entier : seulement la portion roulée vue par le GPS. Un seul trajet déplace le facteur de 0,15 au plus et n'est pas appliqué (vérifié).
- **Arrivées par portion** (point 7 du §6) : `PlanArrivals` (centrale, prudente, niveau visé à chaque borne, arrivée finale) ; télémétrie `charge_plan` en champs plats `legN_…`, `plan_arrival_pct` dans `energy_prediction`, `prediction_comparable` et énergie de la portion roulée dans `trip_end` (`TEST_TELEMETRY.md`, « Trajets avec recharges »).

**Tests** : `BatteryCapacityTest` (6, dont `noConsumerAppliesTheSohTwice`), `OutsideTemperatureTest` (4), `CalibrationExclusionTest` (5), `PlanArrivalsTest` (2), `InTripEnergyTest` (+2, destination changée) : `libs/ev` 831 tests, 0 échec (812 avant). App (Robolectric, Google debug arm64) : 248 tests, 0 échec, 20 captures sautées. ktlint et detekt verts (ev et app).

**Chiffres qui bougent** : aucun test de scénario existant (Hesdin, Amiens, Royan prudent, planificateur) n'a changé de résultat. Sur le Royan synthétique avec une température de voiture fixe et sans prévision (cas aujourd'hui impossible dans l'app), les tronçons au-delà de 30 min passent en « extrapolé » : 4 recharges, 489 → 491 min à 18 °C ; 5 recharges, 522 → 524 min à 0 °C. Sur la e-208, rien ne change tant que D865 et D860 ne sont pas validés (la capacité reste « catalogue », 46,3 kWh).

**Non validé physiquement** : la capacité effective de la e-208 (36 kWh d'après un seul point D865, contre 41,9 attendus) attend la vérification à 3 niveaux ; la fenêtre de 30 min et l'âge de 10 min de la température, le seuil de 10 % de GPS manquant et la détection de destination plus proche (2 kWh, 3 ×) sont des choix VoltNav à revoir avec des trajets mesurés. Hesdin reste un scénario de validation : aucun coefficient n'y est ajusté, et l'objectif de 1 à 2 points **n'est pas atteint ni revendiqué**.

## 7. Essais physiques demandés
1. Assistant de connexion, puis reconnexion automatique au lancement suivant.
2. Trois niveaux de batterie espacés de 20 points ou plus, en notant les valeurs du tableau de bord (laboratoire OBD2), puis export.
3. Un trajet guidé de 20 min ou plus avec l'OBD2, puis une recharge contact mis (signe du courant), avec l'export du laboratoire énergétique.
4. Refaire Boufflers → Hesdin : distance au compteur, chauffage, export.
5. Android Auto de nuit : les tuiles Domicile/Travail, puis l'export des diagnostics après installation (pour récupérer la trace de 18h52 si Android l'a gardée).
6. Couper le Bluetooth en roulant : on doit voir une perte « anormale » et le temps de reconnexion.

## 8. Plantage natif du 17/12 (SIGABRT, `logging.cpp:44`)

### Faits
- Fiche `38340553-exit-20261217-171133-CRASH_NATIVE` : 17/12 à **17:11:33 UTC (18:11 à Paris)**, `CRASH_NATIVE`, statut 6 (SIGABRT), **premier plan** (importance 100), RSS 526 Mo. Tombstone enregistré sur le téléphone mais **coupé à 262 144 octets** (ancienne limite), et pas encore transmis. Lecture préliminaire du testeur : `logging.cpp:44 AndroidLogMessage(...) : assertion "false" failed`. Juste avant, sous Android Auto en navigation, la carte est devenue entièrement noire.
- Autres fiches : 3 `LOW_MEMORY` et 1 `SIGNALED` 9, toutes **en arrière-plan** : ce sont des arrêts système normaux, pas des plantages.
- **La version plantée n'est pas forcément `39e88c3f`.** La ligne `app:` des fiches était la version qui a écrit la fiche (au démarrage suivant), pas celle qui a planté : Android garde l'historique d'une mise à jour à l'autre, et toutes les fiches, même celles du 16/12, portent `30505189`. Le run 50144629192 (`39e88c3f`) a démarré à 19:59 UTC, **après** le plantage de 17:11 UTC. L'APK installée à ce moment était sans doute une autre version (Alpha 3 finale `d74475fd` ou une candidate, non vérifié). Le `build-id` du tombstone tranchera. La ligne s'appelle désormais `recorded by:`.
- Heure : le §3.6 parle de 18h52, la fiche dit 18:11 heure de Paris. Il faut vérifier s'il s'agit du même événement.

### Ce que veut dire `logging.cpp:44`
`android/sdk/.../core/logging.cpp:44` est `CHECK_LESS(level, base::g_LogAbortLevel, …)` dans `AndroidLogMessage`. L'APK debug compile le C++ en `CMAKE_BUILD_TYPE=Debug`, donc `DEBUG` est défini et `GetDefaultLogAbortLevel()` vaut `LERROR`. Le `CHECK` échoue, puis `ASSERT_CRASH()` = `assert(false)`, d'où le message `assertion "false" failed` qui cite cette ligne.

Conséquence clé : **c'est un `LOG(LERROR)` ou un `LOG(LCRITICAL)` natif qui a arrêté l'app, et non un `CHECK` ou un `ASSERT`.** Un `CHECK`/`ASSERT` en échec passe par `AndroidAssertMessage` et fait son `assert(false)` dans le fichier qui l'appelle : l'abandon citerait alors `vulkan_base_context.cpp` ou un autre fichier, pas `logging.cpp`. Le texte de l'erreur n'était envoyé qu'à logcat (`Logger.log` en Java), il est donc perdu. Ce comportement est voulu en Debug et **n'est pas modifié** (consigne du testeur).

### Symbolisation du tombstone du 17/12
- **Build planté** : le tombstone donne `liborganicmaps.so` avec le `BuildId 0e21eb6325b1f6371d69097cb69717e3d6df044e`. C'est celui de l'APK Alpha 3 finale `VoltNav-ALPHA3-d74475fd-arm64.apk` (vérifié avec `llvm-readelf -n` sur la bibliothèque extraite de l'APK). La version plantée est donc l'Alpha 3 `d74475fd`, pas `39e88c3f`.
- **Symboles** : cette APK n'avait pas d'artefact de symboles. Le commit `d74475fd` a été reconstruit au même chemin que la CI (`/home/runner/work/volt/volt`, NDK 29.0.14206865). Le `build-id` GNU diffère (`1beee62a…`, les informations de débogage changent), mais les sections de code sont identiques octet pour octet à la bibliothèque livrée (SHA-256 vérifiés : `.text` 29 357 000 octets, `.rodata`, `.data.rel.ro`). La symbolisation est donc exacte. Copie non dépouillée : `project-files/alpha4/symboles/liborganicmaps-0e21eb63-d74475fd-rebuilt-unstripped.so`. Recette : [BUILD.md](../BUILD.md#symboliser-un-plantage-natif-tombstone).
- **Pile du fil « Thread-18 »** (le fil du rendu, `FrontendRenderer`) :

| Trame | Fonction | Source |
|---|---|---|
| #02 | `AndroidLogMessage` | `android/sdk/.../core/logging.cpp:44` (`CHECK_LESS(level, g_LogAbortLevel)`) |
| #03 | `df::ScaleInto(...)::$_0::operator()(double)` | `libs/drape_frontend/screen_operations.cpp:122` : `LOG(LERROR, ("Bad scale factor =", k, …))`, commentaire upstream « Will break in Debug, log in Release » (organicmaps#544) |
| #04 | `df::ScaleInto` | `screen_operations.cpp:130` : branche `minY`, `k = (bound.minY − centre.y) / (clip.minY − centre.y)` |
| #05, #06 | `df::Navigator::SetFromScreen` | `navigator.cpp:24` et `:17` : écran hors des bornes, donc `ScaleInto(tmp, GetWorldRect())` |
| #07 | `df::UserEventStream::ProcessEvents` | `user_event_stream.cpp:275` : `m_navigator.SetFromScreen(*screen)` avec l'écran donné par l'animation en cours |
| #08 | `FrontendRenderer::ProcessEvents` | `frontend_renderer.cpp:2770` |
| #09 | `FrontendRenderer::RenderFrame` | `frontend_renderer.cpp:1863` |
| #10 à #12 | boucle du rendu | `BaseRenderer`, `FrontendRenderer::Routine::Do` |

- **Lecture** : ce n'est ni Vulkan, ni EGL, ni une texture, ni le routage (hypothèses ci-dessous, toutes écartées). Une **animation de la caméra** a produit un écran dont le centre est au sud de la limite du monde Mercator (y < −180). Le rectangle d'écran étant centré sur ce centre, `k` est négatif : `ScaleInto` ne peut pas ramener cet écran dans le monde et journalise l'erreur, ce qui arrête l'app en Debug. Une caméra qui regarde un point à des centaines ou des milliers de kilomètres, sans tuiles chargées, explique la **carte noire** juste avant.

### Cause et correction
**Mécanisme prouvé par des tests desktop.** En navigation, le mode « suivre et pivoter » place la position à un point d'ancrage de l'écran, `GetRoutingRotationPixelCenter` = (centre x de la zone visible, `zoneVisible.maxY − décalage`). Le décalage est celui de la mise en page (`UpdateMyPositionRoutingOffset` : hauteur des panneaux du bas, plus la base de la flèche). Rien ne bornait ce point : un décalage plus haut que la zone visible le place **au-dessus du haut de l'écran**. En 3D, chaque image de l'animation de suivi (`MapAnimation::Apply`, chemin `Follow`) fait `MatchGandP3d(position, ancre)` : elle inverse la projection 3D au pixel d'ancrage. Au-dessus du haut de la vue, ce pixel s'approche de l'horizon puis le dépasse (au-delà, le point est derrière la caméra) : la distance au sol devient énorme, change de signe, et la caméra part au loin. L'angle de la perspective automatique dépend de l'échelle (0 à 0,99 × 55°, champ de 60°). Pendant un zoom automatique, l'horizon balaie donc l'écran ; dès que le point d'ancrage est à plus de 0,118 × la hauteur de la vue au-dessus du haut (85 px sur un écran de 720 px), un zoom finit par passer sur l'horizon, et le centre de l'écran sort du monde.

Reproduction (exploration desktop, vue 1920 × 720 en 3D, Paris, cap sud, zoom automatique de 2e-6 à 1,5e-5, images toutes les 0,1 ms) :
- ancre à y = 600, 0, −80 ou −100 : l'écran reste à Paris ;
- ancre à y = −150 : la caméra saute à environ 1 000 km (y Mercator 42,3 au lieu de 56,1), puis `Bad scale factor = -49515.1 … Clip rect = m2::Rect(…, -389.6, …, -389.6)` et abandon sur `logging.cpp` : **le même message, la même branche `minY` (ligne 130), la même pile** (`ProcessEvents` → `SetFromScreen` → `ScaleInto`) que le tombstone ;
- ancre à y = −120 ou −200 : même abandon (branche `minY` ou `maxY` selon le cap).

Les autres points d'ancrage passés à la caméra ne peuvent pas dépasser l'horizon : le centre de la zone visible (mode suivi, rotation, `SetAngle`), et les positions projetées par `PtoP3d` (toujours sous l'horizon). Le point de zoom des gestes en navigation est remplacé par ce même point d'ancrage (`CorrectScalePoint`). Le point d'ancrage du guidage est donc la seule entrée qui peut produire cet écran.

**Correction** (`libs/drape_frontend/my_position_controller.cpp`, `GetRoutingRotationPixelCenter`, vers la ligne 793) : le point d'ancrage reste au plus haut au bord supérieur de la zone visible, `max(maxY − décalage, minY)`. Le bord haut de la vue est toujours sous l'horizon (l'angle maximal est choisi pour). Rien ne change quand le décalage tient dans la zone visible. Le `LOG(LERROR)` de `ScaleInto`, les assertions et `g_LogAbortLevel` ne sont **pas** touchés.

**Diagnostic** (`WarnIfRoutingOffsetDoesNotFit`, même fichier) : quand le décalage ou la zone visible change et que le décalage ne tient pas, un `LOG(LWARNING)` écrit le décalage, la zone visible et la taille de la vue. Le journal natif en anneau garde les `WARNING` : le prochain cas nommera la mise en page fautive.

**Ce qui n'est pas prouvé : quelle mise en page a envoyé ce décalage sous Android Auto.** La voiture envoie `updateMyPositionRoutingOffset(0)` (création, changement et affichage de sa surface), ce qui donne une ancre juste au-dessus du bas de la zone visible. Le téléphone envoie la hauteur de ses panneaux de navigation (`MwmActivity.updateBottomWidgetsOffset`, seulement si l'écran du téléphone est utilisé). Pistes non vérifiées : un décalage du téléphone appliqué au moteur pendant ou après le passage à la voiture (le moteur et `MyPositionController` sont partagés entre les deux surfaces), ou une zone visible très basse envoyée par l'hôte Android Auto. Sur le téléphone, une fiche de lieu ouverte en navigation (zone visible réduite au-dessus de la fiche, `PlacePageUtils`) sous un grand panneau de navigation produit le même cas ; la correction le couvre aussi. Le zoom automatique lissé de l'Alpha 3 (FB-025) change l'échelle à chaque point GPS : il fait passer l'horizon plus souvent, mais n'est pas la cause.

**Tests** (`drape_frontend_tests`, `my_position_controller_tests.cpp`) :
- `RoutingAnchorKeepsTheOffsetThatFits` : un décalage de 200 px garde l'ancre à `720 − 200 − base de la flèche`, comme avant ;
- `RoutingAnchorStaysInTheVisibleViewport` : un décalage de 838 px (ancre à y = −149,68 sans la correction) donne l'ancre au bord haut ; puis, de bout en bout dans `UserEventStream` en 3D, quatre zooms automatiques image par image (pas de 0,3 ms) gardent l'écran dans le monde et à Paris. Sans la correction, ce test échoue (ancre à −149,68, puis caméra à plusieurs kilomètres de la position avec un décalage de 900 px).
- 223 tests non GPU de `drape_frontend_tests` passent. Les tests GPU ne tournent pas dans le cloud (pas de contexte OpenGL).

### Quelle API graphique ?
`Framework::CreateDrapeEngine` (`android/sdk/.../Framework.cpp:196`) choisit Vulkan par défaut sur Android (`ApiVersionFromString`, `drape_global.hpp:147`), sauf dans trois cas : API inférieure à 26, Vulkan interdit (`VulkanForbidden`, posé après une erreur fatale du cache de pipelines), ou GPU sur liste noire (`support_manager.cpp:99`, rien pour un S26). Sur le S26 Ultra, c'est donc **Vulkan, sauf si `?gl` a été saisi** ou si Vulkan a été interdit plus tôt. Les breadcrumbs l'enregistrent désormais (`graphics: Vulkan|OpenGLES3`).

### Hypothèses classées avant la symbolisation (toutes écartées par elle)
Toutes les sources possibles de `LOG(LERROR|LCRITICAL)` natif ont été passées en revue : rendu, surfaces, JNI, routage, cœur. Classement selon la correspondance avec « carte noire **puis** SIGABRT au premier plan sous AA » :

1. **Erreur EGL sur la surface de l'écran virtuel AA (si OpenGL ES).** `opengl/android_gl_utils.cpp:74` fait `LOG(LERROR)` pour chaque erreur EGL après un échec de `eglSwapBuffers`, `eglMakeCurrent` ou `eglQuerySurface` (`androidoglcontext.cpp:51,62,92`, `androidoglcontextfactory.cpp:114-226`). Une `EGL_BAD_SURFACE` ou `EGL_BAD_NATIVE_WINDOW` après le retrait de la surface de la voiture correspond exactement au symptôme : plus d'images (noir), puis abandon sur `logging.cpp:44`. **Condition : le moteur tournait en OpenGL ES**, ce qui n'est pas le cas par défaut.
2. **Erreur de ressource du rendu pendant un rechargement (Vulkan ou GL).** Sur le fil du rendu, plusieurs `LOG(LERROR)` existent : `font_texture.cpp:140` (atlas de glyphes plein sans glyphe invalide), `glyph_manager.cpp:82` (FreeType), `texture_of_colors.cpp:214` (palette de couleurs pleine, bandes « arc-en-ciel » des relations), `symbols_texture.cpp:218` et `static_texture.cpp:117` (texture absente), `drawing_rules.cpp:72` (couleur nommée absente), `apply_feature_functors.cpp:437` (symbole absent), `my_position_controller.cpp:330` et `arrow3d.cpp:240` (maillage du marqueur, modifié par Volt). Vérifié dans le code : les skins `light`/`dark` de toutes les densités ont les mêmes symboles, tous les symboles des styles existent, et les couleurs nommées sont cohérentes (hors `IsolineDepth*`, exclues des styles véhicule et protégées par un test). Les fichiers du marqueur voiture existent. Cette hypothèse colle avec une longue navigation de nuit (atlas qui se remplit) ; elle n'explique le noir que si l'erreur survient pendant un rechargement de style.
3. **Erreur du routage pendant un recalcul.** Sur le fil du routage : `index_router.cpp:578` (« Can't find path », exception d'une MWM), `async_router.cpp:370`, `index_router.cpp:1996` (RedressRoute), `astar_algorithm.hpp:640` (invariant du A*, « Break in Debug »). Les pondérations Volt (`edge_estimator.cpp:475-487`, `volt_weighting.cpp:56`) ne descendent jamais sous la pondération upstream, donc l'heuristique reste admissible. Un recalcul pendant le guidage est fréquent, mais il n'explique pas la carte noire : il faudrait une coïncidence.
4. **`jni_helper.cpp:117` (« Can't get JNIEnv »).** Un appel JNI depuis un fil natif non attaché à la JVM. Les rappels qui s'en servent (`Framework.cpp:780-810`, `Map.cpp:17`) sont postés sur le fil d'interface ; rien de nouveau côté Volt. Peu probable.
5. **Écartées pour ce plantage.**
   - Perte du GPU Vulkan et autres erreurs Vulkan (`vulkan_base_context.cpp:169-279,523`, ancienne hypothèse 1 de `ALPHA4_ANDROID_AUTO.md`) : ce sont des `CHECK`. L'abandon citerait le fichier Vulkan, pas `logging.cpp:44`. Un `VK_ERROR_DEVICE_LOST` toléré peut bien donner une carte noire, mais l'arrêt viendrait alors d'un autre `LOG(LERROR)`.
   - Mémoire seule : un arrêt pour manque de mémoire donne `LOW_MEMORY`/`SIGNALED`, pas un SIGABRT. 526 Mo de RSS n'est pas extrême pour ce téléphone.
   - ONNX (VoltNav Natural) : ses erreurs ne passent pas par `logging.cpp`.
   - Les deux surfaces à la fois : `DisplayManager` et `MwmActivity.onCreate:580` n'en laissent qu'une. La relecture du changement d'affichage (`onDisplayChangedToCar` attend `MapController.onDestroy`) n'a pas trouvé de course.
   - OBD2 : aucun code natif.

**Aucun bug n'a pu être établi avec certitude, donc aucun correctif à l'aveugle.** Seule anomalie vue en passant : `AndroidVulkanContextFactory::ChangeSurface` (`android_vulkan_context_factory.cpp:95-110`) garde une référence `ANativeWindow` en trop quand la fenêtre est la même. C'est une fuite, pas un plantage, dans du code upstream, et elle n'est pas corrigée ici.

### Ce qui a été ajouté (le prochain plantage nommera sa cause)
- **Journal natif en anneau** : `files/diagnostics/native-last.log` et `native-last.1.log`, 64 Ko chacun. Les lignes natives `WARNING` et plus y sont écrites par `Logger.log` (chemin JNI de `logging.cpp`) **avant** que le `CHECK` arrête le processus. Chaque ligne est écrite sans tampon, et les `ERROR` sont synchronisés sur le disque. Les nombres décimaux sont arrondis à 2 décimales (environ 1 km), donc aucune position précise n'est gardée. Code : `fr.hexoria.volt.ev.diagnostics.NativeLogRing`, accroche `DiagnosticSink` (SDK).
- **Breadcrumbs** : `files/diagnostics/breadcrumbs.log`, réécrit à chaque changement. Il contient :
  - l'API graphique ;
  - l'état des surfaces `surface.Device` et `surface.Car` (attachée, détachée, échec) ;
  - l'affichage actif (téléphone ou voiture) ;
  - la session Android Auto et la surface AA ;
  - le mode nuit ;
  - les 80 derniers événements : surface créée, changée ou détruite (avec la taille), pause et reprise du rendu, surface AA disponible ou détruite, `onTrimMemory` avec son niveau.

  Pas de position. Le pid en en-tête relie le fichier à la fiche de sortie.
- Au démarrage suivant, les fichiers du processus précédent deviennent `*-prev*`. Si la fiche de plantage a le **même pid**, ils sont copiés en `exit-…-CRASH_NATIVE.native.log` et `.breadcrumbs.log`.
- **Tombstone gardé jusqu'à 2 Mo** au lieu de 256 Ko : un protobuf coupé peut ne pas se décoder. La fiche indique `complete` ou `TRUNCATED`. Les traces ANR restent à 256 Ko (texte).
- **Classement des sorties** dans chaque fiche (`class:`) et dans `SUMMARY.txt` :
  - `CRASH` = vrai plantage : CRASH, CRASH_NATIVE, ANR, INITIALIZATION_FAILURE ;
  - `SYSTEM_KILL` = arrêt système normal : LOW_MEMORY, SIGNALED, EXCESSIVE_RESOURCE_USAGE, DEPENDENCY_DIED, FREEZER ;
  - `NORMAL` : USER_REQUESTED, mise à jour, permission…
- **CI** : artefact `VoltNav-native-symbols-arm64-<versionCode>-<sha>` (`.so` non dépouillées et `BUILD_ID.txt` avec le build-id GNU), gardé 60 jours. Pour symboliser : [BUILD.md](../BUILD.md#symboliser-un-plantage-natif-tombstone).
- **Run 50144629192** : seuls restent l'APK (119 Mo, bibliothèques dépouillées, jusqu'au 17/03/2027), l'APK de tests et la capture du smoke test. **Aucun symbole natif**, et ce n'est probablement pas le build planté (voir Faits).

### Ce qui reste inconnu
Le fil, la fonction et le message sont connus (symbolisation ci-dessus). Restent inconnus : la mise en page (décalage, zone visible) qui a placé l'ancre au-dessus de l'écran sous Android Auto, et l'API graphique utilisée (sans effet sur ce plantage). L'avertissement `Routing offset … does not fit the visible viewport …` du journal natif le dira.

### Ce que le testeur doit faire
1. Installer une APK qui contient ce changement.
2. Paramètres › Confidentialité › Diagnostic › **Partager les rapports de plantage** : un seul zip, à envoyer tel quel. Il contient `SUMMARY.txt`, les fiches, le tombstone de 17:11 (coupé à 256 Ko, il sera peut-être illisible) et le journal du processus en cours.
3. Après le prochain plantage, rouvrir l'app une fois (c'est le démarrage qui enregistre la fiche et y joint journal et breadcrumbs), puis partager de nouveau.

### Scénario à rejouer (émulateur et Desktop Head Unit, non faisable dans le cloud)
Build debug, `adb logcat -s OMcore:W` en parallèle, et `files/diagnostics/` vérifié après chaque étape (`adb shell run-as fr.hexoria.volt.debug ls files/diagnostics`).

1. **DHU** : `adb forward tcp:5277 tcp:5277`, lancer `desktop-head-unit` (SDK › extras › google › auto), puis démarrer une navigation de 30 min ou plus (`?` route simulée en debug).
2. Pendant le guidage sur la DHU :
   - basculer jour/nuit (`daynight` dans la console DHU) ;
   - ouvrir une autre app de la DHU puis revenir (surface AA détruite puis recréée) ;
   - redimensionner la fenêtre DHU ;
   - verrouiller et déverrouiller le téléphone ;
   - pivoter le téléphone ;
   - ouvrir l'app sur le téléphone puis « Continuer sur le téléphone », et revenir à la voiture.
3. **Déconnexion AA en navigation** : arrêter la DHU (ou `adb forward --remove-all`) en plein guidage, puis la relancer.
4. Recommencer les étapes 1 à 3 après `?gl` puis un redémarrage (OpenGL ES, hypothèse 1), et après `?vulkan`.
5. Pression mémoire : `adb shell am send-trim-memory fr.hexoria.volt.debug RUNNING_CRITICAL` pendant le guidage ; les breadcrumbs doivent montrer `trim memory 15`.
6. **Cause du 17/12** (build debug **sans** la correction, par exemple l'Alpha 3 `d74475fd`, puis avec) : guidage en 3D sur la DHU, zoom automatique actif, vitesse variable (route simulée). Envoyer un grand décalage au moteur pendant que la voiture affiche la carte : ouvrir l'app sur le téléphone, déplier le panneau de navigation du bas, puis revenir à la voiture ; ou basculer téléphone ↔ voiture pendant que le panneau du téléphone change de taille. Sans la correction, attendu : carte noire ou très lointaine, puis `Bad scale factor` et SIGABRT. Avec la correction : la carte reste sur la position et `adb logcat -s OMcore:W` montre `Routing offset … does not fit the visible viewport …` avec les valeurs. Sur le téléphone seul : en navigation 3D, ouvrir une fiche de lieu dépliée haute pendant un changement de vitesse.
7. Contrôle de l'instrumentation sans attendre un vrai plantage : saisir `?emulateNativeCrash` dans la recherche (`Framework.nativeMakeCrash`, `Framework.cpp:2060`, `CHECK(false)`). Il produit un `CRASH_NATIVE`. Après le redémarrage, la fiche doit avoir son `.native.log` (dernière ligne `E … CHECK(false) Diagnostic native crash!`) et son `.breadcrumbs.log`.

## 9. Mémoire et cycle de vie (demande P0 du testeur)

Branche `alpha4/fin-mem`. Point de départ : relevés de sortie du S26 Ultra (API 37, versionCode 30505189) :
3 × `LOW_MEMORY` en arrière-plan (RSS 144, 157 et 88 Mo), 1 × `SIGNALED 9` en arrière-plan, 1 plantage natif au
premier plan à 526 Mo de RSS (traité par le fil diagnostics). **Rien de ce qui suit n'est vérifié sur téléphone, en
voiture ou dans Android Auto** : audit de code, corrections, tests JVM/Robolectric, et un protocole de mesure à jouer
dans la campagne émulateur globale (§8.5).

### 9.1 Lecture des relevés de sortie
- Les trois `LOW_MEMORY` et le `SIGNALED 9` sont survenus **en arrière-plan, sans guidage** : un processus en cache
  tué par Android pour faire de la place. 88 à 157 Mo de RSS est une taille normale pour l'app en arrière-plan (cœur
  Organic Maps, cartes ouvertes, JVM). Ce ne sont **pas des plantages** et rien ne prouve une fuite.
- La télémétrie les classe déjà ainsi : `ExitFiles.CRASH_REASONS` = `CRASH_NATIVE`, `ANR`, `INITIALIZATION_FAILURE`
  seulement ; `LOW_MEMORY` et `SIGNALED` partent avec `crash: false`. La reprise de trajet ne fait aucune différence
  entre un arrêt par le système et un plantage : dans les deux cas, la carte « Reprendre » (§8.4).
- La cause exacte d'un `SIGNALED 9` (lmkd, arrêt par l'hôte, autre) n'est pas établie ; `importance` et `pss_kb` du
  relevé permettent de vérifier qu'il s'agissait bien d'un processus en cache.
- Le plantage natif à 526 Mo au premier plan reste au fil diagnostics. La mémoire GPU (Vulkan) et les tuiles n'y sont
  pas comptées ; le protocole §8.5 les mesure à part (`dumpsys gfxinfo`, ligne « Graphics » de `meminfo`).

### 9.2 Audit statique, classé par impact mémoire probable

| # | Constat | Endroit | Impact | Suite |
|---|---|---|---|---|
| 1 | Modèle VoltNav Natural (≈ 112 Mo de graphes ONNX int8, chargés en mémoire native par ONNX Runtime) gardé jusqu'à 10 min après un calcul d'itinéraire sans guidage, même app en arrière-plan ; aucune libération sur `onTrimMemory`. Seulement si la voix expérimentale Natural est choisie (éteinte par défaut). | `voice/VoltNavVoice.kt` `onRouteBuilt` (fermeture différée `IDLE_CLOSE_MS`), `voice/natural/OrtNaturalBackend.kt` | fort (≈ 100 Mo et plus) | **corrigé** : `VoltLifecycle` + `MemoryTrim` le libèrent hors de vue ou sous pression, jamais en guidage ni avec Android Auto ouvert |
| 2 | Course à la fermeture de `NaturalEngine` : si `close()` arrive entre la fin du chargement et le message posté au fil principal, `main.removeCallbacksAndMessages(null)` supprime ce message et les sessions ONNX + l'`AudioTrack` ne sont jamais libérés. | `voice/natural/NaturalEngine.kt` `load()` / `close()` | fort mais rare (fenêtre courte, à chaque fermeture pendant un chargement) | **corrigé** : ce que `load()` construit est gardé sur le fil de travail et libéré par `close()` sur ce même fil |
| 3 | Pas de libération des caches VoltNav sur pression mémoire. Organic Maps couvre son cœur : `MwmActivity.onTrimMemory` → `Framework.nativeMemoryWarning` (`ClearAllCaches` + `SharedBufferManager::ClearReserved`) et `Framework::EnterBackground` vide aussi les caches. Rien côté VoltNav. | `MwmActivity.java:2288`, `libs/map/framework.cpp:1502` | moyen | **corrigé** pour la voix (n° 1) ; les autres caches VoltNav sont petits (n° 6 à 9), laissés en place |
| 4 | `VoltNavBack.shown` : référence statique forte à la boîte « Continuer / Arrêter » ; une activité détruite avec la boîte ouverte n'appelle pas `onDismiss`, donc toute la `MwmActivity` (vues de la carte) restait retenue jusqu'au retour suivant en guidage. | `VoltNavBack.kt:16` | moyen (une activité) | **corrigé** : `WeakReference` |
| 5 | `VoltNavVoice.alertKeys` grossit d'une entrée par annonce distincte pendant toute la vie du processus. | `voice/VoltNavVoice.kt` `submit` | faible (quelques centaines de Ko sur des heures) | **corrigé** : élagué au-delà de 64 clés (seules les annonces encore en file comptent) et vidé en fin de guidage |
| 6 | Bornes IRVE en mémoire Java (pack de 1,1 Mo, index en grille) pour toute la vie du processus. | `VoltRouteCharging.kt` `Stations` | faible à moyen (quelques Mo, à mesurer par vidage de tas) | documenté ; nécessaire à la planification, pas de rechargement paresseux à ce jour |
| 7 | Cache météo en mémoire : les mailles ne sont élaguées qu'à l'écriture sur disque (`serialize`), pas en mémoire. | `libs/ev/.../energy/Weather.kt` `WeatherCache` | faible (≈ 64 o par heure × ≤ 90 h × mailles) | documenté (fichier du fil énergie) |
| 8 | `VoltChargeOffer.planned` / `offered` gardent un titre par arrêt planifié. | `VoltChargeOffer.kt:18` | négligeable | documenté |
| 9 | Écouteurs `RoutingController`, `LocationHelper`, préférences, récepteur Bluetooth enregistrés sans retrait. | `VoltTripPrep`, `VoltTripResume`, `VoltNavVoice`, `VoltSetup`, `EnergyLabRecorder`, `VoltEnergyTelemetry`, `DrivingAlertCenter`, `SpeedAssistCenter`, `TrafficCenter`, `VoltArrival`, `VoltNavTrip`, `VoltRouteChanges`, `VoltRouteVehicle`, `VoltTripFeedback`, `VoltTelemetryHost` | aucun | **pas une fuite** : objets de niveau application, chacun enregistré une fois (garde `init`/`listening`/`installed`), ne tenant que le contexte d'application |
| 10 | Écouteurs liés à l'interface | `RoutingPlanFragment` (`VoltTripPrep.add/removeListener`, `onDestroyView`), `VoltVehicleActivity` (`IrvePackStore`, `onStart/onStop`), `VoltHomeBar` (`VoltPlaceStore.onChanged`, remis à null), `ObdSetupActivity` (récepteur), `FrameWatcher` (métriques d'images, `onPause`) | aucun | appariés |
| 11 | Android Auto (lecture seule) : `NavigationScreen`, `PlaceScreen`, `SearchScreen`, `CarAppSessionBase` retirent leurs écouteurs dans `onDestroy` ; `RoutingController.detach` ne retire que son propre conteneur ; `VoltCarTrip` enregistre un seul écouteur pour tout le processus. | `libs/car` | aucun constaté | à confirmer par la séquence DHU ×3 (§8.5) |
| 12 | Fils et exécuteurs : un fil par objet de niveau application (`VoltTripPrep`, `VoltWeather`, `VoltTolls`, …) ; les activités qui en créent un l'arrêtent (`VoltPlacesActivity`, `VoltNearbyMapsActivity`) ; `volt-obd` s'arrête avec `provider.stop()` ; `voltnav-natural` avec `NaturalEngine.close()`. | — | aucun | à confirmer : nombre de fils stable (§8.5) |
| 13 | Transports OBD2 : socket RFCOMM fermée avant toute réouverture et à `close()` ; GATT `disconnect()` + `close()`. | `BluetoothSppTransport.kt:24-53`, `BleObdTransport.kt:299-310` | aucun | — |
| 14 | Journaux bornés : `ObdLog` (capacité fixe), `ObdDiagnosticJournal` (50 Mo sur disque, les plus anciens supprimés), `TripStats` (500), télémétrie (file persistante bornée). | — | aucun | — |

### 9.3 Continuité de la navigation (téléphone verrouillé, autre app devant, Android Auto)
- `NavigationService` : service de premier plan de type `location` (`libs/routing` manifeste, `ServiceCompat.startForeground(…, FOREGROUND_SERVICE_TYPE_LOCATION)`), `stopWithTask="false"`, permissions `FOREGROUND_SERVICE` et `FOREGROUND_SERVICE_LOCATION` déclarées : conforme pour l'API 34 et au-delà. Le type `location` n'a pas de délai maximal (contrairement à `dataSync`, dont `DownloaderService` gère `onTimeout`).
- Le service renvoie `START_NOT_STICKY` : après un arrêt par le système, Android ne le relance pas, donc **aucun guidage ne repart sans l'app** ; la reprise passe par la carte (§8.4).
- Voix : `TextToSpeech` et l'`AudioTrack` de Natural jouent depuis le processus au premier plan (service) ; rien n'est lié à la visibilité de l'activité. Natural n'est jamais libéré en guidage (`MemoryTrim`).
- **OBD2** : la lecture s'arrêtait dès que l'activité passait en arrière-plan sans guidage, **y compris avec Android Auto ouvert** (le cycle de vie du processus ne compte que les activités). **Corrigé** : `ObdKeepAlive.shouldRun` = guidage, ou écran du téléphone, ou session Android Auto (`VoltLifecycle.onCarSession`, appelé par `AndroidAutoSession`). Téléphone dans la poche sans guidage : en pause, comme avant.
- **Verrou de réveil** : aucun `PARTIAL_WAKE_LOCK`, ni chez Organic Maps ni chez VoltNav. Le guidage n'en a pas besoin (les positions à 1 s réveillent le processeur), mais la boucle `volt-obd` dort sur l'horloge monotone : si le processeur se met en veille entre deux positions, l'intervalle des lectures OBD2 peut s'allonger. **Non corrigé** (coût batterie, effet non mesuré) : à mesurer par la séquence « verrouillé 10 min » (§8.5, écarts entre `obd_sample`).

### 9.4 Reprise après un arrêt par le système (règles et tests)
« Navigation encore active » (`ShowRunning`) veut dire **le processus a survécu** : seul l'écran a été recréé (rotation,
activité détruite pendant que le service gardait le processus). Après la mort du processus, l'état de
`RoutingController` est perdu : ce cas n'existe plus, et **rien ne démarre le guidage au lancement**.

Règles (`ResumeStartup`, `ResumePlan`, `TripSnapshot.guiding` et `supersededBy`, `libs/ev/.../trip/TripResume.kt`) :

| Arrêt pendant… | Au lancement | « Reprendre » |
|---|---|---|
| la préparation (pas encore de guidage) | l'itinéraire préparé est remis en préparation par Organic Maps, sans carte | — |
| la préparation d'une **autre destination** après un trajet interrompu | l'ancien trajet est oublié dès que le nouvel itinéraire est calculé : sa carte ne revient pas par-dessus | — |
| le guidage | carte « Reprendre votre trajet vers … ? » (24 h, sauf arrivé ou parti ailleurs) | recalcul depuis la position, arrêts restants vérifiés, puis **le guidage repart seul** (comportement documenté de l'Alpha 3) |
| une recharge (écran de recharge ouvert) | carte (36 h) | itinéraire recalculé et écran de recharge rouvert ; **le guidage ne repart pas seul**, le conducteur appuie sur Démarrer |
| un arrêt du guidage près d'une borne (pause) | carte | idem : pas de démarrage automatique |
| l'arrivée | rien, l'itinéraire enregistré est supprimé | — |
| une annulation | pas de carte ; « Arrêter et conserver » : l'itinéraire gardé revient en préparation, jamais en guidage ; « Arrêter » : rien | — |

Dans tous les cas où la carte est acceptée : arrêts du conducteur, arrêts de recharge restants, bornes remplacées
(`pinned`) et exclues sont restaurés ; **le véhicule du trajet est resélectionné** s'il est encore dans le garage
(avant, seule la carte l'affichait). `TripSnapshot` passe en version 3 (champ `guiding`) et lit les versions 1 et 2.

Tests : `TripResumeLifecycleTest` (11, JVM : préparation, autre destination, guidage, processus survivant, recharge
après une nuit, pause près d'une borne, arrivée, annulation, expiration, véhicule, fichiers anciens),
`AppLifecycleTest` (3, JVM : `ObdKeepAlive`, `MemoryTrim`), `VoltAppStartTest.memoryPressureBeforeTheCoreNeverCallsIt`
(Robolectric : pression mémoire et Android Auto avant le cœur, sans appel natif). `MwmActivityRouteRestoreTest` reste
vert.

### 9.5 Protocole de mesure sur émulateur (campagne globale)
Émulateur API 34 ou plus, image *Google APIs* (pour `adb root`), APK debug arm64/x86_64 du commit testé, télémétrie de
test **allumée** (elle envoie `memory` toutes les 60 s avec `pss_mb`, `java_heap_mb`, `native_heap_mb`, et désormais
`nav`, `car`, `natural_voice`). `P=fr.hexoria.volt.debug`.

Relevé « R » (à faire au début, puis après chaque séquence, toujours après 30 s d'inactivité) :
```
adb root                                              # une fois (image Google APIs)
adb shell "kill -10 \$(pidof $P)"                    # SIGUSR1 : ART force un ramasse-miettes
sleep 5
adb shell dumpsys meminfo $P > R_<étape>_meminfo.txt  # TOTAL PSS, Java Heap, Native Heap, Graphics, Activities, Views, ViewRootImpl, AppContexts
adb shell dumpsys gfxinfo $P > R_<étape>_gfx.txt      # « Total GPU memory usage » / caches du rendu
adb shell "ps -T -p \$(pidof $P) | wc -l" > R_<étape>_threads.txt
adb shell dumpsys activity processes $P | grep -E "oom|procState|fgs" > R_<étape>_proc.txt
```
Vidage de tas Java (en cas de seuil dépassé) : `adb shell am dumpheap $P /data/local/tmp/volt.hprof && adb pull
/data/local/tmp/volt.hprof && hprof-conv volt.hprof volt-std.hprof` (ouvrir dans Android Studio ou MAT, chercher
`MwmActivity`, `*Activity` en double, `OrtSession`, `ChargingStation`). Tas natif : `adb shell setprop
wrap.$P '"LIBC_DEBUG_MALLOC_OPTIONS=backtrace logwrapper"'`, relancer l'app, puis `adb shell am dumpheap -n $P
/data/local/tmp/native.txt`.

Séquences (référence = R après le premier itinéraire calculé et démarré) :

| # | Séquence | Seuils de réussite |
|---|---|---|
| S1 | 10 recalculs en guidage (simulation de trajet `?autodrive` ou GPX, sortir de l'itinéraire 10 fois) | Java Heap +8 Mo au plus, Native Heap +20 Mo au plus, PSS +30 Mo au plus ; fils ±2 |
| S2 | 5 aller-retours d'écrans : Réglages, Garage, Laboratoire énergétique, Places, écran de recharge ; plus 2 rotations | après GC : `Activities` = 1 (MwmActivity seule), `ViewRootImpl` = 1 ; Views ±10 % ; PSS +15 Mo au plus |
| S3 | Téléchargement d'une région (≈ 100 Mo) puis 2 min d'attente | PSS revenu à +30 Mo de la référence ; pas de fil `DownloaderService` restant ; aucun plantage à la fin (régression du 17/12) |
| S4 | Session OBD2 simulée de 15 min (laboratoire OBD2, simulateur), puis arrêt | Java +5 Mo, natif +5 Mo au plus ; un seul fil `volt-obd` pendant, aucun après ; journal sans « paused » tant que l'app est visible |
| S5 | Android Auto (DHU) : connexion, guidage 2 min, déconnexion, × 3 | PSS +40 Mo au plus après le 3e cycle ; `Activities` inchangé ; Graphics revenu à ±20 Mo ; journal `VoltLifecycle`/OBD : lecture continue pendant la session, pause seulement après déconnexion **et** app en arrière-plan sans guidage |
| S6 | Guidage, écran verrouillé 10 min (`adb shell input keyevent 26`), puis une autre app devant 5 min | annonces vocales entendues, notification à jour, `procState` FGS tout du long ; `memory` toutes les 60 s avec `nav: true` ; pas de trou de plus de 10 s entre deux `obd_sample` (sinon : ouvrir le sujet du verrou de réveil, §8.3) ; PSS stable ±20 Mo |
| S7 | Natural (si installé) : choisir la voix, préparer un trajet, passer l'app en arrière-plan | logcat `VoltLifecycle … released [VOICE_MODEL]` ; PSS en baisse de 80 Mo ou plus ; au démarrage du guidage suivant, la voix revient (première consigne éventuellement en voix système) |
| S8 | Arrêt par le système : en guidage, app en arrière-plan, `adb root; adb shell kill -9 $(adb shell pidof $P)` ; même chose pendant une recharge (écran de recharge ouvert) puis après « Arrêter et conserver » | relance : carte « Reprendre » (guidage, recharge) ou itinéraire en préparation sans carte (annulation) ; **jamais de guidage avant « Reprendre »** ; après « Reprendre » : guidage relancé seul seulement pour le guidage ; borne remplacée, bornes exclues, arrêts et véhicule conservés ; le relevé de sortie dit `SIGNALED`, la télémétrie `crash: false` |
| S9 | Pression mémoire : app en arrière-plan sans guidage, `adb shell am send-trim-memory $P BACKGROUND` puis `COMPLETE` ; même chose en guidage | sans guidage : libération journalisée, aucun plantage ; en guidage : `released nothing`, guidage et voix intacts |

Un seuil dépassé n'est pas une preuve de fuite : refaire la séquence une seconde fois ; une fuite fait grossir les
deux fois, un cache se stabilise.

### 9.6 Points ouverts
- Verrou de réveil et lecture OBD2 écran éteint (§8.3) : à mesurer avant toute décision.
- Mémoire GPU et cœur Organic Maps (tuiles, textures, Vulkan) : seul le protocole les mesure ; aucun réglage changé.
- Bornes IRVE et cache météo gardés en mémoire (§8.2, n° 6 et 7) : à chiffrer par vidage de tas.
- Les corrections ne sont validées que par des tests JVM/Robolectric ; rien n'est vérifié sur émulateur, téléphone,
  voiture ou Android Auto.

## 10. Interface et Android Auto (finalisation)

Demande P1 du testeur : simplicité, aucun chevauchement en portrait et en paysage, même temps (recharges comprises), même prochaine recharge et même batterie à l'arrivée sur le téléphone, la notification et Android Auto. Rien de ce qui suit n'est vérifié sur émulateur, téléphone ou voiture : les tests sont automatiques (JVM et Robolectric). **Android Auto : non validé en voiture.**

### 10.1 Barre d'état en paysage (V3)
- **Cause établie** (`MwmActivity.refreshLightStatusBar`) : pendant la préparation, les icônes de la barre d'état étaient forcées en blanc, comme s'il y avait une barre d'outils foncée en haut. Le volet de préparation est en bas (portrait) ou sur le côté (paysage) : c'est la carte claire qui est sous la barre d'état. L'heure blanche se mêlait aux libellés de la carte (`campagne1/65-landscape-plan.png`, visible aussi en portrait sur `05-plan-amiens-default.png`).
- **Correction** : les icônes suivent le fond réel. Elles sont foncées sur la carte claire et claires en thème sombre ou avec la barre du choix de position.
- **Écrans Volt** : aucun n'appliquait les marges système sous sa barre d'outils (`BaseToolbarActivity` ne les applique qu'à la barre). Depuis Android 15, le bord à bord est imposé : en paysage, le contenu passait sous l'encoche et sous la barre à 3 boutons, et en bas sous la barre de gestes. Écrans concernés : Véhicule électrique, Garage, Recharge, Labo OBD2, Labo énergétique, assistant OBD2, Lieux, Cartes autour de vous, Zones à éviter, Taille et Apparence du véhicule, Retour de trajet, Voix, Alertes, Télémétrie et À propos.
  - **Correction** : `VoltToolbarActivity`, base commune de ces écrans, applique `VoltInsets.belowToolbar` à leurs fragments. Le helper réutilise `BaselinePaddingInsetsListener` d'Organic Maps et ne touche ni aux fragments d'Organic Maps ni aux dialogues.
  - Les laboratoires Voix et VoltNav Natural, sans barre d'outils, commençaient sous la barre d'état. Ils ont maintenant `VoltInsets.wholeScreen`.
- **Non changé** : en faisant défiler le volet, le titre passe encore sous les onglets de mode (rejeu C2). Les bords estompés sont en place. Le volet garde volontairement sa position de défilement d'un calcul à l'autre (`ManageRouteController.refresh`, upstream).
- **Tests** : `VoltInsetsTest` (3 tests, plus 1 capture). Il vérifie l'encoche à gauche, la barre de navigation à droite, la barre d'état, l'absence de cumul à la rotation et l'application à un fragment Volt. Captures avant/après, avec l'encoche et la barre dessinées en bandes sombres : `alpha4/captures/finalisation/v3-vehicle-land-{before,after}.png`.
- **À vérifier sur émulateur ou téléphone** (Android 15 ou plus) :
  - préparation en paysage et en portrait, thèmes clair et sombre : heure lisible sur la carte ;
  - chaque écran Volt en paysage, en navigation à 3 boutons puis par gestes, avec encoche.

### 10.2 « Tout mettre à jour (38 Mo) » juste après un téléchargement
- **Ce qui s'est passé** (campagne 1, `70-offline-maps.png`) : 7 régions ont été téléchargées depuis le volet de préparation. Juste après, la liste des cartes affichait France avec l'icône de mise à jour, puis « Update All (38 MB) ».
- **Cause établie** :
  - L'hypothèse « carte Somme laissée par l'Alpha 3 » est fausse : le journal (`logcat-complet.txt.gz`) montre les 7 cartes en version 261110, celle de la liste des pays.
  - Les 38 Mo sont les **courbes de niveau** (blocs de terrain `.twm`) de ces 7 régions. Calcul sur `data/twm_grid.json` : 3 blocs, 38,3 Mio.
  - Le volet de préparation télécharge les cartes sans le terrain (`withTerrain=false`, comme l'écran de routage d'Organic Maps). Or, pour Organic Maps, une région installée dont le terrain manque est « à mettre à jour » (`Storage::GetEffectiveStatus`, test upstream `Storage_TerrainUpdatesUseCombinedStatusAndActions`).
- **Correction côté Volt** (`VoltMapsDownload`, `VoltNearbyMapsActivity`), sans changer le cœur d'Organic Maps :
  - Le trajet télécharge d'abord les cartes. Le trajet se prépare dès qu'elles sont là, comme avant.
  - Les courbes de niveau des mêmes régions sont mises en file derrière les cartes.
  - La taille annoncée les inclut. Arrêter le téléchargement arrête aussi le terrain.
  - « Cartes autour de vous » télécharge les régions complètes, comme le téléchargeur d'Organic Maps.
- **Coût** : environ 10 % de données en plus (38 Mo pour 335 Mo sur le trajet Royan). La barre de progression du volet compte les cartes seulement, car c'est ce qui conditionne le départ.
- **À vérifier sur émulateur** : télécharger les cartes d'un trajet depuis le volet, attendre la fin du terrain (notification du téléchargeur), puis ouvrir « Cartes hors ligne » : aucune mise à jour ne doit être proposée.

### 10.3 Cohérence téléphone, notification et Android Auto
- **Une seule source pour le téléphone** : le panneau et la notification lisent `VoltNavTrip.panel`, qui calcule `NavTripSummary` depuis le plan. On y trouve l'arrivée recharges comprises, la prochaine recharge, et la batterie à destination selon le plan quand une recharge reste à faire.
- **Écart établi sur Android Auto** :
  - L'heure d'arrivée et le temps restant venaient du routeur seul (`RoutingUtils.createTrip`, `info.totalTimeInSeconds`), donc **sans les recharges**. Le cas décrit dans `NavTripSummary` : un trajet de 9 h 42 recharges comprises affiché 7 h 24.
  - **Correction** : `VoltCarTripSource`, branché par l'app dans `AndroidAutoSession.onCreate` sur `VoltNavTrip.summary`, la même fonction que le panneau. `NavigationScreen` passe ce total à `RoutingUtils.createTrip`. Sans plan, on garde le temps du routeur.
  - Test : `VoltCarTripSourceTest` (2 tests).
- **Différences qui restent, voulues** :
  - Avec une recharge à venir, Android Auto montre « Recharge dans X km » (et « → ⚡ » dans la barre d'actions) au lieu du pourcentage prévu à destination, faute de place.
  - Sans recharge, la voiture et le téléphone utilisent la même estimation (`VoltVehicle.snapshot`) et le même marquage de provenance (✎ saisi, SIM simulé).
  - La distance jusqu'à la recharge est calculée deux fois avec le même algorithme (`RouteCorridor`), sans être partagée.
- **Domicile et Travail** : tuiles en tête de la grille (`VoltCarPlaces`, tests existants `VoltCarPlacesTest`, 3 tests, verts).
- **Jour et nuit** : `CarAppSessionBase.onCarConfigurationChanged`, puis `ThemeUtils.update` (`CarContext.isDarkMode`). Le code est inchangé et n'a pas de test automatique.
- **Reconnexion** :
  - Si la session Android Auto est recréée pendant un guidage, `onRestoreRoute` pousse `PlaceScreen`. Celui-ci relance aussitôt l'écran de navigation, car le guidage est en voiture.
  - `updateTrip` n'est plus appelé après l'arrêt par l'hôte ni après `onDestroy` (`mHostNavigationActive`). Le correctif est vérifié dans le code, et `VoltNavigationStopTest` est vert.
- **Tous ces points sont non validés en voiture.** À faire sur l'unité de test DHU puis dans la Peugeot :
  - l'heure d'arrivée Android Auto doit être égale à celle du téléphone et de la notification sur un trajet avec recharge ;
  - jour/nuit (le mode nuit de la DHU) ;
  - débrancher puis rebrancher en plein guidage : le guidage doit reprendre sans plantage ;
  - arrêter le guidage depuis Android Auto, puis attendre plus de 30 s.

### 10.4 Retour en navigation et destination conservée
- Vérifié dans le code, sans changement :
  - `MwmActivity.handleBackPress` ferme d'abord les panneaux, puis `VoltNavBack.onBack` propose Continuer, Arrêter et garder l'itinéraire, ou Arrêter. Un appui hors du dialogue ou un nouveau Retour vaut « Continuer ».
  - « Arrêter et garder » revient à la préparation avec les arrêts (`resetToPlanningStateIfNavigating`). La campagne 1 l'a vérifié sur émulateur.
- **Écart connu, non corrigé (choix produit)** : pendant la **préparation**, Retour ferme l'itinéraire sans confirmation (comportement d'Organic Maps).

### 10.5 Tests de cette finalisation
- `libs/ev` : 812 tests, 0 échec.
- `libs/car` : 38 tests, 0 échec.
- App Robolectric (Google debug arm64) : 252 tests, 0 échec, 21 sautés (captures sans `VOLT_SCREENSHOTS_DIR`).
- ktlint et detekt (`libs/ev`, `app`) : verts.
- Captures `VoltScreenshots` paysage et français regardées : aucun chevauchement dans les vues isolées. Le harnais ne simule pas les barres système, d'où la capture dédiée de `VoltInsetsTest`.

## 11. Campagne 3 : corrections

Campagne émulateur globale sur la candidate 3 (b8e469db), nuit du 17 au 18/12. Rien de ce qui suit n'a été rejoué sur émulateur, téléphone ou Android Auto : les corrections sont vérifiées par des tests JVM, Robolectric et un test C++ de bureau.

### 11.A Plantages, reprise de l'itinéraire conservé, carte manquante

#### 11.A1 Plantage natif sur « Arrêter le téléchargement » (relief en file)
- **Cause** : défaut amont de `Storage::CancelTerrainOwners` (`libs/storage/storage.cpp`), pas un mauvais usage de Volt (`VoltMapsDownload.stop` appelle `MapManager.cancel` région par région, l'API normale). La boucle vidait les propriétaires d'un bloc puis appelait `m_downloader->Remove` avant d'effacer la demande. Retirer le bloc **en cours** fait démarrer le suivant tout de suite (`HttpMapFilesDownloader::Remove` → `Download` → `QueuedCountry::OnStartDownloading` → `TerrainQueueSubscriber` → `ReportProgressForHierarchy` → `GetTerrainDownloadingProgress`). Ce calcul parcourt les demandes et trouve celle qui n'a plus de propriétaire : `ASSERT(!request.m_owners.empty())` (l. 699, actif en debug). Dans le journal, l'annulation de la Somme retire d'abord la carte, ce qui démarre le bloc N45E002 ; l'annulation de ce bloc démarre le suivant, d'où le plantage. Le même défaut existe dans Organic Maps dès qu'on annule une région pendant que son relief se télécharge et qu'un autre bloc attend derrière.
- **Correction** : les demandes libérées sont d'abord toutes effacées, puis retirées de la file. Le bloc en cours est retiré en dernier, si bien que le bloc démarré ensuite n'est jamais un bloc libéré (il n'a plus de demande : `at()` aurait levé une exception). Les fichiers partiels sont supprimés après. L'ASSERT est conservé : c'est l'invariant qui est réparé.
- **Test** : `storage_terrain_tests.cpp::CancelStartsNoReleasedBlock`. Le faux téléchargeur démarre le fichier suivant dans `Remove`, comme le vrai. Sans la correction, le test reproduit exactement le plantage (`storage.cpp:699 CHECK(!request.m_owners.empty())`). Avec la correction, `storage_tests` passe en entier sous ctest (build de bureau `-DSKIP_QT_GUI=ON`, 165 tests). Compilé et testé sur Linux uniquement : le code natif Android (NDK) n'a pas été compilé ici.
- **À rejouer** : trajet avec des cartes manquantes (Royan), « Télécharger et préparer le trajet », attendre que le relief commence (ou arrêter juste après la fin d'une carte), puis « Arrêter le téléchargement » plusieurs fois au fil du téléchargement. Attendu : pas de plantage, les cartes déjà là sont conservées, « Reprendre le téléchargement » repart.

#### 11.A2 Plantage Java à la relance après un arrêt système en guidage
- **Cause** : `btn_search` et `btn_bookmarks` sont des `FloatingActionButton` dans les quatre `map_buttons_layout_navigation.xml` (`map_buttons_search*.xml`, `map_buttons_bookmarks*.xml`), mais une `ImageView` et un `LinearLayout` dans le volet d'accueil (`volt_home_bar.xml`, UI 2.1). Ces identifiants ont été gardés pour que `SearchWheel` et `MapButtonsController` fonctionnent sans changement. En guidage, le fragment des boutons enregistre l'état Material (`ExtendableSavedState`) sous ces identifiants. À la relance, il est recréé en disposition normale et `View.onRestoreInstanceState` de la vue simple refuse cet état. `btn_search` plantait en premier, `btn_bookmarks` aurait planté juste après.
- **Correction** : `android:saveEnabled="false"` sur les quatre boutons flottants (ils n'ont aucun état utile). Renommer la vue Volt aurait demandé de modifier `SearchWheel` et `MapButtonsController`. Un `saveEnabled="false"` sur la vue Volt ne suffit pas : Android ne vérifie pas ce drapeau à la restauration. Dans l'autre sens, l'état vide d'une vue simple est accepté par un bouton Material.
- **Test** : `VoltMapButtonsStateTest` (Robolectric) enregistre la disposition de navigation et la restaure dans la disposition normale, et inversement. Sans la correction, il échoue avec le message exact du terrain.
- **À rejouer** : guidage Amiens, accueil, `adb shell am kill` ou `kill -9`, relance par le lanceur et par les apps récentes, deux fois (guidage seul, puis avec l'écran de recharge ouvert). Attendu : pas de plantage, la carte « Reprendre » s'affiche dès la première relance.

#### 11.A3 « Arrêter et conserver l'itinéraire » puis arrêt système : itinéraire perdu
- **Cause** : la règle du §9.4 (`ResumeStartup` : trajet annulé et points enregistrés → `RestorePlanning`) était juste, mais les points n'existaient plus. Après « conserver », `resetToPlanningStateIfNavigating` relance le calcul en préparation, qui peut durer une minute avec les recharges. Le passage à l'accueil appelle `MwmActivity.onSaveInstanceState` → `RoutingController.saveRoute()`. La règle d'Organic Maps y **supprime** les points enregistrés tant que l'itinéraire en préparation n'est pas calculé (`isPlanning() && !isBuilt()`). Le journal ne montre aucun « route built » entre le retour en préparation et l'arrêt (03:04:56) : les points enregistrés pendant le guidage ont été effacés, et la relance ne trouve rien (`hasSavedRoute` faux).
- **Correction** : `VoltNavBack` (« conserver ») appelle `VoltTripResume.onKeepRoute()`. Cette fonction enregistre les points, encore en guidage, et marque l'itinéraire conservé comme « en recalcul ». `MwmActivity.onSaveInstanceState` passe par `VoltTripResume.saveRoute()`, qui laisse les points en place dans ce cas précis (règle pure `trip.KeptRoute.keepSavedPoints`). Le marqueur tombe au premier itinéraire calculé ou au prochain guidage, puis la règle d'Organic Maps s'applique à nouveau. À la relance, l'itinéraire revient **en préparation**, sans carte « Reprendre » et sans guidage, comme le dit la règle. Les arrêts de recharge de VoltNav y restent ceux de VoltNav (`VoltAutoStops.restore`), un nouveau plan peut donc les remplacer.
- **Tests** : `TripResumeLifecycleTest.aKeptRouteSurvivesAKillDuringItsRebuild` (JVM) et `VoltKeptRouteTest` (JUnit et Mockito : la sauvegarde pendant le recalcul ne supprime rien, celle d'après le calcul revient à Organic Maps).
- **À rejouer** : guidage Royan, Retour → « Stop and keep the route », accueil **tout de suite** (avant la fin du calcul), `kill -9`, relance par le lanceur. Attendu : l'itinéraire Royan revient en préparation, avec ses arrêts, sans guidage ni carte. Refaire en attendant la fin du calcul avant l'accueil. Contrôle : « Arrêter » (sans conserver) puis `kill -9` → écran « Où allez-vous ? ».

#### 11.A4 Carte manquante, « Plus tard » : bouton Start grisé sans explication
- **Cause** : après « Plus tard » (ou « Fermer » une fois le téléchargement arrêté ou en échec), l'itinéraire reste en erreur « cartes manquantes ». Start reste grisé, aucun message ne dit pourquoi, et rien ne rouvre la fiche (l'icône grisée à côté de Start est l'enregistrement de l'itinéraire d'Organic Maps, pas un téléchargement).
- **Correction** : à la fermeture de la fiche sans téléchargement en cours, `VoltMapsDownload` affiche un bandeau persistant : « Le trajet a besoin de Calvados (59 Mo) avant de démarrer. » avec l'action « Télécharger », qui rouvre la fiche. Le bandeau disparaît dès qu'un itinéraire est calculé, qu'un guidage démarre ou qu'une nouvelle demande de cartes arrive.
- **Test** : aucun test automatique (il faudrait le moteur natif `MapManager`). Vérifié par ktlint et detekt seulement.
- **À rejouer** : supprimer Calvados, trajet Royan, « Plus tard ». Attendu : bandeau avec le nom et la taille ; « Télécharger » rouvre la fiche, le téléchargement puis le calcul se font sans relancer le trajet.

#### Vérifications du volet A
- `libs/ev` : 864 tests, 0 échec ; ktlint et detekt (`libs/ev`, `app`) : verts.
- App Robolectric (Google debug arm64) : 258 tests, 0 échec, 21 sautés (captures).
- `storage_tests` de bureau (Linux, gcc, debug, `-DSKIP_QT_GUI=ON`) : 165 tests, 0 échec. Aucun fichier C++ nouveau, donc rien à ajouter aux projets Xcode.

### 11.B Planification, disponibilité, noms, niveau

Preuves : campagne émulateur du candidat 3 (`b8e469db`), `alpha4/campagne3/`. Corrigé et couvert par des tests JVM ; **rien n'est encore vérifié sur émulateur, téléphone ou voiture**.

### 11.B1 A5, Amiens 30 % : « aucune recharge, 6 % » à côté de « Not reachable »

- **Cause établie** (journal `A5-amiens30-volt.txt`, captures 06 et 07) :
  - la route 0 (59 km, péage) est planifiée avec une recharge et contrôlée ; la route 1 (52 km, estimée sans recharge) la bat, et `considerPreferred` la choisit ;
  - `select` appelait `nativeSelectRouteVariant(1)` alors que la route passait encore par la borne : l'index 1 désignait une variante **de la route par la borne**, pas la route 1 sans arrêt (construite en 250 ms, 25 bornes utilisables au lieu de 16) ;
  - le plan fait sur cette variante (0 arrêt) a fait retirer la borne ; la reconstruction sans arrêt est retombée sur la variante par défaut du routeur, la route 0 ;
  - `settleWithoutStops` a réglé la route 0 avec ce plan : son contrôle sans recharge donne 30 → 6 % (en-tête « 6 % on arrival », « no charging stop »), sous le plancher prudent (carte « Not reachable at this level ») ;
  - toucher la carte 1 h 02 : la clé du trajet portait déjà « variante 1 » (celle de la route par la borne), l'état était prêt sans arrêt, donc `start` ne planifiait rien.
- **Corrections** (génériques, aucune destination nommée) :
  - `VoltTripPrep.select` ne choisit une variante directement que sur une route sans arrêt VoltNav ; sinon les arrêts sont retirés et la variante appliquée sur la route reconstruite (index des routes sans arrêt) ;
  - `TripPreparation.settledWithoutStops` : une route sans arrêt n'est réglée que si c'est la route planifiée (`sameRoute`, à 0,5 km ou 1 % près) et si son contrôle tient les marges ; sinon elle est planifiée à nouveau (une fois pour une autre route, puis marges relevées comme pour une route par des bornes, au plus 2 fois, et « inaccessible » seulement sous le plancher) ;
  - `start` ne considère plus le trajet réglé si la route construite n'est pas celle du plan : toucher une carte planifie toujours la route choisie.
- **Tests** : `Campagne3A5Test` (5) : chiffres du journal reproduits (route 0 sans recharge 30 → 6 %, route 1 sans recharge, route 0 avec une recharge), plan d'une autre route jamais réglé, route courte sur ses marges jamais « prête sans recharge », reconstruction de la même route reconnue, ancienne requête ignorée.
- **Rejeu** : Boufflers → Amiens à 30 % (niveau saisi). Attendu : une seule route affichée, en-tête, carte et guidage d'accord (soit la route 1 sans recharge si son contrôle tient les marges, soit une recharge) ; le journal peut dire « Route without stops planned again ». Toucher l'autre carte doit changer la route affichée.

### 11.B2 Disponibilité des bornes toujours « inconnue »

- **Cause établie** :
  - la correspondance marche : sur des lignes QualiCharge réelles du 18/12 (Relais la Dentelle d'Alençon, e-Vadea Vivy), les points `FRHPCE…` vont bien à la station `FRHPCP…TOTEM` par `charge_points.tsv` livré ; 19 286 stations du paquet IRVE ont des points dans ce fichier ;
  - le champ `horodatage` est l'heure du **dernier changement** du point. À 02 h 27 UTC, 8 363 points sur 89 248 avaient changé depuis 02 h 00 ; les arrêts de Royan avaient des signalements de plusieurs heures, et ils étaient à plus de 30 min de route. Les règles (15 min, 30 min devant) les écartaient, sans le dire.
- **Correction** : les règles strictes ne changent pas. `AvailabilityPolicy.explain` dit pourquoi un statut n'est pas utilisé ; la ligne de l'arrêt affiche « statut trop ancien pour servir (dernier signalement il y a 7 h) », « statut non utilisé : arrivée dans plus de 30 min », « signalée hors service il y a N min », et « disponibilité inconnue » seulement sans statut. Le téléchargement journalise le nombre de signalements récents et l'âge du plus récent. La lecture de `charge_points.tsv` passe dans `ChargeAvailability.readPoints` (testée).
- **Tests** : `ChargeAvailabilityTest.realLinesMatchTheShippedPointsAndOldReportsAreSaidTooOld`, `aRecentOutOfServiceReportIsToldWithItsAge`.
- **Rejeu** : Royan, « Check charger status now » : chaque arrêt doit dire « trop ancien » ou « arrivée dans plus de 30 min » ; un arrêt à moins de 30 min avec un signalement de moins de 15 min doit dire « signalée libre il y a N min ». Lire la ligne `Statuses of … stations; N reported in the last 15 min`.
- **Limite** : un point libre depuis 19 h et jamais changé reste « trop ancien » : le flux ne dit pas quand l'état a été confirmé pour la dernière fois. Assouplir la règle serait présenter une donnée non vérifiée comme sûre.

### 11.B3 Royan : qualité du plan de recharge (analyse, pas de changement)

- **Constat** (journal `royan96-volt.txt`) : 5 recharges, dont Lidl 16 → 88 % (50 min), Relais d'Alençon 14 → 41 % (14 min) puis Le Mans 58 km plus loin 11 → 77 % (36 min).
- **Analyse** :
  - le planificateur est un Dijkstra sur (borne, niveau) qui minimise conduite + détours + courbe de charge réelle + 5 min de branchement, **plus** une pénalité perçue de 20 min par arrêt (`extraStopPenaltyS`, décision documentée : « un conducteur préfère 4 arrêts à 5 même 10 min plus rapides ») et, avec les tarifs, les euros convertis en temps (stratégie équilibrée : 2 min par euro). Il recharge juste assez pour la borne suivante choisie ; « charger plus ici et sauter une borne » est exploré ;
  - charger Lidl jusqu'à 88 % vient de la pénalité d'arrêt : sans elle, une recharge de plus est choisie ;
  - les deux arrêts proches viennent de la courbe de la e-208 (lente au-dessus d'environ 50 %) : deux charges basses (16 → 41 puis 10 → 51) coûtent moins de temps qu'une haute (16 → 85, 43 min), branchement compris. Sur le téléphone, les prix (Le Mans publié, Relais estimé) poussent dans le même sens ;
  - planchers d'arrivée 11 à 16 % : max(10 % en borne, 15 % à destination ; 5 % + écart de la portion). Cohérents avec le §6 bis.
- **Chiffres** (Royan synthétique d'hiver de `RoyanPrudenceTest`, sans tarifs) : pénalité 20 ou 10 min : 5 arrêts, 511,8 min ; pénalité 5 ou 0 min : 6 arrêts, 504,1 min (−7,7 min, +1 arrêt, avec le même motif « deux arrêts proches » au Mans).
- **Décision laissée à Guillaume** : la règle du testeur (« temps total réel, ne pas réduire artificiellement le nombre d'arrêts ») contredit la pénalité de 20 min. La baisser gagne environ 8 min sur ce Royan pour un arrêt de plus ; ce n'est pas une amélioration à objectif constant, donc rien n'est changé ici.

### 11.B4 Noms et opérateurs des bornes

- **Causes établies** (paquet IRVE livré) :
  - « Lidl France » : le nom de station est un code (`LFR0204EVCP01`), remplacé par l'enseigne ; le paquet n'a pas la commune ;
  - « Le Mans, France » : les lignes Tesla nomment la ville suivie du pays ;
  - « 692 » : certaines lignes IZIVIA publient un numéro comme `nom_enseigne` ;
  - « IONITY Longvilliers » près de Saumur : **erreur de la source**. La ligne `FRIONE437800` « IONITY Longvilliers » est à 47,4185 ; −0,1316 (Longué, 250 m de `FRIONE402100` « IONITY Longué-les-Cossonnières »), et la ligne « IONITY Lyon-Dagneux Sud » est aux coordonnées de Longvilliers. Le filtre de ±40 km de `StopReplacement` est correct : la borne est bien là, seul son nom est faux.
- **Corrections** : `ChargerNames.readable` enlève « , France », met l'opérateur devant un nom qui n'est qu'une ville (« Tesla — Le Mans »), donne « opérateur — ville » pour un code quand la ville est connue, sinon l'opérateur ; `ChargerNames.operator` enlève le pays et la forme sociale (« Lidl », « Ionity ») et refuse un numéro ; `ChargerNames.network` remplace un numéro par la marque d'un nom « marque - lieu » (« IZIVIA FAST »). Le paquet gagne une colonne facultative `town` (`consolidated_commune`) dans `tools/volt/irve_pack.py` et `IrveCsv` (mise à jour sur le téléphone), et l'enseigne numérique y cède la place à l'opérateur. **Le paquet livré n'a pas été régénéré** (téléchargement IRVE refusé depuis cet environnement) : tant qu'il ne l'est pas, un code affiche l'opérateur seul (« Lidl »).
- **Tests** : `ChargerNamesTest` (3 nouveaux, 1 modifié), `IrveCsvTest.aNumericBrandGivesWayToTheOperatorAndTheTownIsKept`.
- **Rejeu** : Royan 96 % : « Lidl » (ou « Lidl — ville » après régénération du paquet), « Tesla — Le Mans » si Tesla est choisi, aucun opérateur numérique dans « Remplacer ».

### 11.B5 Niveau après « Reprendre mon trajet » ; message « ? » (A7)

- **Cause établie** : l'estimation (`SocEstimator`) ne vivait qu'en mémoire. Après l'arrêt par le système, le niveau saisi avait expiré en roulant, l'estimation était perdue : la préparation redemandait le niveau, alors que l'instantané du trajet affichait « 75 % (1 min) ».
- **Correction** : l'estimation du véhicule actif est gardée avec les niveaux par véhicule (`ManualLevels`, au plus toutes les 30 s). Au redémarrage, `ManualLevels.estimateAfterRestart` la rend **comme estimation**, avec son incertitude et son heure, si le niveau saisi n'est plus utilisable, dans la même limite de 30 min qu'au changement de véhicule. Ordre inchangé : OBD2 récent > saisie valide > estimation > question.
- **A7** : le message « Last reading older than 2 min: shown with "?" » est vrai maintenant : l'écran du véhicule affiche « 50 % ? » quand le niveau est ancien (`volt_percent_stale`).
- **Tests** : `ManualLevelsTest.theEstimateCarriesOnAfterARestart`.
- **Rejeu** : S8 : guidage Amiens avec un niveau saisi, rouler quelques minutes, `kill -9`, relancer, « Reprendre » : pas de question de niveau si l'estimation a moins de 30 min ; le panneau dit « estimation ». A7 : niveau ancien affiché avec « ? ».

### Vérifications (11.B)

- `libs/ev` : 875 tests, 0 échec ; app Robolectric (Google debug arm64) : 255 tests, 0 échec, 21 sautés.
- ktlint et detekt (`libs/ev`, `app`) : verts. Aucun APK construit.

### 11.C Temps réel et pénalités

Décision de Guillaume (18/12) : garder les 5 arrêts de Royan pour l'Alpha 4, mais séparer clairement le temps réel estimé du trajet et les pénalités de préférence du planificateur ; les 20 minutes perçues ne doivent jamais augmenter l'heure d'arrivée affichée. Les stratégies Rapide / Équilibré / Confort et l'optimisation des quantités rechargées sont inscrites pour l'Alpha 5 (`ROADMAP.md`), **pas développées**.

- **Audit** : aucune fuite trouvée. Le coût que minimise le Dijkstra (`edge` : conduite + détours + courbe + 5 min de branchement + `extraStopPenaltyS` + préférences de réseau, de prix et de détour + euros convertis en temps) ne sort jamais du `Search` : `build` reconstruit le plan avec les seules parties réelles (`driveTimeS` = route + détours, `chargeTimeS` = somme des courbes + branchement). Tout ce qui s'affiche ou se compare part de là : `ChargePlan.totalTimeS`, `TripOption.totalS` / `times` / `arrivalMs` / `nextStopArrivalMs`, `TripComparison.minutesSaved`, étiquette « Fastest » (`TripSheet.tags`), route préférée (`TripOptions.preferred`), `ChargeChoiceExplainer` (temps en plus contre le plan le plus rapide), `StopReplacement.Choice.totalS` / `extraS`, `NavTripSummary` (panneau de guidage, notification, Android Auto via `VoltNavTrip`), `PlanCheck` et `TripOption.checked`, la reprise (`VoltTripResume`). Seul `StopReplacement.Choice.perceivedS` contient argent et préférences : il ne sert qu'à trier les bornes de remplacement.
- **Changement** (pour que la règle ne puisse pas régresser en silence) : chaque arrêt porte sa part perçue (`ChargeStop.penaltyS`), le plan expose `penaltyS` et `objectiveS` = `totalTimeS` + `penaltyS`, et `totalTimeS` est documenté comme le seul temps à afficher. Règle : **le plan d'une route est choisi sur l'objectif ; tout temps affiché ou comparé entre routes (dont « Fastest ») est le temps réel**.
- **Chiffres** (Royan synthétique d'hiver, sans tarifs) : pénalité 20 min : 5 arrêts, temps réel 514,0 min au planificateur (511,8 min après le contrôle par tronçons, celui du §11.B3), objectif 614,0 min (5 × 20 min) ; pénalité 0 : 6 arrêts, 507,0 min. Le temps affiché était déjà le temps réel avant ce changement et ne bouge pas.
- **Tests** : `RoyanPrudenceTest.theStopPenaltyKeepsFiveStopsAndStaysOutOfTheRealTime` (5 arrêts ; temps = conduite + détours + courbe + branchement de chaque arrêt ; `penaltyS` = 5 × 20 min) et `theShownRoyanTimeIsTheRealOne` (fiche, arrivée et option contrôlée = temps réel ; 6 arrêts sans pénalité). `PenaltyNeverInEtaTest` (3) : une seule borne, donc le même arrêt, avec ou sans 3 h de pénalité par arrêt, réseau évité, détour hors limite et 10 min par euro : `totalTimeS`, `TripOption` (total, temps, arrivée, prochain arrêt), `NavTripSummary`, « Fastest » et minutes gagnées identiques ; échoue dès qu'une pénalité passe dans un temps affiché.
- **Vérifications** : `libs/ev` : 881 tests, 0 échec ; app Robolectric (Google debug arm64) : 258 tests, 0 échec, 21 sautés ; ktlint et detekt (`libs/ev`, `app`) : verts. Aucun APK construit ; rien n'est vérifié sur téléphone ni Android Auto.

### 11.D Sélection des itinéraires et réserve

Preuves : campagne émulateur 4 sur `b81e5a20` (rapport `RAPPORT_CAMPAGNE4_ALPHA4.md`, journal `volt-filtre.txt` de 04:38:47 à 04:40:03, captures 03 à 05). Corrigé et couvert par des tests JVM et Robolectric ; **rien n'est rejoué sur émulateur, téléphone ou Android Auto**.

- **Constat** (A5, Amiens 30 %) : route affichée 1 h 05, 61 km, 1 recharge, 16 % à l'arrivée (cohérent). 2ᵉ carte « Le plus rapide » : 1 h 02, 52 km, « sans recharge », « −3 min · −0,64 € · −1 recharge ». Touchée deux fois : « No plan from 30.0 % », la route 1 h 05 revient, rien n'est dit. Son contrôle donne 30 → 13,2 %, sous la réserve de 15 %.
- **Causes établies** :
  - la carte d'une autre route était l'estimation brute du planificateur (`VoltRouteAlternatives.refresh`, `TripOption.estimate`). Le planificateur retire une dernière petite recharge dès que l'arrivée garde la marge **d'une borne** (10 %, `EVRoutePlanner.withoutLastTopUp`, règle de Boufflers → Abbeville), alors que le contrôle de la route affichée (`PlanCheck`) juge la destination sur la réserve **d'arrivée** (15 %). Deux règles différentes : la carte annonçait « sans recharge » et « −1 recharge » pour un trajet que la préparation refuse ensuite ;
  - « Le plus rapide », les écarts et le choix automatique (`TripSheet.tags`, `TripOptions.comparisons`, `TripOptions.preferred`) comparaient toutes les routes `feasible`, donc aussi celle-là ;
  - le toucher : la route 1 est planifiée à nouveau avec marges relevées, une recharge, détour routier de 9 km écarté, contrôle court de 7,3 points, puis « No plan ». Les arrêts sont retirés et le routeur reconstruit sa variante par défaut (route 0) : nouvelle demande, même plan qu'avant, **aucun message** (`VoltTripPrep.onPlanned` → `apply(emptyList())` → `onRouteBuilt` → `start`).
- **Correction** (aucune destination nommée, aucun 15 % écrit en dur : la réserve est celle des préférences du trajet, `TripKey.prefs`, aujourd'hui les valeurs de `PlannerPreferences`, sans réglage utilisateur ni réglage par trajet) :
  - `RouteValidation.validate` (libs/ev) valide chaque carte avec les règles de la route affichée : plan, contrôle par tronçons (`PlanCheck`), et, s'il manque de la marge, nouveau plan avec les marges relevées (`PlannerPreferences.raisedBy`, la même règle que `TripPreparation`, désormais partagée), au plus 2 fois. Le verdict `EnergyStatus` est jugé sur la réserve configurée : `WithinReserve`, `BelowReserve(arrivée, réserve, à une borne ?)`, `Unreachable`, `NotKept`. Une route qui n'atteint la destination que sous la réserve, sans borne qui la tienne, est dite telle quelle (« arrivée 13 %, sous votre réserve de 15 % »), plus « inaccessible » ;
  - `TripOption.energy` et `TripOption.comparable` : seules les routes qui tiennent la réserve reçoivent une étiquette (« Le plus rapide »…), un écart (« −3 min ») ou peuvent être choisies automatiquement. Les cartes non affichées disent « (estimation) » : leurs détours ne sont vérifiés qu'une fois la route construite ;
  - toucher une carte fait toujours quelque chose de visible. Route dans la réserve : elle est choisie et planifiée avec ses arrêts. Sinon, une fenêtre explique (« Sur cette route, vous arriveriez avec environ 13 %, sous votre réserve de 15 %. ») avec deux actions : « Ajouter une recharge » (la route est choisie et planifiée avec une recharge) ou « Garder l'itinéraire affiché » ; pour une route inaccessible ou déjà refusée : « Essayer quand même » ou « Garder l'itinéraire affiché ». Aucun réglage de réserve par trajet n'existe, donc pas d'« Accepter 13 % pour ce trajet » ;
  - `RouteChoice` (libs/ev, suivi par `VoltRouteChoice`) juge le choix au premier résultat final d'une demande postérieure au toucher : gardé (prête, même route à 0,5 km ou 1 % près), ou non gardé (aucun plan dans la réserve une fois la route construite, ou autre route construite). Le panneau l'affiche dans le bandeau d'avertissement (« La route de 52 km choisie n'a pas été retenue : une fois calculée avec ses vrais détours, aucun plan de recharge n'y respecte votre réserve. ») et la carte dit « non validée une fois calculée » ; elle n'est plus jamais choisie automatiquement dans ce contexte.
- **Tests** : `Campagne4A5Test` (11, JVM) : chiffres du journal (plan sans arrêt, contrôle 13,2 %), la carte planifie la recharge que la réserve exige, sans borne la carte dit « 13 % sous 15 % », réserve configurée (12 % → tenue, 20 % → réserve 20), route sous le plancher inaccessible, une route sous la réserve n'est ni « la plus rapide » ni un gain ni un choix automatique, verdict de la route affichée lu sur son contrôle, choix non gardé (séquence du journal) puis jugé une seule fois, choix gardé, autre route, liste de bornes absente ignorée, route non gardée conservée dans le contexte, règle de relèvement partagée. `VoltRouteCardsTest` (3, Robolectric, français) : texte de la carte A5, pas d'étiquette ni d'écart, le toucher arrive au choix et l'explication cite 13 % et 15 % ; « (estimation) » et « non validée » ; rien de « vérifié » pendant le chargement des bornes. Non-régression : `AmiensScenarioTest`, `Campagne3A5Test`, `RoyanScenarioTest`, `RoyanPrudenceTest`, `TripSheetTest`, `VoltTripSheetViewTest` inchangés et verts.
- **Rejeu** : Boufflers → Amiens, niveau saisi 30 %. Attendu : la 2ᵉ carte n'est plus « Le plus rapide · sans recharge » ; elle montre soit « 1 recharge (estimation) » avec son vrai temps, soit « arrivée 13 %, sous votre réserve de 15 % » sans étiquette ni écart. La toucher : soit la route est choisie et planifiée avec sa recharge, soit la fenêtre explique et propose « Ajouter une recharge » / « Garder l'itinéraire affiché ». Si la route choisie est refusée une fois construite, le bandeau le dit et la carte devient « non validée une fois calculée » ; journal : `Driver chose route 1 (52 km)` puis `Chosen route 1 (52 km) not kept: NO_PLAN`. Contrôle Amiens 50 % : 54 min sans recharge, cartes inchangées (« Le plus rapide », « Sans péage »).

### 11.E Chargement des bornes

- **Constat** (N1, campagne 4) : lancement à froid par lien (`om://route`, force-stop avant), itinéraire Amiens construit à 05:57:44.07, paquet de bornes chargé 120 ms plus tard (« Station pack: bundled, 44480 stations »). Aucun plan ne suit : le panneau reste 10 minutes sur « The charger list is not loaded yet: charging stops cannot be planned » (vu aussi sur Royan), jusqu'à un nouveau calcul (« ready 597539ms after the first route »).
- **Cause établie** : `VoltTripPrep.start` testait `VoltRouteCharging.stationCount == 0` et terminait la demande (`Unreachable(NO_STATIONS_LOADED)`, Démarrer permis). La fin du chargement (`VoltRouteCharging.loadPack`, fil de travail) ne prévenait personne : rien ne relançait la planification. Un paquet absent ou illisible n'était pas distingué d'un paquet en cours de chargement.
- **Correction** :
  - `StationData` (libs/ev) : `Loading`, `Available(nombre, version)`, `Unavailable`, `Error`, tenu par `StationDataStatus` (`VoltRouteCharging.data`). Le chargement au démarrage (paquet téléchargé ou livré) passe `Loading` → `Available` / `Unavailable` (aucun paquet utilisable, ou vide) / `Error` (exception à la lecture) ; une mise à jour téléchargée installe un nouvel `Available` (sa version entre dans la clé du trajet) ; « Recharger la liste des bornes » (`VoltRouteCharging.retry`) repasse en `Loading` après un échec. Un écouteur reçoit l'état courant dès son ajout, puis chaque changement : aucun événement perdu ;
  - le calcul routier n'attend pas les bornes. `TripPreparation.stationsFor` : liste disponible → planification ; en chargement → état `WaitingForStations` (Démarrer grisé, comme pendant la planification) ; absente ou en échec → `Unreachable(STATIONS_UNAVAILABLE | STATIONS_ERROR)` avec le bouton de nouvel essai, Démarrer permis et averti (règle existante, dite) ;
  - `TripPreparation.stationsChanged` + `VoltTripStations` : quand la liste arrive, une demande en attente (ou en échec faute de liste) est relancée sur l'itinéraire déjà construit, sans action du conducteur. Les deux ordres sont couverts : itinéraire avant la liste (attente puis plan automatique), liste avant l'itinéraire (plan direct, une seule fois). L'état est relu sur le fil principal à chaque message, si bien que l'ordre des messages ne compte pas ; une demande qui a déjà planifié n'est pas relancée par une mise à jour ;
  - textes : « Vérification énergie en cours… La liste des bornes se charge : l'itinéraire est affiché, les recharges seront prévues dès qu'elle sera prête. » + « Le trajet n'est pas encore vérifié en énergie : Démarrer sera possible une fois la vérification faite. » ; « Aucune liste de bornes n'est disponible… » / « La liste des bornes n'a pas pu être chargée… » + « Vous pouvez tout de même lancer le guidage, sans recharge prévue. ». Comme avant, l'en-tête n'affiche ni heure d'arrivée, ni recharges, ni niveau d'arrivée tant que la route n'est pas contrôlée.
- **Tests** : `ChargerListLoadingTest` (6, JVM) : itinéraire avant la liste (attente, Démarrer grisé, plan automatique à l'arrivée de la liste, version du paquet dans la clé), liste avant l'itinéraire (un seul plan, même avec un second message), erreur puis nouvel essai puis paquet absent puis succès, liste avant le niveau (la question du niveau reste), ancienne demande ignorée, trajet planifié non relancé par une mise à jour. `StationDataTest` (3) : état courant livré à l'ajout, paquet vide indisponible, nouvel essai seulement après un échec. `VoltRouteCardsTest.whileTheChargerListLoadsNothingLooksValidated` (Robolectric).
- **Rejeu** : `adb shell am force-stop <paquet>` puis `adb shell am start -a android.intent.action.VIEW -d "om://route?…"` vers Amiens (comme N1), niveau déjà saisi. Attendu : l'itinéraire s'affiche, le panneau dit « Vérification énergie en cours… » avec Démarrer grisé, puis le plan suit seul dès le chargement (journal : `Charger list ready (Available(count=44480, …)): planning the trip`, puis `stations along`, `ready … after the first route`, en quelques secondes et non 10 minutes). Même essai sur Royan. Pour l'échec : impossible à provoquer sans modifier l'APK (paquet livré) ; couvert par les tests seulement.

### Vérifications (11.D, 11.E)

- `libs/ev` : 901 tests, 0 échec ; ktlint et detekt (`libs/ev`, `app`) : verts.
- App Robolectric (Google debug arm64) : 261 tests, 0 échec, 21 sautés (captures).
- Aucun APK construit ; rien n'est vérifié sur émulateur, téléphone ni Android Auto.

### 11.F Reprise après interruptions successives

Demande de Guillaume (campagne 4, candidate `b81e5a20`) : « Garantir la reprise après plusieurs interruptions successives, y compris pendant une recharge. Tester cinq cycles consécutifs de destruction du processus et de reprise, avec conservation des étapes, bornes remplacées, préférences et niveaux de batterie. » Preuves : `RAPPORT_CAMPAGNE4_ALPHA4.md` (N2, N3, B5), captures 26 à 35. Corrigé et couvert par des tests JVM et Robolectric ; **rien n'est encore rejoué sur émulateur, téléphone ou Android Auto**.

- **Causes établies**
  - **N2** (trajet perdu au 2ᵉ arrêt système après « Reprendre » une recharge) : « Reprendre » appelait `RoutingController.restoreRoute()` (ancien `VoltTripResume.kt:271`). Le cœur **consomme** le fichier des points en le lisant (`RoutingManager::ReadAndDeleteSavedRoutePoints`, `libs/map/routing_manager.cpp:2140`). Rien ne le réécrivait : l'instantané n'était réécrit qu'en guidage (`save`, l. 51 et 110), et l'écran de recharge, ouvert aussitôt, mettait `MwmActivity` en arrière-plan pendant le recalcul ; `onSaveInstanceState` → `RoutingController.saveRoute()` **efface** les points en préparation non calculée (`RoutingController.java:511`). Au lancement suivant, `ResumeStartup.decide` sortait dès l'absence de points (ancien `TripResume.kt:289` : `if (!hasSavedRoute) return Nothing`) : l'instantané, pourtant présent, était ignoré. Même défaut pour un itinéraire conservé restauré puis tué une 2ᵉ fois, et pour une pause près d'une borne (« Arrêter » efface les points).
  - **N3** (session de recharge d'un trajet précédent qui l'emporte sur « Arrêter et conserver ») : à l'arrêt du guidage, toute session ouverte donnait le statut CHARGING (ancien `VoltTripResume.kt:117`), avant la règle « conserver ». La session n'avait aucun lien avec le trajet.
  - **« Environ 1 min jusqu'à 80 % » à 89 %** : aperçu avant démarrage, `minutesBetween(89, 80)` = 0, arrondi à 1 min par `minutes()` (ancien `VoltChargeActivity.kt:225`).
  - **B5** (la carte annonce « 80 % (48 s) » puis le niveau est demandé) : la carte lisait le niveau **de l'instantané** (ancien `VoltTripResume.kt:246`), la préparation décide sur la lecture actuelle (`BatteryInput.choose`) : deux sources, deux règles.
- **Correction (structurelle)**
  - `trip.TripKeeper` (pur, `libs/ev`) porte toutes les transitions ; `VoltTripResume` ne fait que brancher ses magasins. L'instantané est réécrit à chaque transition (début et fin de guidage, toutes les minutes, début et fin de recharge, reprise, restauration, bornes remplacées ou retirées, véhicule, préférences de recharge, niveau saisi : `VoltTripResume.onTripChanged`) et supprimé **seulement** par une fin explicite : arrivée, « Arrêter », fermeture de la préparation (`MwmActivity.onPlanningCancelled`), « Commencer un nouveau trajet », itinéraire calculé vers une autre destination, expiration. Une reprise ne le supprime jamais.
  - Les points d'Organic Maps sont **réécrits juste après chaque restauration** (reprise et « conserver ») et à chaque itinéraire calculé en préparation ; tant que l'itinéraire en préparation est celui d'un trajet vivant (conservé, repris ou restauré), la sauvegarde à la mise en arrière-plan ne les efface plus (`KeptRoute`, `TripKeeper.tripRoute`).
  - L'instantané fait foi : un trajet interrompu est proposé même sans les points d'Organic Maps ; « Reprendre » reconstruit alors l'itinéraire depuis l'instantané (position actuelle, arrêts restants, destination). Un itinéraire conservé reste lié aux points d'Organic Maps (fermer la préparation les efface et termine le trajet).
  - Identifiant de trajet (`TripSnapshot.tripId`, version 4, lit les versions 1 à 3 ; `TripIds` : même destination et non terminé = même trajet). La session de recharge garde l'identifiant du trajet sur lequel elle a démarré (`VoltChargeStore`, clé `volt_charge_session_trip`) ; seule une session **de ce trajet** compte (`ChargeSessions.belongsTo`) pour le statut, la carte et la réouverture de l'écran de recharge. Au démarrage d'un guidage, une session d'un autre trajet (ou d'aucun) est close sans enregistrement : la voiture roule. « Arrêter et conserver » l'emporte sur tout (`GuidanceEnd`) : retour en préparation, jamais une reprise de recharge.
  - Une recharge ouverte pendant le guidage reste une recharge à la sauvegarde périodique : la reprise ne relance pas le guidage seule.
  - Carte : la ligne de niveau vient de la même lecture et de la même règle que la préparation (`ResumeLevel.of` → `BatteryInput.choose`) : « Niveau de batterie utilisé : 60 % (saisi, 12 min) », « … (estimation, 40 s) », ou « Le niveau de batterie sera demandé : le dernier, 80 %, est trop ancien (32 min) ». Le niveau d'un autre véhicule n'est jamais annoncé.
  - Écran de recharge : `ChargeEta` dit « Déjà à 80 % ou plus : aucune recharge nécessaire pour cet objectif » avant démarrage, et « 80 % devrait être atteint » pendant la session, dès que le niveau atteint l'objectif.
- **Tests**
  - `TripKillCyclesTest` (8, JVM) : banc de morts successives. Tout ce qui survit est sur un « disque » en octets (instantané JSON, points d'Organic Maps avec ses vraies règles : lecture qui consomme le fichier, effacement en préparation non calculée ; garage JSON ; niveaux par véhicule ; niveau saisi ; session de recharge) ; la mémoire est jetée à chaque mort. **Cinq cycles consécutifs** pour : guidage (le guidage repart, le véhicule du trajet revient même après un changement), recharge (N2 : jamais de démarrage du guidage, points et session conservés, accueil avant ou après le recalcul), itinéraire conservé avec session périmée (N3 : toujours la préparation, jamais la carte), bornes remplacées et exclues modifiées juste avant la mort, niveaux (saisi puis estimation puis question, âge jamais remis à zéro, carte = décision), et reconstruction depuis l'instantané quand les points ont disparu. Plus les fins explicites (arrêt, nouveau trajet, préparation fermée, arrivée, autre destination, expiration) et les règles de session. Le banc échoue (5 sur 8) si la réécriture des points après la reprise ou la priorité de « conserver » est retirée.
  - `ChargeEtaTest` (1), `TripResumeLifecycleTest` (12, mis à jour : `RestorePlanning(kept)`, préparation fermée = fin du trajet conservé).
  - `VoltTripResumeGlueTest` (3, Robolectric) : session liée au trajet à travers un redémarrage, session hors trajet sans effet sur un trajet conservé, textes de la carte. `VoltKeptRouteTest` mis à jour ; `MwmActivityRouteRestoreTest` reste vert.
- **Vérifications** : `libs/ev` : 890 tests, 0 échec ; app Robolectric (Google debug arm64) : 261 tests, 0 échec, 21 sautés ; ktlint et detekt (`libs/ev`, `app`) : verts. Aucun APK construit.
- **Limites** : la préférence « réserve » n'existe pas comme réglage : le plancher d'arrivée est une constante de `PlannerPreferences` ; les préférences de recharge vivent avec le véhicule dans le garage (conservées et vérifiées par le banc). L'estimation restaurée repart de l'heure de sa dernière sauvegarde (toutes les 30 s), si bien que sa limite de 30 min court depuis cette sauvegarde et non depuis la saisie : comportement inchangé, la carte le dit maintenant honnêtement.
- **À rejouer sur émulateur (5 cycles chacun)** : `adb shell am kill` ou `kill -9` après Accueil, relance par le lanceur et par les apps récentes en alternance.
  1. Guidage Amiens, une borne remplacée (« Remplacer ») et une retirée, véhicule e-208 avec préférences (stratégie, réseau évité), niveau saisi. À chaque cycle : carte « Reprendre » avec le niveau réellement utilisé, « Reprendre », guidage qui repart seul, mêmes arrêts, mêmes bornes, même véhicule.
  2. Pendant une recharge (N2) : guidage Amiens, écran de recharge, « Démarrer la recharge », Accueil, kill ; puis à chaque cycle « Reprendre » (l'écran de recharge se rouvre, pas de guidage), Accueil **tout de suite**, kill. Attendu : la carte revient 5 fois avec « Une recharge était en cours ». Puis terminer la recharge, Démarrer : même trajet.
  3. N3 : laisser une recharge ouverte sur Amiens, partir vers Royan (la session est close au démarrage du guidage), « Arrêter et conserver », kill avant la fin du recalcul ; 5 cycles : préparation Royan avec ses arrêts, jamais de carte de recharge. Fermer la préparation, kill : « Où allez-vous ? ».
  4. Niveau : saisir 80 %, guidage, kill toutes les 12 min : la carte dit « utilisé : 80 % (saisi, N min) », puis « (estimation …) », puis « sera demandé » au moment exact où la préparation le demande.
  5. Écran de recharge à 89 % avec objectif 80 % : « Déjà à 80 % ou plus », jamais « Environ 1 min ».

### 11.G Plantage du routage « éviter les péages » (directions_engine.cpp:193)

Signalement : plantage reproductible (cartes Organic Maps `261110`) en voiture, profil VoltNav « rapide », « éviter les péages » activé, de Champigny-sur-Marne (48.81378, 2.51061) à Clisson (47.08772, -1.28174) : `CHECK_EQUAL(prevJunctions.size(), …)` 7 contre 8 dans `libs/routing/directions_engine.cpp:193`. Le `CHECK` est actif en release : l'application s'arrête. Péages autorisés, l'itinéraire passe. L'assertion n'est ni retirée ni affaiblie : c'est le producteur des données incohérentes qui est corrigé.

- **Cause établie** (traces temporaires dans `volt_routing_bench`, retirées)
  - Le trajet sans péage choisi par le graphe des sauts inter-cartes (`LeapsOnly`) fait un petit aller-retour Val-de-Marne → Paris → Val-de-Marne sur une route qui longe la limite des deux cartes : transitions `VdM 541:0` (sortie), `Paris 231:0` (entrée), `Paris 231:1` (sortie), `VdM 541:1` (entrée). Le sous-itinéraire dans Paris va donc d'un segment réel (`231:0`) au segment **voisin** (`231:1`), sans carrefour entre les deux.
  - `IndexGraphStarterJoints::ReconstructJoint` (`libs/routing/index_graph_starter_joints.hpp:309`, upstream) retire le dernier segment d'un chemin « faux » qui va du départ à l'arrivée, en comptant sur le joint d'arrivée pour le rajouter. C'est vrai quand l'arrivée est un segment factice (itinéraire normal : le joint d'arrivée rend `{arrivée}`), faux quand elle est un segment réel (sous-itinéraire entre transitions, `RoutesCalculator::Calc`) : le joint d'arrivée est alors invisible et ne rend rien. Résultat : `[231:0]` au lieu de `[231:0, 231:1]`.
  - `IndexRouter::ProcessLeapsJoints` retire ensuite le premier segment du sous-itinéraire suivant (`541:1`, jumeau de `231:1`) : le segment de cette route sur la frontière disparaît des deux côtés. L'itinéraire contient `541:0` puis `541:2` de la même voie sans `541:1` ; le moteur de directions compte 7 jonctions pour un écart de segments de 8 → `CHECK`.
  - Pourquoi seulement sans péage : le graphe des sauts ne connaît que les poids « propres » ; avec l'évitement, le meilleur candidat passe par cet aller-retour frontalier. Ce n'est ni le poids VoltNav ni `volt_avoid` : le défaut est dans du code upstream inchangé par VoltNav. Le miroir `master` (14/12/2026) contient le même code : pas de correctif upstream connu (l'historique upstream détaillé n'était pas accessible depuis cette session).
- **Correction** : `ReconstructJoint` ne retire le segment d'arrivée que si l'arrivée est factice (`!IsRealSegment(m_endSegment)`). Une ligne, upstream, listée dans `ARCHITECTURE.md`. Les itinéraires ordinaires (arrivée factice) ne changent pas.
- **Tests**
  - `routing_tests` : nouveau `joints_subroute_tests.cpp` (`JointsSubroute_KeepsRealFinishSegment`) : graphe synthétique, sous-itinéraire entre deux segments réels voisins puis distants de deux, puis à travers un carrefour. Avant correction : échec, `[0:0]` au lieu de `[0:0, 0:1]` ; après : vert. Suite `routing_tests` complète : verte.
  - Banc `volt_routing_bench` (debug, profil `fast`, cartes 261110 d'Île-de-France, Centre-Val de Loire et Pays de la Loire), scénario `champigny-clisson` : avant, arrêt sur le `CHECK` (code 134) après le calcul sans péage ; après, `tolls_allowed` 409,6 km / 4 h 00 (306 km de péage) et `tolls_avoided` 426,0 km / 6 h 26, 0 m de péage, `NoError`.
- **Non vérifié** : autres profils (intelligent, économique, confort) sur ce trajet ; même trajet sans le code VoltNav (le défaut est upstream, mais la reproduction n'a été faite qu'avec VoltNav). Aucun APK construit ; rien n'est rejoué sur émulateur, téléphone ni Android Auto.
- **À rejouer sur émulateur** (APK contenant ce correctif, cartes 261110 de la région parisienne aux Pays de la Loire installées) : voiture, profil « rapide », « éviter les péages » activé, de Champigny-sur-Marne (48.81378, 2.51061) à Clisson (47.08772, -1.28174), par exemple `adb shell am start -a android.intent.action.VIEW -d "om://route?sll=48.81378,2.51061&saddr=Champigny&dll=47.08772,-1.28174&daddr=Clisson&type=vehicle"`. Attendu : itinéraire sans péage d'environ 426 km affiché, pas d'arrêt de l'application ; puis Démarrer et vérifier les premières consignes vers Saint-Maurice / Charenton (là où la route longe la limite Paris / Val-de-Marne). Rejouer ensuite avec les profils « intelligent », « économique » et « confort », et péages autorisés (environ 410 km).

### 11.H Campagne 5 : reprise sur 5 cycles, niveau, borne remplacée, remplacement

Source : `RAPPORT_CAMPAGNE5_ALPHA4.md`, `volt-filtered.txt`, `logcat-complet-c5.txt`, captures (`shots/`). Rien n'a été rejoué sur émulateur, téléphone ni Android Auto pour cette section ; aucun APK construit.

- **N1 : 2ᵉ arrêt système pendant le recalcul de l'itinéraire repris → « Où allez-vous ? »** (scénarios 2 « Reprendre une recharge puis kill » et 3 « Arrêter et conserver avec une ancienne session » ; le scénario 1, en guidage, passait 5 fois sur 5).
  - Cause établie. Processus 6517 : carte depuis le lanceur, « Reprendre » 10:12:10, `VoltChargeActivity` s'ouvre, `MwmActivity.onSaveInstanceState` 10:12:12.685 **avec l'écran de préparation** (`RoutingPlanFragment`), kill. Processus 7067, relancé **depuis les apps récentes** : Android rend l'état sauvegardé, donc le fragment de préparation. `MwmActivity.onResumeFragments` (`android/app/src/main/java/app/organicmaps/MwmActivity.java:1065-1081`, code upstream) voit ce fragment alors que rien n'est encore planifié et le ferme : `showRoutePlan(false); onPlanningCancelled();` → crochet VoltNav `VoltTripResume.onPlanningClosed()` (l. 1449) → `TripKeeper.planningClosed()` → **instantané effacé**, et ceci **avant** `processStartupIntent` → `VoltTripResume.onStartup` (l. 263). Le démarrage ne voit plus que les points d'Organic Maps : `RestorePlanning(null)`, `route_points.dat` restauré (journal 7067), pas de carte malgré une recharge en cours. Comme ce n'était plus « un trajet vivant » (`tripRoute = false`), l'Accueil à 10:13:13 pendant le calcul passait par `RoutingController.saveRoute()` qui **efface** les points en préparation non calculée (`RoutingController.java:511`) ; le cœur les avait déjà consommés au chargement (`ReadAndDeleteSavedRoutePoints`, `libs/map/routing_manager.cpp:2140`). Processus 7397 : ni instantané ni points → « Où allez-vous ? ». Scénario 3 : même chemin (l'itinéraire conservé est une préparation). Le « cancel: planning » de 15160 (10:43:09) est le contrôle volontaire du testeur.
  - Correction (`libs/ev`, sans toucher au code upstream) : `TripKeeper.planningClosed()` (`TripKeeper.kt:239`) ne termine que le trajet dont **ce processus** montre l'itinéraire (`tripRoute`) ; l'écran de préparation rendu par Android après une mort ne termine plus rien. Une préparation restaurée, même sans instantané, est protégée pendant son recalcul (`tripRoute = true`, l. 200) ; pendant ce recalcul, la mise en arrière-plan **écrit** les points tels qu'ils sont (`saveOnPause`, l. 258) au lieu de laisser Organic Maps les effacer. Un trajet conservé dont les points ont disparu revient depuis l'instantané (`ResumeStartup.decide` : `CANCELLED` → `RestorePlanning` sans condition ; `TripKeeper.startup(…, rebuild)`).
- **N2 : niveau de la carte faux 3 fois sur 5** (capture 38-F14-c3 : « sera demandé : le dernier, 80 %, est trop ancien (3 s) », puis le panneau affiche « 80 % estimation »).
  - Cause établie : deux décisions. La carte lisait le niveau à son affichage (`ResumeLevel.of`), la préparation le relisait plus tard. Entre les deux : le guidage repris réduit la validité d'un niveau saisi à son budget de dérive (`ManualVehicleDataProvider.setDriving`, environ 10 min pour une e-208 à 90 km/h), et l'estimation change d'incertitude à chaque point GPS (+0,5 point/min sans point, fin au-delà de 8 points). Une carte « utilisé (saisi, 24 min) » devenait donc une question, et une estimation « trop incertaine » à la carte redevenait utilisable une minute après. L'âge affiché d'une estimation est celui de sa dernière mise à jour (2-3 s), pas celui du niveau : « trop ancien (3 s) » était faux.
  - Correction : **une seule décision**. `ResumeLevelHold.decide` (`TripKeeper.kt:136`) est prise une fois à la carte (même lecture, même horloge, même fonction `BatteryInput.choose`) ; la carte l'affiche, « Reprendre » la garde pour la destination du trajet, et `VoltTripPrep.batteryInput` l'utilise (`VoltTripResume.heldLevel`) pendant 10 min ou jusqu'à une **nouvelle lecture fiable** (saisie, OBD2) postérieure à la carte. Une estimation est décrite par son incertitude : « Niveau de batterie utilisé : 80 % (estimation ± 7 points) » ou « sera demandé : la dernière estimation, 80 %, est trop incertaine (± 9 points) ». Rien d'estimé n'est présenté comme mesuré.
  - Règle rappelée : en guidage, un niveau saisi ne vaut que son budget de dérive ; à 24 min, c'est l'estimation qui fait foi, et la carte le dit.
- **N3 : la borne remplacée (et les bornes exclues) revenait après un recalcul depuis la position**.
  - Cause établie : (1) le planificateur traitait `pinnedStationIds` comme un choix possible, pas une règle : un recalcul depuis la position (`setStartPoint`, 08:39:15, nouvelle clé, plan complet) reprenait Lidl (étape 1 : 0-126 km, 180 kW) ; (2) les choix du conducteur n'existaient qu'en mémoire (`VoltTripPrep`) et, en guidage seulement, dans l'instantané : le kill en préparation de 08:31:29 (18935 → 20321) les a perdus.
  - Correction : `EVRoutePlanner` rend une borne épinglée **obligatoire tant qu'elle est devant** (la recherche ne saute jamais une borne requise et s'y arrête) ; si aucun plan faisable ne passe par elle, plan sans elle, signalé (`ChargePlan.pinnedDropped`, journal « No plan through the pinned chargers … »). `DriverChoices` (`libs/ev`, nouveau) porte épinglées et exclues **par destination**, écrites sur disque à chaque changement (`VoltDriverChoices`, `commit`), relues après une mort (même destination, moins de 12 h), restaurées depuis l'instantané lors d'une reprise ou d'un itinéraire conservé. Seule une borne épinglée qui n'est plus devant (dépassée, ou hors du nouvel itinéraire) est retirée, avec la raison au journal (« Pinned chargers […] no longer ahead on the route (passed or off it): dropped »). La vérification d'itinéraire ne retire plus une borne choisie (`StopPruning`, comme les arrêts du conducteur).
- **N4 : Amiens 30 %, la liste de remplacement proposait une borne qui ne tenait pas le plan**.
  - Cause établie : 08:13:05 « Stop FRIZFPFAST555 replaced by FRORVP8001, others kept: false », puis « Route check short by 2.055 », puis « No plan from 30.0 % ». `StopReplacement.replanAfter` n'exigeait que la faisabilité (plancher dur 5 %), pas les marges du plan ; et la borne remplacée étant exclue, le plan d'origine ne pouvait plus revenir.
  - Correction : tout choix proposé passe la vérification avec **les règles du plan** (`PlanCheck` faisable **et** confortable, `StopReplacement.kt:174`) ; sinon il n'est pas proposé. Filet : si un remplacement mène quand même à « aucun plan faisable », il est annulé (borne d'origine rétablie, nouvelle borne libérée, nouveau calcul ; `VoltStopReplace.revert`, journal « Replacement by … not kept: no feasible trip through it, … back »).
- **§11.E, démarrage à froid Royan : 4 min contre 1 min en campagne 4.** Pas de régression de code identifiée. Campagne 5 : 4 calculs de routeur d'environ 55 s chacun (émulateur, rendu logiciel SwiftShader) : plan, « Route check short by 0.13 points, planning again », puis « road detours km [1,7,0,22,0] … Leaving out 1 chargers with a long road detour », puis le calcul final. Campagne 4 (`volt-filtre.txt`) : premier plan (détours [7,3,4,0,0]) accepté, 2 calculs. Les deux plans diffèrent (étape 1 : 0-163 km à 120 kW en c4, 0-131 km à 180 kW en c5) parce que les tarifs dépendent de l'heure de départ (`VoltChargeTariffs.plannerPrefs`, `departureMinuteOfDay = minuteOfDayNow()`, l. 61 : 04:55 contre 07:42) ; le plan de c5 tombait sur une borne à 22 km de détour routier, d'où les deux calculs de plus. Mêmes règles de vérification et de détour dans les deux versions (commits b81e5a20..2f6e58cc relus). Le coût vient du nombre de calculs de routeur, et chacun est lent sur l'émulateur.
- **§8 étape 6 : avertissement « Routing offset »** : confirmé par le code, il n'est émis que si le décalage ne tient pas dans la zone visible. `MyPositionController::WarnIfRoutingOffsetDoesNotFit` (`libs/drape_frontend/my_position_controller.cpp:803`) ne journalise que si la zone visible n'est pas vide **et** `maxY() - m_positionRoutingOffsetY < minY()` ; appelé depuis `SetVisibleViewport` (l. 198) et `UpdateRoutingOffsetY` (l. 817) ; le centre de rotation reste borné (`GetRoutingRotationPixelCenter`, `max(…, minY)`).
- **Tests**
  - `TripKillCyclesTest` (12, JVM) : le banc modélise maintenant la relance **depuis les apps récentes** (l'écran de préparation sauvegardé par `onSaveInstanceState` est fermé par `onResumeFragments` avant `onStartup`) et les choix du conducteur sur disque. Nouveaux : scénario 2 et scénario 3 avec kill **à chaque étape** (après la restauration sans pause, pendant le calcul, après le calcul) × 5 cycles = 15 morts chacun, points d'Organic Maps sur disque à chaque mort, carte (2) ou préparation (3) à chaque relance, bornes épinglées et exclues conservées ; points perdus un cycle sur deux en (3) : reconstruit depuis l'instantané ; remplacement en préparation avant tout guidage, 15 morts ; niveau tenu de la carte à la préparation malgré la réduction de validité. Sans la garde de `planningClosed`, 5 tests sur 12 échouent (dont les deux anciens tests de 5 cycles, une fois la relance depuis les récentes modélisée) ; sans la protection d'une préparation restaurée sans instantané, 1 échoue.
  - `Campagne5Test` (7, JVM) : âges saisis 1, 10, 24, 29, 31, 45 min (carte = préparation, y compris après réduction au budget de dérive ; sans la décision tenue, 24 et 29 min auraient été demandés), estimation décrite par l'incertitude et tenue, fin de la décision (nouvelle saisie, 10 min) ; borne épinglée présente dans tout plan, y compris recalculé depuis la position à 30, 55 et 70 % (échoue si la borne n'est plus requise) ; borne dépassée retirée avec raison ; choix sur disque à travers une mort, autre destination, expiration, annulation d'un remplacement ; remplacements à 30, 35 et 45 % : chaque choix proposé passe `PlanCheck` faisable et confortable (échoue sans le filtre : « 30.0 %, a-8 -> a-10 »).
  - `TripResumeLifecycleTest` mis à jour (trajet conservé sans points : `RestorePlanning`). `VoltTripResumeGlueTest` (Robolectric, +2) : textes de l'estimation ; l'écran de préparation fermé après une mort n'efface ni l'instantané ni les choix sur disque.
- **Vérifications** : `libs/ev` : 921 tests, 0 échec ; app Robolectric (Google debug arm64) : 266 tests, 0 échec, 21 sautés ; ktlint et detekt (`libs/ev`, `app`) : verts.
- **Limites** : la décision de niveau n'est tenue que pour la carte de reprise (pas pour un itinéraire conservé, qui n'a pas de carte) ; si toutes les bornes épinglées rendent le trajet infaisable, le plan les ignore (signalé au journal, pas encore à l'écran).
- **À rejouer sur émulateur** (5 cycles chacun ; kill = `adb shell am kill fr.hexoria.volt` après Accueil, ou « Arrêter » dans les options développeur ; relance **depuis les apps récentes**, puis une fois sur deux depuis le lanceur) :
  1. Scénario 2 : guidage Royan, arrêt près d'une borne, « Démarrer la recharge », Accueil, kill ; à chaque cycle, relance depuis les récentes : la carte « Reprendre » avec « Une recharge était en cours » ; « Reprendre » ; tuer (a) tout de suite sans Accueil, (b) après Accueil pendant le calcul, (c) après Accueil une fois l'itinéraire affiché. Attendu : la carte revient 15 fois, jamais « Où allez-vous ? ».
  2. Scénario 3 : session laissée ouverte sur un trajet précédent, guidage Royan, « Arrêter et conserver », mêmes kills (a)(b)(c) ; attendu : toujours la préparation Royan avec ses arrêts, jamais de carte de recharge. Fermer la préparation, kill : « Où allez-vous ? ».
  3. Niveau : saisir 62 %, guidage, kill à 1, 10, 24, 29, 31 et 45 min ; la carte dit « utilisé » jusqu'à 29 min et « sera demandé » ensuite (ou « estimation ± N points ») ; après « Reprendre », la préparation fait exactement ce que la carte a dit (journal : niveau utilisé ou question).
  4. N3 : préparation Royan, « Remplacer » Lidl par une autre borne, kill en préparation, relance : la borne choisie est là ; Démarrer, rouler (GPX), recalcul depuis la position : la borne choisie reste ; une fois dépassée, journal « Pinned chargers … dropped ».
  5. N4 : Amiens à 30 %, « Remplacer » sur la première borne : chaque borne proposée garde le plan (pas de « Route check short », pas de « No plan ») ; si un remplacement mène malgré tout à « aucun plan », la borne d'origine revient (journal « Replacement by … not kept »).
