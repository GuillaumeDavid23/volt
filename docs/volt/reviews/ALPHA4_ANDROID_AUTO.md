# Alpha 4 : Android Auto (Domicile/Travail, carte noire puis plantage, diagnostic)

Branche `alpha4/aa`, base `92c6aa55` (candidat Alpha 4). Aucune APK construite, aucun émulateur lancé : tests JVM et Robolectric seulement. Rien n'a été essayé dans la voiture.

## Retour d'essai du 17/12 (S26 Ultra, Peugeot e-208, ~18 h 52)

« La carte est devenue toute noire et ça a crashé en pleine navigation ; l'interface ne permet pas de cliquer directement sur Domicile ou Travail. » Une photo prise juste avant montre un guidage normal (carte de manœuvre, « Arrivée ≈ 24 % », 11 min, 19:04 · 9,0 km, carte de nuit). On ne sait pas si l'APK installée était l'Alpha 3 finale ou le candidat Alpha 4. Pas de journal.

## 1. Domicile et Travail en un appui

- Écran carte d'Android Auto (`MapScreen`) : deux tuiles **Domicile** et **Travail** en tête de la grille, avant Rechercher, Catégories, Favoris, Paramètres (6 tuiles, la taille minimale garantie par Android Auto pour une grille).
- Lieu défini : texte = distance à vol d'oiseau depuis la dernière position (« 2,9 km »), ou le nom du lieu sans position. Un appui ouvre l'écran de préparation de l'itinéraire (`PlaceScreen`, même objet de carte que le raccourci du téléphone), avec le bouton « Démarrer » habituel. Les arrêts de recharge VoltNav s'ajoutent comme pour tout itinéraire.
- Lieu non défini : texte « À définir » ; un appui affiche un message court (« Domicile n'est pas défini. Sur le téléphone, ouvrez un lieu dans VoltNav et choisissez « Domicile ». »). Aucun formulaire dans la voiture.
- Limite de l'hôte : lue par `ConstraintManager` (API voiture ≥ 2). Si l'hôte accepte moins de 6 tuiles, partent d'abord les lieux non définis, puis Catégories, puis Favoris, puis les lieux définis. Rechercher et Paramètres restent toujours.
- Pas de « dernières destinations » : il n'y a plus de place dans la grille garantie, et un écran de liste supplémentaire est bloqué en roulant par l'hôte. À rediscuter après l'essai.
- Architecture : `libs/car` ne dépend pas de `app`. Les lieux passent par `PlaceShortcutProvider` (`libs/ev`, Kotlin pur, réutilisable pour CarPlay), alimenté par l'app au démarrage depuis `VoltPlaceStore` (préférences locales). Ordre et limite : `CarHomeGrid` (`libs/ev`). Tuiles : `VoltCarPlaces` (`libs/car`).
- Limite connue : la grille est relue à chaque rafraîchissement de l'écran carte ; un lieu défini sur le téléphone pendant qu'Android Auto affiche l'écran carte apparaît au rafraîchissement suivant (déplacement de la carte, retour d'un autre écran).
- En version debug, un itinéraire lancé depuis ces tuiles n'a pas le bouton « Simulate Route » (même comportement que Rechercher) ; `adb … AUTO_DRIVE` reste disponible.

## 2. Hypothèses sur « carte noire puis plantage », classées

Sans journal, aucune n'est prouvée. Classement selon la correspondance avec le symptôme (noir **puis** arrêt) et ce que le code montre.

1. **Perte du GPU sous Vulkan, puis arrêt natif.** `libs/drape/vulkan/vulkan_base_context.cpp:169-170`, `:271-279`, `:523` : sur `VK_ERROR_DEVICE_LOST`, le moteur saute la soumission et la présentation des images (écran figé ou noir), mais les autres appels Vulkan restent sous `CHECK_VK_CALL`, et `VK_ERROR_OUT_OF_DEVICE_MEMORY` n'est jamais toléré : le processus s'arrête (`abort`) peu après. C'est exactement « noir puis plantage ». La carte Android Auto est rendue par le même moteur sur un écran virtuel (`sdk/car/.../SurfaceCallback.java:160-183`). Cause possible : pilote GPU, pression mémoire GPU, ou surface de l'écran virtuel retirée pendant un rendu. Signature attendue dans le nouveau diagnostic : `CRASH_NATIVE` avec un `tombstone` mentionnant `vulkan_base_context` ou un `CHECK`. Contournement de terrain si confirmé : commande `?gl` dans la recherche (OpenGL), puis redémarrer.
2. **Arrêt par manque de mémoire (LMK).** Le téléphone tient en même temps le moteur de carte, le routage, Android Auto, et éventuellement la voix VoltNav Natural (ONNX Runtime, `app/.../voice/natural/OrtNaturalBackend.kt:23-40`, 2 fils, plusieurs modèles chargés) si elle était choisie. Le système tue alors le processus ; selon l'ordre de libération, la surface peut devenir noire juste avant. Signature attendue : `LOW_MEMORY` ou `SIGNALED` avec `pss/rss` élevés, importance 125 (service de premier plan).
3. **Exception Java `IllegalStateException: Navigation is not started` (bug établi, corrigé).** `libs/car/.../NavigationScreen.java` : VoltNav rafraîchit le trajet toutes les 30 s (`mBatteryRefresh`) et appelle `NavigationManager.updateTrip()`. Quand l'hôte arrête la navigation (`onStopNavigation`, par exemple autre app de navigation, arrêt depuis l'interface Android Auto), la bibliothèque passe `mIsNavigating` à faux et `updateTrip()` lève `IllegalStateException` (vérifié dans le bytecode de `androidx.car.app` 1.8.0-rc01). L'écran ne se ferme que si `RoutingController.cancel()` l'atteint ; si le téléphone est le conteneur de routage (cas couvert par `RoutingControllerCarLifecycleTest`), l'écran reste et le rafraîchissement suivant plante l'app. Correction : drapeau `mHostNavigationActive` (vrai après `navigationStarted()`, faux dans `onStopNavigation` et `onDestroy`), plus d'`updateTrip` hors navigation, rafraîchissement batterie arrêté dans `onStopNavigation`. Test : `VoltNavigationStopTest`. Probabilité faible pour l'essai du 17/12 (il faut un arrêt côté hôte, et ce chemin ne donne pas de carte noire), mais c'est un plantage réel.
4. **Surface de la voiture recréée pendant le guidage.** `SurfaceCallback.onSurfaceDestroyed` (`:193-201`) ferme la présentation et détache la surface ; `onSurfaceAvailable` (`:160-183`) la rattache. Si l'hôte détruit la surface sans en redonner une (passage d'écran, écran de la voiture), la carte reste noire. Seul, ce chemin n'explique pas le plantage ; combiné à 1 (rattachement Vulkan qui échoue), si.
5. **Bascule jour/nuit.** `CarAppSessionBase.onCarConfigurationChanged` (`:108-113`) → `ThemeUtils.update` (`libs/car/.../ThemeUtils.java:72-77`) recharge le style de carte ; `isRenderingActive()` vaut vrai dès la création du rendu, même sans surface (`RendererImpl.java:83-86`). Peu probable ici : la photo montre déjà la carte de nuit, donc la bascule avait eu lieu avant.
6. **Écarté par lecture du code :** rendu simultané téléphone + voiture. Quand Android Auto prend l'affichage, l'activité du téléphone se ferme (`MwmActivity.onDisplayChangedToCar`) : un seul rendu de carte à la fois.

