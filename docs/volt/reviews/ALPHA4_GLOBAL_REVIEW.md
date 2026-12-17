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
`charge_tariffs.tsv.gz` absent de l'APK (prix de recharge par défaut).

## 5. Validé et non validé

| Fonction | Tests auto | Émulateur | Téléphone | Voiture / AA |
|---|---|---|---|---|
| Décodage OBD2 e-208 (SoC, U, I, énergie, SOH, température) | oui, réponses réelles | simulé | export réel garé | **non validé en roulant** |
| Contrôle d'énergie sur 3 niveaux | oui | non | non | **à faire** |
| Signe du courant et énergie mesurée | oui (synthétique) | non | non | **à faire** (trajet de 20 min et plus, puis une recharge) |
| Moteur energy-2.0 | oui (synthétique) | non | non | **à faire** |
| Planificateur (Amiens, Royan, Remplacer) | oui | candidate 2 : Amiens 50 % et Remplacer OK ; A5 et Royan KO | non | non |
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

## 6 bis. Anomalies du rejeu de la candidate 2 (en cours de correction)
1. A5 : à 30 %, l'itinéraire affiché (1 h 06 avec recharge) n'est pas le plus rapide (1 h 02 sans recharge) et toucher la carte ne change rien.
2. Royan 96 % : 10 h 14 et 5 recharges contre 9 h 01 et 4 avec la candidate 1. Cause à établir (energy-2.0 plus prudent par temps froid, ou défaut).
3. Reprise après arrêt forcé : tout le trajet est recalculé (10 h 57 au lieu de 10 h 17) et la borne remplacée est oubliée.
4. Écran Véhicule : « ±14979497 points » après une navigation interrompue ; niveau perdu au changement de véhicule dans ce cas.
5. `charge_tariffs.tsv.gz` introuvable : l'APK ne contient que le `.tsv` (déjà le cas en candidate 1) ; les prix de recharge retombent sur les valeurs par défaut.

## 7. Essais physiques demandés
1. Assistant de connexion, puis reconnexion automatique au lancement suivant.
2. Trois niveaux de batterie espacés de 20 points ou plus, en notant les valeurs du tableau de bord (laboratoire OBD2), puis export.
3. Un trajet guidé de 20 min ou plus avec l'OBD2, puis une recharge contact mis (signe du courant), avec l'export du laboratoire énergétique.
4. Refaire Boufflers → Hesdin : distance au compteur, chauffage, export.
5. Android Auto de nuit : les tuiles Domicile/Travail, puis l'export des diagnostics après installation (pour récupérer la trace de 18h52 si Android l'a gardée).
6. Couper le Bluetooth en roulant : on doit voir une perte « anormale » et le temps de reconnexion.
