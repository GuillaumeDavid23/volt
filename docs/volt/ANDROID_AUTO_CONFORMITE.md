# Android Auto : dossier de conformité pour Google

État au 01/01/2027, VoltNav 6.3. Base : [qualité des apps pour voitures](https://developer.android.com/docs/quality-guidelines/car-app-quality) (page mise à jour le 11/12/2026, relue le 01/01/2027), [règles des templates](https://developer.android.com/training/cars/apps/library/template-restrictions), [navigation](https://developer.android.com/training/cars/apps/navigation).

Trois niveaux de preuve, à ne pas confondre :

- **Codé** : le code répond au critère, et les tests automatiques cités passent.
- **Voiture simulée** : vu sur l'émulateur Android Automotive avec l'hôte de templates de Google, sur trois écrans (`CAR_TESTS.md`). Ce n'est pas Android Auto.
- **DHU** : vu sur le simulateur officiel d'Android Auto, relié à un vrai téléphone.

**Aucune version n'a encore été vue sur le DHU avec ce protocole, ni validée en voiture.** Le dossier ne sera complet qu'avec les captures du DHU, puis l'essai en voiture.

| Critère | Demande de Google | État | Où | À montrer |
|---|---|---|---|---|
| NF-1 | Guidage pas à pas | Voiture simulée (6.3) | `NavigationScreen` | capture de guidage |
| NF-2 | Seule la carte est dessinée par l'app ; consignes, voies, image d'embranchement et arrivée dans le template | Voiture simulée (6.3). L'arrivée (heure, durée, distance) est toujours donnée à la carte de Google (`setDestinationTravelEstimate`) ; l'ancien cadre dessiné par VoltNav est supprimé, sans interrupteur pour le remettre. Dans la zone libre : vitesse, zones de danger et batterie à l'arrivée, des informations en plus utiles à la conduite | `NavigationScreen`, `Renderer`, `VoltTripBadgesView` | capture avec panneau de vitesse |
| NF-3 | Notifications de guidage | Codé : catégorie navigation, permanente, extension voiture | `VoltNavigationNotification`, `CarAppServiceBase` | autre app au premier plan, guidage visible |
| NF-4 | Prochaine manœuvre envoyée au combiné | Codé | `NavigationScreen.updateTrip` | combiné de la voiture |
| NF-5 | Se taire quand une autre app guide | Codé | `NavigationScreen.onStopNavigation` | lancer Waze ou Maps pendant un guidage |
| NF-6 | Répondre aux demandes de navigation des autres apps | Codé, tests `IntentUtilsTest`, `CarAppSessionReadinessTest` | `IntentUtils`, `CarAppSessionBase`, manifeste | « navigue vers… » à l'assistant, VoltNav fermé puis ouvert |
| NF-7 | Mode de simulation | Codé (`AUTO_DRIVE`) | `NavigationScreen.onAutoDriveEnabled` | commande `dumpsys` du guide |
| NF-9 | Carte sur le combiné (facultatif) | Non fait, facultatif | | |
| MR-1, TH-1 | Carte claire ou sombre selon la voiture | **Corrigé le 01/01** : la carte pouvait redevenir claire la nuit quand l'écran était redessiné. Voiture simulée : sombre puis claire sur les trois écrans, contrôlé à chaque essai. Tests `ThemeUtilsTest`, `CarAppSessionReadinessTest` | `ThemeUtils`, `CarAppSessionBase` (voiture) | étape 24 de la séance DHU |
| VD-1 | Icônes et couleurs lisibles | Codé, test `everyIconStaysReadableOnALightHost` | `VoltCarIcons` | jour et nuit |
| AC-1 | Cinq écrans au plus, sans plantage | **Corrigé le 25/12**, voir plus bas | `VoltCarSteps`, `PlaceScreen` | parcours le plus long |
| VC-1 | Commandes de Gemini et de l'Assistant | Codé pour « navigue vers » et la recherche. Ajouter une étape à la voix : refus expliqué | `IntentUtils`, `SpokenDestination` | mêmes phrases à la voix |
| VI-1 | Ne regarder le téléphone que quand c'est sûr | Codé, textes repris le 25/12 | `volt_strings.xml` | localisation coupée |
| EP-2 | Retrouver l'état après relance | Voiture simulée (6.3) : trajet rendu en préparation, jamais en guidage ; l'itinéraire choisi est gardé | `VoltTripResume.restoreInCar` | couper et relancer |
| DR-1 à DR-3 | Réponse en 2 s, démarrage et contenu en 10 s | Codé, jamais mesuré | | chronométrer sur le S26 |
| DD-1 | Canal audio de navigation réservé aux consignes | Codé | `TtsPlayer`, `AudioFocusManager` | musique en cours |
| SA-1, ST-1, AD-1, NA-1 | Ni animation, ni texte défilant, ni publicité | Rien de tel dans les écrans voiture. La vue 3D des embranchements n'est animée que sur le téléphone | | |
| IU-1 | Pas d'image, sauf pour les voies ou un embranchement | Codé : une image fixe par embranchement, dans le template de guidage, test `VoltCarJunctionTest` | `VoltCarJunction` | étape 35 |
| IN-1 | Notifications utiles au conducteur | Codé : questions de recharge, événements confirmés sur la route | `VoltCarQuestion`, `VoltCarRoadEvents` | |
| PA-1 | Achats simples | Sans objet, aucun achat | | |

Les réglages longs (véhicule, niveau de batterie) n'agissent qu'à l'arrêt (`ParkedOnlyOnClickListener`).

## Nombre d'écrans

L'hôte refuse un sixième template d'affilée, et le cinquième doit être un écran de détail ou un message, jamais une liste. Sinon il affiche une erreur et ferme l'app. Ses règles se lisent dans le [code source de l'hôte Android](https://android.googlesource.com/platform/packages/apps/Car/Templates/), `TemplateValidator` ; l'hôte d'Android Auto n'est pas publié et peut différer.

Deux règles trompeuses :

- Vider la pile ne rend rien : l'hôte ne recule que lorsqu'un écran déjà vu est **réaffiché**.
- Un autre nombre de lignes, un autre titre de ligne ou un retour au chargement compte pour un écran de plus. Un autre texte sous le même titre, non.

Défaut trouvé le 25/12 en préparant ce dossier : Accueil, Catégories, Résultats, Trajet, puis Options (ou Batterie, ou téléchargement d'une carte) donnait une liste en cinquième position. Même risque en touchant plusieurs lieux de suite sur la carte. Corrections :

- `VoltCarSteps` repasse par l'accueil avant d'ouvrir un écran que l'hôte refuserait, puis rouvre le même trajet.
- L'écran du trajet garde les mêmes lignes et les mêmes titres pendant le calcul, l'échec, l'attente de la position et le résultat.
- L'écran des itinéraires se ferme avec un message si ses lignes changent pendant qu'il est ouvert.
- La ligne « Prochaine recharge » reste en place après la dernière recharge.

Tests : `everyStateOfTheTripIsARefreshForTheHost`, `aDeepTripReopensFromHomeBeforeItsRoutes`.

## Ce qui manque avant une demande à Google

1. Captures sur le DHU, de jour et de nuit : séance automatique `tools/volt-e2e/dhu/seance.py`, étape 24 ([CAR_TESTS.md](CAR_TESTS.md)). Elle demande un téléphone branché au PC.
2. Un essai en voiture réussi avec la version installée par Google Play.
3. Dans la Play Console : accepter les conditions Android Auto et choisir la catégorie navigation. Ce geste revient à Guillaume.
