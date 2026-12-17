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
- **Cause du plantage de 18h52 : non établie.** L'hypothèse principale est une perte du GPU Vulkan.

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

### Quelle API graphique ?
`Framework::CreateDrapeEngine` (`android/sdk/.../Framework.cpp:196`) choisit Vulkan par défaut sur Android (`ApiVersionFromString`, `drape_global.hpp:147`), sauf dans trois cas : API inférieure à 26, Vulkan interdit (`VulkanForbidden`, posé après une erreur fatale du cache de pipelines), ou GPU sur liste noire (`support_manager.cpp:99`, rien pour un S26). Sur le S26 Ultra, c'est donc **Vulkan, sauf si `?gl` a été saisi** ou si Vulkan a été interdit plus tôt. Les breadcrumbs l'enregistrent désormais (`graphics: Vulkan|OpenGLES3`).

### Hypothèses classées (aucune n'est prouvée)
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
Le texte exact du `LOG(LERROR)`, son fil et l'API graphique utilisée. Seuls le tombstone complet (s'il contient les dernières lignes de logcat) ou le prochain plantage avec le journal natif le diront.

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
6. Contrôle de l'instrumentation sans attendre un vrai plantage : saisir `?emulateNativeCrash` dans la recherche (`Framework.nativeMakeCrash`, `Framework.cpp:2060`, `CHECK(false)`). Il produit un `CRASH_NATIVE`. Après le redémarrage, la fiche doit avoir son `.native.log` (dernière ligne `E … CHECK(false) Diagnostic native crash!`) et son `.breadcrumbs.log`.
