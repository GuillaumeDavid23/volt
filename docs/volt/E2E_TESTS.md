# Tests Android réels (émulateur)

L'Alpha 2 (bc0ad2c6) compilait, passait la CI, et s'arrêtait juste après le splash sur chaque téléphone (`checked_ptr.cpp`, appel natif avant l'initialisation du moteur). Les tests JVM et Robolectric ne lancent pas l'app : ils ne pouvaient pas voir ce crash. Ce banc démarre le vrai APK sur un Android réel (émulateur), sur le PC de Guillaume et dans la CI.

Règle : un APK qui compile mais ne démarre pas n'est pas livrable. Le job CI « Start on emulator (smoke) » fait partie des conditions de « Ready to merge » dès qu'un APK est construit.

## Trois niveaux de validation

| Niveau | Script | Contenu | Durée mesurée (PC, APK x86_64) | Quand |
| --- | --- | --- | --- | --- |
| 1. Smoke | `smoke.sh <apk>` | installation (neuve ou mise à jour `--from`, données du conducteur gardées : voir `RELEASES.md` §4), premier démarrage, démarrage à froid, carte affichée et dessinée, processus vivant 10 s, aucun crash | 43 s | chaque APK construit par la CI ; avant tout essai sur téléphone |
| 2. E2E fonctionnels | `e2e.sh <apk>` | niveau 1 + cycle de vie (`--lifecycle` : démarrage à chaud, rotation, arrière-plan, reprise) + flows Maestro (`flows/`) | environ 5 min avec `VOLT_BG_S=5` (cycle de vie environ 90 s, 7 flows 3 min 45 s dont 1 min pour la voix) | intégrations importantes, candidats à la livraison, lancement manuel |
| 3. Audit complet | `audit.sh <apk>` | niveau 2 + 5 démarrages à froid chronométrés, mémoire et images UI pendant des déplacements de carte, captures en mode sombre | non chronométré | avant une alpha ou une version publique |

Le niveau 3 rassemble la matière (captures, mesures) ; la revue visuelle et ergonomique reste faite par une personne ou par Claude à partir de `$VOLT_OUT`.

## Deux APK, deux rôles

- **APK arm64 livré** (artefact CI `VoltNav-google-debug-arm64-<sha>`) : toujours validé, au moins au niveau 1, parce que c'est lui qui part sur le téléphone. Sur l'émulateur x86_64, il tourne par traduction binaire (`libndk_translation`).
- **APK x86_64 de test** (`./gradlew -Px86_64 assembleGoogleDebug`, 3 min 50 s en local avec le cache de build) : pour itérer vite sur les niveaux 2 et 3. Il ne remplace jamais la validation de l'APK arm64.

Mesures du 16/12/2026 sur le PC, même émulateur, carte dessinée après le lancement :

| | APK x86_64 | APK arm64 (traduction) |
| --- | --- | --- |
| Premier démarrage | 6,4 s | 10,0 s |
| Démarrage à froid | 4,1 s | 10,0 s |
| `am start` TotalTime, démarrage à froid (audit, 5 essais) | 0,79 à 0,85 s | 1,9 à 2,2 s |
| ANR au splash | aucun | à chaque démarrage à froid |

L'ANR de l'APK arm64 vient de la traduction : le splash initialise le moteur natif sur le thread principal (`SplashActivity.init` → `nativeInitFramework`, code Organic Maps d'origine), environ 6 s sous traduction, au-delà des 5 s qui déclenchent un ANR. L'Alpha 1 donne le même. `smoke.sh` détecte la traduction (ABI de l'appareil absent de l'APK) : un ANR y devient un avertissement `WARN` avec sa trace ; sur un ABI natif (APK x86_64, téléphone) un ANR fait échouer le test. Ce temps reste à mesurer sur le S26 Ultra.

## Environnement local (Guigui-pc, WSL2)

| Élément | Choix | État au 16/12/2026 |
| --- | --- | --- |
| SDK | `~/Android/Sdk` (cmdline-tools 24, platform-tools, build-tools 36) | présent |
| JDK | Temurin 21 dans `~/voltnav-test/tools/jdk21` (aucun JDK système) | installé par `setup.sh` |
| Émulateur | 37.3.10, KVM | KVM utilisable |
| AVD | `voltnav-api37` : Android 17, Google APIs, x86_64, profil Pixel 8, 4 Go, 4 cœurs | créé |
| GPU | RTX 3060 via Mesa D3D12 (OpenGL ES 3.1), ou SwiftShader (Vulkan 1.3) | les deux vérifiés dans les logs de l'app |
| Tests fonctionnels | Maestro CLI 2.14.0 (Apache 2.0, outil de test, rien dans l'APK) | 4 flows : menus, recherche, pack Places, itinéraire |
| Carte de test | `France_Picardy_Somme` (42 Mo, données 261110), cache `~/voltnav-test/maps/<version>/` | poussée par `e2e.sh` |
| Pack Places | `places-FR-80.sqlite.gz` (bibliothèque du projet), cache `~/voltnav-test/places/` | poussé dans Download par `e2e.sh` |
| Android Auto | Desktop Head Unit 2.0 (`extras;google;auto`) | paquet installé, non essayé |

KVM, une fois par machine (admin) : `sudo usermod -aG kvm $USER`. `emulator.sh` passe par `sg kvm` tant que la session ouverte avant cet ajout n'a pas le groupe : pas besoin de redémarrer WSL. L'ACL posée avec `setfacl` disparaît dès que `/dev/kvm` est recréé (constaté le 16/12).

### GPU

- `VOLT_GPU=host` (défaut sur le PC) : OpenGL ES sur la RTX 3060 (`GALLIUM_DRIVER=d3d12`, bibliothèques `/usr/lib/wsl/lib`), Vulkan invité coupé (`-feature -Vulkan`). Sans cela, l'émulateur prend llvmpipe (rendu CPU) : Ubuntu 24.04 ne fournit pas de pilote Vulkan sur D3D12 (dozen).
- `VOLT_GPU=swiftshader` (défaut en CI) : rendu CPU, l'app choisit Vulkan. Garde la couverture du rendu Vulkan.
- Le GPU change peu la durée des tests : étape « démarrage à froid » de 15,2 s (SwiftShader) contre 15,3 s (RTX) avec l'APK x86_64, le démarrage étant limité par le CPU. Il compte pour la fluidité de la carte.

### Émulateur et snapshots

`emulator.sh start` laisse l'émulateur tourner entre les tests (il ne redémarre pas s'il tourne déjà). Au premier démarrage, il démarre à froid (21 s) et enregistre un snapshot `clean-<gpu>` : démarré, animations coupées, rien d'installé. Les démarrages suivants chargent ce snapshot en 9 s et ne l'écrasent jamais, sauf si l'émulateur n'arrive plus à le charger : le script le dit, démarre à froid et en enregistre un nouveau. `--cold` l'ignore (CI). Chaque test désinstalle l'app avant de commencer.

Après le démarrage, `emulator.sh` attend que l'appareil soit au repos (deux relevés de suite avec au moins la moitié du processeur libre, 120 s au plus, puis un avertissement). Sans cela, l'app s'ouvre pendant qu'Android lance encore ses propres services, et le système la déclare « ne répond pas » (CI, 27/12). Cette attente ne dit rien du premier lancement sur un vrai téléphone, qui reste à mesurer.

## Scripts (`tools/volt-e2e/`)

- `env.sh` : chemins, AVD, paquet `fr.hexoria.volt.debug`. Chaque valeur se surcharge par l'environnement.
- `setup.sh` : installe sans sudo JDK, paquets SDK, AVD et Maestro (somme SHA-256 vérifiée). Relançable.
- `emulator.sh start [--window] [--cold] | idle | stop | status`.
- `dhu.sh start | cmd "<commande>" | stop` : Android Auto Desktop Head Unit, voir plus bas.
- `gps.sh start <lat> <lon> | set <lat> <lon> | stop | silence` : position simulée par `adb emu geo fix`, envoyée chaque seconde. Après `stop`, l'émulateur répète la dernière position ; `silence` n'en donne plus aucune, comme un tunnel. Le `setLocation` de Maestro recrée ses fournisseurs fictifs, l'app voit alors la localisation coupée et refuse de naviguer (« Current location is unknown ») : `gps.sh` retire à Maestro le droit `mock_location`.
- `routing.sh` : mesure du calcul d'itinéraire et recalcul après déviation, voir plus bas.
- `instrumented.sh <APK de test>` : tests instrumentés de l'app (`android/app/src/androidTest`), réussite seulement sur une ligne `OK (`.
- `smoke.sh`, `e2e.sh`, `audit.sh` : les trois niveaux. `flows/*.yaml` : flows Maestro (émulateur en anglais, identifiants de vues de préférence).

```bash
tools/volt-e2e/emulator.sh start
tools/volt-e2e/smoke.sh VoltNav-…-arm64-<sha>.apk --from VoltNav-…-ad48bc9f.apk   # APK livré, mise à jour
tools/volt-e2e/e2e.sh VoltNav-google-debug-x86_64-<sha>.apk                         # itération rapide
```

Données des flows : `e2e.sh` télécharge une fois la carte de la Somme depuis le CDN Organic Maps (gratuit), la garde en cache et la copie dans le stockage de l'app (`VOLT_MAPS` pour d'autres régions). Il copie le pack Places FR-80 dans `Download` ; sans pack, le flow Places est sauté avec un `WARN`. Le flow voix télécharge VoltNav Natural (120 Mo, release du projet) à chaque installation neuve : `VOLT_SKIP_VOICE=1` le saute. Note : avec la carte de la Somme, un commerce présent dans OpenStreetMap (« Garage Gamain ») sort de la carte et masque celui du pack ; le flow vise donc un lieu connu de SIRENE seul.

Sorties dans `$VOLT_OUT` (défaut `~/voltnav-test/runs/<date>`) : `summary.txt` (PASS/WARN/FAIL), `timings.tsv` (durée de chaque étape), `start-times.txt` (temps jusqu'à la carte dessinée), captures, `logcat.txt`, `crash.txt`, traces ANR, `renderer.txt`, rapports Maestro. Code de sortie 0 seulement si tout passe.

Délais : chaque appel `adb` a une limite (120 s, 300 s pour l'installation), chaque attente est conditionnelle avec un maximum (carte : 90 s, rotation : 10 s), et tout `smoke.sh` s'arrête au bout de 600 s (`VOLT_MAX_S`). Seules durées fixes voulues : les 10 s pendant lesquelles l'app doit rester vivante (`VOLT_STAY_S`) et le temps passé en arrière-plan (`VOLT_BG_S`, 30 s).

Détection : processus mort ou redémarré, carte jamais au premier plan, moteur de rendu jamais initialisé (`support_manager.cpp … Init(): Renderer` du processus courant), crash Java ou natif (buffer `crash`), ANR.

## Android Auto (DHU)

Les trois niveaux d'essai, dont la voiture simulée sans téléphone et le téléphone en Wi-Fi : [CAR_TESTS.md](CAR_TESTS.md).

Le DHU (`extras;google;auto`, 2.0) parle à l'app Android Auto du téléphone, pas à VoltNav directement. Or l'image Google APIs ne contient qu'un Android Auto « stub » sans serveur de tête d'unité. Il faut donc une AVD avec Play Store (`voltnav-api37-play`, image `android-37.0;google_apis_playstore;x86_64`) et une préparation manuelle, une seule fois :

1. `VOLT_AVD=voltnav-api37-play tools/volt-e2e/emulator.sh start --window` ;
2. se connecter à un compte Google dans l'émulateur, mettre à jour Android Auto depuis le Play Store ;
3. dans Android Auto, toucher dix fois la version pour les paramètres développeur, puis « Start head unit server » ;
4. installer VoltNav, puis `tools/volt-e2e/dhu.sh start`.

`dhu.sh cmd "screenshot fichier.png"` et les autres commandes de la console du DHU (`tap x y`, `day`, `night`) servent ensuite à piloter et capturer. Le DHU demande libc++, que `setup.sh` extrait des paquets Ubuntu sans sudo. Pas de DHU en CI : il faut un compte Google, et les tests JVM du Car App Library (`libs/car`, `app-testing`) couvrent déjà les écrans sans lui.

## Résultats du 16/12/2026 (émulateur local, APK de la CI)

| APK | Scénario | Résultat |
| --- | --- | --- |
| bc0ad2c6 (Alpha 2) | installation neuve | FAIL : SIGABRT `checked_ptr.cpp:7` 2 s après le lancement, comme sur le téléphone |
| bc0ad2c6 | mise à jour depuis Alpha 1 (ad48bc9f) | Alpha 1 PASS, puis Alpha 2 FAIL au premier démarrage, même crash |
| c7cd36c1 (PR #39) | installation neuve | PASS (WARN ANR traduction) |
| c7cd36c1 | mise à jour depuis Alpha 1 | PASS sur toutes les étapes (WARN ANR traduction) |
| 9fdc262b (PR #30, release/alpha-1) | installation neuve, mise à jour depuis Alpha 1 | PASS, buffer `crash` vide, `speed_cam_mode : 2` (Never) enregistré après le démarrage du moteur |
| x86_64 local (integration/alpha-2 + PR #39) | audit complet | PASS, aucun ANR, 2 flows Maestro verts en clair et en sombre |
| x86_64 local (integration/alpha-2 8fbce668) | flow voix | FAIL : « The voice did not start (ExceptionInInitializerError) ». `NaturalText` utilise le drapeau regex `(?U)`, accepté par la JVM des tests unitaires mais refusé par l'ICU d'Android : VoltNav Natural ne démarre sur aucun appareil |
| x86_64 local (même base + correctif 707b321f, branche `claude/natural-regex-android`) | E2E complet | PASS, 7 flows sur 7, aperçu Natural : premier bloc audio en 154 ms, 4,0 s de parole |

## Compatibilité ARM64 / x86-64

| Bibliothèque native | ABI disponibles |
| --- | --- |
| `liborganicmaps.so` (moteur, compilé par nous) | les 4 ABI ; `-Parm64`, `-Px86_64`… choisissent |
| ONNX Runtime (VoltNav Natural) | 4 ABI dans l'AAR, filtrées sur celles du moteur (`android/app/build.gradle`) |

L'APK x86_64 se construit et démarre sans modification. L'APK de debug x86_64 pèse 409 Mo (bibliothèques non strippées) contre 197 Mo pour l'arm64 : sans conséquence pour un APK de test local.

## Scénarios Somme hors ligne (`e2e.sh`)

Après le niveau 1, `e2e.sh` place la position à Amiens (`gps.sh`), active le mode avion et lance tous les flows sauf la voix, qui télécharge son modèle. Chaque flow repasse par `flows/sub/locate.yaml`, qui attend une position connue (une distance affichée dans les résultats). Les flows électriques ajoutent une voiture si le garage est vide (`flows/sub/vehicle.yaml`).

L'app est lancée comme depuis son icône (`MAIN`/`LAUNCHER`). Sans cette action, une installation neuve sautait le premier lancement : jusqu'au 25/12/2026 le niveau 1 ne le voyait donc jamais. Il échoue maintenant si le premier lancement n'apparaît pas.

- `flows/search-somme.yaml` : adresse (« 16 rue Pasteur Le Crotoy »), rue d'Abbeville, village (Saint-Riquier), supermarché à Amiens, boulangerie, borne de recharge avec sa fiche IRVE et « Real-time availability unknown ».
- `flows/ev-plan.yaml` : batterie saisie à 12 %, itinéraire vers Abbeville, arrêt de recharge annoncé sur le trajet.
- `flows/route.yaml`, `flows/places.yaml`, `flows/experimental.yaml`, `flows/menu.yaml`, `flows/obd-sim.yaml` : voir le tableau plus bas.

### Mesure du calcul d'itinéraire (`routing.sh`)

Six itinéraires ouverts par lien `om://route`, trois fois chacun : urbains (Amiens gare → CHU, Abbeville gare → hôpital), ruraux et départementales (Abbeville → Crécy-en-Ponthieu, Crécy-en-Ponthieu → Amiens), autoroutes (Amiens → Abbeville par l'A16, Amiens → Péronne par l'A29). `route_log.py` lit dans le journal du moteur la durée et la longueur du calcul de ces deux points, et d'aucun autre, écrit `routing-bench.tsv` et compare la médiane (premier passage exclu) à `routing-baseline.tsv`. Au-delà de 1,5 fois la référence, il signale un `WARN` sans faire échouer la suite : l'émulateur partage la machine et ses temps varient. `--runs N`, `VOLT_SKIP_BENCH=1`.

Référence du 16/12/2026 (émulateur x86-64 de Guigui-pc, APK de debug) : de 0,8 s (4 km en ville) à 3 s (60 km par l'A29). Ce sont des temps d'émulateur, pas de téléphone ; ils servent à comparer deux versions du moteur sur la même machine.

### Recalcul après déviation

`routing.sh` démarre ensuite le guidage Amiens → Abbeville (`flows/nav-start.yaml`), puis fait avancer la position vers le sud-est, à l'opposé de la route, une position par seconde pendant 40 s. Le moteur recalcule après plus de 10 positions qui s'éloignent (`kOnRouteMissedCount`). Le test réussit quand le journal montre un nouveau calcul parti de la zone de déviation et que le guidage est toujours affiché (`flows/nav-check.yaml`). `VOLT_SKIP_REROUTE=1` le saute.

Résultat du 16/12/2026 : 8 flows hors ligne, mesure et recalcul passés, puis le flow voix en ligne (`e2e.sh`, APK x86-64 707b321f).

### Trajet complet sur un téléphone neuf (`trip.sh`)

`trip.sh <apk> [none|thermal|electric]` joue ce que vit une personne qui découvre l'app, sans boîtier OBD2 : accueil, véhicule ou « Plus tard », autorisations demandées par Android, premières cartes téléchargées depuis le serveur VoltNav, destination dans une carte absente, proposée et téléchargée en route, choix d'un itinéraire, départ, sortie d'autoroute avec la vue 3D, coupure puis retour du réseau, app quittée puis tuée et trajet repris, sortie manquée, nouvel itinéraire, arrivée. Trajet par défaut : Amiens → Le Havre (`VOLT_FROM`, `VOLT_DEST`).

- L'APK est une version debug compilée avec `-Pvolt.fastEngine -Pvolt.mapsBaseUrl=https://volt.hexoria.fr/` (moteur optimisé : sans cette option, un APK debug calcule plusieurs fois plus lentement et se ferme sur une erreur journalisée) ; l'app est en français.
- `drive.py` avance sur l'itinéraire affiché par l'app elle-même (`VoltScenarioReceiver`, version debug seulement) : 600 m par seconde sur route, vitesse réelle à l'approche d'une sortie et de l'arrivée. À chaque position, il compare la distance restante annoncée à la vraie.
- `$VOLT_OUT` : `summary.txt`, `drive.tsv` (ce que dit le guidage), `memory.tsv`, captures, `logcat.txt`. Un plantage ou une app qui ne répond plus fait échouer l'essai.
- CI : tâches « Whole trip », après chaque fusion dans la candidate ou avec l'étiquette `trip`. L'APK est réutilisée tant que ses sources ne changent pas.
- Ce n'est ni un essai sur téléphone ni un essai en voiture : le GPS est simulé et parfait, et le son n'est pas écouté.

### Interruptions du guidage (`interruptions.sh`)

Pendant un guidage Amiens → Abbeville : tracé affiché et voiture suivie (`guidance_look.py`, lu sur l'écran car Maestro ne les voit pas), GPS coupé (`gps.sh silence` : l'app doit dire « Position lost ») puis rendu, réseau coupé puis rendu, app mise en arrière-plan, puis processus tué net. Au redémarrage, l'app doit proposer de reprendre le trajet, et le guidage doit repartir. Écrit le 25/12/2026.

### Une partie, ou un scénario

- `campaign.sh` : toute la campagne sur l'émulateur du PC, APK construite et émulateur gardés d'une fois à l'autre. `campaign.sh route.yaml` : un seul scénario sur l'app déjà installée.
- `e2e.sh APK --part flows-1/2|flows-2/2|routing|scenarios-1/2|scenarios-2/2|interruptions|voice` : une part, comme dans la CI. `--keep` garde l'app et ses données.

## CI GitHub Actions

Trajets complets (niveau 2) : job « Trips on emulator », après chaque fusion dans la candidate 6.1, à la main (`e2e`) ou sur une PR qui porte l'étiquette `e2e`.

Job « Start on emulator (smoke) » dans `.github/workflows/volt-android.yaml` :

- tourne après chaque job APK (PR prête pour revue, PR brouillon avec fichiers natifs, push `main`, `integration/**`, `release/**`, lancement manuel), jamais sur les pushes de brouillon sans APK ;
- teste l'APK arm64 livré, au niveau 1 avec le cycle de vie (rotation, arrière-plan, reprise), sur un runner `ubuntu-latest` standard (gratuit, dépôt public), KVM activé par règle udev, mêmes scripts qu'en local, SwiftShader (Vulkan), démarrage à froid ;
- garde captures, logcat, rapport et log de l'émulateur en artefact `VoltNav-smoke-<sha>` (14 jours), succès comme échec ;
- lance aussi les tests instrumentés de l'app (`instrumented.sh`) avec l'APK de test arm64 construit dans le même job APK. Ils couvrent ce que la JVM ne voit pas, comme la regex refusée par l'ICU d'Android dans VoltNav Natural (`NaturalTextOnAndroidTest`) ;
- requis par « Ready to merge » quand un APK est demandé.

Android Emulator Runner (ReactiveCircus, Apache 2.0) a été étudié. Les scripts maison font le même travail en quelques lignes et restent identiques en local et en CI : pas de dépendance ajoutée.

Niveaux 2 et 3 : pas à chaque commit. À lancer sur le PC pour les candidats à la livraison ; un workflow manuel dédié viendra quand la suite Maestro couvrira les fonctions principales.

## Suite E2E : état

| Scénario | État |
| --- | --- |
| Installation neuve, mise à jour depuis Alpha 1 | fait (niveau 1) |
| Démarrage à froid et à chaud, reste ouverte après le splash | fait (niveaux 1 et 2) |
| Rotation, arrière-plan et reprise | fait (niveau 2) |
| Crash natif, crash Java, ANR | fait |
| Rendu OpenGL / Vulkan | OpenGL ES (RTX) et Vulkan (SwiftShader) vérifiés dans les logs de l'app |
| Navigation dans les menus | fait (`flows/menu.yaml`) |
| Recherche de destinations | fait : ville sur la carte monde (`flows/search.yaml`), adresses, commerces et bornes de la Somme hors ligne (`flows/search-somme.yaml`) |
| Import des packs Places | fait (`flows/places.yaml`) : import par le sélecteur de fichiers Android, puis « Dagosto Schengen » (Amiens, SIRENE seul) absent avant l'import et trouvé après |
| Calcul d'itinéraire | fait (`flows/route.yaml`, `routing.sh`) : six trajets urbains, ruraux et autoroutiers, temps mesurés |
| Itinéraire électrique | fait (`flows/ev-plan.yaml`) : arrêt de recharge planifié à 12 % de batterie |
| Recalcul après déviation | fait (`routing.sh`) |
| Hors ligne | fait : tous les flows sauf la voix tournent en mode avion |
| OBD2 simulé | fait (`flows/obd-sim.yaml`) : simulation activée, SoC, source « Simulation » et origine « SIMULATED » affichées, puis retour à « None » |
| Téléchargement et utilisation de la voix | fait (`flows/voice.yaml`) : téléchargement de VoltNav Natural, choix pour la navigation, aperçu synthétisé dans le laboratoire, retour à la voix système. Le son lui-même n'est pas écouté |
| Fonctions expérimentales | moteur d'itinéraire expérimental (`flows/experimental.yaml`) : activé, itinéraire Amiens → Abbeville calculé, désactivé. Alertes, info trafic et gabarit du véhicule : à faire |
| Android Auto (DHU) | outillé (`dhu.sh`, AVD `voltnav-api37-play`), pas encore exécuté : il faut une fois le vrai Android Auto dans l'émulateur |
| Fluidité de la carte | à faire : `gfxinfo` ne voit que l'interface, la carte est dessinée dans une SurfaceView |
