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

Version d'essai installée à côté (`-Pvolt.beside`, construite hors CI) : l'APK a aussi sa bibliothèque dépouillée. Gradle range la version avec symboles dans `android/app/build/outputs/native-symbols/googleDebug/VoltNav-<versionCode>-native-symbols.zip`. À garder avec chaque APK remise : sans ce fichier, un plantage natif ne se lit plus.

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

Si les `build-id` diffèrent, ne pas symboliser avec ces bibliothèques : chercher l'artefact du bon commit (version donnée par le `BuildId` du tombstone ou les breadcrumbs), ou reconstruire ce commit comme ci-dessous.

### Reconstruire les symboles d'une ancienne APK (recette prouvée le 18/12)

Une APK sans artefact de symboles (par exemple l'Alpha 3 `d74475fd`) se symbolise en reconstruisant son commit **au même chemin que la CI**, `/home/runner/work/volt/volt`, avec le **NDK 29.0.14206865** et la même commande Gradle (debug, arm64). Le `build-id` GNU obtenu diffère en général (les informations de débogage ne sont pas reproductibles), mais les sections de code sont identiques octet pour octet : pour `d74475fd`, `.text` (29 357 000 octets), `.rodata` et `.data.rel.ro` ont le même SHA-256 que dans l'APK livrée (`BuildId 0e21eb63…` livré, `1beee62a…` reconstruit). Une adresse relative du tombstone désigne alors la même instruction, et la pile est exacte. Toujours faire la comparaison avant de symboliser :

```bash
B=$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
unzip -o VoltNav-….apk lib/arm64-v8a/liborganicmaps.so -d livre/
for s in .text .rodata .data.rel.ro; do
  $B/llvm-objcopy -O binary --only-section=$s livre/lib/arm64-v8a/liborganicmaps.so a.bin
  $B/llvm-objcopy -O binary --only-section=$s reconstruit/liborganicmaps.so b.bin
  echo "$s $(sha256sum < a.bin) $(sha256sum < b.bin)"   # les deux sommes doivent être égales
done
$B/llvm-symbolizer --obj=reconstruit/liborganicmaps.so 0x<pc relatif>
```

Un autre chemin de checkout ou un autre NDK change les adresses : la comparaison échoue et la symbolisation serait fausse. La copie non dépouillée de l'Alpha 3 est dans `project-files/alpha4/symboles/` (analyse du plantage du 17/12 : `reviews/ALPHA4_GLOBAL_REVIEW.md` §8).

## Fusionner upstream

```bash
git fetch upstream
git switch master && git merge --ff-only upstream/master
git switch main && git merge master
```

Les conflits possibles se limitent aux fichiers listés dans `ARCHITECTURE.md`.
