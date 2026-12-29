# Carte 6.1 : tracé, hiérarchie des routes et recadrage

Suite de [CARTE_ALPHA6.md](CARTE_ALPHA6.md). **Vu sur PC seulement** (moteur de rendu de l'application, sans carte
graphique) : ni émulateur, ni téléphone, ni Android Auto, ni voiture.

## Le défaut principal

De jour, la flèche de manœuvre était blanche et prenait toute la largeur du tracé. Sur des rues blanches, le trajet
semblait coupé à chaque virage. La flèche tient maintenant dans le tracé, qui reste bleu de chaque côté.

![Trois vues d'Amiens, avant puis après](carte-61/avant-apres-jour.jpg)

## Deux traitements comparés

Mêmes lieux, cadrages, modes et zooms : ville, campagne, autoroute, rond-point, arrivée, vue du trajet entier, paysage et
petit téléphone, de jour et de nuit.

| | A, retenu | B, écarté |
|---|---|---|
| Tracé | bordure très sombre | bordure blanche |
| Manœuvre | flèche blanche dans le tracé | flèche sombre pleine largeur |
| Routes | grands axes affirmés, bords plus nets | grands axes pâles |
| Lecture | tracé continu de jour et de nuit | la nuit, les manœuvres se confondent avec le fond ; de jour, la bordure disparaît sur les rues blanches |

Rapport de contraste du tracé, calculé sur les couleurs (WCAG ; Clarté) :

| Le tracé contre | Avant, jour | A, jour | B, jour | Avant, nuit | A, nuit | B, nuit |
|---|---|---|---|---|---|---|
| petites rues | 4,6 | 5,3 | 5,4 | 3,1 | 3,0 | 3,4 |
| fond | 3,9 | 4,7 | 4,4 | 8,1 | 8,3 | 8,4 |
| grands axes | 2,3 | 2,4 | 3,3 | 1,3 | 1,4 | 2,2 |
| eau | 2,6 | 3,1 | 3,4 | 5,5 | 5,4 | 5,4 |
| sa bordure contre les petites rues | 9,9 | 13,6 | 1,0 | 2,2 | 2,9 | 6,6 |

De nuit, le tracé se distingue des grands axes par sa teinte (cyan contre ocre) et sa bordure, pas par sa luminosité.

## Autres changements

- Clarté : nationales et départementales plus visibles sur la vue du trajet, bâtiments plus clairs, forêts plus douces,
  fond de nuit un peu plus profond.
- Nature, la nuit : fond sarcelle à la place du violet.
- « Voir tout le trajet » : `VoltPlanningCamera.showWholeTrip()` recadre à la demande, même après un geste. Le bouton
  est posé par l'écran de préparation.
- Aucune nouvelle couche, aucune nouvelle donnée, aucune carte à régénérer.

## Mesures

Même machine sans carte graphique, navigation dans Amiens, trois passages alternés de chaque version. Ces chiffres
servent à comparer, pas à prévoir la fluidité d'un téléphone.

| | Avant | Après |
|---|---|---|
| Temps moyen d'une image | 58,0 ms | 58,1 ms |
| Mémoire maximale, moyenne de trois passages | 590 Mo (564 à 625) | 602 Mo (573 à 655) |

L'écart de mémoire est plus petit que celui entre deux passages d'une même version.

## Revue du 25/12

Défauts vus sur les rendus PC, corrigés et rendus à nouveau :

- **La nuit, les bâtiments se confondaient avec le sol.** Façades et toits sont maintenant plus clairs que le sol, et leur
  couche moins transparente (`building_light.hpp`). Le jour ne change pas.
- **Des noms de rue étaient écrits sur la flèche de manœuvre**, au départ et à l'arrivée surtout. Un nom de rue n'est plus
  posé sur la flèche ; il reste ailleurs sur le tracé. Les autres icônes et les numéros de route
  ne changent pas.
- **Un feu tricolore pouvait couvrir la flèche de manœuvre** (vu sur émulateur). Un feu posé sur la flèche est masqué ; les
  autres restent, comme les radars. Rendu PC de jour et de nuit.
- **Les bâtiments disparaissaient en une image** quand l'appareil est en retard. Ils s'abaissent et s'effacent maintenant
  en 0,6 s, reviennent de la même façon, et leur image intermédiaire n'est plus calculée quand ils sont cachés.
- **Les ombres disparaissaient en une image** : même effacement progressif. Elles reviennent de la même façon quand la carte
  n'est plus en suivi. Testé en C++ seulement.
- **Aucun village nommé sur la vue d'un long trajet** (zoom 10). Les cartes actuelles les rangent au zoom 11 : le moteur lit
  maintenant ces noms un niveau plus tôt (`TileInfo::ReadPlaceCandidates`), pour les villages d'au moins 1 500 habitants.
  Aucune carte à régénérer. La prochaine génération les rangera au zoom 10 (`visibility.txt`).
- **Des numéros d'autoroute perdaient leur fond rouge**, texte blanc illisible. Quand une carte venait d'être installée,
  l'ancienne lecture d'une tuile pouvait se mêler à la nouvelle : routes dessinées deux fois, étiquettes en double. Une
  tuile invalidée revient maintenant avec une nouvelle génération (`ReadManager::Invalidate`), et l'ancienne est écartée.
  Fond présent sur 6 rendus sur 6, contre 1 sur 4 avant.

- **La carte devenait blanche au départ du guidage** (vu sur émulateur). Le passage au style voiture effaçait tout avant que
  les nouvelles tuiles soient prêtes. À couleurs égales, routes, surfaces et bâtiments restent maintenant affichés jusqu'à
  leur remplacement ; seuls les noms et les icônes reviennent après. Rejoué image par image sur PC : environ 0,35 s de
  carte vide avant, aucune après. Au changement jour/nuit ou de thème, la carte est toujours effacée, pour ne pas mêler
  deux palettes.
- **Le jour et la nuit se mélangeaient après un changement de thème** (vu sur émulateur). Avec OpenGL, l'application pensait
  que la carte serait recréée, alors que le changement jour/nuit la conserve. Elle est maintenant redessinée. Compilé par la
  CI, pas encore revu sur émulateur.
- **Deux attributions se superposaient en guidage** (vu sur émulateur). Le téléphone affiche en permanence celle de
  VoltNav : celle du moteur, temporaire, n'y est plus dessinée. Android Auto la garde. Pas encore revu sur émulateur.
- **Le guidage démarrait parfois sans tracé et sans suivre la voiture** (vu sur émulateur, un départ sur deux). Le passage au
  style voiture jette les tracés prêts mais pas encore reçus par l'affichage, et seuls les tracés déjà reçus étaient
  redemandés. Le suivi attend un tracé : il ne démarrait donc pas non plus. La liste des tracés demandés est maintenant tenue
  là où ils sont construits (`RouteBuilder`). Rejoué sur PC en redessinant l'itinéraire 2, 10, 25 et 40 ms avant le départ :
  4 départs sur 4 sans tracé avant, 4 sur 4 corrects après. Pas encore revu sur émulateur.
- **Un point bleu remplaçait la voiture après « Reprendre »** (vu sur émulateur). À l'arrêt, à côté de la route, le GPS ne
  donne pas d'orientation, et le moteur dessine alors un simple point. La voiture prend maintenant la direction de la route où
  l'itinéraire commence (`Route::MatchLocationToRoute`) ; une orientation mesurée est toujours gardée, et loin de
  l'itinéraire le point reste. Testé en C++ seulement.

Gardé tel quel : un nom de rue peut passer sur le tracé hors des flèches. Le nom de la rue suivie est utile, et le tracé
reste visible autour des lettres.

## Relief, lumière et profondeur (25/12)

La carte était juste, mais grise et plate. Rendu à nouveau sur PC, avant et après, dans les trois thèmes, de jour et de nuit,
en ville, en campagne, sur autoroute et à l'arrivée :

- **Bâtiments** : la façade s'assombrit vers le sol, le côté au soleil est un peu chaud et le côté à l'ombre un peu bleu, le
  bord des toits est net (clair la nuit). La couche est plus opaque ; elle reste plus légère autour d'un itinéraire, pour
  garder les rues visibles. Les hauteurs restent estimées pour presque tous les bâtiments.
- **Brume à l'horizon** (`horizon_haze.*`) : en vue inclinée seulement, le haut de l'écran tire vers le ciel. Elle suit
  l'inclinaison, sans saut, et passe sous l'itinéraire, les noms et les icônes.
- **Itinéraire** : plus clair dans son axe, il a du volume.
- **Jour et nuit** : la carte se vidait au changement (environ 2 s sur émulateur). La carte de jour reste maintenant
  dessinée jusqu'à ce que toutes les tuiles de nuit soient prêtes, 10 s au plus (3 s jusqu'à la 6.2), puis tout change
  d'un coup, et inversement. Filmé image par image sur PC : aucune image vide, carte à l'arrêt. En roulant, la fin de
  lecture des anciennes tuiles comptait pour les nouvelles et la carte se vidait quand même : corrigé dans la 6.2
  (`IsObsoleteAfterStyleSwitch`). L'itinéraire prend sa couleur de nuit un peu avant le fond.
