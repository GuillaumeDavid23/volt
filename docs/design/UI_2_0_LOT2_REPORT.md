# VoltNav UI 2.0, lot 2 : rapport pour contre-expertise

Branche `claude/project-thread-h9b4u4`, PR #8 (même PR que le lot 1, commits séparés). Date : 16/12/2026.
Rien de ce lot n'a été vu sur un téléphone, dans une voiture ni dans Android Auto. Tout ce qui suit a été vérifié par des tests JVM et Robolectric et par la lecture du code.

## 1. Ce qui a été demandé et ce qui est fait

| Demande | État | Où |
|---|---|---|
| Recherche : suggestions, historique, favoris | Fait pour la recherche (champ en pilule, lignes 60 dp, icônes d'historique, résultats). Favoris : faits en deuxième passe (§8) | `toolbar_search_controls.xml`, `item_search_*.xml`, style `MwmWidget.TextView.Search` |
| Fiches de lieux | Fait en partie : titre 22 sp, sous-titres et adresse au style VoltNav, boutons Partager/Fermer en pastilles, libellés de la barre d'actions sans majuscules forcées | `place_page_preview.xml`, `styles-place_page.xml` |
| Fiches de bornes : puissance, prises, opérateur, distance, infos disponibles | Fait : nouvel encart « Borne de recharge ici » / « Bornes à 45 m » sur la fiche lieu | `ChargerSummary` (libs/ev), `VoltChargerCard`, `volt_place_charger.xml` |
| Panneau de préparation d'itinéraire | Fait : ligne batterie estimée à l'arrivée et nombre d'arrêts de recharge sous la durée et la distance | `VoltRouteSummary`, `volt_route_ev_summary.xml` |
| Panneau d'arrivée (distance, durée, heure, batterie, arrêts) | Déjà présent depuis la PR #2 ; ajouté : bouton Arrêter au style VoltNav, nombre d'arrêts réutilisable | `layout_nav_bottom.xml`, `VoltNavBattery` |
| Gestion des cartes hors ligne | Fait : lignes 72 dp, en-têtes de section, bouton principal en pilule, anneau de progression couleur marque | `downloader_item*.xml`, `fragment_downloader.xml` |
| États vides, chargements, erreurs | Fait pour le composant commun `PlaceholderView` (recherche, favoris, cartes) et le chargement KMZ | `placeholder_*.xml` |
| Paysage, tablette, grandes polices | Vérifié en capture (412×892, 892×412, 800×1280, police 130 %) ; colonne centrée dès 720 dp (§8) | `VoltScreenshots` (`landscape`, `tablet`, `largeFont`) |
| FR/EN | Toutes les nouvelles chaînes existent en anglais et en français | `values*/volt_ui_strings.xml` |
| Préférences déplacées : callbacks, valeurs, visibilité | Test de non-régression ajouté | `SettingsTreeTest` (5 tests) |
| Restauration des sous-écrans après rotation | Corrigé : le titre suit l'écran affiché à chaque retour, sur 3 niveaux | `SettingsActivity.syncTitleWithScreen` |
| HeadingPolicy : NaN, infinis, valeurs invalides | Fait | `HeadingPolicy`, 12 tests |
| Hystérésis autour de 5 km/h | Fait : cap accepté dès 6 km/h, abandonné sous 4 km/h | idem |
| Filtrage GPS en Android Auto | Vérifié par lecture du code (voir §4) | `LocationHelper` |
| Splash à froid, à chaud, animations désactivées | Corrigé pour les animations désactivées ; froid/chaud vérifiés par lecture du code | `VoltSplash` |
| Références visuelles Organic Maps | 8 textes remplacés, encart « Soutenir Organic Maps » des fiches retiré | voir §5 |

## 2. Fiche borne de recharge

Source unique : le fichier IRVE consolidé déjà embarqué (pas de nouvelle source, pas de réseau). Le pack contient une ligne par station IRVE (`id_station_itinerance`), ses points de charge regroupés (`tools/volt/irve_pack.py`).

**Correction après contre-expertise (16/12)** : la première version fusionnait les stations à moins de 60 m en une fiche composite (puissance de l'une, prises et tarif d'une autre). C'est retiré. `ChargerSummary` décrit maintenant **une seule station, la plus proche** (ex aequo départagés par identifiant pour un affichage stable) : puissance, prises, points, opérateur, paiement, tarif viennent tous de cette station. Les autres stations du rayon sont seulement listées en dessous, chacune avec son propre opérateur, sa puissance et sa distance (« 1 autre station à proximité · Izivia · 22 kW · 40 m »), au plus 3. Une donnée manquante de la station décrite n'est jamais complétée par celle d'une voisine (test `aNeighboursDataNeverFillsAGap`).

Ce que montre l'encart :

- puissance maximale de la station et classe (normale ≤ 22 kW, rapide, ultra-rapide ≥ 150 kW), libellée « maximum de la station » parce que le pack ne donne pas la puissance par prise : une station CCS 150 kW + Type 2 22 kW affiche 150 kW, jamais « Type 2 à 150 kW » ;
- prises en pastilles, celles que le véhicule ne peut pas utiliser grisées ; compatibilité « Compatible avec votre … » / « Aucune prise pour votre … », rien si le fichier ne liste aucune prise ;
- nombre de points de charge ou « – », opérateur ou « Opérateur non renseigné », paiement par carte seulement s'il est renseigné, tarif tel qu'écrit ;
- toujours : « Disponibilité en temps réel inconnue » et la source avec la date du fichier.

Titre : « Borne de recharge ici » à moins de 25 m, sinon « Bornes à 45 m ». Le rayon de 60 m reste parce que le point IRVE et l'objet OSM d'une même borne sont souvent à 20–50 m ; la distance affichée évite de faire passer un commerce voisin pour une borne.

Limite : la puissance par prise demanderait un pack v2 (une ligne par point de charge) ; non fait, à décider avec le chantier IRVE.

## 3. Préparation d'itinéraire et panneau de navigation

La ligne batterie de la préparation réutilise exactement le texte, les couleurs et le calcul de la ligne de navigation (`VoltNavBattery.arrivalLine` et `look`). Les deux écrans et la notification ne peuvent donc pas se contredire. Elle est masquée sans relevé de batterie récent, hors itinéraire voiture et en suivi de trace. Le nombre d'arrêts compte les points intermédiaires ajoutés par Volt (préfixe ⚡) non encore passés ; il se met à jour quand l'itinéraire est recalculé avec ces arrêts.

## 4. Corrections techniques

- **HeadingPolicy** devient une classe avec état (une instance par flux de positions). Cap NaN ou infini : rejeté partout ; cap hors [0, 360) : ramené dans l'intervalle ; vitesse NaN, infinie ou négative : traitée comme absente (donc cap rejeté en guidage voiture) ; précision NaN ou négative : ignorée ; précision infinie : cap rejeté. Hystérésis 1,7 m/s / 1,1 m/s ; sortir du guidage la réinitialise.
- **Android Auto** : il n'y a qu'un `LocationHelper` par processus, et c'est lui qui envoie la position au moteur pour le téléphone comme pour l'écran voiture (`nativeLocationUpdated`). Le filtre est installé au démarrage de l'application (`VoltSetup.start`), avant toute session voiture. Le critère « guidage voiture » lit `RoutingController`, partagé lui aussi. Non essayé en voiture.
- **Titres des réglages** : avant, un seul titre mémorisé ; avec trois niveaux (Paramètres › Navigation › Itinéraires), le deuxième retour affichait « Navigation » au lieu de « Paramètres ». Le titre est maintenant recalculé à chaque changement de pile à partir de l'écran affiché ; après rotation, la pile et ses arguments sont restaurés par Android, et le titre par `BaseToolbarActivity`.
- **Splash** : animations système désactivées → l'écran système est retiré tout de suite et le nom reste en place sans animation. Démarrage à chaud : Android ne montre pas d'écran système, l'écouteur n'est pas appelé, rien à faire. Démarrage à froid : inchangé (vérifié en capture au lot 1).
- **Préférences** : `SettingsTreeTest` vérifie que les 32 clés de l'ancien écran sont dans l'arbre (sauf Aide et Information, remplacées par À propos), que les 7 entrées liées par `VoltSettings` existent, que les clés sont uniques, que chaque réglage est dans la catégorie annoncée et que chaque sous-écran a un titre. Les callbacks et conditions de visibilité passent par `findPreference` sur l'arbre complet (lot 1), ce que ce test couvre indirectement ; le comportement à l'écran n'est pas testé (il demande le moteur).

## 5. Références Organic Maps retirées

Remplacées par des chaînes VoltNav (en/fr) : sujet de partage d'un lieu et sujet par défaut, sujet et texte du partage de favoris (le lien omaps.app est retiré), erreur câble USB, erreur de stockage (l'adresse support@organicmaps.app est retirée), écran « affiché sur l'écran de la voiture », avertissement d'optimisation de batterie, titre de l'activité d'aide. L'encart produits/dons d'Organic Maps sur les fiches n'est plus jamais affiché.

