# Alpha 6.1 : système de design

Complète [`UI_2_0.md`](../design/UI_2_0.md) et remplace ses règles là où elles diffèrent. Les couleurs de la carte restent
dans `tools/volt/map_style/signals.json` et [`MAP_THEMES.md`](MAP_THEMES.md).

## 1. Principes

1. **Une question par écran, une action principale.** Le reste se tait.
2. **La carte d'abord.** Replié, un panneau ne prend pas plus d'un cinquième de la hauteur.
3. **Dire d'où vient un chiffre, sans l'expliquer partout.** Mesuré, calculé et saisi s'écrivent en deux mots ; le détail
   s'ouvre à la demande.
4. **Pas de fenêtre bloquante en roulant.**
5. **Une animation montre un changement**, sinon elle disparaît.

## 2. Couleurs : un rôle chacune

| Rôle | Jour | Nuit | Interdit pour |
|---|---|---|---|
| Action principale | encre `#0B1220` | cyan `#22D3FF` | décorer |
| Itinéraire et sélection | bleu `#0A72E8` | cyan `#22C7F5` | l'état d'une donnée |
| Énergie suffisante | vert | vert clair | un bouton |
| À vérifier | orange | orange clair | une donnée simplement saisie |
| Danger, arrêt | rouge | rouge | un avertissement léger |

Aucune information ne repose sur la seule couleur : un mot ou une icône l'accompagne. Contraste d'au moins 4,5:1 pour le
texte et 3:1 pour un texte de 24 sp ou plus.

## 3. Texte

| Style | Taille | Usage |
|---|---|---|
| Conduite | 32 sp gras | distance avant la manœuvre |
| Titre | 24 sp | un par écran |
| Valeur | 20 sp gras | heure, charge |
| Corps | 16 sp | tout le reste |
| Légende | 14 sp | hors conduite seulement |

Les tailles viennent des styles `Volt.TextAppearance.*`, plus aucune valeur en dur. Une phrase d'écran fait 90 caractères au
plus. Aucun mot n'est coupé à 200 %.

## 4. Espaces, formes, composants

- Grille de 4 dp ; marge d'écran de 24 dp ; 12 dp entre deux éléments liés, 24 dp entre deux groupes.
- Trois rayons : 12 (puce), 16 (bouton, carte), 28 (panneau).
- Boutons : principal plein, secondaire teinté, tertiaire en texte. Un seul principal par écran. Hauteur de 56 dp,
  et d'au moins 48 dp pour toute cible.
- Une carte regroupe des éléments qui vont ensemble ; un seul élément n'a pas besoin de carte.
- Choisir : feuille basse. Perdre des données : dialogue. Informer : message bref, sans action obligatoire.
- Icônes au trait de 2 dp, taille 24 dp, toujours libellées hors des gestes universels (retour, fermer, zoom).

## 5. États

| État | Règle |
|---|---|
| Chargement | squelette après 300 ms, jamais d'écran figé |
| Vide | une phrase et l'action qui remplit, pas de titre seul |
| Erreur | ce qui s'est passé, puis quoi faire |
| Hors ligne | l'app marche, seule la fonction absente le dit |
| Ancien, inconnu | date écrite et orange |
| Simulé | le mot « Simulation » toujours visible |

## 6. Animations

| Moment | Durée | Sens |
|---|---|---|
| Changement de panneau | 200 ms | continuité |
| Vue d'ensemble vers guidage | 900 ms au plus, interrompue au toucher | relier le trajet à la voiture |
| Nouvel itinéraire | 300 ms | montrer ce qui a changé |

Avec « Supprimer les animations » dans Android, toutes deviennent instantanées.

## 7. Carte premium, sans refaire les cartes

Du plus visible au plus coûteux. Tout se fait dans le moteur, sans régénération. Pour la 6.1 : 2, 1, puis le réglage de 3.
Les points 4 et 5 sont reportés tant que la fluidité et la stabilité sur S26 ne sont pas mesurées.

1. **Tracé.** Aujourd'hui un aplat avec un contour (`libs/shaders/GL/route.fsh.glsl`). Proposé : liseré net, cœur un peu plus
   clair, ombre douce, sans toucher aux couleurs du trafic. Même largeur visible, même position. La partie parcourue reste effacée
   (avis du fil Carte : l'atténuer remettrait du tracé derrière la voiture et aux boucles). Variante Metal en même temps.
2. **Transition de départ.** Du trajet entier à la voiture en un seul mouvement.
3. **Caméra.** Horizon plus lointain sur route rapide, plus proche avant une manœuvre. L'approche existe déjà
   (`drive_camera`, 18 s avant) : il faut la régler en roulant, pas la réécrire.
4. **Bâtiments.** Base légèrement assombrie et sommet clair, dans `area3d.vsh.glsl`. Ils restent transparents près du tracé.
5. **Horizon.** Brume courte de la couleur du ciel, qui cache aussi la limite des données. En dernier, et premier effet retiré ;
   elle passe sous le tracé et les noms.

Préalable : `map_frames.py` sur le S26 avec l'Alpha 6, puis après chaque effet. Un émulateur ne remplace pas cette mesure.

Non retenu pour la 6.1 : textures de façade, reflets, météo animée, modèles 3D de monuments, relief sombre. Coût élevé en
chaleur et en lecture, gain faible en conduisant.

**Hauteurs réelles.** La BD TOPO de l'IGN donne une hauteur pour beaucoup de bâtiments français. Elle demande un
appariement avec OpenStreetMap, un contrôle de licence et une nouvelle génération : étude pour la prochaine version des
cartes, pas pour la 6.1.

**Mode dégradé.** Les quatre paliers existants (ombres, 30 images/s, bâtiments) sont gardés. Les effets nouveaux se coupent
en premier. Aucun message ; l'état est écrit dans le diagnostic.

## 8. Voiture et repères

- Véhicule : trois formes (flèche, citadine, SUV) et cinq couleurs, contraste vérifié sur les trois thèmes.
- Destination : une seule marque, identique dans la recherche, la préparation et l'arrivée.
- Borne : éclair dans un hexagone. Carburant : pompe dans un carré. La forme suffit sans la couleur.

## 9. Référence visuelle

Les maquettes jour et nuit (navigation, recherche, préparation, premier démarrage) sont des propositions. Leurs lieux, durées
et charges sont des exemples. Seul le premier démarrage est déjà codé.

## 10. Formulaires et mouvement (codé, à voir sur émulateur)

- Un champ : son nom au-dessus, jamais dans le champ, donc jamais coupé. Fond plein, contour à la saisie, 52 dp au moins.
- Un formulaire est une carte en bas de l'écran, à portée du pouce, avec « Enregistrer » aligné sur les champs.
- Les écrans hérités d'Organic Maps (options de trajet, stockage, favoris, téléchargement sur la carte) suivent les mêmes
  cartes, sans ombre sous la barre de titre.
- Un écran arrive du côté droit en 200 ms et repart du même côté ; un formulaire monte du bas. Android retire ces
  mouvements quand « Supprimer les animations » est actif.