- **À pied** : la carte tournait avec chaque tremblement de la main (boussole brute). Un petit écart est presque ignoré, un
  vrai virage est suivi en une demi-seconde environ (`SmoothCompass`). Testé en C++ seulement.

Les shaders de Vulkan sont compilés à part (`tools/unix/generate_vulkan_shaders.sh`) : sans cette étape, un nouveau programme
fait planter l'app au démarrage et un shader modifié garde son ancien rendu, alors que le rendu PC (OpenGL) est bon.

Coût de la brume : 65 à 81 ms par image (médianes) avec elle et 66 à 74 ms sans elle, sur un PC sans carte graphique. L'écart
est dans la variation d'un essai à l'autre. Rien mesuré sur téléphone.

## Attribution, boutons et arrivée (26/12)

Défauts vus pendant la revue des écrans sur émulateur, corrigés et contrôlés sur PC seulement :

- **Attribution** : elle se mélangeait aux noms de lieux et à l'icône de la voiture. Elle a maintenant un fond arrondi, de
  jour et de nuit, et reste entière au-dessus de la feuille « Reprendre » (`VoltMapAttributionView.keepAbove`).
- **Noms sous les boutons** : l'app donne au moteur la place de l'attribution et des boutons (`VoltMapCovers`,
  `Framework::SetScreenObstacles`). Aucun nom ni aucune icône de la carte n'y est dessiné ; les repères de l'utilisateur
  (arrivée, étapes, résultats de recherche) restent. Sur la voiture, cette liste est vide.
