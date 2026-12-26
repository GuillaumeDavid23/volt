# Vue 3D des embranchements

À l'approche d'une sortie ou d'une bifurcation d'une route rapide, la carte bascule vers la route vue de derrière la voiture : les bonnes voies sont peintes, les panneaux disent où va chaque branche. Après l'embranchement, la carte revient. Un appui la rend tout de suite.

**État** : codée pour le téléphone. Vérifiée par des tests et des captures sur ordinateur, à partir de vraies cartes. Jamais vue sur émulateur, sur téléphone ni en voiture. Android Auto, ronds-points et insertions restent à faire.

## Règle

La vue ne montre que ce que la carte sait. En cas de doute, elle montre moins.

| Ce que la carte donne | Ce que la vue montre |
|---|---|
| Voies fléchées (`turn:lanes`) en accord avec l'embranchement | Toutes les voies, les nôtres en couleur, les flèches des autres |
| Forme des routes seulement | Les routes et le côté à prendre, sans aucune ligne de voie |
| Route entre deux branches, carrefour, voie de service, rond-point | Pas de vue : guidage habituel |

Les voies sont écartées dès qu'un détail ne colle pas : nos voies du mauvais côté, un trou entre elles, une autre voie avec la même flèche (`LaneSplit`). La barre des voies habituelle reste alors affichée. Une voie sans flèche continue tout droit.

Les panneaux ne portent que les numéros et les directions de la carte. Ils sont bleus seulement vers une autoroute : la carte ne donne pas la couleur du vrai panneau. Les arbres, les glissières et le relief sont un décor.

## Chemin des données

1. `libs/routing/volt_junction_view.*`, au calcul de l'itinéraire : pour chaque sortie ou fourche, la route 180 m avant et 260 m après, et les autres branches, en mètres autour de la fourche.
2. `FollowingInfo`, puis JNI et `RoutingInfo.junctionView` : à moins de 500 m ou de 30 s.
3. `JunctionSceneBuilder` : la carte dessine une route comme une seule ligne, donc les deux branches partent du milieu de la chaussée. Chacune est décalée sur ses propres voies, puis rejoint sa vraie ligne quand les routes se séparent.
4. `JunctionPainter` : perspective et dessin, avec les seuls appels de `JunctionCanvas`. Le téléphone, l'écran de la voiture et l'ordinateur ont chacun leur petite implémentation, donc la même image.
5. `JunctionMotion` : la voiture avance entre deux positions, la vue s'ouvre et se ferme. Rien ne se redessine à l'arrêt. Sans animations dans les réglages du téléphone, tout est immédiat.

## Scénarios et simulateur

De vrais embranchements sont gardés dans `android/libs/ev/src/test/resources/junctions/`, un fichier JSON chacun (données OpenStreetMap, ODbL). Ils viennent de routes publiques choisies pour les tests, jamais d'un trajet de testeur.

- Tests de la scène, quelques secondes : `cd android && ./gradlew :libs:ev:testDebugUnitTest --tests '*junction*'`
- Écran complet du téléphone, sans émulateur : `VOLT_SCREENSHOTS_DIR=/tmp/captures ./gradlew :app:testGoogleDebugUnitTest --tests '*VoltJunctionScreenshots'`
- Images d'une situation, sans Android : `tools/volt/junction_sim` (voir son README).

Nouveaux scénarios : `routing_integration_tests --filter=VoltJunctionScenarios`, avec `VOLT_JUNCTION_ROUTES` (un itinéraire par ligne : nom, départ, arrivée) et `VOLT_JUNCTION_OUT`.

## Mesures

Sur ordinateur, à comparer entre deux versions et non à un téléphone (`junction_sim --bench 1`) : scène construite en 3 à 9 ms, une image préparée en 0,2 à 0,3 ms pour 2 500 à 4 700 formes, 4 à 5 Ko alloués par image, aucune image bitmap gardée. La fluidité réelle reste à mesurer sur téléphone.

## Données attendues des prochaines cartes

Le nombre de voies (`lanes`) manque dans les cartes actuelles : beaucoup d'embranchements n'ont donc que la forme des routes. Il est demandé avec la position des voies, les changements de voie, les voies réservées, la connectivité et la superposition des routes.
