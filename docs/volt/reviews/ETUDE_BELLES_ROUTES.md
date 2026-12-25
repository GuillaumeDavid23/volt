# Itinéraire par les belles routes : étude

Étude du 25/12/2026, point 2.9 du cahier 6.1. Rien n'est codé, rien n'est mesuré sur un vrai trajet : les poids
proposés sont des points de départ à régler sur le banc. Document commun aux chantiers Maps et guidage.

## 1. Recommandation

Faisable dans le moteur actuel, sans service extérieur ni nouvelle donnée, pour une première version fondée sur la
**classe de route, les virages et l'absence de ville**. Le paysage (forêt, côte, points de vue) viendrait ensuite et
demande une nouvelle section dans nos cartes.

L'itinéraire serait **une proposition nommée** (« Belles routes, +12 min »), jamais un réglage silencieux : le
conducteur voit le temps, la distance et la batterie à l'arrivée avant de choisir. Elle ne remplace aucune des deux
propositions sans péage ni celle avec péage.

## 2. Ce que l'on sait déjà de chaque route

| Critère | Disponible au calcul | Où |
|---|---|---|
| Classe (autoroute, nationale, départementale…) | oui | `RoadGeometry::GetHighwayType` |
| Tracé, donc virages | oui, points et distances de la route | `RoadGeometry::GetPoint`, `GetDistance` |
| Traversée de ville | oui | `RoadGeometry::IsInCity` |
| Dénivelé | oui, si la carte a ses altitudes | `RoadGeometry::GetJunction` |
| Revêtement mauvais ou absent | oui, en tout ou rien | `RoutingOptions::Dirty`, tiré de `psurface` |
| Forêt, côte, eau, points de vue | dans la carte (`landuse-forest`, `natural-coastline`, `tourism-viewpoint`) mais **pas liés aux routes** | à précalculer à la génération |
| Étiquette OSM `scenic=yes` | absente de nos cartes, et trop rare pour compter dessus | 11 876 voies dans le monde entier (taginfo, 25/12/2026) |

Deux produits de moto suivent la même voie. Calimoto dit combiner les virages, le degré d'urbanisation et l'état du
revêtement ([source](https://support.calimoto.com/hc/en-us/articles/10514787546908-Our-Twisty-Roads-Algorithm)).
Le projet Curvature note chaque route d'après le rayon du cercle passant par trois points voisins
([source](https://github.com/adamfranco/curvature)) ; il est sous GPL 3 : on peut s'inspirer de l'idée géométrique,
**pas reprendre son code**.

## 3. Première version proposée

Un profil de plus dans `libs/routing/volt_weighting`, avec le même principe que les autres : des multiplicateurs
toujours supérieurs ou égaux à 1, donc une recherche qui reste exacte, et une durée affichée qui reste la vraie.
On ne donne pas de bonus à une belle route, on renchérit les autres.

| Terme | Point de départ | Raison |
|---|---|---|
| Autoroute | × 1,6 | le contraire de ce que l'on cherche |
| Voie express | × 1,4 | idem |
| Traversée de ville | × 1,3 | feux, trafic, ralentisseurs |
| Départementale droite | × 1,15 | une belle route a quelques courbes |
| Départementale sinueuse, hors ville | × 1,0 | la cible |
| Petites routes, chemins, revêtement mauvais | poids du profil Confort | belle route ne veut pas dire route étroite ou abîmée |

« Sinueuse » se calcule au chargement de la route : part de sa longueur dont le rayon de courbure est entre 30 m et
300 m. En dessous de 30 m, c'est un lacet ou un carrefour, qui fatigue plus qu'il ne plaît en voiture. Le bruit de
numérisation d'OSM impose de lisser le tracé avant de mesurer.

Garde-fous, sur le modèle de `KeepSmootherRoute` et `ChooseRoutes` :

- pas plus de 30 % ni plus de 30 min de plus que la meilleure route sans péage ;
- au moins 25 % du trajet réellement différent ;
- un gain net : nettement moins d'autoroute et de ville, plus de routes sinueuses ; sinon, on ne propose rien ;
- elle respecte les choix du conducteur : péages, petites routes, Paris, grandes villes, zones évitées.

## 4. Confort de conduite

Le profil **Confort** existe dans le moteur (peu de petites routes, peu de changements de direction, revêtement
correct). Confort et belles routes s'opposent sur les virages : ce sont deux envies distinctes, à ne pas fondre dans un
seul curseur. L'état du revêtement est à prendre avec prudence : beaucoup de routes n'ont aucune information, et
« inconnu » ne doit pas s'afficher comme « bon ».

## 5. Limites et risques

- **Longs trajets.** Au-delà de 300 km, le moteur utilise des poids précalculés entre les cartes : le profil n'agirait
  qu'au départ et à l'arrivée. La proposition serait donc limitée à 300 km, comme les alternatives actuelles.
- **Temps de calcul.** Une recherche de plus, après la première route, donc sans la retarder. À mesurer.
- **Énergie.** Moins vite mais avec du relief : le sens de l'effet dépend du trajet. Le planificateur existant doit
  chiffrer cette route comme les autres, sans promesse d'économie.
- **Bornes.** Moins de bornes rapides hors des grands axes : la proposition disparaît si le trajet n'est pas faisable.
- **Paysage.** « Belle » serait déduit de la forme de la route. Le texte doit dire ce que l'on sait, par exemple
  « moins d'autoroute, plus de virages », et pas « panoramique ».

## 6. Étapes et critères

1. Mesure de la sinuosité, fonction pure dans `libs/routing`, testée sur des tracés connus (droite, arc, lacets, bruit).
2. Profil et garde-fous, essayés sur le banc : une dizaine de trajets publics (littoral, montagne, plaine), avec la
   durée, la part d'autoroute, de ville et de routes sinueuses. Critère : sur un trajet de plaine sans intérêt, rien
   n'est proposé.
3. Quatrième carte dans la comparaison, téléphone et voiture, ou choix « Belles routes » dans les options du trajet.
4. Plus tard, avec les cartes : part de chaque route à moins de 200 m d'une forêt, d'un plan d'eau ou de la côte, dans
   une nouvelle section documentée, lisible aussi sur iPhone. À joindre à une génération déjà décidée. Le poids ajouté
   aux fichiers et le temps de génération sont à mesurer avant de décider.

Les étapes 1 à 3 changent le choix d'une route : elles se valident ensuite **en roulant**, seul moyen de juger si une
route plaît.

## 7. Place dans la 6.1

Le point 2.9 demandait d'étudier : ce document est le livrable. Le développement change le choix des routes et se juge
sur la route ; il vient après la 6.1, sur décision de Guillaume.