Aucune autre correction : rien d'autre n'est démontrable sans trace.

## 3. Ce que le diagnostic enregistre désormais

Tout reste sur le téléphone, dans `files/diagnostics/` (stockage privé de l'app). Rien n'est envoyé.

- **Au démarrage** (Android 11+) : `ActivityManager.getHistoricalProcessExitReasons` pour VoltNav. Sont gardées les sorties anormales : `CRASH`, `CRASH_NATIVE`, `ANR`, `LOW_MEMORY`, `SIGNALED`, `EXCESSIVE_RESOURCE_USAGE`, `INITIALIZATION_FAILURE`, `DEPENDENCY_DIED`, `FREEZER`, `OTHER`, `UNKNOWN` (pas la fermeture par l'utilisateur, la mise à jour ou un changement de permission). Un fichier `exit-AAAAMMJJ-HHMMSS-RAISON.txt` (UTC) par sortie : heure, raison, code, description, importance (premier plan, service…), PSS/RSS, processus, version de l'app, appareil.
  - `ANR` : la trace des fils est ajoutée au fichier (256 Ko max).
  - `CRASH_NATIVE` : le `tombstone` brut d'Android est enregistré à côté (`….tombstone.pb`, protobuf, 256 Ko max), lisible avec les outils Android de décodage des tombstones.
  - Dédoublonnage par horodatage : seule la sortie la plus récente déjà vue est mémorisée. Le **premier démarrage de cette version enregistre tout l'historique encore gardé par Android**, qui le conserve à travers les mises à jour de l'app : le plantage du 17/12 devrait donc apparaître après installation de l'Alpha 4, si Android l'a gardé (il garde un nombre limité de sorties par app, et pas après une désinstallation).
- **Exception Java non rattrapée** : la pile complète est écrite dans `java-crash-AAAAMMJJ-HHMMSS.txt`, puis le gestionnaire précédent d'Android prend la main (l'app plante comme avant).
- 30 fichiers au plus ; les plus anciens sont supprimés.

## 4. Export par Guillaume

Paramètres › Confidentialité › Diagnostic › **Partager les rapports de plantage** : feuille de partage Android avec tous les fichiers (e-mail, Drive, messagerie…). Sans fichier : « Aucun plantage enregistré sur ce téléphone. »

À faire après installation de l'Alpha 4 : ouvrir VoltNav une fois, puis partager les rapports, même sans nouveau plantage, pour récupérer celui du 17/12.

## 5. À valider dans la voiture (ou sur DHU)

- Tuiles Domicile/Travail : affichage sur l'écran Peugeot, nombre de tuiles accepté, appui → préparation → Démarrer ; comportement en roulant (l'hôte peut bloquer la grille).
- Lieu non défini : message lisible et court.
- Reproduction de la carte noire : même trajet de nuit, VoltNav Natural activée puis désactivée ; si elle revient, essayer `?gl`.
- Arrêt de la navigation par l'hôte (lancer Google Maps en navigation pendant un guidage VoltNav) : VoltNav ne doit plus planter 30 s plus tard.
- Diagnostic : après un plantage réel, présence du fichier et partage.

## Tests

- `libs/ev` : `CarPlaceShortcutsTest` (5 : ordre, limites 6/5/4/1, source injectée, source en erreur), `ExitRecordsTest` (6 : historique complet au premier démarrage, dédoublonnage, filtrage, format, troncature, rétention).
- `libs/car` : `VoltCarPlacesTest` (3, Robolectric en français : tuile non définie, distance ou nom, cible de l'itinéraire), `VoltNavigationStopTest` (1 : après `onStopNavigation`, plus de mise à jour du trajet, rafraîchissement batterie retiré).
