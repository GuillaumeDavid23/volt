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

Première version (PR initiale) :

| Vérification | Résultat |
|---|---|
| `:libs:ev:testDebugUnitTest` (dont 5 nouveaux tests `VehicleAppearanceTest`) | ✅ |
| `:libs:ev:ktlintCheck`, `:libs:ev:detektCheck`, `:app:ktlintCheck`, `:app:detektCheck` | ✅ |
| `:app:compileGoogleDebugJavaWithJavac` (Java + Kotlin + ressources) | ✅ |
| `:app:testGoogleDebugUnitTest` sur `routing.*`, `widget.menu.*`, `maplayer.*` | 39/40 ✅ ; 1 échec réseau Robolectric (voir §7) |
| Syntaxe C++ (drape, map) | ✅ |
| APK complet `assembleGoogleDebug` (NDK), CI « Debug APK (google, arm64) » | ✅ sur `e049bc9f` |
| Essai sur téléphone (S26 Ultra), Android Auto, voiture | ❌ Pas encore fait |

Après les corrections de la contre-expertise : voir §10.4.

## 9. Tâches restantes

1. Dérouler la checklist [`DEVICE_TEST_CHECKLIST.md`](DEVICE_TEST_CHECKLIST.md) sur téléphone, DHU puis voiture.
2. Redessiner les pictogrammes de manœuvre (`ic_turn_*`, `ic_roundabout_exit_*`) au trait Volt.
3. Batterie au prochain arrêt de recharge : il faut la distance jusqu'au prochain point intermédiaire, que `RoutingInfo` ne donne pas (nouvelle donnée à exposer par le moteur).
4. Pastille batterie et autonomie hors navigation.
5. Style véhicule jour et styles « default » nuit à harmoniser avec la palette (seul le style véhicule nuit a été retravaillé).
6. Éventuellement une lueur réelle sur l'itinéraire (nouveau shader, à peser contre le coût de maintenance).

## 10. Corrections après la contre-expertise ChatGPT (verdict « GO sous conditions », 8,3/10)

L'architecture validée n'a pas été remise en cause : mêmes points d'accroche, même `Arrow3dCustomDecl`, même design system. Chaque point est repris ci-dessous avec ce qui a été fait, ce qui reste à vérifier sur appareil et, le cas échéant, le désaccord argumenté.

### 10.1 P1 : fiabilité des informations énergétiques

| Point | Correction | Fichiers |
|---|---|---|
| Estimation négative arrondie à 0 % | Le déficit n'est plus jamais ramené à 0 %. Nouveau type `ArrivalEstimate` : `Ok` (≥ 15 %), `Low` (0 à 15 %), `Insufficient` (valeur négative conservée), `ChargingPlanned`. Le seuil de 15 % est celui de la réserve à destination du planificateur (`PlannerPreferences.arrivalMinSocPercent`), pour que l'alerte et le planificateur disent la même chose. | `libs/ev/.../ArrivalEstimate.kt`, `VoltVehicle.kt` |
| Alerte d'autonomie insuffisante | Téléphone : la ligne batterie passe en rouge (fond, icône, texte) avec « Autonomie insuffisante : il manque N % (estimation) », N arrondi au supérieur et au moins 1 %. Ambre pour une arrivée sous 15 %. Android Auto : « 62 % → ⚠ −12 % » avec un vrai signe moins. | `VoltNavBattery.kt`, `NavMenu.java`, `bg_volt_battery_{low,alert}.xml`, `VoltCarUi.java` |
| Cohérence avec les arrêts de recharge planifiés | L'ancienne estimation ignorait les recharges : avec des arrêts Volt devant soi, elle annonçait un déficit alors que le plan était faisable. Désormais, tant qu'un arrêt Volt non franchi reste sur l'itinéraire, le panneau affiche « Recharge prévue sur le trajet » (Android Auto : « → ⚡ ») et aucun chiffre. Les arrêts Volt sont reconnus par leur préfixe « ⚡ » (`ChargingStopMarks`), les arrêts ajoutés par l'utilisateur ne sont pas touchés. | `ChargingStopMarks.kt`, `VoltRouteCharging.kt`, `VoltNavBattery.kt`, `VoltCarUi.java` |
| Valeurs non finies, hors limites, simulation | Distance ou durée NaN, infinie ou négative : aucune estimation. Résultat non fini : rien. Valeur d'arrivée supérieure au SoC actuel (impossible avec le modèle) : plafonnée. Le SoC hors 0 à 100 était déjà refusé par `BatteryState`. Données simulées : préfixe « [SIMULATION] » / « SIM » conservé sur toutes les variantes, y compris l'alerte. | `VoltVehicle.arrivalSocPercent`, tests |

