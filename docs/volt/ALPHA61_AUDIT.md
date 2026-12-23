# Alpha 6.1 : audit du dépôt (23/12/2026)

Lecture du code, des tests, des PR et de la CI sur `claude/project-thread-gm7j0x` (`4c8e3505`) augmentée de la PR 108,
pas des seuls documents. Les écrans ont été jugés sur 1 748 rendus Robolectric produits par les suites du dépôt : ce sont
des rendus d'ordinateur, sans vraie carte, jamais une preuve de comportement sur téléphone. Pilote : fil « Préparer
l'Alpha 6.1 premium ».

Documents liés : [matrice](ALPHA61_FEATURE_MATRIX.md), [revue des écrans](ALPHA61_UX_REVIEW.md),
[design](ALPHA61_DESIGN.md), [plan](ALPHA61_PLAN.md), [dépendances](ALPHA61_DEPENDENCIES.md),
[essais](ALPHA61_TEST_PLAN.md).

## 1. Verdict

Le moteur est riche et bien testé sur ordinateur. Ce qui manque n'est pas une fonction de plus :

1. **la preuve** : sept grands chantiers de l'Alpha 6 n'ont été vus ni sur le S26, ni dans une voiture, et aucun écran
   Android Auto de l'Alpha 6 n'a été vu, même sur le DHU ;
2. **la hiérarchie** : beaucoup d'écrans montrent tout ce que l'app sait, avec la même force. Le conducteur doit chercher ;
3. **l'unité** : trois familles d'interface cohabitent (Organic Maps, VoltNav 2.0, lots Alpha 4 à 6).

La 6.1 doit donc retirer, regrouper et prouver, pas ajouter.

## 2. Mesures

| Sujet | Constat |
|---|---|
| Écart avec `main` | 5 178 fichiers, +548 757 / −58 489 lignes ; `main` (`89c4d363`) inchangée depuis l'Alpha 2 |
| Rythme | jusqu'à 344 commits par jour (17/12) et 297 le 22/12 |
| Tests `@Test` | 1 459 dans `libs/ev`, 399 dans `app`, 85 dans `libs/car` ; plus les tests C++ VoltNav |
| Textes | 1 911 chaînes en anglais, 1 898 en français ; 139 textes français de plus de 120 caractères, le plus long en a 702 |
| Fenêtres | 95 dialogues, 37 messages Toast, 6 Snackbar, 6 feuilles basses |
| Mise en page | 73 fichiers `volt_*` ; 13 tailles de texte écrites en dur ; 6 rayons d'angle différents |
| Android Auto | 9 382 lignes, aucun essai DHU ni voiture consigné pour l'Alpha 6 |

## 3. Blocages

| N° | Blocage | Preuve | Qui |
|---|---|---|---|
| B1 | Recherche jugée en échec sur le S26 avec `7f3d5f15` (liste et classement) ; correctifs intégrés, pas encore revus sur téléphone | `PROJECT_STATUS.md`, point du 23/12 | Application, Places |
| B2 | L'inscription ne s'ouvrait jamais seule dans l'APK privée : la condition exigeait une version sans mise à jour intégrée, vraie seulement pour la variante Google Play. Le serveur fermé n'y était pour rien | code de `VoltTesterWelcome.due()` avant la PR 108 | corrigé en Alpha 6 (PR 108), refait en 6.1 |
| B3 | Android Auto : rien n'a été vu, même sur le DHU | tableaux vides dans `ANDROID_AUTO.md` | Android Auto, puis Guillaume |
| B4 | Service testeurs en place mais fermé : l'inscription ne peut pas être essayée de bout en bout sur le S26 | `ALPHA6_RELEASE_GATES.md` | Guillaume (accord d'ouverture) |
| B5 | APK privées signées avec la clé de test publique : ne convient pas à une distribution, même restreinte | `UPDATES_KEYS.md` | Guillaume (clé définitive) |

## 4. Risques que personne ne porte

| N° | Risque | Proposition |
|---|---|---|
| R1 | **Aucun test C++ ne tourne en intégration continue.** Les workflows hérités sont désactivés ; seuls VoltNav Android, iOS et le site sont actifs. Une régression de la caméra ou de la recherche native ne serait vue qu'à la main | un travail limité aux suites `drape_frontend`, `map`, `routing`, `search` et `storage`, lancé seulement quand `libs/` change |
| R2 | Le lint Android a une vingtaine d'erreurs anciennes et ne bloque rien | figer une base (`lint-baseline.xml`), puis refuser toute nouvelle erreur |
| R3 | Aucune mesure de la recherche sur téléphone. Sur ordinateur : premier résultat p50 165 à 180 ms et p95 620 à 670 ms sur trois départements, p95 1 400 ms sur douze | mesurer sur le S26 avant de fixer l'objectif définitif |
| R4 | `main` n'est plus une référence utilisable : retour arrière seulement par étiquettes | après l'Alpha 6 validée, une fusion unique vers `main` avec l'accord de Guillaume |