Gardées volontairement : les attributions (OpenStreetMap, Organic Maps dans À propos et Licences), les textes de l'éditeur OSM. Laissées au fil Android Auto (PR #7) pour éviter un conflit : `car_used_on_the_phone_screen`, `aa_location_permissions_request` et le message d'erreur de stockage de la session voiture.

## 6. Captures

Toutes dans `docs/design/ui2/` (avant à gauche, après à droite), rendues par Robolectric avec des textes d'exemple :

- recherche, préparation d'itinéraire, panneau de navigation, cartes hors ligne, état vide : `20-*` à `25-*`, clair et sombre ;
- fiche borne (nouvel encart, pas d'« avant ») : `21-place-charger-*` ;
- `adaptatif-paysage.webp`, `adaptatif-tablette.webp`, `adaptatif-police-130.webp`.

Limites : pas d'écran avec la carte, la fiche lieu complète ni la recherche réelle (le moteur ne tourne pas sous Robolectric). Ce qu'on voit est la mise en page des composants avec des données d'exemple, pas l'application en marche.

## 7. Tests

`./gradlew :libs:ev:testDebugUnitTest :libs:ev:ktlintCheck :libs:ev:detektCheck :app:ktlintCheck :app:detektCheck :app:testGoogleDebugUnitTest` : 286 tests, tous verts. Nouveaux : `HeadingPolicyTest` (12), `ChargerSummaryTest` (9, réécrits pour la fiche à station unique), `SettingsTreeTest` (5), captures `landscape`, `tablet`, `largeFont`. Un test upstream (`MapPlaceholderActivityReadinessTest`) a été adapté au nouveau texte VoltNav.

## 8. Finitions (16/12, deuxième passe)

- **Favoris** : listes et favoris en cartes VoltNav (fond `volt_surface`, rayon 18 dp comme les réglages), lignes 72 dp, titres et sous-titres au style des réglages, en-têtes « LISTES » / « FAVORIS » au style section, bouton « Importer » avec tuile d'icône. Changé au niveau des styles communs (`BookmarkListRow*`, `bg_card_item_*`), donc les traces suivent aussi. Capture `ui2/26-favorites.webp`.
- **Paysage et tablette** : à partir de 720 dp de large, les écrans VoltNav (réglages, véhicule, OBD2, recharge, À propos) gardent une colonne lisible au lieu d'étirer les cartes (`values-w720dp` : marge 96 dp, `values-w1000dp` : 200 dp) ; les en-têtes de section des réglages suivent la même marge. Captures `adaptatif-paysage*.webp`, `adaptatif-tablette.webp`.
- **Splash** : rendu vérifié en portrait, paysage et police 130 % (`03-splash-legacy`), comportement à froid/à chaud/sans animations décrit au §4.
- **Cohérence graphique** : écrans encore au style Organic Maps d'origine (mais avec les couleurs, boutons, interrupteurs et dialogues VoltNav hérités du thème) : éditeur OSM et ses listes, horaires, fiche lieu détaillée (lignes de métadonnées), étapes de l'itinéraire (`manage_route_*`), choix de langue, téléchargement initial des ressources, connexion OSM. Ce sont des écrans secondaires pour la conduite ; à reprendre si l'essai en voiture les fait remonter.

## 9. Pas fait dans ce lot

- Sélection d'itinéraire alternatif, dialogues de l'éditeur, écrans listés au §8.
- Disponibilité en temps réel des bornes (aucune source ouverte branchée).
- Essais sur S26 Ultra et Android Auto.

## 10. À vérifier sur le S26 Ultra

1. Fiche d'une borne connue (par exemple une aire Ionity) : puissance de la station, prises, compatibilité, ligne « Votre … accepte au plus … », source ; puis un supermarché avec bornes sur son parking (« Station IRVE la plus proche, à … m »).
2. Itinéraire voiture avec batterie connue (simulation) : ligne batterie et « 1 arrêt de recharge » dans la préparation, mêmes valeurs dans le panneau de navigation et la notification.
3. Recherche : champ, historique, résultats, en clair et sombre.
4. Cartes hors ligne : liste, bouton « Tout mettre à jour » au-dessus de la barre de gestes.
5. Réglages : Paramètres › Navigation › Itinéraires, tourner l'écran, revenir deux fois : titres corrects.
6. Options développeur › échelles d'animation à 0 : lancement sans blocage du splash.
7. En voiture : arrêt au feu puis file à 5 km/h, la carte ne doit ni tourner ni osciller.
8. Favoris : listes, favoris, import, en clair et sombre ; réglages et véhicule en paysage.

## 11. Corrections après le verdict GO (16/12)

Détail, fichiers et preuves : [`docs/volt/reviews/GLOBAL_REVIEW_PR8.md`](../volt/reviews/GLOBAL_REVIEW_PR8.md), section « Corrections du verdict GO ». En bref : placeholder de recherche plus contrasté, bouton Démarrer en pilule VoltNav, bouton Arrêter lisible en sombre, « Data of ? » remplacé, titre de la fiche borne qui donne une distance et non une appartenance, ligne séparée pour la puissance que la voiture accepte, ligne batterie de la préparation relue toutes les 15 s, 3 tests d'interaction et de persistance des réglages, captures françaises et 130 % refaites.

À ajouter au §10 : 9. Préparation d'itinéraire ouverte, saisir un nouveau niveau de batterie (ou brancher l'OBD2) : la ligne doit changer en moins de 15 s sans relancer le calcul.