- **Arrivée** : le drapeau cachait le nom de la ville. Le nom de la destination est écrit sous le drapeau aussi pendant le
  guidage, et ses couleurs suivent le passage du jour à la nuit.

Rejeu sur émulateur (26/12, 37b02fac) : le nom de l'arrivée est bon, trois défauts restaient. Corrigés ensuite, tests et
captures sur PC seulement, à rejouer :

- **La voiture était sous l'attribution en guidage** : elle se place maintenant au-dessus (`VoltMapArea.carOffset`).
- **Le panneau du trajet cachait ou coupait l'attribution** : elle se place au-dessus de lui, ou à côté en paysage, comme
  pour la recherche et la fiche d'un lieu. Son fond s'arrête à son texte.
- **Un nom revenait sous le zoom au passage en nuit** : l'app effaçait la place des boutons pendant que l'écran se recrée.
  Elle la garde. Cause probable : sur PC, le moteur dessine bien le nom pendant ce temps, puis le retire.

## Sorties et fourches (26/12)

Une sortie quitte souvent la route à 2 ou 3 degrés : le tracé glissait dessus et rien ne montrait l'endroit ni le côté. Le
tracé fait maintenant un pas net du côté de la sortie, puis revient sur son axe en 200 m environ, ou avant la manœuvre
suivante. La flèche de manœuvre et la place sans nom de rue suivent ce pas.

- Marqués : sorties et virages légers du moteur, sous 35 degrés. Jamais un virage normal, un rond-point, ni une fourche à
  moins de 60 m environ de la manœuvre suivante.
- Seulement en guidage et de près : tracé droit en préparation et en vue d'ensemble. Le pas s'efface entre 50 et 10 m
  avant la sortie, la voiture reste donc sur le tracé.
- C'est une mise en valeur au vrai point de sortie, pas la voie exacte à prendre.

Contrôlé sur PC en OpenGL : tests C++, six vraies sorties de jour, une de nuit, le passage de la voiture sur une sortie et
un départ en ville. Shaders de Vulkan refaits mais jamais exécutés, Metal jamais compilé. À voir sur émulateur, téléphone
et en voiture.

## Reste à faire

- Passage en nuit pendant le guidage : 0,16 s d'image noire vue sur émulateur (0,6 s à l'origine), avant la carte de jour
  gardée. Absente du rendu PC. Cause probable : Android recrée l'écran au changement de mode. À juger sur téléphone.
- Émulateur puis téléphone : jour, nuit, portrait, paysage, texte à 200 %, virages rapprochés, trois thèmes.
- Images par seconde, mémoire et chaleur sur téléphone (`tools/volt/perf/map_frames.py`).
- Relief : la version Google Play n'a pas encore de fichier de relief, la campagne reste donc plate.
