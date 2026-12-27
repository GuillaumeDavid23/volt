# Vue 3D des embranchements

À l'approche d'une sortie ou d'une bifurcation d'une route rapide, la carte bascule vers la route vue de derrière la voiture : les bonnes voies sont peintes, les panneaux disent où va chaque branche. Après l'embranchement, la carte revient. Un appui la rend tout de suite.

**État** : codée pour le téléphone (animée) et pour Android Auto (image fixe). Vérifiée par des tests et des captures sur ordinateur, à partir de vraies cartes. Jamais vue sur émulateur, sur téléphone, sur le simulateur Android Auto ni en voiture. Ronds-points et insertions restent à faire.

## Règle

La vue ne montre que ce que la carte sait. En cas de doute, elle montre moins.

| Ce que la carte donne | Ce que la vue montre |
|---|---|
| Voies fléchées (`turn:lanes`) en accord avec l'embranchement | Toutes les voies, les nôtres en couleur, les flèches des autres |
| Pas de flèches, mais nombre de voies (`lanes`) connu avant et après, et la somme tombe juste | Toutes les voies, les nôtres en couleur, sans flèche sur les autres |
| Forme des routes seulement | Les routes et le côté à prendre, sans aucune ligne de voie |
| Route entre deux branches, carrefour, voie de service, rond-point | Pas de vue : guidage habituel |

Les voies sont écartées dès qu'un détail ne colle pas : nos voies du mauvais côté, un trou entre elles, une autre voie avec la même flèche (`LaneSplit`). La barre des voies habituelle reste alors affichée. Une voie sans flèche continue tout droit.

Le nombre de voies vient de la section `volt_tags` des cartes VoltNav (`indexer::VoltTags`), seulement pour une route à sens unique. S'il contredit les flèches, aucune voie n'est montrée. Une voie de plus après l'embranchement qu'avant : la carte ne dit pas laquelle se divise, donc aucune voie n'est désignée. Sur 16 trajets d'autoroute autour de Lille, Arras, Calais et Amiens, avec les cartes d'essai du 26/12 : 13 embranchements sur 45 avec les flèches seules, 27 avec cette règle, aucune contradiction. Lire une carte prend 7 à 24 ms sur ordinateur, une fois ; rien n'est mesuré sur téléphone. Sans cette section, la vue se comporte comme avant.

Les voies ne sont peintes que là où la carte donne ce nombre de voies (`lanesSince`). Une voie de sortie s'ouvre souvent peu avant : sur les 27 embranchements avec voies, le nombre ne vaut que sur les 34 à 110 derniers mètres pour 17 d'entre eux. Plus loin, la vue montre la chaussée et le côté à prendre, sans ligne ni flèche de voie.

Les panneaux ne portent que les numéros et les directions de la carte. Ils sont bleus seulement vers une autoroute : la carte ne donne pas la couleur du vrai panneau. Les arbres, les glissières et les bois à l'horizon sont un décor. Le pays est plat, car la carte ne donne pas le relief ici : aucune colline, aucun pont, aucun tunnel. Une bretelle voisine part le long du bord avant de rejoindre son vrai tracé. Une route voisine qui repasse par-dessus ou par-dessous l'embranchement s'arrête à côté : la carte ne dit pas encore laquelle est au-dessus, et la dessiner à niveau montrerait un carrefour qui n'existe pas.

## Chemin des données

1. `libs/routing/volt_junction_view.*`, au calcul de l'itinéraire : pour chaque sortie ou fourche, la route 420 m avant et 260 m après, et les autres branches, en mètres autour de la fourche.
2. `FollowingInfo`, puis JNI et `RoutingInfo.junctionView` : à moins de 300 m ou de 10 s. Plus loin, les voies de la fourche peuvent ne pas exister encore : la barre des voies suffit.
3. `JunctionSceneBuilder` : la carte dessine une route comme une seule ligne, donc les deux branches partent du milieu de la chaussée. Chacune est décalée sur ses propres voies, puis rejoint sa vraie ligne quand les routes se séparent.
4. `JunctionPainter` : perspective et dessin, avec les seuls appels de `JunctionCanvas`, que le téléphone et l'ordinateur implémentent chacun, donc la même image. `RoadPainter` peint le sol, `StandingPainter` ce qui est debout. Le portique s'efface en douceur avant de cacher la fourche. La voiture est au milieu de la bonne voie la plus à droite, jamais sur une ligne.
5. `JunctionArt` : bitume, herbe, arbres, bois et nuages, calculés une fois hors du fil principal, sans fichier dans l'APK. Ils quittent la mémoire quand la vue se ferme.
6. `JunctionMotion` : la voiture avance entre deux positions, la vue s'ouvre et se ferme. Rien ne se redessine à l'arrêt. Sans animations dans les réglages du téléphone, tout est immédiat.

