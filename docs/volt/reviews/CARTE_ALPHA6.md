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

Rotation maximale dans les virages : 60 °/s avant, 36 °/s après. Un trajet réel, rejoué hors du dépôt, donne
le même sens : figées 1,6 → 0,1 % avec itinéraire et 77,8 → 0,3 % sans.

Limites : à l'arrêt, la voiture dérive un peu plus qu'avant (14 m cumulés contre 2 m avec itinéraire, sur 22 minutes),
surtout parce qu'elle finit sa correction après l'arrêt. L'écart maximal à la vraie position reste le même à 80 km/h
(10,6 m contre 10,4 m).

**Zoom automatique** : à l'arrêt, le moteur oubliait son zoom. Au départ, la carte se rapprochait donc d'un coup, puis
s'éloignait de nouveau. Le zoom est maintenant gardé pendant un arrêt ou une perte de signal. Sur un freinage depuis
90 km/h suivi d'un arrêt de 20 s, le plus grand saut passe de 1,16 à 0,13 niveau de zoom (calcul ; le test
`AutoZoomDoesNotJumpAfterAStop` en garde la limite à 0,2).

## 3. Qualité et fluidité

`FollowFrameRate` surveille le temps de chaque image en suivi. Quand les images sont en retard, la carte perd d'abord ce
qui se remarque le moins. Elle réessaie après 10 s, puis de moins en moins souvent, jusqu'à 10 minutes.

| Étape | Images par seconde | Ombres | Bâtiments |
|---|---|---|---|
| 1 | 60 | oui | oui |
| 2 | 60 | non | oui |
| 3 | 30 | non | oui |
| 4 | 30 | non | non |

Aucun réglage n'est montré : tant que la mesure sur téléphone n'en prouve pas le besoin, il ne ferait que déplacer la
question vers le conducteur.

| Mesure sur ordinateur, navigation dans le centre d'Amiens | Alpha 5 | Maintenant |
|---|---|---|
| Mémoire maximale du programme | 514 Mo | 519 Mo |
| Triangles des bâtiments | 100 % | 162 %, dont 62 % pour les ombres, retirées en premier |

**Pas encore mesuré**, car seul un téléphone peut le dire : images par seconde, images manquées, processeur, puce
graphique, batterie et chaleur. La télémétrie ne mesure que les images de l'interface Android, pas celles de la carte.

## 4. Trois thèmes

Les trois thèmes sont sélectionnables dans Réglages, Apparence, « Thème de la carte », quel que soit le mode jour, nuit ou
automatique ([MAP_THEMES.md](../MAP_THEMES.md)). Ils ont le même moteur, les mêmes données et le même contenu. Seules les couleurs changent, dans
`tools/volt/map_style/palettes.py`. Aucune carte n'est à régénérer.

| Thème | Idée | Force | Faiblesse |
|---|---|---|---|
| **Clarté** (par défaut, choisie par Guillaume le 22/12) | papier gris neutre, rues blanches, grands axes abricot ; nuit bleu nuit et ardoise | hiérarchie des routes immédiate, équilibre entre couleur et calme | la moins surprenante des trois |
| **Graphite** | plus la route est importante, plus elle est foncée ; nuit ardoise, routes argentées | l'itinéraire et le trafic sont les seules couleurs vives | la nature se remarque peu, le jour est froid |
| **Nature** | campagne verte, autoroutes orangées, bâtiments terre cuite ; nuit indigo et sarcelle | la plus vivante, la campagne est belle | la plus colorée, donc la moins calme |

![Thèmes de jour](alpha6-carte/variantes-jour.jpg)
![Thèmes de nuit](alpha6-carte/variantes-nuit.jpg)
![Format Android Auto](alpha6-carte/variantes-android-auto.jpg)

Scènes, de gauche à droite : centre-ville (Amiens), campagne (Somme), autoroute (A16), rond-point (Amiens), échangeur
(A1, Lille), arrivée au 12 rue des Jacobins (Amiens). Les événements de l'autoroute sont **fictifs**. La voiture n'est
pas dessinée par l'outil de rendu. Le format Android Auto est le moteur en 1280 × 720, pas une capture d'Android Auto.

