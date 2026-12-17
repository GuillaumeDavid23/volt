# Compiler Volt

Environnement utilisé : WSL2 Ubuntu 24.04, 16 cœurs, 11 Go de RAM, sans droits root. Tout s'installe dans le dossier utilisateur.

## Outils

| Outil | Version | Emplacement |
|---|---|---|
| JDK | Temurin 21 | `~/.local/opt/jdk-21*` |
| SDK Android (cmdline-tools) | dernière | `~/Android/Sdk` |
| NDK | 29.0.14206865 (`android/gradle.properties`) | `~/Android/Sdk/ndk/` |
| CMake | 3.31.6 | `~/Android/Sdk/cmake/` |
| Python | 3.11+ | système |

`~/.local/bin/volt-env.sh` exporte `JAVA_HOME`, `ANDROID_HOME` et le `PATH`.

```bash
sdkmanager "ndk;29.0.14206865" "cmake;3.31.6" "platform-tools"
```

## Sources

```bash
git clone git@github.com:GuillaumeDavid23/volt.git && cd volt
git remote add upstream https://github.com/organicmaps/organicmaps.git
git submodule update --init --recursive
```

Un `--depth 1` sur les sous-modules a échoué en local (commit épinglé de BLAKE3 introuvable). Sans `--depth`, tout passe. Si un sous-module reste vide après un clone interrompu : `git -C <chemin> stash` restaure ses fichiers.

## Compiler et tester

```bash
source ~/.local/bin/volt-env.sh && cd android
./gradlew assembleGoogleDebug -Parm64 -Pnjobs=8
./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck
./gradlew :libs:car:testDebugUnitTest app:testGoogleDebugUnitTest
```

APK : `android/app/build/outputs/apk/google/debug/`, id `fr.hexoria.volt.debug`, environ 190 Mo (carte du monde basse résolution incluse dans la saveur `google`).

Installer sur le S26 Ultra branché (adb depuis Windows si WSL n'a pas l'USB) :

```bash
adb install -r android/app/build/outputs/apk/google/debug/*.apk
```

## Symboliser un plantage natif (tombstone)

Le partage « Paramètres › Confidentialité › Diagnostic › Partager les rapports de plantage » donne un zip `voltnav-diagnostics-<date>.zip` : `SUMMARY.txt` (vrais plantages séparés des arrêts système normaux), les fiches `exit-*.txt`, les tombstones `exit-*-CRASH_NATIVE.tombstone.pb` (protobuf Android 12+, gardé jusqu'à 2 Mo ; la fiche dit `complete` ou `TRUNCATED`), le journal natif `*.native.log` / `native-last.log` et les traces `*.breadcrumbs.log` / `breadcrumbs.log`. Lire d'abord `*.native.log` : sa dernière ligne `E (...)` est l'erreur qui a déclenché l'abandon en Debug (voir `reviews/ALPHA4_GLOBAL_REVIEW.md` §8).

Attention : la ligne `recorded by:` d'une fiche est la version qui l'a écrite au démarrage suivant, pas forcément celle qui a planté (Android garde l'historique d'une mise à jour à l'autre). La version plantée est donnée par le `build-id` du tombstone, ou par l'en-tête `app:` des breadcrumbs attachés.

Symboles : chaque build CI de l'APK publie l'artefact `VoltNav-native-symbols-arm64-<versionCode>-<sha>` (60 jours) avec les `.so` non dépouillées et `BUILD_ID.txt` (commit, versionCode, `build-id` GNU de chaque bibliothèque). Les APK construites avant ce changement (dont `39e88c3f`, run 50144629192) n'ont que l'APK, aux bibliothèques dépouillées.

```bash
# 1. Lire le tombstone (outil AOSP pbtombstone, ou tombstone.proto + protoc) :
pbtombstone exit-…-CRASH_NATIVE.tombstone.pb > tombstone.txt
# 2. Vérifier que les symboles sont ceux du build planté :
grep -A2 'liborganicmaps.so' tombstone.txt | grep -i 'BuildId'   # comparer à BUILD_ID.txt
llvm-readelf -n native-symbols/liborganicmaps.so | grep 'Build ID'
# 3. Symboliser la pile :
$ANDROID_NDK/ndk-stack -sym native-symbols/ -i tombstone.txt
#    ou trame par trame :
$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-symbolizer \
  --obj=native-symbols/liborganicmaps.so 0x<pc relatif>
```

Si les `build-id` diffèrent, la pile symbolisée est fausse : chercher l'artefact du bon commit (version donnée par les breadcrumbs) ou, faute de mieux, reconstruire ce commit sur la CI (même NDK, mêmes chemins : le `build-id` est souvent identique, à vérifier).

## Fusionner upstream

```bash
git fetch upstream
git switch master && git merge --ff-only upstream/master
git switch main && git merge master
```

Les conflits possibles se limitent aux fichiers listés dans `ARCHITECTURE.md`.
