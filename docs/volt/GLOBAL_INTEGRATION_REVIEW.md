# Revue d'intégration de l'alpha privée VoltNav (16/12/2026)

Document pour la contre-expertise indépendante (ChatGPT) de la phase de stabilisation. Il complète `GLOBAL_REVIEW_REPORT.md` (conflits, interactions, historique CI, rapports par chantier avec SHA audités) et `releases/alpha-17dec.md` (APK, mise à jour, retour arrière, limites). Protocole d'essai unique : `ROAD_TEST_17DEC.md`.

**Une CI verte n'est pas une validation matérielle. Au moment de la fusion, rien de cette alpha n'a tourné sur un téléphone, dans Android Auto ni avec le boîtier OBD2.**

## 1. Périmètre

| PR | Chantier | Tête intégrée | Code audité | CI de la PR | GO |
|---|---|---|---|---|---|
| [#8](https://github.com/GuillaumeDavid23/volt/pull/8) | Interface 2.0 (lots 1 et 2) | `e35ea994` | `8e87e8d1` | verte | GO 8,2/10, chantier clos pour cette version |
| [#6](https://github.com/GuillaumeDavid23/volt/pull/6) | Voix VoltNav (socle, file commune) | `9036339e` | `6c990800` | verte | GO, voix expérimentale éteinte par défaut |
| [#7](https://github.com/GuillaumeDavid23/volt/pull/7) | Android Auto | `0ee0c07c` | `e686a40d` | verte | GO |
| [#9](https://github.com/GuillaumeDavid23/volt/pull/9) | OBD2 (Vgate BLE, e-208, Kona) | `f1123aef` | `3b6ed945` | verte | GO alpha, compatibilité expérimentale |
| [#10](https://github.com/GuillaumeDavid23/volt/pull/10) | Alertes de conduite | `391991a5` | `538f4cc5` | verte | GO conditionnel, conditions vérifiées en §4 |
| [#12](https://github.com/GuillaumeDavid23/volt/pull/12) | Car App Library 1.8.0-rc01, minSdk 23 | `53cb911a` | `53cb911a` | verte | GO |

**Hors alpha, non fusionnées** : [#11](https://github.com/GuillaumeDavid23/volt/pull/11) Traffic Engine (NO GO pour les fermetures de routes : couverture et fraîcheur insuffisantes pour modifier un itinéraire) et [#13](https://github.com/GuillaumeDavid23/volt/pull/13) Routing Engine 2.0 (brouillon, benchmark en cours). Expérimentales, à reprendre après les essais.

## 2. Méthode de fusion dans `main`

- Sauvegarde : `main` d'avant est `3dff4b98`, déjà marqué par le tag `v0.1.0-alpha.1` (et l'APK de cette pré-release). La création de tags et de branches est refusée depuis l'environnement cloud ; ce tag suffit pour revenir en arrière (`git reset --hard v0.1.0-alpha.1` depuis le PC de Guillaume, ou un revert du commit de fusion).
- Les PR se recouvrent (réglages, écran Véhicule, `VoltSetup`, manifeste, permissions, docs) : fusionnées une à une par GitHub, chacune aurait reconflicté avec la précédente. La branche d'intégration `claude/project-thread-cy78aw` contient déjà chaque PR fusionnée `--no-ff` dans l'ordre #8, #6, #7, #9, #10, #12, les résolutions et les corrections d'intégration en commits séparés. Elle entre dans `main` par **une PR unique**, en commit de fusion : l'historique de chaque PR reste visible, et `main` reçoit exactement l'arbre que la CI a testé. GitHub marque les PR dont la tête entre dans `main` comme fusionnées.
- Conditions vérifiées avant fusion : CI verte de la tête de chaque PR (tableau §1), CI verte du commit consolidé exact (§3), pas de dépendance hors alpha (aucun fichier de #11 ou #13 dans la branche), aucun test désactivé.

## 3. Tests sur la version consolidée

CI `volt-android` sur le commit consolidé : tests JVM `libs/ev`, ktlint et detekt (`ev` et `app`), APK `assembleGoogleDebug` arm64, vérification de la liste blanche des permissions, tests Robolectric `libs/car` et `app`. Historique complet (10 runs, 3 défauts trouvés et corrigés : deux permissions, un versionCode) : `GLOBAL_REVIEW_REPORT.md` §5. ktlint 1.8.0 et detekt 1.23.8 repassés en local sur `app`, `libs/ev`, `libs/car` après chaque fusion.

Vérification sémantique : chaque ligne ajoutée par chaque PR sous `android/` est recherchée dans la version consolidée ; les seules absences sont les remplacements voulus (`GLOBAL_REVIEW_REPORT.md` §7 bis).

## 4. Statut par chantier

Légende : **Dév.** implémenté et compilé ; **Auto** tests automatiques ; **Matériel** essayé sur téléphone, Android Auto ou voiture ; **Exp.** expérimental (éteint par défaut ou marqué comme tel).

| Chantier | Dév. | Auto | Matériel | Exp. | Par défaut |
|---|---|---|---|---|---|
| Interface 2.0 | oui | Robolectric (arbre des réglages, interactions, captures clair/sombre/paysage/tablette/police 130 %) | non | non | Active |
| Voix VoltNav | oui | JVM (file, priorités, préemption, normalisation, scénarios) | non | **oui** | Éteinte : guidage Organic Maps inchangé |
| Android Auto | oui | Robolectric (textes VE, catégorie bornes, texte d'arrivée depuis l'instantané) | lanceur AA seulement (VoltNav apparaît, 16/12) | non | Active ; batterie fournie par la voiture = diagnostic, hors calculs |
| OBD2 | oui | JVM (décodage, transport simulé, approbation, estimation) | non | **oui** | Éteint sans boîtier choisi ; SoC utilisé seulement après approbation du conducteur |
| Estimation continue du niveau | oui | JVM | non | **oui** | Seulement après un relevé fiable ; marquée ≈, jamais « mesurée » |
| Saisie manuelle du niveau | oui | JVM | non | non | Sur demande ; ✎, périmée après 30 min à l'arrêt (plus tôt en roulant), jamais annoncée par la voix |
| Alertes de conduite | oui | JVM (règles, cycle de vie, file vocale) | non | **oui** | Éteintes |
| Car App Library rc01, minSdk 23 | oui | compilation, Robolectric AA | non (DHU à faire) | non | Active |

Conditions du GO de #10, vérifiées dans le code consolidé :
- File vocale commune : `VoltDriverAnnouncer` envoie les alertes à `VoltNavVoice.announce` ; aucune alerte n'appelle `TtsPlayer.speak`.
- Lecture batterie unique : `DrivingAlertCenter.readTelemetry` lit `VoltVehicle.snapshot()`. Les autres consommateurs aussi : écran Véhicule, Android Auto, préparation d'itinéraire, planification (`GLOBAL_REVIEW_REPORT.md` §4 bis).
- Le reste (alertes redondantes, retrait après recalcul, annulation ou arrivée, notifications refusées, arrière-plan, écran verrouillé, AA, repli Android 16) est couvert par les tests de #10. Les 8 vérifications matérielles de `NOTIFICATIONS.md` §6 sont dans le protocole unique (`ROAD_TEST_17DEC.md` §4 bis).
- Écran des alertes pas encore à l'habillage 2.0 : laissé tel quel pour ne pas risquer de régression (backlog).

Sécurité de conduite :
- Le guidage d'Organic Maps n'est pas modifié tant que la voix expérimentale est éteinte.
- Une erreur dans la file vocale rend l'instruction au chemin système.
- Les alertes ne passent jamais par-dessus une manœuvre proche.
- En roulant, une saisie manuelle se périme dès qu'environ 5 % de la batterie a pu être consommé.
- L'OBD2 n'accepte que des commandes de lecture : `Elm327.isAllowed` n'autorise que les services 01, 09 et 22 et les commandes AT, et n'a pas été élargi.

## 5. Licences

- Aucune nouvelle bibliothèque dans l'APK. Seul changement de dépendance : `androidx.car.app` 1.8.0-alpha02 → 1.8.0-rc01 (Apache 2.0).
- Aucun code GPL ni NC. Les moteurs de voix tiers (Marmalade, SherpaTTS, HayaiTTS) ne sont pas embarqués : l'utilisateur les installe à part, et l'app les appelle par l'API Android `TextToSpeech`. C'est l'option E validée par Guillaume ; elle garde l'Apache 2.0 de VoltNav compatible avec une future version payante.
- Données :
  - bornes IRVE : Licence Ouverte 2.0, mention dans Réglages › Véhicule électrique ;
  - PID OBD2 : seuls les faits sont repris, avec leurs sources citées (`OBD2.md` §Licences) ;
  - OBDb (CC BY-SA 4.0) demande d'être prévenu avant une diffusion publique. À faire par Guillaume avant toute publication, sans objet pour l'alpha privée.
- Attributions OpenStreetMap et Organic Maps conservées (À propos, écran des données).

## 6. Vie privée et services externes

Aucune télémétrie, aucun compte, aucun service obligatoire. Connexions réseau ajoutées depuis v0.1.0-alpha.1 : **aucune**.

| Service | Quand | Données envoyées |
|---|---|---|
| Serveurs de cartes Organic Maps (hérité) | téléchargement de cartes à la demande | région demandée |
| transport.data.gouv.fr (IRVE) | seulement sur le bouton « Mettre à jour » de l'écran Véhicule électrique | aucune (téléchargement public) |
| F-Droid / GitHub | lien ouvert dans le navigateur quand l'utilisateur choisit d'installer un moteur de voix | aucune par l'app |

L'OBD2, la voix, les alertes et Android Auto fonctionnent hors ligne. Les journaux OBD2 et les relevés CSV restent dans le stockage de l'app ; l'export ne se fait que sur demande. L'adresse du boîtier est anonymisée dans le journal partagé.

## 7. Consommation d'énergie (revue du code, non mesurée)

- OBD2 :
  - lecture BLE à un rythme adapté à chaque valeur : 10 s pour le SoC en roulant, jusqu'à 10 min pour les plus lentes ;
  - voiture muette 60 s (3 sondes) : arrêt complet, liaison fermée, plus aucune trame jusqu'à la reprise de la navigation, du roulage ou du Bluetooth (demande de sécurité de Guillaume, #9 `3b6ed945`) ;
  - interrupteur « Utiliser l'OBD2 » dans le laboratoire ;
  - liaison mise en pause quand l'app passe en arrière-plan hors navigation ;
  - recherche BLE limitée à 12 s, dans le laboratoire seulement.
- Voix :
  - session du moteur ouverte seulement voix expérimentale allumée et navigation en cours ;
  - fermée après 10 min sans navigation ;
  - minuterie d'1 s seulement quand des annonces attendent.
- Alertes : réévaluation toutes les 10 s pendant la navigation, seulement si elles sont activées.
- Rien n'a été mesuré sur le S26 Ultra. Le protocole demande de relever la batterie du téléphone avant et après le trajet combiné.

## 8. Ce que la fusion ne prouve pas

- Comportement réel de la voix, du BLE, d'Android Auto et de l'interface sur le S26 Ultra.
- Concordance du SoC OBD2 avec le tableau de bord ; profils e-208 51 kWh et Kona 2e génération encore `ASSUMED`.
- Planification énergétique sur un vrai trajet.
- Rendu de la carte (les captures Robolectric ne montrent pas OpenGL/Vulkan).

Ces points sont dans `ROAD_TEST_17DEC.md`. `ROADMAP.md` reste à « non testé en voiture » tant que les relevés ne disent pas autre chose.

## 9. Restes connus

Backlog des contre-expertises et limites : `releases/alpha-17dec.md`. Avant toute diffusion publique, il reste à régler :
- les serveurs de cartes Organic Maps ;
- les liens d'aide Organic Maps ;
- les icônes Android ≤ 7 ;
- les textes Android Auto qui nomment encore Organic Maps ;
- la mention à OBDb ;
- une clé de signature release.
