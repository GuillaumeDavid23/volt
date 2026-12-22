# ev-kmp-poc : libs/ev compilé pour l'iPhone

Compile les sources **et les tests** de `android/libs/ev`, en place et sans copie, avec Kotlin/Native. Contexte et décision : `docs/volt/IOS.md`, `docs/volt/KMP.md`.

- Build Gradle **autonome** : pas inclus dans `android/settings.gradle`, sans effet sur l'app Android ni sa CI.
- `src/commonMain/kotlin/jvm` : équivalents des quelques noms Java que `libs/ev` utilise (`System`, `Math`, `String.format`, `Locale`, SHA-256, fichiers POSIX, gzip de zlib…).
- `jvm-only.txt`, `jvm-only-tests.txt` : fichiers pas encore partagés. À raccourcir, jamais à allonger avec une règle du modèle.
- `trace/` + `jvm/` : mêmes entrées sur la JVM et en natif, comparées par `tools/volt/compare_model_traces.py`.

```bash
cd android/libs/ev-kmp-poc
../../gradlew -p . :linuxX64Test                 # Linux : tests partagés
../../gradlew -p . :iosSimulatorArm64Test        # Mac : les mêmes dans le simulateur iOS
../../gradlew -q -p . :jvm:run > /tmp/jvm.txt    # référence Android
python3 ../../../tools/volt/compare_model_traces.py /tmp/jvm.txt \
  build/test-results/linuxX64Test/TEST-linuxX64Test.fr.hexoria.volt.ev.PrintModelTrace.xml
```
