# VoltNav Alpha 4.5 · Proposition consolidée « A3 hybride »

18/12/2026. Arbitrage de Guillaume (06:53) : 80 % A3, 20 % A2. Une seule proposition, pas de nouvelles directions. **Rien n'est intégré** dans l'app.

**Deux natures d'images, à ne pas confondre :**
- **`moteur-natif/`** : de **vraies captures du moteur VoltNav**, compilé depuis la candidate Alpha 4 (b81e5a20, version bureau du même moteur C++ Drape en OpenGL).
  - Cartes Organic Maps réelles (Somme, 261110), tracé calculé par le vrai routeur.
  - Seule différence avec l'app actuelle : la palette A3 hybride, appliquée aux fichiers de style `data/styles/vehicle` puis régénérée.
- **`ecrans/` et `planches/`** : des **maquettes**. La carte OSM est restylée dans MapLibre avec les mêmes couleurs, et l'interface est dessinée en HTML.
  - Ni émulateur, ni téléphone, ni voiture.

## Ce que montre la preuve sur le moteur natif
`avant-apres-ville.png` et `avant-apres-route-A16.png` comparent aujourd'hui et A3 hybride, en jour et en nuit.

- **Nuit :** la carte n'est plus presque noire.
  - Fond bleu nuit #142033.
  - Routes secondaires #6E809E, rues #56667F, bordures sombres.
  - Noms de rues #DCE4EE sur halo sombre.
  - Intersections et petites rues nettement plus visibles qu'aujourd'hui.
- **Tracé :** cyan #22D3FF la nuit et bleu #0A72E8 le jour, avec bordure foncée.
  - Il reste distinct du trafic (rouge et ambre) et des routes.
  - Les flèches de manœuvre et les bulles de durée des variantes (« 16 min », « 20 min ») sont celles du moteur.
