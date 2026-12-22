# Carte Alpha 6 : fluidité, style et 3D (22/12/2026)

Sections 10 et 11 du cahier Alpha 6. Base : `b458f0dd` (Alpha 5 de référence).
**Rien n'est validé sur téléphone, en voiture ni dans Android Auto.** Les chiffres viennent d'une simulation et les
images du moteur de rendu lancé sur un ordinateur.

## 1. Pourquoi la voiture sautait

| Cause | Effet | Correction |
|---|---|---|
| Sans itinéraire, aucune position n'était calculée entre deux points GPS | la voiture bouge 0,2 s puis s'arrête 0,8 s, chaque seconde | prédiction active aussi sans itinéraire, à partir de 4 m/s |
| Un déplacement de moins de 1,1 m environ était ignoré | avance par crans sous 15 km/h | seuil ramené à environ 1 cm |
| L'animation durait exactement une période (0,2 s) | tout retard se voit comme un arrêt | animation de 0,3 s, relancée avant sa fin |
| Prédiction par différence de deux positions bruitées, temps supposé et non mesuré | à-coups à chaque point GPS | vitesse et cap mesurés, temps réel écoulé, points en retard compensés |
| Correction d'un point GPS absorbée en 0,2 s | accélération visible | correction étalée sur environ une seconde |
| Rendu bridé à 30 images par seconde en suivi | mouvement haché sur un écran à 60 ou 120 Hz | 60 images par seconde, avec repli |

Le lissage du GPS seul n'aurait donc pas suffi : la plupart des causes étaient dans l'affichage.

**Séparation demandée.** Seul le dessin est lissé. Le suivi d'itinéraire, la détection de sortie de route et la voix
reçoivent la même chaîne de positions, avec une prédiction plus juste, sans le lissage. Un écart de plus de 30 m est
montré tout de suite. Sans signal, la prédiction s'arrête après 2 s.

## 2. Mesures avant et après

`vehicle_motion_tests` fait passer les mêmes trajets dans l'ancienne et la nouvelle chaîne, avec les vraies animations
du moteur, à 60 images par seconde. « Figées » : images où la voiture n'avance pas alors qu'elle roule.