## 5. Contenu selon le contexte

| Situation | Ce que la carte montre |
|---|---|
| Exploration libre | tout, sauf les numéros de maison |
| Navigation en ville | rues, voies piétonnes et cyclables, énergie utile et repères (hôpital, mairie, église, monument, stade, parc) ; ni boutique, ni restaurant, ni arrêt de bus, ni transformateur électrique (son éclair se confond avec une borne), ni sentier |
| Navigation à la campagne | comme en ville, avec les chemins agricoles, qui servent de repère, et sans piste cyclable |
| Autoroute, ou plus de 85 km/h pendant 8 s | seulement hôpitaux et énergie ; chemins et sentiers disparaissent ; retour sous 65 km/h |
| À moins de 800 m de l'arrivée | commerces et services de retour ; numéros de la rue de destination si une adresse précise est demandée |
| Véhicule électrique | stations-service masquées pendant la navigation |
| Véhicule thermique ou hybride non rechargeable | bornes masquées pendant la navigation |

Ville ou campagne : la limite de vitesse de la carte décide (50 km/h ou moins, c'est la ville). Si elle est inconnue, la
vitesse sert d'indice, avec un délai de 25 s pour qu'un arrêt à un carrefour ne compte pas comme une ville.

Les numéros viennent des cartes. S'ils manquent dans une rue, rien n'est inventé. La recherche n'est jamais filtrée.

## 6. Événements routiers

Quatre états, différents par la forme et pas seulement par la couleur :

| État | Dessin |
|---|---|
| Confirmé | disque rouge plein |
| Non confirmé par la source | anneau rouge |
| Prévu | anneau violet avec une horloge |
| Périmé | petit disque gris |

Pour ne pas surcharger la carte, une fermeture ou un accident confirmé apparaît dès le zoom 9, un bouchon au zoom 10, le
reste au zoom 12. Un événement non confirmé attend un zoom de plus, un événement prévu ou périmé deux de plus. Sur
l'itinéraire, tout apparaît trois zooms plus tôt. Un appui ouvre la fiche, avec le producteur et l'heure. Le moteur refuse
un événement sans cette mention, que la licence impose.

## 7. Bâtiments et 3D

- **Hauteur** : réelle quand la carte la connaît, sinon **estimée** pour le dessin et jamais affichée comme une donnée.
  La mesure des cartes est sévère : hauteur ou nombre d'étages connus pour 2 % des bâtiments du secteur de Lille, 1,5 %
  dans le Pas-de-Calais et 0,2 % dans la Somme. Presque toute la 3D est donc une estimation.
- **Monuments** : dessinés en plusieurs volumes quand OpenStreetMap les décrit ainsi. La cathédrale d'Amiens a environ
  17 volumes, jusqu'à 99 m. Aucune forme n'est ajoutée à la main.
- **Lumière** : cinq teintes de façade selon leur orientation, toit plus clair, ombre portée au sol. Le soleil est fixe,
  au nord-ouest, comme sur une carte classique : ce n'est pas l'heure réelle. Pas d'ombre la nuit ni sur autoroute.
- **Apparition progressive** : les bâtiments montent du sol quand on se rapproche.
- **Relief dynamique** : le moteur sait ombrer un relief, mais le fichier de relief indépendant n'existe pas encore
  (chantier Cartes). Rien n'est montré d'ici là.

Pour plus de réalisme, le meilleur gain serait la hauteur réelle de la BD TOPO de l'IGN, à la prochaine génération des
cartes. Toits en pente, ponts en volume et façades texturées restent écartés pour l'Alpha 6.

## 8. Itinéraire, carrefours et caméra

- **Bâtiments** : l'itinéraire est dessiné après eux, donc aucun ne peut le cacher. Autour d'un itinéraire, ils ont 60 %
  de leur hauteur et sont plus transparents (45 % d'opacité au lieu de 70 %).
- **Tracé** : contour bleu profond au lieu de presque noir, bleu de nuit moins éblouissant.
- **Échangeurs** : les bretelles sont plus claires que l'axe principal et leur bord est plus net.
- **Trafic** : le rouge et le violet sont réservés aux événements. Un contrôle automatique refuse une route d'une teinte
  voisine, dans les trois thèmes. Les autoroutes de Nature sont passées du corail à l'orangé pour cette raison.
- **Pictogrammes** : tuile arrondie de la couleur de la famille (restauration, commerce, service, culture, santé,
  hébergement) et hexagone pour l'énergie, comme les bornes de l'application. Les dessins intérieurs viennent d'Organic
  Maps ; arrêts, parkings et sports gardent leur forme d'origine.

| Caméra | Règle |
|---|---|
| Vitesse | de 0,35 m par point à 20 km/h à 3,5 m à 130 km/h, sans palier |
| Manœuvre | rapprochement progressif pendant les 18 dernières secondes (120 à 700 m), au plus deux fois plus près, sans jamais faire sortir la manœuvre de l'écran |
| Inclinaison | 50° en ville et sur route, environ 30° sur autoroute (à plat auparavant), 40° au plus près d'une manœuvre pour en lire la forme |

La caméra se rapproche des bifurcations, sorties et ronds-points, pas des simples « continuez tout droit ».

## 9. Vérifications

- C++ sur PC : `drape_frontend_tests` hors tests graphiques, `geometry_tests`, `style_tests`, et les tests d'`indexer_tests`
  (styles) et de `map_tests` (contexte, événements, rue de destination, mouvement) : verts.
- Contrôles des couleurs (`signals.py --check`) et des projets Xcode (`xcode_sources_check.py`) : verts.
- Android : réglages testés avec Robolectric, compilation Java et Kotlin, ktlint et detekt (`ev` et `app`) : verts. Le JNI
  passe la vérification de syntaxe du NDK arm64, sans compilation complète.
- Les images ci-dessus viennent du moteur sur PC, avec les couleurs et les règles de cette version.
- **Non fait** : tests graphiques OpenGL et Vulkan, compilation native Android et iOS, émulateur, téléphone, Android Auto,
  voiture. La fluidité, la chaleur et le confort de la caméra restent à juger sur téléphone.

Protocole pour la campagne commune Alpha 6 (émulateur, puis DHU, puis téléphone) :

1. Trajet simulé de 5 minutes en ville avec itinéraire, puis sans : la voiture ne s'arrête pas entre deux points GPS.
2. Virage serré et rond-point : la carte tourne sans à-coup.
3. Freiner jusqu'à l'arrêt, attendre 20 s, repartir : la carte ne se rapproche pas d'un coup.
4. Quitter l'itinéraire : le recalcul part aussi vite qu'avant.
5. Autoroute simulée : les commerces et les chemins disparaissent, sans clignoter autour de 85 km/h.
6. Itinéraire vers « 12 rue des Jacobins, Amiens » : les numéros de cette rue seule apparaissent à moins de 800 m.
7. Passer d'un véhicule électrique à un thermique dans le garage : bornes et stations s'échangent en navigation.
8. Événements routiers : les quatre états se distinguent de jour et de nuit, la fiche donne le producteur et l'heure.
9. Commande `?debug-info` : relever les images par seconde en suivi, en centre-ville.
10. Points 1 à 3, 5 et 8 dans Android Auto, de jour puis de nuit.
11. Réglages, « Thème de la carte » : les trois thèmes, puis jour et nuit ; le choix reste après un redémarrage.
12. Changer de thème sur le téléphone pendant qu'Android Auto affiche la carte.
13. Rue étroite entre des immeubles : le tracé reste entièrement visible.
14. Approche d'un rond-point et d'une sortie d'autoroute : la carte se rapproche sans à-coup, puis s'éloigne.

En voiture ensuite : chaleur et batterie du téléphone sur 30 minutes, comparées à l'Alpha 5.
