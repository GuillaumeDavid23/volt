# Alpha 6.1 : matrice des fonctions (23/12/2026)

Le niveau indiqué est le **plus haut prouvé**, pour l'état actuel du code. Une ancienne validation en voiture ne vaut plus
quand la fonction a été réécrite depuis.

| Niveau | Sens |
|---|---|
| 0 Absente | rien dans le code |
| 1 Prototype | essai isolé ou étude |
| 2 Codée | écrite, pas dans la branche commune |
| 3 Intégrée | dans la branche commune |
| 4 Compilée | dans une APK produite |
| 5 Tests auto | tests JVM, Robolectric, C++ ou banc |
| 6 Émulateur | vue sur émulateur Android (ou DHU) |
| 7 Téléphone | vue sur le S26 |
| 8 Voiture | validée en roulant, et dans Android Auto si elle y existe |

La colonne « 6.1 » donne le niveau à atteindre avant de proposer la 6.1.

| Fonction | Niveau | Preuve et limite | 6.1 |
|---|---|---|---|
| **Carte et navigation** | | | |
| Navigation de base, guidage, recalcul | 8 | essais réels Alpha 5 ; l'Alpha 6 a changé caméra et panneaux, à revoir | 8 |
| Reprise après fermeture | 6 | réécrite par la PR 106, en vérification | 8 |
| Trajet entier cadré avec le panneau ouvert | 6 | PR 106, en vérification | 7 |
| Suivi à 60 images/s et caméra selon la vitesse | 5 | tests C++ et rendus d'ordinateur ; compilé dans les APK du 23/12, fluidité jamais mesurée | 8 |
| Thèmes Clarté, Graphite, Nature | 5 | rendus d'ordinateur | 7 |
| Bâtiments 3D | 5 | hauteur réelle connue pour 0,2 à 2 % des bâtiments | 7 |
| Mode dégradé automatique | 5 | quatre paliers dans le moteur, jamais observés sur un appareil | 7 |
| Relief affiché | 1 | encodeur non écrit | hors 6.1 |
| **Recherche** | | | |
| Recherche hors ligne unifiée | 7, en échec | mauvais classement et liste défilée sur `7f3d5f15` ; correctifs intégrés, à revoir | 8 |
| Compléments en ligne | 3 | aucun service défini, coupé | masquée |
| Dictée dans Android Auto | 5 | échec en voiture sur l'Alpha 5, réécrite depuis | 8 |
| **Énergie** | | | |
| Estimation à l'arrivée, électrique | 5 | Alpha 5 : 40,8 % réels pour 40,9 % prévus sur un trajet ; moteur modifié depuis, rejoué sur 5 trajets réels | 8 |
| Arrêts de recharge | 6 | campagne sur `636e5db0` ; disponibilité temps réel inconnue et annoncée comme telle | 8 |
| Recharge proposée en route | 5 | tests | 7 |
| Essence, diesel, hybride | 5 | aucun vrai véhicule essayé | 7, « estimation » affichée |
| Prix des carburants | 5 | collecte serveur non activée | 7 si activée |
| **OBD2** | | | |
| Lecture e-208, adaptateur Bluetooth LE | 8 | essais réels Alpha 5 | 8 |
| Reconnexion automatique | 5 | protocole écrit, à dérouler sur le S26 | 8 |
| Essence et diesel | 5 | simulateur seulement | hors 6.1 |
| **Android Auto** | | | |
| Affichage du guidage | 8 pour l'Alpha 5 ; 5 pour l'Alpha 6 | rien vu depuis la réécriture | 8 |
| Véhicule, questions, événements | 5 | tests JVM | 8 |
| **Voix** | | | |
| Voix du système | 8 | essais réels | 8 |
| Voix neuronale | 5 | en pause, coupée | hors 6.1 |
| **Trafic** | | | |
| Événements Bison Futé affichés | 5 | relais en service ; aucune vitesse dans la source | 7 |
| Itinéraire tenant compte du trafic | 2 | calcul parallèle seulement | hors 6.1 |
| **Premier démarrage et testeurs** | | | |
| Trois écrans avant la carte | 5 | cette branche | 7, vu par Guillaume |
| Inscription sur invitation | 6 | essayée contre un serveur local ; vrai service fermé | 7, vue par Guillaume |
| Partages facultatifs, retrait, suppression | 6 | seconde APK de l'Alpha 6 | 7 |
| **Hors ligne et livraison** | | | |
| Téléchargement des cartes VoltNav | 6 | reprise et fichier abîmé vérifiés ; stockage plein non testé | 7 |
| Cartes proposées autour de la position | 5 | tests | 7 |
| Mise à jour intégrée | 5 | clé définitive absente | 7, après accord |
| Variante Google Play | 4 | signature et console à faire | 6 |
| **Autres** | | | |
| iPhone | 4 | CI verte, simulateur seulement (PR 88) | hors 6.1 |
| CarPlay | 0 | étude | hors 6.1 |
| Site | en ligne | nouvelle politique en attente d'accord (PR 75) | avec les testeurs |

Sources : code et tests du dépôt, [`PROJECT_STATUS.md`](PROJECT_STATUS.md), [`ALPHA6_PLAN.md`](ALPHA6_PLAN.md),
[`TESTERS.md`](TESTERS.md). Les niveaux 6 à 8 reprennent les comptes rendus consignés par les autres fils ; cet audit ne les
a pas rejoués.
