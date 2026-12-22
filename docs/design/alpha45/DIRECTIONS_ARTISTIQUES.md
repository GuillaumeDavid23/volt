# VoltNav Alpha 4.5 · Second passage : trois directions artistiques sur l'ergonomie A

18/12/2026. Ergonomie A conservée (carte dominante, ligne d'étape partagée, véhicule + niveau dans la barre Démarrer). Seule la direction artistique change.

**Statut :** MAQUETTES. Fond = MapLibre GL + tuiles OpenStreetMap (schéma OpenMapTiles), restylées pour approcher ce que Drape peut faire. Ce n'est PAS un rendu de l'app, ni de l'émulateur, ni un essai réel. Rien n'est compilé ni intégré.

## Livrables
- `ecrans/` : 30 écrans en 1236×2745 (412 dp × 3), un par direction × écran × thème. Nommage `A2-nav-night.png`. À ouvrir sur le téléphone en plein écran.
- `planches/A1-jour.png` … `A3-nuit.png` : les 5 écrans d'une direction.
- `planches/comparer-{nav,prep,timeline,station,home}.png` : un écran, trois directions, jour et nuit.
- `generateur/` : sources (MapLibre, Playwright). `node shoot.js` régénère tout.

Trajets réels (OSRM) : départ rural → Amiens (30 %, recharge Ville-le-Marclet, alternative directe) et départ rural → Royan (697 km, 5 recharges). Chiffres = ceux de la campagne 4 sur la candidate b81e5a20.

**Données fictives ou interpolées, à ne pas lire comme mesurées :**
- vitesse 47 km/h et limite 50 ;
- « Puis à 300 m » ;
- horaires de Tesla Le Mans (interpolés) ;
- Domicile 12 min et Travail 34 min (accueil A2) ;
- connecteur « à confirmer ».

## Les trois directions

### A1 · Minimalisme automobile premium
- **Principe :** tableau de bord allemand haut de gamme. Presque monochrome, la couleur est réservée à l'itinéraire et aux alertes.
- **Typographie :** Roboto Flex, chiffres en graisse légère (300) très grands. Le chiffre est l'image.
- **Carte :** grège clair le jour, graphite la nuit. Routes en gris à peine contrastés, bâtiments presque invisibles.
- **Itinéraire et marqueurs :** tracé bleu dense, bordure foncée. Bornes en pastille blanche cerclée, destination en carré noir.
- **Points forts :** le plus calme, vieillit bien, aucun effet.
- **Limite :** la hiérarchie repose sur la taille seule. Au soleil, les chiffres légers perdent en lisibilité, et l'identité VoltNav reste faible (pourrait être n'importe quelle marque).

### A2 · Navigation moderne, immersive, cartographie dominante
- **Principe :** la carte est le produit.
- **Carte :** palette verte et bleue naturelle, perspective forte (62°), zoom rapproché.
- **Carte de manœuvre :** bandeau bleu plein, numéro de route en cartouche jaune, ligne « Puis ».
- **Itinéraire :** tracé à reflet central.
- **Marqueurs :** véhicule en chevron blanc détouré (lisible sur le tracé), bornes en goutte, destination en goutte drapeau.
- **Navigation :** une seule ligne de 4 chiffres en bas (arrivée, durée, km, % à destination) et une carte « prochaine recharge » flottante.
- **Points forts :** lecture instantanée en conduite, la plus familière.
- **Limite :** proche des standards du marché (Google Maps, Waze), identité moyenne. Tracé jour à 3,8:1 sur fond, suffisant (3:1 requis pour un graphique) mais le plus faible des trois.

### A3 · Identité VoltNav, signature électrique
- **Principe :** bleu nuit et cyan électrique ; le niveau de batterie devient un langage graphique.
- **Signature, tracé coloré par l'énergie :** cyan tant que le niveau prévu ≥ 22 %, ambre sous 18 %, transition courte entre les deux.
- **Signature, bande de trajet horizontale :** départ, recharges en hexagones, arrivée. La même bande sert en préparation, en navigation, dans la frise et (à terme) dans la notification.
- **Bornes :** hexagone bleu nuit à contour cyan avec le niveau à l'arrivée.
- **Navigation :** gros bloc vitesse, bandeau de manœuvre bleu nuit.
- **Points forts :** reconnaissable au premier coup d'œil, et l'information énergie est lue sur la carte au lieu d'être cherchée dans un tableau.
- **Limite :**
  - le tracé coloré demande du C++ (voir plus bas) ;
  - l'ambre ne doit jamais être lu comme une alerte de panne : seuils = réserve configurée, pas de nouveau seuil ;
  - la direction la plus exigeante à bien réaliser.

## Contrastes mesurés (WCAG)

| Élément | A1 | A2 | A3 |
|---|---|---|---|
| Texte secondaire, jour | 6,3 | 6,2 | 6,9 |
| Texte secondaire, nuit | 6,5 | 7,6 | 7,0 |
| Tracé, jour sur fond | 5,1 | 3,8 | ≥ 4,5 |
| Tracé, nuit sur fond | 7,1 | 6,6 | 9,5 |
| Accent / bouton | 5,8 | 7,1 (nuit) | 9,7 (cyan 9,1, ambre nuit 10,6) |

Tout est ≥ 4,5:1 pour le texte et ≥ 3:1 pour les graphiques.

