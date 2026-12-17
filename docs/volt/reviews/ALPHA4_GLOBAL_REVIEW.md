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

## 8. Interface et Android Auto (finalisation)

Demande P1 du testeur : simplicité, aucun chevauchement en portrait et en paysage, même temps (recharges comprises), même prochaine recharge et même batterie à l'arrivée sur le téléphone, la notification et Android Auto. Rien de ce qui suit n'est vérifié sur émulateur, téléphone ou voiture : les tests sont automatiques (JVM et Robolectric). **Android Auto : non validé en voiture.**

### 8.1 Barre d'état en paysage (V3)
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

### 8.2 « Tout mettre à jour (38 Mo) » juste après un téléchargement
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

### 8.3 Cohérence téléphone, notification et Android Auto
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

### 8.4 Retour en navigation et destination conservée
- Vérifié dans le code, sans changement :
  - `MwmActivity.handleBackPress` ferme d'abord les panneaux, puis `VoltNavBack.onBack` propose Continuer, Arrêter et garder l'itinéraire, ou Arrêter. Un appui hors du dialogue ou un nouveau Retour vaut « Continuer ».
  - « Arrêter et garder » revient à la préparation avec les arrêts (`resetToPlanningStateIfNavigating`). La campagne 1 l'a vérifié sur émulateur.
- **Écart connu, non corrigé (choix produit)** : pendant la **préparation**, Retour ferme l'itinéraire sans confirmation (comportement d'Organic Maps).

### 8.5 Tests de cette finalisation
- `libs/ev` : 812 tests, 0 échec.
- `libs/car` : 38 tests, 0 échec.
- App Robolectric (Google debug arm64) : 252 tests, 0 échec, 21 sautés (captures sans `VOLT_SCREENSHOTS_DIR`).
- ktlint et detekt (`libs/ev`, `app`) : verts.
- Captures `VoltScreenshots` paysage et français regardées : aucun chevauchement dans les vues isolées. Le harnais ne simule pas les barres système, d'où la capture dédiée de `VoltInsetsTest`.
