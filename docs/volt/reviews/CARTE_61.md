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

## Reste à faire

- Émulateur puis téléphone : jour, nuit, portrait, paysage, texte à 200 %, virages rapprochés, trois thèmes.
- Images par seconde, mémoire et chaleur sur téléphone (`tools/volt/perf/map_frames.py`).
- Relief : la version Google Play n'a pas encore de fichier de relief, la campagne reste donc plate.
