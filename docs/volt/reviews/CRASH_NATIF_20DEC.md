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

## 4 bis. Contre-expertise du 21/12 : banc aléatoire de commandes caméra

La remarque de la contre-expertise est juste : le garde-fou montre seulement que **deux** reproductions n'arrivent plus à `ScaleInto`. Un banc plus large a donc été écrit (`my_position_controller_tests.cpp`, espace `camera_fuzz`). Il envoie à `UserEventStream` 200 séquences de 2 000 commandes tirées au hasard, avec une graine fixe :
- suivi avec rotation (ancre du guidage, zoom automatique ou niveau fixe) ;
- rotations, passage 2D/3D, centrage, rectangles, zoom, déplacement, défilement (`onScroll` d'Android Auto), zone visible ;
- changements de taille de surface (téléphone portrait et paysage, Android Auto 800 × 480, 1920 × 720, première mise en page 1 × 1) ;
- cadence d'images variable (même image, 60 i/s, image bloquée, retour après 3 minutes en arrière-plan).

Chaque image est vérifiée (`IsUsableCameraScreen`) et tout `LOG(LERROR)` est compté, puisqu'il arrête l'APK Debug.

Deux profils sont testés :
- **« comme l'app »** : France, ancre dans la vue, gestes d'amplitude normale, zooms de rue en guidage ;
- **« extrême »** : bords du monde, ancre hors de la vue, défilements de plusieurs écrans.

**Résultat avant correctif : une 2e voie d'abandon, hors animation.** Chacune des 200 séquences « comme l'app » finit par un `Bad scale factor` (en moyenne après ~300 commandes). Il suffit de **faire glisser ou tourner une carte dézoomée au-delà d'un pôle**. Le centre de l'écran sort du monde, `ScaleInto` calcule un facteur négatif et journalise l'erreur fatale. Ce chemin ne passe pas par l'animation, donc le garde-fou de `882af5cf` ne le voyait pas. Le défilement d'Android Auto (`Framework::Scroll`) l'atteint directement. Le guidage seul (suivi avec rotation à des zooms de rue) ne l'a jamais produit.

**Correctif** : avant de réduire l'écran, `ScaleInto` ramène d'abord son centre entre les pôles. Les facteurs restent ainsi positifs. Le `LOG(LERROR)` n'est pas retiré : il reste pour un écran NaN, que le garde-fou d'animation intercepte déjà.

**Après correctif** : 0 image inutilisable et 0 erreur sur 400 000 commandes « comme l'app » et 400 000 « extrêmes ». Le garde-fou d'animation refuse encore 1 219 écrans dans le profil « comme l'app », tous issus de rotations ou de sauts animés à l'échelle du monde, et aucun en guidage. Dans le profil « extrême », il en refuse 2 109 en suivi, à cause des zooms monde et de l'ancre hors de la vue. Le test `ScaleInto_CentreBeyondAPoleComesBack` couvre les deux pôles et un écran plus haut que le monde.

Ce que cela prouve, et ce que cela ne prouve pas :
- Le 20/12, l'écran était **NaN**, pas au-delà d'un pôle. Le banc ne reproduit toujours pas ce NaN avec des commandes finies : sa source reste inconnue. Le garde-fou l'intercepte, et son avertissement la nommera.
- La 2e voie trouvée (défilement ou rotation au-delà d'un pôle) est **réelle et maintenant fermée**. Elle ne correspond pas à la pile du 20/12.
- Rien n'est validé en voiture.

## 5. Télémétrie (`e35d24b4`)

`app_exit` porte désormais `report`, l'id du rapport complet, et `trace_state` (`complete`, `truncated` ou `missing`). Un plantage natif sans trace devient visible, et on ne lit plus `trace: null` comme une trace perdue. La chaîne VoltDiagnostics → ExitRecords → CrashReportFiles → VoltTelemetryHost → serveur a fonctionné de bout en bout le 20/12. Les fichiers annexes sont écrits avant le `.txt`, donc le scan ne voit jamais un rapport à moitié écrit.

Reste ouvert :
- **Complément d'une trace arrivée en retard.** Si Android n'a pas encore la trace quand l'app relit l'historique, l'enregistrement reste sans trace. Le serveur refuse un second envoi du même id (doublon). Le complément demande donc une modification du serveur de télémétrie, qui est en production : à faire seulement avec l'accord de Guillaume.

## 6. Ce qui reste à valider

- Essai en voiture avec guidage et Android Auto sur un APK contenant `882af5cf`. Si le garde-fou se déclenche, l'avertissement `VoltNav: camera animation gave an unusable screen` nommera l'animation et l'écran. Ce sera la preuve qui manque.
- Tant que cet essai n'est pas fait, aucun essai routier n'est annoncé comme validé et aucune diffusion n'est annoncée (consigne Alpha 5).
