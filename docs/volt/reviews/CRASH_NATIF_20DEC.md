# Plantage natif du 20/12 (Alpha 5, P0)

Statut : **cause d'abandon identifiée, déclencheur non prouvé, garde-fou ajouté. Non validé en voiture.**

## 1. Faits

- 20/12/2026 à 12:43:40 UTC (13:43 à Paris), APK 4.5.3 `f13b164d` (vc 30508868), S26 Ultra, API 37.
- Contexte : guidage actif, Android Auto affiché (surface voiture 1200 × 600, dpi 240), Vulkan, environ 55-75 km/h en décélération, 5 minutes sans changement de surface. Relance automatique 3 s après.
- `app_exit` : `CRASH_NATIVE`, `tombstone: true`, `trace: null`.
- **La trace n'a pas été perdue.** Le rapport complet `exit-20261220-124340-CRASH_NATIVE` est arrivé sur `/v1/crash-reports` 3 min 30 après la relance. Il contient le tombstone complet (646 142 octets), le journal natif d'avant l'abandon et les breadcrumbs. Le champ `trace` d'`app_exit` ne porte que le texte d'un ANR ; il est toujours vide pour un plantage natif. Mon rapport du 20/12 disait le contraire : c'était faux, il est corrigé.
- Le BuildId du tombstone `1ee1b41c…` correspond à la bibliothèque non dépouillée gardée avec l'APK (`VoltNav-ALPHA453-f13b164d-liborganicmaps-nonstrippe.so`). La symbolisation est donc exacte, et l'adb n'est plus nécessaire.

## 2. Pile symbolisée (fil du rendu « Thread-18 »)

| Trame | Fonction | Source |
|---|---|---|
| #02 | `AndroidLogMessage` | `android/sdk/.../core/logging.cpp:44` (`CHECK_LESS(level, g_LogAbortLevel)`) |
| #03, #04 | `df::ScaleInto` | `screen_operations.cpp:122` puis `:130` (`LOG(LERROR, "Bad scale factor")`) |
| #05, #06 | `df::Navigator::SetFromScreen` | `navigator.cpp:24`, `:17` |
| #07 | `df::UserEventStream::ProcessEvents` | `user_event_stream.cpp:275` (écran de l'animation de caméra) |
| #08 à #12 | boucle du rendu | `FrontendRenderer`, `BaseRenderer` |

Journal natif juste avant l'abandon (anneau `NativeLogRing`) :

```
12:43:39.645Z E (Thread-18) drape_frontend/screen_operations.cpp:122 Bad scale factor = nan
  Bound rect = m2::Rect(-180, -180, 180, 180) Clip rect = m2::Rect(nan, nan, nan, nan)
```

C'est **le même chemin que le plantage du 17/12** (`ALPHA4_GLOBAL_REVIEW.md` §8), mais pas la même valeur. Le 17/12, l'écran était fini et centré au-delà d'un pôle (y = −389). Le 20/12, l'écran produit par l'animation de caméra est **entièrement NaN**. Le correctif du 17/12 (point d'ancrage borné) n'est pas en cause : son avertissement « Routing offset does not fit » n'apparaît pas dans le journal.

L'APK de test est compilée en Debug : un `LOG(LERROR)` y arrête l'app (`g_LogAbortLevel = LERROR`). Une version Release aurait journalisé l'erreur et continué avec une carte figée.

## 3. D'où peut venir le NaN

- **Prouvé dans le code** : le projet compile avec `-ffast-math`, donc `std::isfinite` et `std::isnan` sont remplacés par `true` / `false`. Aucun test de NaN écrit avec `std` ne protège rien. Seul `math::is_finite` (`base/math.hpp`, fichier compilé sans `-ffinite-math-only`) est fiable.
- **Prouvé dans le code** : un point GPS sans précision (`accuracy` = 0) est accepté (`LocationUtils.isAccuracySatisfied` laisse passer le fournisseur `gps`). `MyPositionController::OnLocationUpdate` calcule alors `m_errorRadius / accuracy` = 0/0 = NaN. Le zoom automatique lissé de VoltNav (`SmoothAutoScale`, FB-025) gardait ce NaN pour toujours, alors qu'Organic Maps le remplaçait au point suivant.
- **Non prouvé** : que ce point sans précision ait eu lieu le 20/12. Les points GPS de la télémétrie (un toutes les 2 s) ont tous une précision de 3 à 4 m. D'autres entrées sont possibles.
- **Essais de bureau** : un NaN donné directement à l'animation de suivi (échelle, cap ou position) est ignoré, pas propagé. 400 trajets simulés (1,4 million d'images, vue 1200 × 600, vitesses et caps aléatoires) ne produisent aucun écran invalide. Le déclencheur exact reste donc inconnu.

## 4. Correctif (`882af5cf`)

1. **Garde-fou au point de passage commun** (`UserEventStream::ProcessEvents`). Un écran d'animation non fini, ou centré au-delà d'un pôle (`IsUsableCameraScreen`), n'est plus appliqué. L'écran courant est gardé, l'animation de caméra est arrêtée, et un `LOG(LWARNING)` écrit le type d'animation, l'écran refusé et l'écran courant. L'anneau du journal natif garde ces avertissements, et le rapport de plantage ou de diagnostic les transmet. Les deux signatures connues (17/12 et 20/12) passent par ce point.
2. **Zoom automatique** : un point sans précision ou non fini ne change plus le zoom, et un zoom déjà NaN reprend la cible suivante.
3. `ScaleInto`, son `LOG(LERROR)`, les assertions et `g_LogAbortLevel` ne sont **pas** modifiés.

Tests (`drape_frontend_tests`, bureau) :
- `AnchorBeyondTheHorizonNeverGivesAnUnusableScreen` rejoue la reproduction du 17/12 (ancre 150 px au-dessus de la vue 3D). Le garde-fou se déclenche sur l'écran centré à y = −389,6, et aucun écran invalide n'est appliqué.
- `UsableCameraScreen_RejectsNonFiniteAndBeyondThePole` et `SmoothAutoScale_NonFiniteNeverSticks`.
- 218 tests non GPU passent. Les tests GPU demandent un contexte OpenGL absent du cloud.

## 5. Télémétrie (`e35d24b4`)

`app_exit` porte désormais `report`, l'id du rapport complet, et `trace_state` (`complete`, `truncated` ou `missing`). Un plantage natif sans trace devient visible, et on ne lit plus `trace: null` comme une trace perdue. La chaîne VoltDiagnostics → ExitRecords → CrashReportFiles → VoltTelemetryHost → serveur a fonctionné de bout en bout le 20/12. Les fichiers annexes sont écrits avant le `.txt`, donc le scan ne voit jamais un rapport à moitié écrit.

Reste ouvert :
- **Complément d'une trace arrivée en retard.** Si Android n'a pas encore la trace quand l'app relit l'historique, l'enregistrement reste sans trace. Le serveur refuse un second envoi du même id (doublon). Le complément demande donc une modification du serveur de télémétrie, qui est en production : à faire seulement avec l'accord de Guillaume.

## 6. Ce qui reste à valider

- Essai en voiture avec guidage et Android Auto sur un APK contenant `882af5cf`. Si le garde-fou se déclenche, l'avertissement `VoltNav: camera animation gave an unusable screen` nommera l'animation et l'écran. Ce sera la preuve qui manque.
- Tant que cet essai n'est pas fait, aucun essai routier n'est annoncé comme validé et aucune diffusion n'est annoncée (consigne Alpha 5).