Désaccord partiel : un pourcentage « au prochain arrêt de recharge » serait plus utile que « Recharge prévue », mais il demande la distance jusqu'au prochain point intermédiaire, que le moteur n'expose pas à Android. Plutôt qu'une approximation à vol d'oiseau présentée comme une estimation de trajet, aucun chiffre n'est affiché (tâche 3 du §9).

Limite connue : si l'utilisateur ajoute lui-même une borne comme étape, Volt ne sait pas qu'il compte y recharger et peut afficher « Autonomie insuffisante » vers la destination. C'est le comportement prudent.

### 10.2 P2 : rendu cartographique et robustesse

| Point | Correction ou vérification |
|---|---|
| Halo si position GPS périmée | Le halo n'est plus dessiné quand la position est périmée ; la carrosserie prend déjà la couleur « obsolète » du style. `arrow3d.cpp`. |
| Contraste de toutes les couleurs, jour et nuit, avec ou sans halo | Ajout d'un contour fin (« keyline ») autour de tout marqueur à couleur personnalisée, choisi par le moteur selon le thème de la carte : bleu nuit `#141C28` sur la carte de jour, blanc bleuté `#E8F0FA` sur la carte de nuit. Il remplace le contour blanc d'origine, qui ne s'affichait qu'en navigation et disparaissait sur fond clair. Contrastes calculés (WCAG) ci-dessous. L'aperçu des paramètres dessine le même contour. |
| Pas de reconstruction du maillage au changement de couleur | Avant : tout changement de couleur ou de halo relisait l'OBJ et le PNG, invalidait la texture et recréait le maillage. Maintenant le backend compare la géométrie (`HasSameArrow3dGeometry`) ; si seuls couleur et halo changent, il envoie `UpdateArrow3dColorsMessage` au thread de rendu, qui recolore l'`Arrow3d` existant. Le drapeau de contour ne dépend plus du halo (JNI), donc activer ou couper le halo est aussi une simple recoloration. |
| Rotation, orientation, ancrage, stabilité au zoom | Vérifié dans le code : la voiture passe par la même `CalculateTransform` que la flèche d'origine (azimut + angle de la carte, échelle interpolée entre les zooms), l'avant du maillage est +y comme la flèche. L'arrière de la voiture descend à −1,10 unité contre −1,00 pour la flèche ; le décalage de position en navigation réserve 1,2 unité (`GetMaxBottomSize`), la voiture et son contour y tiennent. Constat en passant : `m_offset` de `Arrow3dCustomDecl` est appliqué après la rotation (donc en repère écran, contrairement au commentaire) ; il n'est pas utilisé pour recentrer la voiture. À confirmer à l'écran (checklist). |
| Persistance après recréation du moteur | `Framework` conserve la déclaration et la passe à `DrapeEngine::Params` à chaque création du moteur. Le chemin rapide met aussi à jour les données préchargées du backend, si bien qu'un `RecacheMapShapes` ultérieur (changement de style, perte de contexte) garde la couleur choisie. Le message de recoloration suit le `MapShapes` éventuellement en attente dans la même file, donc pas de course. |
| Batterie périmée sans déplacement | Le panneau n'était mis à jour qu'à chaque information de guidage. La ligne batterie se réévalue toutes les 15 s tant que la navigation est active ; Android Auto reconstruit sa barre d'actions toutes les 30 s (« 62 % ? » sans flèche d'arrivée dès que la lecture a plus de 2 min). |

Contraste (rapport WCAG) avec les fonds de carte véhicule `#E3E1D2` (jour) et `#0B1220` (nuit) :

| Couleur | Carrosserie / fond jour | Carrosserie / fond nuit | Carrosserie / contour jour | Carrosserie / contour nuit |
|---|---|---|---|---|
| Bleu électrique | 2,58 | 5,52 | 5,05 | 2,95 |
| Blanc | 1,19 | 16,99 | 15,54 | 1,04 |
| Noir | 8,70 | 1,64 | 1,50 | 9,96 |
| Gris | 2,30 | 6,18 | 5,65 | 2,64 |
| Rouge | 3,48 | 4,09 | 3,74 | 3,99 |
| Vert | 1,63 | 8,73 | 7,98 | 1,87 |
| Jaune | 1,23 | 11,58 | 10,59 | 1,41 |
| Orange | 1,98 | 7,18 | 6,56 | 2,27 |
| Violet | 3,22 | 4,42 | 4,04 | 3,69 |

