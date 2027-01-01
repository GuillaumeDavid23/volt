# Manger en route

État : codé et testé automatiquement (JVM, images de rendu). Non essayé sur émulateur, téléphone ni voiture. Toute voiture : électrique, thermique ou hybride.

## Ce que fait VoltNav

- La question ne se pose que si le trajet comporte une recharge, ou dure au moins 2 h, et chevauche un repas : avec les heures habituelles, déjeuner (départ avant 12 h 45, arrivée après 13 h 15) ou dîner (départ avant 20 h, arrivée après 20 h 15), recharges comprises. Le conducteur peut régler ses deux heures de repas ; les fenêtres suivent.
- Plusieurs enseignes préférées (fast-foods, magasins) peuvent être choisies, et restent d'un trajet à l'autre. Même sans repas, elles départagent des bornes de durée proche. Pour un repas, elles passent avant les autres lieux ; s'il n'y en a pas sans long détour, un autre lieu est pris et l'écran le dit.
- Quatre réponses, à cumuler : restauration rapide, restaurant, boulangerie, courses. « Non merci » vaut pour ce trajet. La dernière réponse est proposée d'avance.
- Une recharge déjà prévue à la bonne heure, avec de quoi manger à côté, devient le repas. Sinon, jusqu'à six bornes sont essayées et la moins coûteuse est gardée, si le trajet ne s'allonge pas de plus de 15 minutes hors temps du repas. Sinon rien ne change, et l'écran le dit.
- La durée de l'arrêt est la plus longue des deux, jamais leur somme : 30 min (restauration rapide), 60 (restaurant), 20 (boulangerie) ou 15 (courses), plus 5 min pour se garer et marcher. Ce sont des ordres de grandeur choisis par VoltNav.
- Sans recharge qui puisse servir de repas (voiture thermique, trajet sans recharge), et seulement si le conducteur a dit vouloir manger, VoltNav propose un arrêt : jusqu'à trois lieux, à 10 km au moins l'un de l'autre. Il n'est ajouté qu'après un oui. Son temps sur place s'ajoute alors à l'heure d'arrivée, à la préparation comme en guidage (téléphone, notification, Android Auto), et la question le dit. Il diminue pendant le repas et disparaît si l'arrêt est retiré ou dépassé.
- Un lieu connu fermé à l'heure du passage est écarté. Sans horaires, il passe après et l'écran dit « horaires inconnus ».

Heures des fenêtres et seuils : `Meal` et `MealBreak` (`libs/ev`).

## Données

`tools/volt/charger_food.py` cherche dans les packs Places les lieux à moins de 350 m de chaque borne d'au moins 40 kW, au plus trois par type. Le 24/12/2026 : 10 108 stations sur 11 674 en ont un. Le fichier est sous ODbL 1.0, à cause des horaires d'OpenStreetMap. La distance est en ligne droite : l'écran écrit « à environ ».

| Type | Stations | dont horaires connus |
|---|---|---|
| Restauration rapide | 5 137 | 3 879 |
| Restaurant | 7 701 | 3 749 |
| Boulangerie | 5 035 | 2 944 |
| Courses | 7 841 | 6 087 |

## Dans l'app

`VoltMealBreak` donne à la préparation les repas à demander (`asked`), la dernière réponse (`last`) et relance le calcul (`answer`). La réponse reste sur le téléphone, 12 heures au plus. `VoltMealPause` propose l'arrêt sans recharge (`MealPauses`, `libs/ev`). `VoltMealStay` garde son temps, même si VoltNav est fermé. `VoltMealText` écrit l'arrêt et la ligne des détails. Après une recharge, un repas prévu plus loin est gardé. `VoltStopOrder` pose l'arrêt, et les recharges d'un trajet qui a déjà des étapes du conducteur, à leur place le long de la route : le moteur ajoute sinon tout nouvel arrêt après les autres (test `VoltStopOrderTest`).

## Pas fait

- repas avant une recharge : à la préparation, l'heure de passage à la borne ne compte pas le repas (en guidage, si) ;
- Android Auto, voiture thermique : la préparation sur l'écran de la voiture ne montre que le temps de route ;
- apprendre seul les heures de repas du conducteur (il les règle) ;
- sans recharge, les lieux proposés sont seulement ceux connus près des bornes rapides ;
- l'iPhone : l'algorithme est dans le module commun, le fichier et la question n'y sont pas branchés ;
- les bornes ajoutées par une mise à jour faite sur le téléphone n'ont pas de lieux avant la version suivante.
