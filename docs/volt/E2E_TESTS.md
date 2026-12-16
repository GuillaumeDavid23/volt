# Tests Android réels (émulateur)

L'Alpha 2 (bc0ad2c6) compilait, passait la CI, et s'arrêtait juste après le splash sur chaque téléphone (`checked_ptr.cpp`, appel natif avant l'initialisation du moteur). Les tests JVM et Robolectric ne lancent pas l'app : ils ne pouvaient pas voir ce crash. Ce banc démarre le vrai APK sur un Android réel (émulateur), sur le PC de Guillaume et dans la CI.

Règle : un APK qui compile mais ne démarre pas n'est pas livrable. Le job CI « Start on emulator (smoke) » fait partie des conditions de « Ready to merge » dès qu'un APK est construit.

## Environnement local (Guigui-pc, WSL2)

| Élément | Choix | État au 16/12/2026 |
| --- | --- | --- |
| SDK | `~/Android/Sdk` (cmdline-tools 24, platform-tools, build-tools 36) | présent |
| JDK | Temurin 21 dans `~/voltnav-test/tools/jdk21` (aucun JDK système) | installé par `setup.sh` |
| Émulateur | 37.3.10, KVM | KVM utilisable (groupe `kvm` + ACL posés par Guillaume) |
| AVD | `voltnav-api37` : Android 17, Google APIs, x86_64, profil Pixel 8, 4 Go, 4 cœurs | créé |
| Rendu | `-gpu swiftshader_indirect` : l'app choisit Vulkan 1.3 (SwiftShader) | vérifié dans les logs (`support_manager.cpp`) |
| Tests fonctionnels | Maestro CLI 2.14.0 (Apache 2.0, outil de test, rien dans l'APK) | installé, flows à écrire |
| Android Auto | Desktop Head Unit 2.0 (`extras;google;auto`) | paquet installé par `setup.sh`, non essayé |

Accès KVM, à faire une fois par machine (admin) : `sudo usermod -aG kvm $USER`. Pour l'avoir tout de suite sans redémarrer WSL : `sudo apt install -y acl && sudo setfacl -m u:$USER:rw /dev/kvm`.

## Scripts (`tools/volt-e2e/`)

- `env.sh` : chemins, AVD, paquet `fr.hexoria.volt.debug`. Chaque valeur se surcharge par l'environnement.
- `setup.sh` : installe sans sudo JDK, paquets SDK, AVD et Maestro (somme SHA-256 vérifiée). Relançable.
- `emulator.sh start [--window] | stop` : démarre l'AVD sans fenêtre (ou dans une fenêtre WSLg), toujours à froid (`-no-snapshot`), animations coupées.
- `smoke.sh <apk> [--from <ancien apk>]` : test de démarrage, voir ci-dessous.

Exemple, mise à jour depuis l'Alpha 1 :

```bash
tools/volt-e2e/emulator.sh start
tools/volt-e2e/smoke.sh VoltNav-…-c7cd36c1.apk --from VoltNav-…-ad48bc9f.apk
```

Sorties dans `$VOLT_OUT` (par défaut `~/voltnav-test/runs/<date>`) : `summary.txt` (PASS/WARN/FAIL par étape), captures de chaque étape, `logcat.txt` (tous les buffers), `crash.txt`, traces ANR, `renderer.txt`, `package.txt`. Code de sortie 0 seulement si tout passe.

## Test de démarrage (`smoke.sh`)

1. Désinstalle l'app, puis installation neuve, ou installation de l'ancien APK, démarrage, et mise à jour en place.
2. Après chaque démarrage : attend l'écran carte (`MwmActivity` au premier plan, 90 s maximum), puis vérifie chaque seconde pendant 20 s que le processus vit toujours, sans redémarrer.
3. Enchaîne démarrage à froid (`force-stop`), démarrage à chaud (retour accueil puis relance), paysage, portrait, et reprise après 30 s en arrière-plan.
4. Échoue sur : processus mort, écran carte jamais atteint, crash Java ou natif (buffer `crash`), ANR.

Les permissions sont accordées à l'installation (`-g`) : sinon la demande de localisation reste au-dessus de la carte.

### ANR et traduction ARM

L'APK livré ne contient que `arm64-v8a`. L'image Android 17 x86_64 l'exécute par traduction binaire (`libndk_translation`), plusieurs fois plus lente. Le splash initialise le moteur natif sur le thread principal (`SplashActivity.init` → `nativeInitFramework`, code Organic Maps d'origine) : environ 6 s sous traduction, au-delà des 5 s qui déclenchent un ANR. L'Alpha 1 donne le même ANR.

`smoke.sh` détecte la traduction (ABI de l'appareil absent de l'APK). Dans ce cas un ANR devient un avertissement `WARN`, avec sa trace copiée de `/data/anr`. Sur un ABI natif (téléphone, ou APK x86_64), un ANR fait échouer le test. Un crash échoue dans tous les cas.

Ce temps d'initialisation sur le thread principal reste à mesurer sur le S26 Ultra (`adb shell am start -W`, log `Framework initialized`).

## Résultats du 16/12/2026 (émulateur local)

| APK | Scénario | Résultat |
| --- | --- | --- |
| bc0ad2c6 (Alpha 2) | installation neuve | FAIL : SIGABRT `checked_ptr.cpp:7` 2 s après le lancement, comme sur le téléphone |
| bc0ad2c6 | mise à jour depuis Alpha 1 (ad48bc9f) | Alpha 1 PASS, puis Alpha 2 FAIL au premier démarrage, même crash |
| c7cd36c1 (PR #39) | installation neuve | PASS (WARN ANR traduction au premier démarrage et au démarrage à froid) |
| c7cd36c1 | mise à jour depuis Alpha 1 | PASS sur toutes les étapes (WARN ANR traduction) |
| 9fdc262b (PR #30, release/alpha-1) | installation neuve, mise à jour depuis Alpha 1 | PASS, buffer `crash` vide, `speed_cam_mode : 2` (Never) enregistré après le démarrage du moteur |

## Compatibilité ARM64 / x86-64

| Bibliothèque native | ABI disponibles |
| --- | --- |
| `liborganicmaps.so` (moteur, compilé par nous) | les 4 ABI ; `-Parm64`, `-Px86_64`… choisissent |
| ONNX Runtime (VoltNav Natural) | 4 ABI dans l'AAR, filtrées sur celles du moteur (`android/app/build.gradle`) |

Rien n'empêche un APK x86_64 (`./gradlew -Px86_64 assembleGoogleDebug`). Choix actuel : tester l'APK arm64 livré, sous traduction, parce que c'est le fichier qui part sur le téléphone. Un APK x86_64 dédié aux tests irait plus vite et rendrait les ANR significatifs, au prix d'un second build natif en CI. À décider quand la suite complète existera.

## CI GitHub Actions

Job « Start on emulator (smoke) » dans `.github/workflows/volt-android.yaml` :

- tourne après chaque job APK (PR prête pour revue, PR brouillon avec fichiers natifs, push `main`, `integration/**`, `release/**`, lancement manuel), jamais sur les pushes de brouillon sans APK ;
- runner `ubuntu-latest` standard (gratuit, dépôt public), KVM activé par règle udev, mêmes scripts qu'en local, image Android 17 x86_64 téléchargée à chaque run ;
- garde captures, logcat, rapport et log de l'émulateur en artefact `VoltNav-smoke-<sha>` (14 jours), succès comme échec ;
- requis par « Ready to merge » quand un APK est demandé.

Android Emulator Runner (ReactiveCircus, Apache 2.0) a été étudié. Les scripts maison font le même travail en quelques lignes et restent identiques en local et en CI : pas de dépendance ajoutée.

Suite E2E complète (Maestro) : à réserver aux intégrations importantes, aux candidats à la livraison et aux lancements manuels, dans un workflow séparé. Pas encore écrite.

## Suite E2E : état

| Scénario | État |
| --- | --- |
| Installation neuve, mise à jour depuis Alpha 1 | fait (`smoke.sh`) |
| Démarrage à froid et à chaud, reste ouverte après le splash | fait |
| Rotation, arrière-plan et reprise | fait |
| Crash natif, crash Java, ANR | fait |
| Rendu OpenGL/Vulkan | Vulkan SwiftShader vérifié dans les logs ; essai forcé OpenGL (`?gl`) à faire |
| Menus, recherche, import de packs Places, itinéraire | à faire (Maestro) |
| Fonctions expérimentales, voix, OBD2 simulé | à faire |
| Android Auto (DHU) | à faire |
