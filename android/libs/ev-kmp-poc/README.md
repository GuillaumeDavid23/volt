# ev-kmp-poc : preuve de concept Kotlin Multiplatform

Compile des algorithmes **existants** de `android/libs/ev`, sans les copier ni les modifier, pour la JVM (Android) et pour iOS. Contexte, résultats et étapes suivantes : `docs/volt/KMP.md`.

- Build Gradle **autonome** : pas inclus dans `android/settings.gradle`, donc sans effet sur l'app, l'APK ni la CI.
- Sources : `ChargingCurve.kt`, `EnergyConsumptionEstimator.kt`, `VehicleProfile.kt`, lues dans `../ev/src/main/java` (liste `sharedFiles` de `build.gradle.kts`).
- Cibles : `jvm`, `iosArm64` (iPhone), `iosSimulatorArm64` (simulateur sur Mac Apple Silicon). Framework iOS : `VoltEvCore`.
- Tests : `src/commonTest` (kotlin.test), exécutés sur chaque cible.

```bash
cd android/libs/ev-kmp-poc
../../gradlew -p . compileKotlinJvm compileKotlinIosArm64 compileKotlinIosSimulatorArm64 jvmTest
# Sur un Mac avec Xcode seulement :
../../gradlew -p . linkDebugFrameworkIosSimulatorArm64 iosSimulatorArm64Test
```

Sur Linux (cloud, CI ubuntu), les bibliothèques iOS (klib) se compilent. L'édition de liens du framework et les tests sur le simulateur iOS demandent macOS et Xcode : Gradle les saute.