## 5. Documents qui ne disent pas la vérité du code

| Document | Ce qu'il dit | Ce qui est |
|---|---|---|
| `ROADMAP.md`, `ALPHA6_RELEASE_GATES.md` | service testeurs « non déployé » | déployé et fermé depuis le 23/12 |
| `ALPHA6_RELEASE_GATES.md`, A3 | cartes 261223 « non publiées » | publiées, accès sans mot de passe limité à ce dossier |
| `ROADMAP.md` | s'arrête pour l'essentiel à la 4.5 et à la 5.1, avec des manques comblés depuis | à remplacer par la matrice 6.1 |
| `DECISIONS.md`, « limites connues » | « rien n'a été testé sur la voiture » | l'Alpha 5 a roulé avec S26, OBD2 et Android Auto |
| `IOS.md` | la compilation iOS n'a jamais tourné | la CI iOS est verte et l'app démarre sur simulateur |
| `ANDROID_AUTO.md` | tableau daté du 16/12 | l'Alpha 6 a changé les écrans depuis |
| `PROJECT_STATUS.md` | des colonnes « non » pour l'émulateur, contredites par le point du 23/12 | campagne faite sur `636e5db0` (8 parcours sur 10) |

Ces écarts sont signalés au fil Application, qui tient ces fichiers. Cette branche ne les modifie pas, pour ne pas gêner
l'intégration de l'Alpha 6.

## 6. Code présent mais sans appel trouvé

Ces noms n'apparaissent, hors tests, que dans leur propre fichier. À confirmer un par un avant tout retrait : un type peut
servir sans être nommé, et l'app iPhone (PR 88) peut utiliser une partie de `libs/ev`.

`EvAnnouncements`, `TripEnergyMonitor`, `SpeechRouter`, `UtteranceCache`, `SynthesisLatencyModel`, `VehicleChooser`,
`VersionChoice`, `RouteCardGrid`, `CompositeStationProvider`, `SimulatedVehicleDataProvider`, `TrafficOverlayHolder`,
`RouteEdge`, `RoadGraphView`, `SizeRestriction`, `InMemoryTrafficStore`, `Lambert93`, `GuidanceEnd`.

S'y ajoutent trois icônes et environ 70 textes, couleurs ou dimensions sans usage. Ces classes ont des tests, elles
donnent donc une impression de fonction livrée : `TripEnergyMonitor` et `EvAnnouncements` par exemple ne parlent jamais au
conducteur. Décision proposée : brancher ou retirer, pas garder.

## 7. Engagements non tenus à ce jour

- Compléments de recherche en ligne : l'interrupteur existe, aucun service n'est défini. À masquer tant qu'il n'y en a pas.
- Voix neuronale : codée et mise en pause, coupée par défaut.
- Relief affiché : retiré de la version Google Play, encodeur non écrit.
- Belgique et Luxembourg en cartes VoltNav : non commencés.
- Mesure des images par seconde de la carte sur téléphone : outil écrit (`tools/volt/perf/map_frames.py`), jamais utilisé avec un appareil.

## 8. Pull requests

Aucune n'est fermée ni fusionnée par cet audit.

| PR | Contenu propre | Avis |
|---|---|---|
| 108 | inscription visible dans l'APK privée | à prendre dans l'Alpha 6 ; déjà contenue ici |
| 88 | iPhone | après l'Alpha 6 Android |
| 76, 70 | outils Places (77 commits) et Cartes (116) | outils seulement, après la campagne |
| 75 | site (33) | suit l'ouverture du service testeurs |
| 69 | intégration | base de tout le reste |
| 68, 50 | 1 et 2 commits propres | à récupérer avant toute fermeture |
| 59, 71 | entièrement contenues ailleurs | fermeture possible, avec l'accord de Guillaume |

## 9. Ce que cette branche change déjà

- Premier démarrage : trois écrans avant la carte, sans fenêtre posée dessus (voir le [plan](ALPHA61_PLAN.md), lot 1).
- Écran du véhicule : les explications s'ouvrent à la demande, la fourchette reste visible ; le titre convient aussi à une
  voiture essence.
- Un niveau de batterie saisi récemment n'est plus affiché en orange. L'orange est gardé pour un niveau ancien, inconnu ou
  simulé. L'origine (« Saisi il y a 15 min ») reste écrite.

Niveau de preuve : tests automatiques et rendus d'ordinateur. Rien de tout cela n'a encore tourné sur un émulateur ni sur
le S26.
