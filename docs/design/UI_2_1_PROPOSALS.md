# VoltNav 2.1 : propositions d'ergonomie

**Statut : option A validée par Guillaume le 16/12/2026 (§8) ; développement dans l'Alpha 2 (lot A2-6 de `docs/volt/ALPHA2_PLAN.md`).** Ce document répond au « Chantier 3, UX/UI 2.1 » des retours du 16/12/2026. Il part de l'interface 2.0 fusionnée dans l'alpha (PR #8, voir [UI_2_0.md](UI_2_0.md)) et propose une refonte de la structure, pas seulement des couleurs. Rien ne sera codé avant le choix de Guillaume (§8).

Retours traités (registre [USER_FEEDBACK.md](../volt/USER_FEEDBACK.md), PR #18) : **FB-012** (signets et parcours), **FB-013** (barre inférieure, logo vers À propos), **FB-014** (refonte ergonomique globale), **FB-001** (lisibilité des routes, à préciser jour ou nuit).

Les maquettes sont des rendus HTML statiques (`tools/volt/mockups/ui21.py`, rendu par `render_ui21.js`). Toutes les valeurs affichées sont des **données d'exemple**, marquées comme telles sur chaque écran. La carte est un dessin simplifié, pas le rendu du moteur.

| Clair | Sombre |
|---|---|
| ![](ui21/board-light.webp) | ![](ui21/board-dark.webp) |

## 1. Constats sur l'interface actuelle

Relevés dans le code de `main` (ad48bc9f), pas seulement à l'œil.

| # | Constat | Où | Effet |
|---|---|---|---|
| C1 (FB-013) | La barre inférieure a 4 boutons de même poids : logo VoltNav, recherche, signets, menu | `map_buttons_bottom.xml` | Le logo (qui ouvre À propos) occupe une place de premier rang pour une fonction utilisée une fois |
| C2 (FB-013) | À propos est joignable deux fois : logo de la carte et Réglages › À propos de VoltNav | `MwmActivity.showHelp`, `VoltSettings` | Doublon ; la place du logo peut servir à autre chose |
| C3 | Les commandes sont réparties aux quatre coins : couches en haut à gauche, catégories et recentrage à droite, barre en bas | `map_buttons_layout_regular.xml` | Le pouce doit parcourir tout l'écran ; en haut à gauche est hors d'atteinte à une main sur un grand téléphone (S26 Ultra) |
| C4 (FB-012) | « Signets et parcours » est l'écran générique d'Organic Maps restylé : liste plate, œil à gauche, aucune hiérarchie, import mis au même niveau que les listes | `BookmarkCategoriesFragment`, capture `ui2/26-favorites.webp` | Impression « Bootstrap » relevée par Guillaume ; aucune identité par liste |
| C5 | Aucune notion de Domicile ni de Travail | absent du code | L'action la plus fréquente (rentrer chez soi) demande une recherche ou trois appuis dans les signets |
| C6 | L'historique de recherche existe (`SearchRecents`, SDK) mais n'apparaît que dans l'onglet de l'écran de recherche | `SearchFragment` | Invisible tant qu'on n'a pas ouvert la recherche |
| C7 | Le menu « ≡ » mélange outils (cartes, parcours, partage, ajout OSM) et Réglages dans une liste | `MwmActivity.getMainMenuItems` | Lisible, mais rien n'indique ce qui est fréquent |
| C8 | En guidage, la barre de catégories (3 boutons) reste affichée | `map_buttons_layout_navigation.xml` | Trois cibles proches pendant la conduite, dont deux (parking, restauration) rarement utiles en roulant |
| C9 (FB-001) | Lisibilité des routes jugée meilleure sur Waze (retour de Corantin) | style `vehicle` | Concerne le style de carte, pas les écrans : traité à part (§5.8) |

## 2. Principes de la 2.1

1. **Une surface, pas des onglets.** La carte reste plein écran ; tout le reste passe par un **volet unique** qui monte depuis le bas (replié, mi-hauteur, plein écran). C'est l'esprit de Google Maps et Tesla (la carte est l'application), sans leur barre d'onglets ni leur disposition.
2. **Le pouce d'abord.** Tout ce qui sert souvent est dans le tiers inférieur de l'écran. En haut : seulement ce qu'on lit (batterie, manœuvre, vitesse), jamais ce qu'on touche souvent.
3. **Trois états, trois densités.** À l'arrêt : tout est disponible. En préparation d'itinéraire : le volet montre les choix. En guidage : 4 commandes au plus, cibles de 60 dp.
4. **Raccourcis personnels avant catalogue.** Domicile, Travail, récents et listes favorites avant le moteur de recherche.
5. **Chaque liste a une identité.** Couleur et pictogramme par liste, réutilisés sur la carte et dans le volet.
6. **Honnêteté des données** (inchangé) : batterie avec sa source et son âge, distances « à vol d'oiseau » tant qu'aucun itinéraire n'est calculé, estimation marquée « estimation ».
7. **Même grammaire partout.** Cartes groupées, tuiles d'icône, rayons 18/26 dp, du design system 2.0 ; pas de nouvelle palette.

Inspirations assumées, sans copie : de Tesla, la carte plein écran et l'information véhicule toujours présente mais discrète ; de Google Maps, le volet à trois états et les raccourcis Domicile/Travail ; de Waze, l'économie de commandes en conduite et le gros bouton d'action unique. Aucune icône, couleur, disposition ou texte n'est repris de ces applications.

## 3. Navigation principale : trois options

| | A. Volet unique (recommandée) | B. Barre de 3 onglets repensée | C. Barre actuelle nettoyée |
|---|---|---|---|
| Principe | Plus de barre : champ « Où allez-vous ? » + bouton « Plus » dans le volet replié | Explorer · Mes lieux · Plus, en bas, sous une carte plus petite | Même barre, logo remplacé par « Mes lieux » |
| Carte visible au repos | ≈ 75 % | ≈ 68 % | ≈ 70 % |
| Domicile en 1 appui | Oui (raccourci du volet) | Oui (onglet Explorer) | Non (2 appuis) |
| Une main | Tout en bas | Tout en bas | Oui, mais 4 cibles étroites |
| Cohérence avec le guidage | Le même volet devient le panneau ETA | Barre à masquer en guidage | Barre à masquer en guidage |
| Travail | Moyen (2 lots) | Moyen | Faible (1 lot) |
| Risque | Gestes du volet à régler (conflit avec le déplacement de la carte) | Interface plus « appli web », moins automobile | Ne répond pas à la demande |

**Recommandation : A.** Elle supprime la barre que Guillaume trouve peu pratique au lieu de la redessiner, garde la carte au centre, et donne au volet du repos et au panneau de guidage la même logique (une surface qui monte du bas). B reste un repli raisonnable si l'on veut moins toucher à `MwmActivity`.

## 4. Écrans proposés (option A)

### 4.1 Accueil

| Clair | Sombre |
|---|---|
| ![](ui21/01-accueil-light.webp) | ![](ui21/01-accueil-dark.webp) |

- **Haut gauche : pastille batterie** (lecture seule) : pourcentage, autonomie estimée, source et âge (« OBD2 · il y a 2 min »). Sans donnée : « Batterie inconnue », appui = écran Véhicule. Simulation : libellé orange « SIMULATION », comme dans la 2.0.
- **Haut droite : couches** (satellite, relief, bornes) : rarement touché, peut rester en haut.
- **Bas gauche : catégories** bornes / parking / restauration (la barre 2.0, conservée).
- **Bas droite : recentrer**, 60 dp. Zoom seulement si activé dans les réglages (inchangé).
- **Volet replié** : « Où allez-vous ? » (ouvre la recherche existante), bouton « Plus » (grille), puis une rangée de raccourcis défilante : Domicile, Travail, Bornes autour, puis les 3 dernières recherches.
- Plus de logo VoltNav sur la carte. **Révise la décision du 16/12 de `docs/volt/DECISIONS.md`** (« bouton logo de la carte vers À propos de VoltNav ») : si l'option A ou C est retenue, une ligne de `DECISIONS.md` le consignera dans la PR du lot 2.1-A ; les attributions restent dans Réglages › À propos.

### 4.2 Volet ouvert

| Clair | Sombre |
|---|---|
| ![](ui21/02-volet-light.webp) | ![](ui21/02-volet-dark.webp) |

Glisser le volet vers le haut (ou appuyer sur la poignée) : 4 grandes tuiles (Domicile, Travail, Bornes autour de moi, Ajouter un raccourci), **Récents** (historique `SearchRecents` + derniers lieux ouverts, effaçable), **Mes lieux** (listes en cartes horizontales, « Tout voir »). Un appui sur une tuile = itinéraire direct (Domicile/Travail) ou recherche lancée (Bornes).

### 4.3 Mes lieux (remplace « Signets et parcours »)

| Clair | Sombre |
|---|---|
| ![](ui21/03-mes-lieux-light.webp) | ![](ui21/03-mes-lieux-dark.webp) |

- Titre large « Mes lieux », sélecteur **Listes · Lieux · Parcours** (au lieu d'une seule liste mêlant tout).
- Rangée fixe Domicile / Travail / Historique en haut.
- Chaque liste : **tuile colorée + pictogramme** (choisis à la création, modifiables), sous-titre utile (nombre, date, contenu), **œil à droite** avec un état lisible (bleu = visible sur la carte, barré = masquée).
- « Nouvelle liste » en bouton flottant en bas à droite (zone du pouce). « Importer » et « Tout masquer » passent dans le menu « ⋮ ».
- Onglet Parcours : cartes avec longueur, durée, dénivelé et mini-tracé (données des traces existantes).

### 4.4 Domicile, Travail, Historique

- Domicile et Travail sont des **lieux spéciaux** stockés par VoltNav (nom, coordonnées), réglables depuis la tuile (« Définir » → recherche ou appui long sur la carte) ou depuis une fiche lieu (« Définir comme Domicile »).
- Affichés avec la **distance à vol d'oiseau** tant qu'aucun itinéraire n'est calculé ; pas de durée inventée.
- Historique : recherches (`SearchRecents`) + lieux ouverts, avec suppression unitaire et « Tout effacer ». Respecte le réglage existant Confidentialité › historique de recherche.

### 4.5 Menu Plus

| Clair | Sombre |
|---|---|
| ![](ui21/04-plus-light.webp) | ![](ui21/04-plus-dark.webp) |

Grille de 6 tuiles au lieu d'une liste : Cartes hors ligne (avec badge de mises à jour, lien avec le chantier 1), Véhicule, Enregistrer un parcours, Partager ma position, Ajouter un lieu (OpenStreetMap), Réglages. **À propos n'y figure plus** : il est dans Réglages › Système (déjà présent dans la 2.0), avec licences et attributions inchangées.

### 4.6 Guidage

| Clair | Sombre |
|---|---|
| ![](ui21/05-guidage-light.webp) | ![](ui21/05-guidage-dark.webp) |

- Inchangé : carte de manœuvre, vitesse et limitation, panneau ETA, batterie à l'arrivée (marquée « estimation »).
- **4 commandes, 60 dp** : vue d'ensemble de l'itinéraire et voix (groupés à droite), recentrer, et **un seul bouton « Bornes sur le trajet »** à gauche à la place des 3 catégories.
- Le panneau ETA est le même volet : le glisser vers le haut donne les options (arrêter, étapes, éviter… lien avec le chantier 4).
- Emplacement réservé, non dessiné, pour un futur bouton « Signaler » (chantier 5, système communautaire seulement étudié).

### 4.7 Écrans secondaires

Les écrans 2.0 (réglages, véhicule, recharge, cartes hors ligne, recherche) gardent leur grammaire. La 2.1 y ajoute : titre large aligné à gauche comme « Mes lieux », action principale en bouton flottant bas droite quand il y en a une, et plus de barre d'outils bleu nuit pleine sur les écrans de contenu (gardée seulement en guidage). Restent à passer : éditeur OSM, horaires, étapes d'itinéraire (backlog 2.0).

### 4.8 Lisibilité des routes sur la carte (retour C9)

Hors écrans mais demandé : contraste route / fond accru dans le style `vehicle` jour et nuit (routes principales plus épaisses aux zooms 12 à 15, contour plus marqué, numéros de route en cartouche), à essayer sur captures avant/après. Nécessite une régénération des styles (`tools/unix/generate_drules.sh`), pas de C++. Proposé en lot séparé pour ne pas mêler deux risques.

## 5. Conduite, une main, accessibilité

| Règle | Valeur |
|---|---|
| Cible tactile sur la carte | 52 dp au repos, 60 dp en guidage (48 dp minimum Android) |
| Zone du pouce | Toute commande fréquente sous 60 % de la hauteur d'écran |
| Commandes en guidage | 4 au plus ; aucune saisie de texte proposée au-dessus de 10 km/h (la recherche reste joignable, mais le volet montre d'abord les bornes sur le trajet) |
| Texte | 16 sp minimum dans le volet, chiffres tabulaires ; essai à 130 % de police |
| Contraste | WCAG AA (4,5:1) pour tout texte ; jetons 2.0 déjà mesurés |
| Clair / sombre | Mêmes jetons `volt_*` ; captures des deux thèmes pour chaque écran |
| Accessibilité | Libellé TalkBack sur chaque bouton icône ; volet pilotable sans geste (appui sur la poignée) |
| Mouvement | Volet animé ≤ 220 ms, suit le réglage système des animations |

## 6. Faisabilité technique

Tout est en Kotlin/XML côté application : **aucune compilation native supplémentaire**, la CI APK actuelle suffit.

| Élément | Approche | Fichiers upstream touchés |
|---|---|---|
| Volet unique | Nouveau `VoltHomeSheet` (BottomSheetBehavior Material, 3 états) dans `fr/hexoria/volt/app/ui/` | `map_buttons_layout_regular.xml` (retrait de `map_buttons_bottom`), crochet dans `MwmActivity` |
| Plus de logo / À propos | Retrait de `map_buttons_help` ; À propos reste dans les réglages | `map_buttons_bottom.xml` ou suppression de son include |
| Domicile / Travail | Modèle pur Kotlin `PlaceShortcuts` dans `libs/ev` (tests JVM), stockage en préférences locales | aucun |
| Récents | Lecture de `SearchRecents` existant | aucun |
| Mes lieux | Nouvel écran Volt qui réutilise les adaptateurs et `BookmarkManager` ; l'ancien écran reste joignable (« Gérer ») jusqu'à validation | `BookmarkCategoriesActivity` (point d'entrée) |
| Couleur de liste | Préférence Volt par identifiant de liste (le SDK ne stocke pas de couleur de liste, seulement des couleurs de signets) | aucun |
| Plus | `MenuBottomSheetFragment` existant avec une mise en page en grille | `bottom_sheet_menu_item.xml` (variante) |
| Guidage | Barre de catégories remplacée par un bouton bornes en mode navigation | `map_buttons_layout_navigation.xml` |

Chaque crochet upstream sera listé dans `docs/volt/ARCHITECTURE.md`.

## 7. Découpage proposé

Chaque lot = une PR, branche à partir de `main`, l'alpha du 17/12 reste la référence (aucune fusion avant les essais physiques).

| Lot | Contenu | Critères d'acceptation | Non-régression |
|---|---|---|---|
| 2.1-A | Volet unique, Plus en grille, retrait du logo | Domicile ou recherche en 1 appui ; plus aucun accès À propos hors réglages ; carte ≥ 70 % visible au repos | Recherche, menu, téléchargements, partage, enregistrement de trace joignables ; test Robolectric de chaque entrée ; captures clair/sombre/paysage/130 % |
| 2.1-B | Domicile, Travail, Récents | Définir/modifier/effacer Domicile et Travail ; historique effaçable ; respect du réglage historique | Tests JVM `PlaceShortcuts` ; recherche inchangée |
| 2.1-C | Mes lieux | Listes / Lieux / Parcours ; couleur et pictogramme par liste ; œil à droite | Import KML/GPX, partage, tri, suppression, visibilité sur la carte identiques ; test instrumenté de l'import |
| 2.1-D | Guidage allégé | 4 commandes, 60 dp ; bornes sur le trajet en 1 appui | Panneau ETA, voix, arrêt du guidage, Android Auto non touché |
| 2.1-E | Lisibilité des routes (style) | Captures avant/après jour et nuit à 3 zooms | Styles régénérés en commit séparé `[styles] Regenerated` |

Ordre conseillé : A puis B (gain quotidien), C, D, E. Les bugs de recherche (chantier 2) passent avant le lot A.

## 8. Décisions demandées à Guillaume

Décisions de Guillaume, 16/12/2026 :

1. **Navigation principale : option A**, volet unique, suppression de la barre inférieure permanente.
2. **Recherche en bas**, dans le volet.
3. **« Signets et parcours » devient « Mes lieux ».**
4. Volet rétractable sur plusieurs niveaux, accès rapide au domicile, au travail, aux favoris et aux destinations récentes.
5. À propos uniquement dans les réglages.
6. Les quatre états (exploration, recherche, préparation d'itinéraire, navigation active) doivent être nettement différenciés : voir §9.
7. Les résultats de recherche restent visibles après validation au clavier (corrigé par le chantier recherche, PR #21 ; le lot 2.1-A part de cette correction).

## 10. Avancement du développement

| Lot | État (16/12/2026) | Vérifié |
|---|---|---|
| 2.1-A | Codé sur la PR #20 : volet replié (« Où allez-vous ? », bouton Plus, puces Bornes, Mes lieux, 3 dernières recherches), glisser ou toucher la poignée pour le volet mi-hauteur puis plein (raccourcis, récents effaçables, listes de signets), menu Plus en grille de 6 tuiles avec entrée Véhicule, plus de bouton logo / À propos sur la carte. En paysage, le volet replié garde seulement le champ et Plus | Compilation, ktlint, detekt, tests unitaires de l'application ; captures Robolectric (clair, sombre, français, paysage, tablette, police 130 %) ci-dessous. **Pas encore vu sur téléphone** |
| 2.1-B | Codé : Domicile et Travail en tête des puces et des tuiles (distance à vol d'oiseau depuis la dernière position connue, sinon le nom ; « Définir » si absent), toucher = itinéraire depuis la position, appui long = modifier ou retirer. Définition par « Utiliser ma position » ou par la ligne « Enregistrer comme Domicile / Travail » de la fiche lieu. Stockage local seulement (`VoltPlaceStore`) | Tests JVM du modèle (6), compilation, ktlint, detekt, tests unitaires, captures. Pas vu sur téléphone |
| 2.1-C | Codé (première partie) : écran renommé « Mes lieux », tuiles Domicile, Travail et Historique en tête (Historique ouvre la recherche et ses récents), chaque liste a une tuile de couleur stable (choisie d'après son identifiant), l'œil de visibilité passe à droite à côté du menu. Pas encore fait : onglets Lieux / Parcours, couleur choisie par l'utilisateur. Entrée « Cartes autour de vous » (PR #19) ajoutée dans le menu Plus et dans Réglages > Cartes hors ligne ; puce « Cartes autour de vous · Suggéré » en tête du volet replié au premier démarrage, si la position est connue, jusqu'à ce que l'écran soit ouvert (PR #26 : `shouldOffer` / `markOffered`) | ktlint, detekt, tests unitaires, captures (ci-dessous). Import, partage, tri et suppression inchangés (code upstream non touché) mais pas revérifiés sur téléphone |
| Reports (16/12, périmètre Alpha 2 figé) | Onglets Lieux / Parcours de Mes lieux, lot 2.1-D (guidage : le guidage reste celui de l'Alpha 1 / UI 2.0, avec le bandeau radar de la PR #27), lot 2.1-E (styles de lisibilité) : après les essais | — |
| Points d'entrée Alpha 2 | Menu Plus : « Cartes autour de vous », « Zones à éviter » (écran du fil Routing, PR #38). Fiche lieu : « Éviter ce secteur » (cercle de 1 km, strict ; masqué pendant la navigation ; prévient si le moteur expérimental est éteint, seul cas où la zone ne s'applique pas). Réglages : cartes autour de vous, commerces hors ligne (PR #34), zones à éviter et gabarit (PR #38), alertes et trafic (PR #27) | Compilation, ktlint, detekt, tests unitaires. Pas vu sur téléphone |

Captures de l'application (fond de carte remplacé par un aplat : la carte demande le moteur natif). Données d'exemple codées dans `VoltUi21Scenes`.

| Volet replié | Volet ouvert | Menu Plus |
|---|---|---|
| ![](ui21/app/30-home-bar-fr.webp) | ![](ui21/app/31-home-sheet-fr.webp) | ![](ui21/app/32-plus-grid-fr.webp) |
| ![](ui21/app/30-home-bar-dark.webp) | ![](ui21/app/31-home-sheet-dark.webp) | ![](ui21/app/32-plus-grid-dark.webp) |

| Mes lieux (clair) | Mes lieux (sombre) |
|---|---|
| ![](ui21/app/33-my-places-fr.webp) | ![](ui21/app/33-my-places-dark.webp) |

Premier démarrage : ![](ui21/app/34-home-bar-first-launch-fr.webp)

### Portabilité iOS (contrainte du 16/12)

L'interface Android ne fait qu'afficher. La logique est dans `libs/ev` (Kotlin pur, testé en JVM) : Domicile/Travail, validation, format de stockage et libellé de distance (`fr.hexoria.volt.ev.places.PlaceShortcuts`), couleur d'une liste (`ListPalette`). Les récents et les listes viennent du cœur C++ (`SearchRecents`, `BookmarkManager`), déjà partagé avec iOS. Restent propres à Android : le stockage dans les préférences (`VoltPlaceStore`, une chaîne `lat;lon;nom` que iOS pourra relire telle quelle), les vues et la navigation entre écrans.

Autres formats dans `ui21/app/` (paysage, tablette, police 130 %). Régénérer : `cd android && VOLT_SCREENSHOTS_DIR=/tmp/shots ./gradlew :app:testGoogleDebugUnitTest --tests '*VoltScreenshots*'`.

À vérifier sur le S26 Ultra : glisser vers le haut sur le volet replié (sans gêner le déplacement de la carte), retour arrière depuis le volet ouvert, ouverture de la recherche depuis le champ puis résultats visibles après la touche Rechercher (PR #21), menu Plus et badge des mises à jour, paysage, thèmes clair et sombre.

## 9. Quatre états distincts

Chaque état a sa surface, sa densité et un repère visuel propre, pour que l'on sache d'un coup d'œil où l'on est.

| État | Entrée | Surface du bas | Commandes sur la carte | Repère visuel |
|---|---|---|---|---|
| **Exploration** | Ouverture de l'application, fermeture d'un autre état | Volet replié : « Où allez-vous ? », raccourcis, bouton Plus ; trois niveaux (replié, mi-hauteur, plein) | Batterie, couches, catégories, recentrer | Carte claire, volet neutre `volt_surface` |
| **Recherche** | Appui sur le champ, catégorie, raccourci « Bornes » | Le même volet en plein écran, champ actif en haut du volet, clavier ; après validation, volet à mi-hauteur avec les résultats **et** les repères sur la carte | Masquées sauf recentrer | Champ bordé de l'accent, fond de carte assombri derrière le volet plein |
| **Préparation d'itinéraire** | Choix d'une destination, Domicile/Travail | Le volet devient le panneau d'itinéraire : départ/arrivée, alternatives, batterie à l'arrivée, options (éviter…), bouton **Démarrer** pleine largeur | Vue d'ensemble seulement | Bandeau d'en-tête départ → arrivée en haut ; tracés des alternatives sur la carte |
| **Navigation active** | Démarrer | Panneau ETA compact (glisser pour les options) | 4 commandes de 60 dp | Carte de manœuvre bleu nuit en haut, perspective, aucune saisie mise en avant |

Passages : retour arrière ramène toujours à l'état précédent (navigation → préparation demande confirmation d'arrêt) ; aucun état n'en recouvre un autre.

Non vérifié : aucune de ces propositions n'a été essayée sur téléphone ni en voiture ; les maquettes ne sont pas des captures de l'application.