| Trajet simulé | Figées avant | Figées après | Erreur de vitesse avant | Erreur de vitesse après |
|---|---|---|---|---|
| 80 km/h, ligne droite | 1,1 % | 0 % | 14 % | 6,5 % |
| 10 km/h | 50,7 % | 1,5 % | 110 % | 19 % |
| Freinage, arrêt, départ | 8,6 % | 0 % | 44 % | 16 % |
| Virages et rond-point | 2,5 % | 0 % | 28 % | 9 % |
| Points GPS en retard (jusqu'à 0,3 s) | 3,8 % | 0 % | 30 % | 7 % |
| Signal perdu 5 s | 9,3 % | 7,1 % | 130 % | 87 % |
| 50 km/h sans itinéraire | 78,4 % | 0 % | 197 % | 7 % |

Rotation maximale dans les virages : 60 °/s avant, 36 °/s après. Un trajet réel du 22/12, rejoué hors du dépôt, donne
le même sens : figées 1,6 → 0,1 % avec itinéraire et 77,8 → 0,3 % sans.

Limites : à l'arrêt, la voiture dérive un peu plus qu'avant (14 m cumulés contre 2 m avec itinéraire, sur 22 minutes),
surtout parce qu'elle finit sa correction après l'arrêt. L'écart maximal à la vraie position reste le même à 80 km/h
(10,6 m contre 10,4 m).

**Pas encore mesuré** : images par seconde réelles, images manquées, processeur, puce graphique, mémoire et chaleur.
La télémétrie ne mesure que les images de l'interface Android, pas celles de la carte.

## 3. Niveaux de qualité

Fait : `FollowFrameRate` choisit entre 60 et 30 images par seconde. Il descend à 30 quand les images sont en retard en
moyenne sur 1,5 s au moins, car 30 régulières valent mieux que 45 irrégulières. Il réessaie après 10 s, puis attend deux
fois plus longtemps à chaque échec, jusqu'à 10 minutes.

| Niveau | Images par seconde | Bâtiments 3D | Perspective | État |
|---|---|---|---|---|
| Éco | 30 | non | oui | proposé ; le mode économie d'énergie du moteur coupe déjà les bâtiments 3D |
| Équilibré | 60 | oui | oui | proposé |
| Élevé | 60 | oui, avec les effets à venir | oui | proposé, inutile tant que ces effets n'existent pas |
| Auto | 60 puis 30 | oui | oui | **codé, seul comportement actuel** |

Conseil : ne montrer aucun réglage tant que la mesure sur téléphone n'en prouve pas le besoin.

## 4. Style

**Numéros de maison** : plus jamais dessinés, à aucun zoom. Les adresses restent dans les cartes : la recherche par
numéro, l'adresse de destination et les numéros de route ne changent pas.

**Retirés du style de conduite** : clôtures, murs, haies, glissières, mémoriaux, œuvres d'art, ruines, calvaires, bornes
historiques, centres d'art, consignes à colis, horodateurs, location de motos. Cafés, restaurants, bars et restauration
rapide n'apparaissent qu'au zoom le plus proche. Tout reste dans la recherche et dans le style de consultation.

**Trois palettes** dans `tools/volt/map_style/palettes.py`, chacune de jour et de nuit :

| Palette | Idée | Force | Faiblesse |
|---|---|---|---|
| **Atelier** (appliquée) | papier chaud, routes ambre | l'itinéraire est la seule ligne bleue | s'éloigne du bleu de l'interface |
| Horizon | gris froid, verts et eau plus vifs | la plus proche de l'Alpha 5 | itinéraire bleu sur routes bleutées |
| Relief | carte topographique, forêts marquées | la plus belle en campagne | la plus chargée, autoroutes corail proches du rouge du trafic |

Changer de palette : `tools/volt/map_style/palettes.py horizon`, puis `tools/unix/generate_drules.sh`.

![Avant et après](alpha6-carte/avant-apres.jpg)
![Navigation](alpha6-carte/navigation.jpg)
![Format Android Auto](alpha6-carte/android-auto.jpg)
![Trois palettes](alpha6-carte/palettes.jpg)

Les vues « Android Auto » sont le rendu du moteur au format 1280 × 720, pas une capture d'Android Auto.

## 5. Ce que la 3D peut devenir

Le moteur sait déjà extruder les bâtiments, incliner la vue et ombrer le relief. Une carte `.mwm` contient hauteur,
hauteur minimale et niveaux des bâtiments, mais ni forme de toit ni arbre isolé (seulement les alignements d'arbres).

| Idée | Coût | Avis |
|---|---|---|
| Couleurs, hiérarchie des routes, contours des bâtiments | styles seuls | fait |
| Hauteur plausible quand elle manque, façades plus sombres que le toit | moteur, sans shader ni triangle en plus | fait ; hauteur **estimée**, à ne jamais afficher comme une donnée |
| Apparition progressive des bâtiments au zoom | moteur, petit | prochain pas conseillé |
| Ombre portée simple au sol (contour décalé, uni) | moteur, moyen, triangles en plus | bon effet, à mesurer d'abord |
| Occlusion au pied des murs, lumière selon l'heure | shader OpenGL, Vulkan et Metal | à essayer après l'ombre |
| Ponts surélevés et échangeurs en volume | moteur, important ; seules les couches relatives existent | étude séparée |
| Vraies hauteurs (BD TOPO de l'IGN) | données en plus, cartes à régénérer | meilleur gain de réalisme, avec la prochaine génération |
| Toits en pente, arbres stylisés | données en plus et moteur | plus tard |
| Relief 3D sous les routes | moteur, très important | non pour l'instant |
| Façades texturées, monuments modélisés, photoréalisme | disproportionné | écarté |

## 6. Vérifications

- `drape_frontend_tests` hors tests graphiques : verts. Tests ajoutés : numéros de maison, hauteurs, cadence.
- `map_tests` : mouvement du véhicule et extrapolation verts.
- Non fait : tests graphiques OpenGL/Vulkan, compilation Android et iOS, téléphone, Android Auto.

Protocole court pour l'émulateur et le DHU :

1. Trajet simulé de 5 minutes en ville avec itinéraire, puis sans : la voiture ne s'arrête pas entre deux points GPS.
2. Virage serré et rond-point : la carte tourne sans à-coup.
3. Quitter l'itinéraire : le recalcul part aussi vite qu'avant.
4. Commande `?debug-info` : relever les images par seconde en suivi, bâtiments 3D allumés puis éteints.
5. Rechercher « 12 rue de Metz Amiens » : l'adresse est trouvée, aucun numéro n'est dessiné sur la carte.
6. Mêmes points 1, 2 et 4 dans Android Auto (DHU), de jour puis de nuit.

En voiture ensuite : chaleur du téléphone sur 30 minutes, 60 images par seconde contre Alpha 5.
