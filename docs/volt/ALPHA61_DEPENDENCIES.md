# Alpha 6.1 : dépendances entre fils (23/12/2026)

Règle : un fichier, un responsable à la fois. Ce fil ne refait pas ce qu'un autre termine.

## 1. Qui fait quoi

| Fil | Fournit à la 6.1 | Reçoit | Ne pas toucher |
|---|---|---|---|
| Assembler et livrer l'app Android | Alpha 6 acceptée, APK, file de l'émulateur, `PROJECT_STATUS.md` | cette branche après acceptation, écarts des documents | — |
| Préparer les testeurs et Google Play | service, contrat d'inscription, relecture du lot 1 | écrans du premier démarrage | base de données, textes juridiques |
| Rendre la carte fluide et moderne | lot 7, mesure des images | cahier de rendu | `drive_camera`, shaders, styles |
| Améliorer la recherche | classement, corpus, stabilité | nouvelle présentation | `SearchFragment` pendant l'Alpha 6 |
| Consommation, autonomie et énergie | chiffres et leur origine | écran véhicule allégé | modèle énergétique |
| Améliorer Android Auto et la voix | session DHU, lot 6 | mêmes composants et couleurs | `libs/car` |
| Produire les cartes et les itinéraires | étude des hauteurs BD TOPO | besoin d'affichage | génération en cours |
| Créer l'app iPhone et CarPlay | — | `FirstRun` dans `libs/ev`, règle de couleur du niveau | — |
| Gérer le site web officiel | page d'invitation | mêmes mots que l'app | — |

## 2. Fichiers partagés

| Fichier | Utilisé par | Règle |
|---|---|---|
| `RoutingPlanFragment`, `VoltCompactPanel`, panneaux de guidage | Alpha 6 (PR 106), puis lot 3 | aucun changement 6.1 avant l'acceptation de l'Alpha 6, sauf le rangement des modes dans « Options » : petit commit isolé sur la branche 6.1, annulable |
| `SearchFragment` | Alpha 6, puis lot 4 | idem |
| `SplashActivity`, `MwmActivity` | lot 1 | trois crochets courts, listés dans `ARCHITECTURE.md` |
| `VoltTesterActivity`, `volt_screen_testers.xml` | Testeurs (PR 108) et lot 1 | la PR 108 passe d'abord ; le lot 1 la contient |
| `VoltNearbyMapsActivity` | Testeurs (PR 115) et lot 1 | à la reprise de la PR 115 : fermeture du premier lancement gardée, sa progression sur place sinon, et `VoltOfflineCard` à l'étape des cartes |
| `VoltVehicleActivity` | Énergie et lot 1 | présentation seulement, aucun calcul modifié |
| `route.fsh.glsl` et sa version Metal | lot 7 | les deux dans la même PR |

## 3. Ordre de fusion

1. PR 108 dans l'intégration, pour l'Alpha 6.
2. Alpha 6 figée et étiquetée par le fil Application.
3. Cette branche reprend l'intégration, sans réécriture d'historique.
4. Lot 1 fusionné seul, puis un lot par PR.
5. PR 75 (site) en même temps que l'ouverture du service testeurs. PR 88, 76 et 70 suivent leur propre ordre.

## 4. Dépendances extérieures

| Dépendance | Sans elle |
|---|---|
| Essai S26 de Guillaume | niveau 7 impossible, la 6.1 n'est pas proposée |
| Essai voiture et Android Auto | niveau 8 impossible |
| Ouverture du service testeurs | l'inscription reste au niveau 6 |
| PC de Guillaume (émulateur, DHU) | l'Alpha 6 passe d'abord ; la 6.1 attend son tour |
| Clé de signature définitive | aucune remise à un proche |