## Ce qui change par rapport au premier passage
- **Préparation :**
  - les variantes sont étiquetées sur la carte (« 1 h 05 » sélectionnée, « 1 h 02 · 13 % » avec le motif) ; toucher l'étiquette sélectionne la variante, comme les bulles actuelles ;
  - « Comparer · 2 » est visible sans ouvrir de menu ;
  - le véhicule et le départ % forment une pastille, l'arrivée et le % à destination sont au même niveau que la durée.
- **Frise :**
  - une colonne continue dont le trait change d'état (roulé, recharge, à venir) ;
  - capsules de recharge avec entrée → sortie % ;
  - pictogramme distinct pour départ, recharge, pause et arrivée ;
  - plus de liste administrative.
- **Fiche borne :**
  - nom, réseau et puissance UTILE pour la voiture (99 kW max sur une borne 125 kW) en tête, puis durée, niveaux et coût ;
  - disponibilité affichée avec son âge (« inconnue, relevé il y a 9 h »), jamais en vert « garanti » ;
  - le reste est replié.
- **Navigation :** manœuvre > vitesse > arrivée > énergie. L'énergie (prochaine recharge, % à destination) n'apparaît qu'en bas, jamais dans la zone de manœuvre.
- **Cartographie :** palettes refaites, routes hiérarchisées par largeur plutôt que par couleur, moins de bâtiments et de POI, halos de noms renforcés, tracé avec bordure contrastée.

## Étude cartographique : styles ou C++

### Faisable par les styles seuls (MapCSS + régénération des drules, aucun risque moteur)
- **Palettes jour et nuit complètes :** `data/styles/{default,vehicle}/{light,dark}/colors.mapcss`. Le mode voiture utilise le style `vehicle`, c'est lui qu'on refait d'abord.
- **Couleurs du tracé :** `Route`, `RouteOutline`, `RoutePreview`, `RouteFake` et alternatives, dans `style.mapcss` (constantes lues par le moteur).
- **Hiérarchie des routes :** largeurs par zoom, bordures, ordre de priorité, masquage des voies de service et des chemins aux zooms de conduite (Roads.mapcss).
- **Réduction du bruit :** bâtiments, POI non utiles en voiture, limites administratives.
- **Noms de rues :** taille, graisse, halo et priorité. Les polices restent celles du moteur.
- **Icônes :** bornes et destination sur la carte (symboles du skin, régénération du skin).

**Risque :** nul pour Vulkan et OpenGL, ce sont des données. Seule précaution : régénérer les fichiers dans un commit séparé et vérifier les deux thèmes sur l'émulateur.

### Demande du C++ limité, sans toucher aux shaders
- **Largeur du tracé :** tableaux `kRouteHalfWidthInPixel*` dans `route_shape.cpp`.
- **Alternatives :**
  - opacité `kAlternativeRouteAlphaMul` (`routing_manager.cpp`) ;
  - dessin des bulles `RouteAltMark` (`routing_mark.cpp`) : texte, fond, contenu « 1 h 02 · 13 % » ;
  - la sélection au toucher existe déjà.
- **Tracé coloré par l'énergie (A3) :** réutiliser le mécanisme des couleurs par segment du trafic (`RouteTraffic*`), en passant des segments colorés depuis Volt. Pas de nouveau programme GPU, donc pas de risque Vulkan. Le niveau vient du planificateur existant, aucun algorithme modifié.
- **Véhicule :** texture et échelle de `Arrow3d` (`arrow3d.cpp`, la texture voiture existe déjà). Le chevron A2 = nouvelle texture sur le même maillage.
- **Zoom et perspective en navigation :**
  - échelles de `CalculateZoomBySpeed` (`my_position_controller.cpp`) ;
  - angle de `Allow3dMode` / perspective en guidage ;
  - à régler par paliers de vitesse.

**Risques :**
- aucun nouveau shader ni nouvel état de rendu ;
- piège connu : un état de rendu texturé ne doit être utilisé que par un programme qui déclare la texture (Vulkan), donc pas de nouvelle combinaison programme/état ;
- tester chaque lot en Vulkan ET OpenGL sur l'émulateur.

### Hors périmètre Alpha 4.5 (shaders ou refonte)
Reflet central animé du tracé, ombres portées, relief 3D des bâtiments, effet lumineux du tracé A3. Ce sont des imitations dans les maquettes. En vrai : halo = deuxième tracé large et transparent (style), pas d'effet GPU.

## Lots proposés après ton choix
1. Palettes et hiérarchie (styles seuls).
2. Tracé, bordure et alternatives (C++ limité).
3. Marqueurs, véhicule, zoom et perspective.
4. Écrans Android (frise, fiche borne, navigation, préparation), avec les composants du dossier phase 1.
5. Tracé énergie (A3 seulement).

Chaque lot = une PR, une campagne émulateur groupée, Vulkan + OpenGL, jour + nuit.

## Recommandation
**A3 pour l'identité** (tracé énergie, bande de trajet, bornes hexagonales, bleu nuit et cyan), **avec la hiérarchie de navigation d'A2** :
- bandeau de manœuvre plein avec cartouche de route et « Puis » ;
- ligne de 4 chiffres ;
- véhicule en chevron détouré.

A1 est la plus élégante sur une capture mais la moins lisible en roulant, et ne dit pas « VoltNav ».
