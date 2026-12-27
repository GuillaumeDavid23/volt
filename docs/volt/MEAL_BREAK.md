# Manger pendant la recharge

État : codé et testé automatiquement (JVM, images de rendu). Non essayé sur émulateur, téléphone ni voiture. Voiture électrique seulement.

## Ce que fait VoltNav

- La question ne se pose que si le trajet comporte une recharge et chevauche un repas : déjeuner (départ avant 12 h 45, arrivée après 13 h 15) ou dîner (départ avant 20 h, arrivée après 20 h 15), recharges comprises.
- Quatre réponses, à cumuler : restauration rapide, restaurant, boulangerie, courses. « Non merci » vaut pour ce trajet. La dernière réponse est proposée d'avance.
- Une recharge déjà prévue à la bonne heure, avec de quoi manger à côté, devient le repas. Sinon, jusqu'à six bornes sont essayées et la moins coûteuse est gardée, si le trajet ne s'allonge pas de plus de 15 minutes hors temps du repas. Sinon rien ne change, et l'écran le dit.
- La durée de l'arrêt est la plus longue des deux, jamais leur somme : 30 min (restauration rapide), 60 (restaurant), 20 (boulangerie) ou 15 (courses), plus 5 min pour se garer et marcher. Ce sont des ordres de grandeur choisis par VoltNav.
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

`VoltMealBreak` donne à la préparation les repas à demander (`asked`), la dernière réponse (`last`) et relance le calcul (`answer`). La réponse reste sur le téléphone, 12 heures au plus. `VoltMealText` écrit l'arrêt et la ligne des détails. Après une recharge, un repas prévu plus loin est gardé.

## Pas fait

- choisir une enseigne précise ;
- apprendre les heures de repas du conducteur ;
- proposer une pause sans recharge, ou à une voiture thermique ;
- l'iPhone : l'algorithme est dans le module commun, le fichier et la question n'y sont pas branchés ;
- les bornes ajoutées par une mise à jour faite sur le téléphone n'ont pas de lieux avant la version suivante.