## Niveaux de qualité

| Niveau | Pour | Images par seconde | Ce qui change |
|---|---|---|---|
| Haut | téléphones récents | 60 | matières et arbres fins, toute la végétation |
| Moyen | moins de 5 Go de mémoire, ou Android 9 et avant | 30 | matières et arbres deux fois moins fins, moins d'arbres |
| Bas | téléphones à mémoire réduite | 30 | couleurs unies, sans ombres ni nuages, peu d'arbres |

Le mode économie d'énergie retire un niveau (`VoltJunctionArt.qualityFor`). Si les images arrivent en retard, `JunctionPace` en retire un aussi. Les voies, les flèches et les panneaux sont les mêmes partout.

## Android Auto

Google interdit toute animation à l'écran en roulant (critère SA-1) et permet une image d'embranchement dans la carte de guidage (IU-1). La voiture reçoit donc une image fixe, dessinée une fois par embranchement avec le même code (`JunctionPainter.still`, `VoltCarJunction`) et passée à `RoutingInfo.setJunctionImage`. Elle n'a pas de curseur, qui semblerait donner la position. Elle n'est là qu'à l'approche, disparaît après l'embranchement et sans position, et suit le thème de la voiture. L'hôte choisit sa place et peut cacher les voies ou l'étape suivante pour la montrer.

## Scénarios et simulateur

De vrais embranchements sont gardés dans `android/libs/ev/src/test/resources/junctions/`, un fichier JSON chacun (données OpenStreetMap, ODbL). Ils viennent de routes publiques choisies pour les tests, jamais d'un trajet de testeur.

- Tests de la scène, quelques secondes : `cd android && ./gradlew :libs:ev:testDebugUnitTest --tests '*junction*'`
- Écran complet du téléphone, sans émulateur : `VOLT_SCREENSHOTS_DIR=/tmp/captures ./gradlew :app:testGoogleDebugUnitTest --tests '*VoltJunctionScreenshots'`
- Image envoyée à Android Auto : même commande avec `'*VoltJunctionCarScreenshots'`.
- Page pour charger un embranchement, avancer, figer et comparer à une référence : `junction_sim --serve 8765`.
- Images d'une situation, sans Android : `tools/volt/junction_sim` (voir son README).

Nouveaux scénarios : `routing_integration_tests --filter=VoltJunctionScenarios`, avec `VOLT_JUNCTION_ROUTES` (un itinéraire par ligne : nom, départ, arrivée) et `VOLT_JUNCTION_OUT`.

## Mesures

Sur ordinateur, à comparer entre deux versions et non à un téléphone (`junction_sim --bench 1`, 720 × 900) :

| | Première version | Bas | Moyen | Haut |
|---|---|---|---|---|
| Appels de dessin par image | 2 500 à 4 700 | 210 à 320 | 540 à 700 | 710 à 850 |
| Préparation d'une image | 0,2 à 0,3 ms | 0,04 à 0,15 ms | 0,06 à 0,2 ms | 0,06 à 0,2 ms |
| Mémoire allouée par image | 4 à 5 Ko | moins de 1 Ko | moins de 1 Ko | moins de 1 Ko |
| Matières, calculées une fois | aucune | 6 ms | 35 ms | 125 ms |
| Mémoire des matières | aucune | 0,15 Mo | 1,5 Mo | 5 Mo |

Sur 24 itinéraires de 5 à 60 km calculés avec les vraies cartes, préparer les vues ajoute 0,2 à 9,5 ms à un calcul de 20 ms à 3,3 s. Une scène se construit en 1 à 9 ms. La fluidité et la consommation réelles restent à mesurer sur téléphone.

## Données attendues des prochaines cartes

Le nombre de voies (`lanes`) manque dans les cartes publiées jusqu'ici : beaucoup d'embranchements n'ont donc que la forme des routes. Il est demandé avec la position des voies, les changements de voie, les voies réservées, la connectivité et la superposition des routes.