- **Jour :** grandes routes en bleu acier clair (#B7CDEA à #D3E1F2) au lieu du jaune, rues blanches bordées.
- **Tout cela se fait par les styles seuls :** aucun C++, aucun shader, donc aucun risque pour Vulkan ou OpenGL.

**Écarts constatés entre maquette et moteur (honnêtement) :**
1. **Alternatives, le jour :** le moteur les dessine en bleu du tracé à 50 % d'opacité, trop proche des autoroutes bleu acier. Correction C++ limitée : couleur dédiée gris-bleu au lieu de l'opacité, `kAlternativeRouteAlphaMul` dans routing_manager.cpp.
2. **Étiquettes de variantes :** les bulles natives affichent la durée seulement. « 1 h 02 · 13 % » et le style bleu nuit demandent de modifier `RouteAltMark` (routing_mark.cpp : texte et couleurs). C'est du C++ d'affichage, sans shader.
3. **Marqueurs de bornes hexagonaux :** il faut une nouvelle icône dans le jeu de symboles, plus l'étiquette « 20 % ». Ce sont les symboles du skin (données), pas du code de rendu.
4. **Halo autour du tracé :** absent du moteur, donc retiré des maquettes. On ne le recrée pas : il faudrait un second tracé en C++.
5. **Mode guidage (voiture 3D, perspective) :** la vue bureau ne l'a pas capturé.
   - La position simulée n'est pas arrivée jusqu'au rendu en mode hors écran ; c'est un outil d'étude, pas un défaut de l'app.
   - Perspective, zoom selon la vitesse et voiture miniature sont **déjà ceux de ton app actuelle**.
   - A3 hybride ne change que la couleur de la flèche (`Arrow3D-color`, style) et, en option, une texture de chevron.
   - **À valider au premier lot sur l'émulateur, en Vulkan ET en OpenGL.**

## Système unifié
- **Rayons :** volet 24, cartes 16, boutons et contrôles 14 à 16, pastilles rondes.
- **Bouton principal unique :** hauteur 56, rayon 16.
  - Bleu nuit avec icône cyan le jour, cyan avec texte bleu nuit la nuit.
  - Toujours à droite de la pastille véhicule + %. Libellé « Démarrer » partout (« Démarrer A » en comparaison).
- **Typographie Roboto Flex :**
  - 13 px minimum pour le secondaire (au lieu de 11-12), 15 pour le corps ;
  - chiffres 22 à 40 en graisse 750 ;
  - libellés en capitales 12 espacées pour les rubriques seulement.
- **Espacements :** 4, 8, 12, 16, 24.
- **Pictogrammes signature :** départ = anneau, recharge = hexagone, arrivée = carré drapeau, batterie actuelle = pile.

## Réponses point par point
- **Accueil :** barre d'énergie et véhicule actif d'A3.
  - « Changer de véhicule » est un bouton explicite.
  - Domicile et Travail affichent un temps seulement si l'adresse existe, sinon « Définir l'adresse ».
- **Préparation :**
  - **Sans recharge :** pas de bande ni de chronologie, une ligne « 82 % → 78 % à l'arrivée ».
  - **Avec recharges :** bande d'énergie, première recharge, lien vers la chronologie, « Comparer · 3 » visible en haut.
  - Doublons retirés.
- **Comparaison :** cartes A, B, C avec arrivée, recharges, % à l'arrivée et énergie. Le motif est en clair (« sous ta réserve de 15 % »). Étiquettes A et B sur la carte.
- **Chronologie :**
  - rail continu cyan, capsules de recharge entrée → sortie, temps de route entre étapes ;
  - **la fin de liste est dégagée** : marge basse = barre Démarrer + navigation système, avec fondu. Voir `timeline_fin-*.png` et `controles/timeline-petit-longue-fin.png`.
- **Fiche borne :** puissance UTILE pour la voiture, durée, batterie entrée → sortie, coût, disponibilité avec son âge (jamais en vert garanti). Le reste est replié.
- **Navigation :**
  - bandeau bleu nuit A3, flèche cyan, hiérarchie A2 (distance, cartouche de route, rue, ligne « Puis ») ;
  - vitesse et limitation côte à côte, à gauche ;
  - **trio énergie :** « Batterie maintenant », « à la recharge Lidl · 155 km », « à Royan · arrivée ». Chaque valeur a un pictogramme différent, et la prochaine borne est encadrée ;
  - **adaptatif :** en ville et sur un trajet direct, une seule ligne (« 81 % maintenant · 80 % à l'arrivée »), ni bande ni trio.
- **Recharge en cours :**
  - le niveau est marqué « estimé » ;
  - un bandeau « Niveau estimé, pas mesuré » s'affiche tant que l'OBD2 n'est pas connecté.
- **Garage :** voiture miniature ou chevron classique, couleur au choix. Les deux options existent déjà dans le moteur (texture `car_<couleur>`).
- **Réglages :** « Couleur d'énergie sur le tracé » expérimentale et désactivable, réserves affichées, mention © OpenStreetMap et Organic Maps.
- **Cartes :** proposition « Pour ton trajet vers Royan » (7 régions), régions téléchargées, en cours et autour de toi.
- **Android Auto :**
  - seule la carte est dessinée par VoltNav (surface) ;
  - manœuvre, « Puis », estimation et boutons d'action sont ceux du modèle NavigationTemplate, avec les couleurs de l'hôte ;
  - le texte « Prochaine recharge » passe par le champ d'informations du modèle, à vérifier en vrai.

## Coloration énergétique (fonction expérimentale)
- **Règle :** ambre seulement là où (niveau prévu − incertitude du moteur) passe sous la **réserve configurée pour ce point** : bornes 10 %, destination 15 % dans la maquette = tes réglages. Aucun seuil fixe.
- Sur départ rural → Royan, l'ambre n'apparaît que sur les derniers kilomètres avant certaines bornes (Le Mans, Vivy, Angers). C'est voulu.
- **Confusions possibles et parades :**
  - **trafic :** il colore le tracé en rouge et en ambre. Donc l'énergie colorée est éteinte quand le trafic colore le tracé, ou bien le trafic garde la priorité. À trancher : je recommande « trafic prioritaire » ;
  - **recalcul :** le tracé en aperçu est gris (RoutePreview), donc pas de conflit ;
  - **alternatives :** elles restent grises et ne sont jamais colorées par l'énergie.
- **Technique :** on réutilise les couleurs par segment déjà utilisées pour le trafic (C++ de préparation des segments, pas de shader). Lot isolé, en dernier, désactivable, abandonné s'il fragilise le rendu.

## Contrôles responsive (`controles/`)
Petit écran 360×740 avec police ×1,3, destinations longues, fin de chronologie.
- **Corrigé :** les volets prennent la hauteur de leur contenu (plus de hauteur fixe), en-têtes repliables sur deux lignes, trio sur deux lignes au maximum.
- **Reste à traiter à l'intégration :**
  - comparaison en grille 2×2 sous ×1,3 ;
  - boutons de l'accueil empilés sous ×1,3 ;
  - nom de destination long tronqué avec « … » dans le bandeau de navigation, nom complet en fiche.

## Lots si tu valides
1. Palettes jour et nuit + tracé (styles seuls, testés ici sur le moteur réel).
2. Alternatives et bulles de variantes (C++ d'affichage).
3. Icônes de bornes et de destination (skin).
4. Écrans Android (composants du dossier phase 1, jetons ci-dessus).
5. Coloration énergétique (expérimentale, isolée).

Chaque lot passe en campagne émulateur groupée, Vulkan + OpenGL, jour + nuit, en partant du SHA Alpha 4 validé.

## Données fictives ou interpolées
- vitesses et limitations ;
- « Puis » ;
- Domicile 12 min ;
- horaires de Tesla Le Mans (interpolés) ;
- niveaux de navigation intermédiaires (92 %, 81 %) ;
- recharge en cours à 38 % ;
- Kona.

Les autres chiffres sont ceux de la campagne 4.

## Reproduire
`generateur/` contient :
- les maquettes : `node shoot.js <dossier> scène:thème` ;
- le patch de la palette : `palette_mapcss_apply.py`, puis `tools/unix/generate_drules.sh` ;
- le mode capture du bureau, réservé à l'étude et non destiné au produit : `screenshoter_etude.patch` et `capture_moteur.sh`.
