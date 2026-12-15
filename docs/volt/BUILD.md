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

## Fusionner upstream

```bash
git fetch upstream
git switch master && git merge --ff-only upstream/master
git switch main && git merge master
```

Les conflits possibles se limitent aux fichiers listés dans `ARCHITECTURE.md`.