Le contour lui-même contraste à 13,0 (jour) et 16,3 (nuit) avec le fond, quelle que soit la couleur, halo ou non. Pour chaque couleur et chaque thème, la carrosserie se détache d'au moins 3,48:1 soit du fond, soit du contour. Le cas le plus faible, le rouge, reste au-dessus de 3:1 des deux côtés.

### 10.3 P2 : UX et accessibilité

| Point | Constat et correction |
|---|---|
| Chevauchements panneaux / catégories / commandes | Calcul : la pastille verticale (3 × 52 dp + séparateurs) au-dessus du bouton de recherche demande environ 220 dp, plus la marge haute (72 dp) et le panneau bas (80 sp). Sur un téléphone en paysage (hauteur < 400 dp), elle montait dans la carte de manœuvre. En paysage court, les catégories passent en ligne à droite du bouton de recherche (`volt_map_buttons_search_row.xml`, mêmes identifiants). Le portrait et les grands paysages gardent la colonne. |
| Grandes polices | La ligne batterie avait une hauteur fixe : elle a maintenant une hauteur minimale, des marges verticales et deux lignes possibles (le message d'alerte français est long). Les valeurs du panneau (arrivée, durée, distance) restent en `sp` sur une ligne : à 1,3× elles tiennent sur 360 dp de large selon le calcul, au-delà c'est à vérifier à l'écran. Pas de passage en `dp` : ce serait ignorer le réglage d'accessibilité du conducteur. |
| Zones sécurisées | Inchangé depuis la PR : le cadre de rue reçoit les insets système, les colonnes de boutons gardent leurs marges. À vérifier sur écran à encoche et en navigation gestuelle. |
| Zones tactiles et accessibilité | Boutons de carte et de catégories 52 dp, tuiles de couleur 64 dp, réglages ≥ 72 dp, ligne batterie ≥ 52 dp : tous au-dessus de 48 dp. Les catégories ont une description et l'état « sélectionné » (lu par TalkBack). La carte de manœuvre porte maintenant une description lue par TalkBack (« Tournez à droite, dans 300 m »). |
| Recherche de bornes | Le bouton envoie « Charging station » / « Borne de recharge », synonymes exacts du groupe `@charging_station` de `data/categories.txt` ; l'anglais est toujours reconnu par le moteur (`Processor::GetCategoryLocales`), donc la catégorie marche quelle que soit la langue. Elle interroge les **données OpenStreetMap des cartes téléchargées**, pas le pack IRVE. Ce groupe comprend aussi les bornes pour vélos. Le pack IRVE ne sert qu'au planificateur d'arrêts ; l'afficher dans la recherche relève du chantier IRVE parallèle, non touché ici. |

### 10.4 P3 et validation

- **Instructions textuelles localisées** : faites (anglais, français ; les autres langues retombent sur l'anglais). Lues par TalkBack sur la carte de manœuvre et affichées à la place de la rue quand la prochaine route n'a pas de nom. Je n'ai pas ajouté de ligne de texte permanente : la carte de manœuvre et la rue disent déjà l'essentiel, et une ligne de plus réduirait la carte.
- **Carte de jour et pictogrammes de manœuvre** : reportés (§9). Désaccord de priorité : ce sont des changements visuels larges (style généré, 30 pictogrammes) qui méritent leur propre PR et des captures sur appareil, alors que les corrections ci-dessus touchent la sécurité de l'information.
- **Priorité à la carte** : aucune nouvelle surface permanente ; la ligne d'alerte remplace la ligne batterie existante.
- **Chantier IRVE** : non touché (`IrvePack`, `IrveCsv`, `IrvePackStore`, `tools/volt/irve_pack.py` inchangés). Seul le titre des arrêts ajoutés passe par `ChargingStopMarks.title`, au texte identique.
- **Fusion** : la PR n'est pas fusionnée.

Résultats après corrections :

| Vérification | Résultat |
|---|---|
| `:libs:ev:testDebugUnitTest` dont 8 nouveaux tests `ArrivalEstimateTest` | ✅ |
| ktlint et detekt (`libs:ev`, `app`) | ✅ |
| `:app:compileGoogleDebugJavaWithJavac`, `:libs:car:compileDebugJavaWithJavac` | ✅ |
| `:libs:car:testDebugUnitTest` | 4/5 ✅ ; 1 échec de téléchargement Robolectric (réseau). Les tests de cycle de vie ont détecté une régression (gestionnaire non créé quand l'écran est rejeté), corrigée. |
| `:app:testGoogleDebugUnitTest` (suite complète) | 156/162 ✅ ; les 6 échecs sont tous `MavenArtifactFetcher` (téléchargement Robolectric), à confirmer par la CI |
| Syntaxe C++ (`arrow3d`, `backend_renderer`, `frontend_renderer`, `my_position*`, `message`) | ✅ |
| APK complet (NDK) et tests Robolectric | CI de la PR, résultat reporté dans la PR |
| Téléphone, Android Auto, voiture | ❌ Pas fait. Checklist : [`DEVICE_TEST_CHECKLIST.md`](DEVICE_TEST_CHECKLIST.md) |

### 10.5 Plantage au lancement du premier APK de la PR

Guillaume a installé l'APK du premier build de la PR sur son téléphone : l'app se fermait à l'ouverture de la carte. Cause, trouvée par relecture du code : le marqueur voiture est le premier marqueur **texturé** jamais utilisé sur Android (Organic Maps ne s'en sert que sur iOS, en Metal). L'ombre, le halo et le contour réutilisaient l'état de rendu de la carrosserie, qui porte la texture `u_colorTex`. Sous Vulkan, `ApplyTextures` lie toutes les textures de l'état et vérifie par `CHECK` que le programme les déclare ; `Arrow3dShadow` et `Arrow3dOutline` n'en déclarent aucune, d'où l'arrêt au premier rendu. Correctif : un état sans texture pour ces trois passes (`arrow3d.cpp`, commit `3771137d`). La CI ne pouvait pas le voir (pas de rendu Vulkan en CI). À confirmer sur le téléphone.


## 11. Passe de finitions visuelles (retour d'essai sur le S26 Ultra)

Contexte : Guillaume a confirmé que l'interface démarre correctement sur le Samsung Galaxy S26 Ultra après le correctif Vulkan, puis a demandé 11 finitions. L'architecture n'a pas changé : mêmes programmes graphiques, même chemin de rendu du marqueur, aucun shader modifié (donc pas de régénération des paquets SPIR-V ni Metal), tout reste hors ligne.

| # | Demande | Ce qui a été fait | Fichiers |
|---|---|---|---|
| 1 | Voiture 3D modernisée | Nouveau maillage « crossover électrique » (2 240 triangles) : carrosserie arrondie, passages de roue marqués, cabine en retrait, pare-brise et toit vitré panoramique, lunette, montant B. Une texture peinte par couleur (`car_<couleur>.png`, 9 fichiers) avec phares LED blancs en biseau, barre lumineuse avant, feu arrière rouge traversant. | `tools/volt/vehicle_marker.py`, `data/symbols/default/car*` (obj, png), JNI `nativeSetVehicleMarker` |
| 2 | Halo réduit, contour fin, taille selon le zoom | Halo à l'échelle 1,0 (au lieu de 1,15) et alpha 0x38/0x30 (au lieu de 0x73/0x66). Contour à 1,035 au lieu de 1,06, un peu plus transparent. En 2D, la voiture passe de 75 % de sa taille au zoom 10 à 100 % au zoom de navigation ; en perspective, plafond 1,9× au lieu de 2,2×. La flèche classique n'est pas concernée. | `arrow3d.cpp`, `VehicleAppearance.kt`, `VehicleMarkerPainter.kt` |
| 3 | Styles jour et nuit harmonisés | Une palette nuit commune aux styles « défaut » et « véhicule » : fond marine #0B1220, routes en gris ardoise (#5E6B7E pour les grands axes jusqu'à #343D4C pour les rues), végétation vert sombre désaturé, bâtiments bleu nuit ; plus aucune teinte brune ou orange. Palette jour commune : fond gris froid #EDF0F3, verts tilleul, grands axes jaune doré. Itinéraire nocturne #1E9BFF. | `data/styles/{default,vehicle}/{light,dark}/colors.mapcss`, `default/dark/style.mapcss`, fichiers régénérés (commit séparé) |
| 4 | Compteur de vitesse sombre | La moitié « vitesse actuelle » et le fond commun suivent les jetons Volt (`volt_surface_high`, `volt_on_surface`, `volt_warning`) : ardoise #1A2537 et texte clair la nuit, blanc le jour. L'alerte de dépassement garde le fond rouge. Le panneau de limitation (disque blanc, couronne rouge, chiffres noirs, carré américain) n'est pas touché. | `volt_styles.xml` (`Volt.CombinedSpeedView`), `layout*/layout_nav_top.xml` |
| 5 | Instruction écrite sous la distance | Ligne « Tournez à droite », « Prenez la 2e sortie »… sous la distance, une ligne, 200 dp maximum, coupée par « … ». Affichée seulement si l'écran fait au moins 560 dp de haut (portrait de téléphone, tablettes), et masquée quand la route n'a pas de nom puisque la carte de rue montre déjà cette instruction. | `layout*/layout_nav_top.xml`, `values*/volt_bools.xml`, `NavigationController.java` |
| 6 | Pictogrammes de manœuvre | 12 pictogrammes vectoriels redessinés (tout droit, gauche/droite légère, normale, serrée, demi-tour, sorties d'autoroute, arrivée en drapeau) : traits arrondis, pointe pleine adoucie, même grille et même graisse que les ronds-points existants. Générés par script dans `drawable-anydpi`, ils remplacent les bitmaps du SDK dans l'app et la notification de navigation. Ronds-points : dessins vectoriels existants conservés. Aperçu : [`renders/maneuver-icons.png`](renders/maneuver-icons.png). | `tools/volt/maneuver_icons.py`, `android/app/src/main/res/drawable-anydpi/` |
| 7 | Contours plus fins | Bordure des cartes et boutons 0,75 dp (au lieu de 1 dp), bordure d'accent 1 dp (au lieu de 1,5 dp), couleurs de bordure moins opaques (nuit : #A6304259 au lieu de #FF26354A). | `volt_dimens.xml`, `values*/volt_colors.xml` |
| 8 | Bornes en vert énergie | Le raccourci bornes est toujours teinté `volt_energy` (vert batterie), actif ou non. | `SearchWheel.java`, `map_buttons_search_frame.xml`, `volt_map_buttons_search_row.xml` |
| 9 | Bulles de durée des alternatives | Pastilles arrondies : itinéraire suivi en bleu Volt avec texte blanc et fin liseré blanc ; alternatives en ardoise sombre avec texte clair et liseré gris bleu ; texte 11 au lieu de 10, liseré 1,5 au lieu de 2. Couleurs indépendantes du thème, lisibles sur la carte de jour comme de nuit. | `libs/map/routing_mark.cpp` |
| 10 | FPS et V.Scale masqués | Le libellé n'est plus affiché par défaut dans les builds de débogage ; `?debug-info` l'affiche toujours. | `frontend_renderer.cpp` |
| 11 | Lisibilité paysage et petits écrans | Revue statique des gabarits : sur un téléphone de 360 dp de large, carte de manœuvre (pictogramme 52 dp, distance 32 sp) et compteur pouvaient se chevaucher avec une distance longue (« 12,5 km »). Sous 400 dp de plus petite largeur, pictogramme 44 dp et distance 28 sp. En paysage de téléphone, l'instruction écrite reste masquée pour garder la hauteur de carte. | `values*/volt_dimens.xml`, `volt_styles.xml` |

Écarts et limites, à dire clairement :

- **Changement de couleur de la voiture** : les feux distinctifs sont peints dans la texture, donc une texture par couleur. Changer de couleur recharge désormais la texture (comme un changement de modèle) ; activer ou couper le halo reste une mise à jour de couleur sans rechargement. Une teinte par shader aurait évité ce rechargement mais aurait demandé de modifier les shaders et de régénérer les paquets Vulkan et Metal, ce que la consigne excluait.
- **Style « randonnée » (outdoors)** : régénéré mais pas re-teinté ; il n'est pas utilisé en navigation voiture.
- **Android Auto** : le marqueur, les styles de carte et les bulles passent par le même moteur et devraient suivre ; les pictogrammes et le compteur sont propres à l'écran du téléphone. Rien n'a été vérifié sur DHU ni en voiture.
- **Lisibilité (point 11)** : revue des gabarits et calcul des largeurs, pas de capture sur appareil. Les écrans de 320 dp de large restent serrés.
- **Captures** : le rendu hors ligne de la voiture est mis à jour ([`renders/car-marker-offline.png`](renders/car-marker-offline.png)) ; il n'y a pas de capture de l'app, faute de NDK dans l'environnement cloud.

Vérifications :

| Vérification | Résultat |
|---|---|
| `:libs:ev:testDebugUnitTest`, ktlint et detekt (`libs:ev`, `app`) | ✅ |
| `:app:compileGoogleDebugJavaWithJavac` | ✅ |
| Syntaxe C++ (`arrow3d.cpp`, `routing_mark.cpp`) et clang-format | ✅ |
| Génération des styles (`generate_drules.sh`) | ✅ |
| APK complet (NDK) et tests Robolectric | CI de la PR |
| Téléphone, Android Auto, voiture | ❌ Pas fait. Points ajoutés à [`DEVICE_TEST_CHECKLIST.md`](DEVICE_TEST_CHECKLIST.md) §6 |
