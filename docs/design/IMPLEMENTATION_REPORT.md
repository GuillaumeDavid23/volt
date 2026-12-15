# Rapport d'implémentation : refonte UX/UI de VoltNav

Date : 15/12/2026. Branche : `claude/project-thread-r7gc8b`. Référence visuelle : [`mockups/`](mockups/), principes et jetons : [`README.md`](README.md).

Ce rapport est écrit pour une contre-expertise technique et UX/UI. Il distingue ce qui a été **vérifié** (compilation, tests, rendu hors ligne) de ce qui **ne l'a pas été** (aucun essai sur téléphone, voiture ou Android Auto à ce stade).

## 1. Analyse de l'existant

| Domaine | Où ça vit | Constat |
|---|---|---|
| Interface Android | `android/app` (Java, un peu de Kotlin), thèmes `res/values*/themes-base.xml`, couleurs `colors.xml` | Thème Material Components DayNight « Organic Maps » (vert `#006C35`, accent `#249CF2`). Les couleurs sont nommées sémantiquement (`base_accent`, `bg_cards`…) : un bon point d'accroche pour une palette centralisée. |
| Navigation (téléphone) | `layout_nav*.xml`, `NavigationController.java`, `widget/menu/NavMenu.java` | En-tête : rue, carte de virage bleue pleine, voies, vitesse + limitation (`CombinedSpeedView`). Panneau bas : **vitesse en double** (aussi dans l'en-tête), temps restant, distance, heure d'arrivée en petit. |
| Boutons carte | `map_buttons_*.xml`, `MapButtonsController.java` | FAB ronds séparés ; en navigation, recherche avec **menu circulaire** (`SearchWheel`, carburant/parking/restaurant/courses/DAB) qu'il faut d'abord ouvrir, et qui se referme seul après 5 s. |
| Rendu carte | C++ `libs/drape_frontend` (OpenGL ES, Vulkan, Metal) ; styles MapCSS `data/styles/` compilés en `data/drules_*.bin` | Le mode navigation utilise le style `vehicle` (jour/nuit). Nuit : fond `#050505`, routes brun-gris, libellés gris sombres. |
| Marqueur de position | `libs/drape_frontend/arrow3d.cpp` + `my_position.cpp`, maillage `data/symbols/default/arrow.obj` | Flèche 3D dont la couleur vient du style (`Arrow3D`). Le moteur accepte déjà un maillage, une texture et une ombre personnalisés (`Arrow3dCustomDecl`, `DrapeEngine::SetCustomArrow3d`), **jamais utilisés** par Organic Maps, et sans réglage de couleur à l'exécution. |
| Paramètres | `SettingsPrefsFragment.java`, `res/xml/prefs_main.xml` ; écrans Volt dans `fr.hexoria.volt.app` | Volt ajoute déjà « Véhicule électrique » (activité dédiée). |
| Données batterie | `android/libs/ev` (`VoltVehicle`, `BatteryState`, `DataOrigin`) | Lecture « fraîche » < 2 min, origine MESURÉE ou SIMULÉE, estimation d'arrivée disponible. |

## 2. Contraintes retenues

- Ne pas réécrire le moteur : seulement de petits points d'accroche, listés dans `docs/volt/ARCHITECTURE.md`, pour garder les fusions upstream simples.
- Aucun changement de shader : trois backends (GL, Vulkan, Metal) à maintenir sinon.
- Hors ligne, aucune dépendance ajoutée (ni bibliothèque, ni police, ni service).
- Aucune donnée fictive : la ligne batterie n'existe que si une lecture fraîche existe ; une lecture simulée est préfixée `[SIMULATION]` ; le texte dit « estimation ».
- Android Auto passe par le même moteur de rendu : le marqueur personnalisé devrait s'y appliquer, mais ce n'est pas vérifié.
- minSdk 21 : pas d'attributs de taille dans les `layer-list` (API 23), d'où des icônes 16 dp séparées.

## 3. Décisions techniques

1. **Marqueur voiture = maillage 3D teinté par le moteur.** `tools/volt/vehicle_marker.py` génère un maillage « champ de hauteurs » (2 240 triangles : caisse, habitacle, bas de caisse), une texture en niveaux de gris (vitres sombres, phares, feux, filet de carrosserie, occlusion des bords) et une silhouette pour ombre/contour/halo. Le shader texturé existant multiplie la texture par `u_color` : une seule ressource pour 9 couleurs, et l'éclairage du shader donne la profondeur. Mêmes dimensions que la flèche (y de −1,10 à 2,05) pour garder les décalages de navigation calculés par `Arrow3d::GetMaxBottomSize`.
2. **Couleur et halo dans `Arrow3dCustomDecl`.** Deux champs optionnels (`m_color`, `m_haloColor`) ; le halo réutilise le programme `Arrow3dShadow` sur la silhouette, agrandie de 15 %. Une position périmée garde la couleur « obsolète » du style.
3. **`Framework::SetCustomArrow3d`** mémorise la déclaration et la passe à la création du moteur : Android recrée le moteur (rotation, retour d'arrière-plan) sans perdre le réglage.
4. **JNI `nativeSetVehicleMarker(car, color, haloColor)`** : la logique de choix de fichiers reste côté C++, les préférences côté Kotlin.
5. **Préférences** : modèle pur `VehicleAppearance` dans `libs/ev` (testé en JVM), stockage `SharedPreferences` (`volt_marker_style`, `volt_marker_color`, `volt_marker_halo`), appliqué au démarrage dès que les cartes sont prêtes et à chaque changement.
6. **Palette centralisée** : jetons `volt_*` jour/nuit ; les couleurs OM existantes pointent vers eux (une douzaine de lignes par thème) plutôt que de toucher des dizaines de layouts.
7. **Vitesse affichée une seule fois** : le bloc vitesse du panneau bas est supprimé ; `CombinedSpeedView` (vitesse + limitation, alerte radar) reste en haut à droite.
8. **Barre de catégories** à la place du menu circulaire : toujours visible en navigation, bornes de recharge en premier, un second appui sur la catégorie active efface les résultats.
9. **Police système** avec chiffres tabulaires plutôt qu'une police embarquée.

## 4. Fonctionnalités implémentées

### Moteur et données
- Couleur du marqueur à l'exécution, halo optionnel, contour de navigation désactivé quand le halo est actif.
- Mini voiture 3D (`data/symbols/default/car.obj`, `car_shadow.obj`, `car.png`, 4 Ko) et script de génération reproductible.
- Carte nocturne du mode véhicule : fond bleu nuit `#0B1220`, eau `#0A2236`, végétation `#0E1C17`, bâtiments bleutés, routes éclaircies (résidentielles `#636A75`), libellés `#A9B4C2` avec halo bleu nuit, villes `#C7D0DB`, itinéraire `#1E9BFF`. Fichiers générés régénérés dans un commit séparé.

### Application Android
- **Paramètres > Apparence de navigation** (`VehicleAppearanceActivity`) : aperçu en direct sur une mini carte nocturne avec itinéraire lumineux (transition de couleur 220 ms), choix du style (mini voiture / flèche classique), grille de 9 couleurs avec aperçu de chaque teinte et coche, interrupteur « Halo lumineux ». Sauvegarde immédiate et persistante.
- **En-tête de navigation** : carte « rue » arrondie, carte de manœuvre horizontale (flèche 52 dp couleur `volt_maneuver`, séparateur, distance 32 sp), manœuvre suivante en pastille, voies sur fond surface, vitesse/limitation à droite. Variantes portrait et paysage.
- **Panneau inférieur** : feuille aux coins arrondis, trois colonnes Arrivée (heure), Durée (accent), Distance, chacune avec icône et libellé ; barre de progression fine ; ligne batterie verte « 48 % à l'arrivée (estimation) » seulement avec une lecture fraîche, qui ouvre l'écran Véhicule électrique.
- **Boutons carte** : zoom +/− groupés dans une pilule ; barre de catégories verticale (bornes, parking, restauration) au-dessus du bouton de recherche dans les quatre variantes de layout navigation.
- **Identité** : barres d'outils bleu nuit, accent bleu électrique, surfaces et fonds Volt dans tous les écrans qui utilisent les couleurs sémantiques OM.

## 5. Écarts par rapport aux maquettes

| Maquette | Implémenté | Raison |
|---|---|---|
| En-tête « VoltNav » avec logo et menu | Absent | Chaque pixel vertical est pour la carte en conduite ; le menu reste dans le panneau inférieur. |
| Texte « Tourner à gauche » sous la distance | Distance seule + nom de la rue dans la carte du haut | Le moteur fournit la rue suivante, pas un libellé de manœuvre localisé ; la flèche porte déjà l'information. À ajouter si besoin (liste de chaînes par `CarDirection`). |
| Pastille vitesse sombre « 0 km/h » | Widget OM vitesse + panneau de limitation (blanc) | Le panneau blanc cerclé de rouge est le code routier, le plus lisible ; il porte aussi l'alerte de dépassement et radar. |
| Bouton « P », restauration, borne + recherche | Borne, parking, restauration ; recherche juste dessous | Identique sur le fond ; carburant, courses et DAB retirés de la barre (toujours accessibles par la recherche) : VoltNav vise les véhicules électriques. |
| « Vert menthe », pas de gris/orange | 9 couleurs demandées dans le cahier des charges (vert, gris, orange inclus) | Le texte de la demande prime sur l'image. |
| Option « Affichage 3D » | Absente | La voiture est toujours ombrée en 3D ; la perspective dépend déjà du réglage 3D existant d'Organic Maps. Un second interrupteur aurait été une option sans effet distinct. |
| « Icône sur la carte > » (ligne de navigation) | Sélecteur de style sur la même page | Un écran de moins, le choix reste visible avec l'aperçu. |
| Ligne batterie toujours visible | Visible seulement avec une lecture fraîche | Règle Volt : pas de donnée inventée. |
| Itinéraire très lumineux (glow) | Couleur plus vive et contour plus clair | Un vrai effet de lueur demanderait un nouveau shader de route. |

## 6. Fichiers modifiés

Nouveaux (Volt) :
- `docs/design/README.md`, `docs/design/IMPLEMENTATION_REPORT.md`, `docs/design/mockups/*.png`, `docs/design/renders/car-marker-offline.png`
- `tools/volt/vehicle_marker.py`, `data/symbols/default/car.obj`, `car_shadow.obj`, `car.png`
- `android/libs/ev/src/main/java/fr/hexoria/volt/ev/ui/VehicleAppearance.kt` + test
- `android/app/src/main/java/fr/hexoria/volt/app/VehicleAppearanceActivity.kt`, `VehicleAppearanceStore.kt`, `VehicleMarkerPainter.kt`, `VehicleMarkerView.kt`, `VoltNavBattery.kt`
- `res/values/volt_colors.xml`, `values-night/volt_colors.xml`, `volt_dimens.xml`, `volt_styles.xml`, `drawable/bg_volt_*.xml`, `drawable/ic_volt_*.xml`, `layout/volt_fragment_vehicle_appearance.xml`, `layout/volt_item_vehicle_color.xml`

Upstream modifiés (points d'accroche) :
- C++ : `libs/drape_frontend/drape_engine_params.hpp`, `arrow3d.hpp`, `arrow3d.cpp` ; `libs/map/framework.hpp`, `framework.cpp`
- JNI : `android/sdk/src/main/cpp/app/organicmaps/sdk/Framework.cpp`, `android/sdk/src/main/java/app/organicmaps/sdk/Framework.java`
- Java : `MwmApplication.java` (1 ligne), `SettingsPrefsFragment.java` (3 lignes), `NavMenu.java`, `SearchWheel.java` (réécrit, même API publique)
- Ressources : `values/colors.xml`, `values-night/colors.xml`, `values*/volt_strings.xml`, `xml/prefs_main.xml`, `AndroidManifest.xml`, `layout/layout_nav.xml`, `layout-land/layout_nav.xml`, `layout/layout_nav_top.xml`, `layout-land/layout_nav_top.xml`, `layout/layout_nav_bottom.xml`, `layout/layout_nav_bottom_numbers.xml`, `layout/map_buttons_zoom.xml`, `layout/map_buttons_search_frame.xml` (la variante `layout-h400dp` est supprimée), les quatre `map_buttons_layout_navigation.xml`
- Styles carte : `data/styles/vehicle/dark/colors.mapcss`, `style.mapcss` ; générés : `data/drules_vehicle.bin`, `data/drules_vehicle.txt`, `data/colors.txt`

## 7. Difficultés rencontrées

- **Pas de SDK Android dans l'environnement cloud** au départ : autorisation de `dl.google.com` et `jitpack.io`, puis installation de `platforms;android-37.0` et `build-tools;36.0.0`. Maven Central répond souvent 429 : les compilations ont été relancées en boucle avec moins de parallélisme.
- **Robolectric** ne peut pas télécharger ses images Android ici : le test `RouteElevationChartControllerTest` échoue pour cette seule raison (réseau), pas à cause du code.
- **Le NDK n'est pas installé** et le code C++ complet (APK) n'est compilé que par la CI GitHub. Côté C++, une vérification syntaxique (`g++ -fsyntax-only`, C++23) a été faite sur `arrow3d.cpp`, `backend_renderer.cpp` et `framework.cpp` ; le fichier JNI n'a pas pu l'être localement (en-têtes EGL absents).
- **Pas d'émulateur** : impossible de faire des captures de l'application. Le rendu du marqueur a été vérifié avec un petit rasteriseur Python qui reproduit le shader (éclairage + texture × couleur) : voir `renders/car-marker-offline.png`. Ce n'est pas une capture de l'application.
- Orientation de la texture : le moteur inverse V par défaut ; la texture est donc écrite avant de la voiture en haut, vérifié par le raisonnement sur le chargement PNG (ligne 0 = t 0), à confirmer à l'écran.

## 8. Résultats des tests

| Vérification | Résultat |
|---|---|
| `:libs:ev:testDebugUnitTest` (dont 5 nouveaux tests `VehicleAppearanceTest`) | ✅ |
| `:libs:ev:ktlintCheck`, `:libs:ev:detektCheck`, `:app:ktlintCheck`, `:app:detektCheck` | ✅ |
| `:app:compileGoogleDebugJavaWithJavac` (Java + Kotlin + ressources) | ✅ |
| `:app:testGoogleDebugUnitTest` sur `routing.*`, `widget.menu.*`, `maplayer.*` | 39/40 ✅ ; 1 échec réseau Robolectric (voir §7) |
| Syntaxe C++ (drape, map) | ✅ |
| APK complet `assembleGoogleDebug` (NDK) | Confié à la CI de la PR |
| Essai sur téléphone (S26 Ultra), Android Auto, voiture | ❌ Pas encore fait |

## 9. Tâches restantes

1. Installer l'APK de la CI et vérifier sur téléphone : orientation et taille de la voiture à tous les zooms, en 2D et en perspective, halo jour/nuit, chaque couleur, position périmée.
2. Captures jour/nuit, portrait/paysage, petit et grand écran, RTL ; vérifier que la barre de catégories ne chevauche rien sur les écrans de moins de 400 dp de haut.
3. Android Auto (DHU puis voiture) : marqueur, couleurs, lisibilité de la carte nocturne.
4. Redessiner les pictogrammes de manœuvre (`ic_turn_*`, `ic_roundabout_exit_*`) au trait Volt.
5. Libellé texte de la manœuvre (« Tourner à gauche ») si la contre-expertise le juge utile.
6. Pastille batterie et autonomie hors navigation ; prochain arrêt de recharge dans le panneau.
7. Style véhicule jour et styles « default » nuit à harmoniser avec la palette (seul le style véhicule nuit a été retravaillé).
8. Éventuellement une lueur réelle sur l'itinéraire (nouveau shader, à peser contre le coût de maintenance).
