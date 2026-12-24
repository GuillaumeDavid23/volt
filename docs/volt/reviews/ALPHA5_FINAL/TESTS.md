# Tests automatiques

Tête de branche `claude/project-thread-gm7j0x`, nuit du 20 au 21/12, dans le cloud (pas de NDK : le C++ est testé
en compilation bureau, l'APK n'est pas assemblée ici).

| Suite | Commande | Résultat |
|---|---|---|
| Moteur énergie, planificateur, OBD2, voiture (JVM) | `./gradlew :libs:ev:testDebugUnitTest :libs:car:testDebugUnitTest` | 1 189 tests, 0 échec |
| Application (JVM + Robolectric) | `./gradlew :app:testGoogleDebugUnitTest` | 327 tests, 0 échec ; 40 tests de capture sautés (ne tournent qu'avec `VOLT_SCREENSHOTS_DIR`) |
| Captures Robolectric | même commande avec `VOLT_SCREENSHOTS_DIR=/tmp/shots-all` | toutes les classes passent, 1 387 PNG |
| Style | `:libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck` | vert |
| Recherche C++ | `search_tests` (build bureau `/home/user/build-drape`) | tous verts, dont les nouveaux `VoltPlaces_*` |
| Planificateur C++ (accès réels D1) | `-fsyntax-only` avec les options de `compile_commands.json` | compile ; **non exécuté** (pas de build NDK) |

## Ce que les captures ont trouvé

Lancer toutes les captures (et pas seulement celles de la tâche du moment) a révélé un **plantage réel** :
l'écran de recherche ne s'ouvrait plus (barre « carte manquante » utilisant une couleur Material 3 absente du
thème MaterialComponents). Corrigé dans c0d14e08, avec un test qui gonfle l'écran en jour et en nuit
(`VoltMissingMapBarTest`). Sans ce correctif, l'APK aurait planté à l'ouverture de la recherche.

## Ce qui n'est pas testé automatiquement

- Le rendu de la carte (OpenGL) : les captures Robolectric montrent les vrais layouts avec des données
  d'exemple, carte non dessinée.
- Le C++ du calcul d'accès aux bornes (D1) : compilé, jamais exécuté avant le build PC.
- Android Auto, OBD2 réel, GPS réel : terrain seulement ([PROTOCOLE_S26_E208.md](PROTOCOLE_S26_E208.md)).
