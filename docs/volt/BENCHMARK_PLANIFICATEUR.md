# Banc du planificateur intelligent

Trajets publics, de ville à ville, calculés par le vrai moteur de VoltNav sur les cartes 261110, puis étudiés avec les bornes et les tarifs de péage livrés dans l'application. Ordinateur seulement, températures et prix de référence, sans trafic. Aucun trajet réel, aucune donnée de testeur.

Rejouer : `volt_routing_bench --variants_dir` (avec `--long_trips` pour les longs trajets), puis `SmartCorpusBuilder`, puis `VOLT_SMART_BENCHMARK=<fichier> ./gradlew :libs:ev:testDebugUnitTest --tests '*SmartBenchmarkTest'`.

## Ce que montrent les chiffres

- En 6.2, le mode économique gardait l'itinéraire du moteur dans tous les cas sauf Amiens-Arras : un péage évité n'y comptait pas comme une économie.
- En 6.3, le mode économique trouve un trajet moins cher sur 11 des 22 trajets avec l'e-208, pour 25 à 81 minutes de plus. Le mode Intelligent, celui par défaut, ne change que Paris-Rouen (25 minutes de plus, environ 15 € de moins) et Amiens-Arras.
- Les autres trajets gardent l'itinéraire du moteur : aucune économie n'est inventée.
- Les longs trajets sans péage (Paris-Lyon, Paris-Bordeaux, Lille-Strasbourg, Paris-Marseille) existent mais durent bien plus longtemps. Ils sont montrés, jamais recommandés d'office.
- Nantes-Lyon sans péage : environ 109 € de moins pour 52 minutes de plus avec l'e-208, recharges comprises. Le mode économique le recommande.
- La recherche s'arrête à 700 km à vol d'oiseau, soit environ 800 km de route. Au-delà (Lille-Nice, 1 160 km), la route sans péage trouvée dure 19 h 43 au lieu de 10 h 50 et demande plusieurs minutes de calcul.

Colonnes « Économique » et « Intelligent » : écart avec l'itinéraire que le moteur met en tête.

### e-208, 80 %

| Trajet | Moteur | Économique 6.2 | Intelligent 6.3 | Économique 6.3 | Cartes |
|---|---|---|---|---|---|
| paris-lille | 162 min, 31,82 € | le même | le même | +81 min, -21,27 € | 2 |
| abbeville-boulogne | 54 min, 12,73 € | le même | le même | +37 min, -10,42 € | 2 |
| paris-rouen | 100 min, 19,28 € | le même | +25 min, -15,45 € | +25 min, -15,45 € | 2 |
| amiens-saintquentin | 55 min, 9,88 € | le même | le même | +25 min, -7,62 € | 2 |
| lachapelle-bercy | 19 min, 0,25 € | le même | le même | le même | 1 |
| creteil-nanterre | 36 min, 1,23 € | le même | le même | le même | 1 |
| paris-lyon | 359 min, 84,31 € | le même | le même | le même | 2 |
| paris-marseille | 613 min, 148,90 € | le même | le même | le même | 2 |
| paris-bordeaux | 451 min, 113,17 € | le même | le même | le même | 2 |
| lille-strasbourg | 415 min, 107,33 € | le même | le même | le même | 2 |
| nantes-lyon | 537 min, 150,76 € | le même | le même | +52 min, -108,55 € | 2 |
| brest-rennes | 175 min, 9,42 € | le même | le même | le même | 2 |
| grenoble-briancon | 117 min, 4,39 € | le même | le même | le même | 1 |
| metz-nancy | 48 min, 2,03 € | le même | le même | le même | 1 |
| lyon-grenoble | 72 min, 18,02 € | le même | le même | +39 min, -14,22 € | 2 |
| marseille-nice | 142 min, 29,42 € | le même | le même | +72 min, -23,56 € | 2 |
| rouen-lehavre | 63 min, 13,57 € | le même | le même | +28 min, -10,93 € | 2 |
| orleans-blois | 47 min, 9,15 € | le même | le même | +27 min, -7,55 € | 2 |
| paris-reims | 93 min, 18,58 € | le même | le même | +40 min, -13,41 € | 2 |
| amiens-boulogne | 80 min, 19,16 € | le même | le même | +52 min, -15,49 € | 2 |
| doullens-fruges | 52 min, 1,40 € | le même | le même | le même | 1 |
| amiens-arras | 70 min, 12,03 € | -1 min, -10,23 € | -1 min, -10,23 € | -1 min, -10,23 € | 1 |

### Model 3, 80 %

| Trajet | Moteur | Économique 6.2 | Intelligent 6.3 | Économique 6.3 | Cartes |
|---|---|---|---|---|---|
| paris-lille | 147 min, 28,72 € | le même | le même | +80 min, -19,35 € | 2 |
| abbeville-boulogne | 54 min, 12,97 € | le même | le même | +37 min, -10,29 € | 2 |
| paris-rouen | 100 min, 19,67 € | le même | +25 min, -15,36 € | +25 min, -15,36 € | 2 |
| amiens-saintquentin | 55 min, 10,12 € | le même | le même | +25 min, -7,53 € | 2 |
| lachapelle-bercy | 19 min, 0,30 € | le même | le même | le même | 1 |
| creteil-nanterre | 36 min, 1,39 € | le même | le même | le même | 1 |
| paris-lyon | 308 min, 76,95 € | le même | le même | le même | 2 |
| paris-marseille | 516 min, 141,51 € | le même | le même | le même | 2 |
| paris-bordeaux | 387 min, 114,88 € | le même | le même | le même | 2 |
| lille-strasbourg | 356 min, 103,40 € | le même | le même | le même | 2 |
| nantes-lyon | 455 min, 138,34 € | le même | le même | le même | 2 |
| brest-rennes | 160 min, 8,87 € | le même | le même | le même | 1 |
| grenoble-briancon | 117 min, 5,09 € | le même | le même | le même | 1 |
| metz-nancy | 48 min, 2,23 € | le même | le même | le même | 1 |
| lyon-grenoble | 72 min, 18,34 € | le même | le même | +39 min, -14,06 € | 2 |
| marseille-nice | 129 min, 29,49 € | le même | le même | +85 min, -22,77 € | 2 |
| rouen-lehavre | 63 min, 13,83 € | le même | le même | +28 min, -10,81 € | 2 |
| orleans-blois | 47 min, 9,33 € | le même | le même | +27 min, -7,47 € | 2 |
| paris-reims | 93 min, 18,99 € | le même | le même | +40 min, -13,26 € | 2 |
| amiens-boulogne | 80 min, 19,51 € | le même | le même | +52 min, -15,31 € | 2 |
| doullens-fruges | 52 min, 1,62 € | le même | le même | le même | 1 |
| amiens-arras | 70 min, 12,33 € | -1 min, -10,24 € | -1 min, -10,24 € | -1 min, -10,24 € | 1 |

### essence

| Trajet | Moteur | Économique 6.2 | Intelligent 6.3 | Économique 6.3 | Cartes |
|---|---|---|---|---|---|
| paris-lille | 139 min, 47,38 € | le même | le même | +88 min, -18,73 € | 2 |
| abbeville-boulogne | 54 min, 19,87 € | le même | le même | +37 min, -11,43 € | 2 |
| paris-rouen | 100 min, 30,59 € | le même | +25 min, -17,26 € | +25 min, -17,26 € | 2 |
| amiens-saintquentin | 55 min, 17,00 € | le même | le même | +25 min, -8,87 € | 2 |
| lachapelle-bercy | 19 min, 1,17 € | le même | le même | le même | 1 |
| creteil-nanterre | 36 min, 4,39 € | le même | le même | +8 min, -1,29 € | 2 |
| paris-lyon | 272 min, 101,53 € | le même | le même | le même | 2 |
| paris-marseille | 449 min, 168,43 € | le même | le même | le même | 2 |
| paris-bordeaux | 337 min, 136,77 € | le même | le même | le même | 2 |
| lille-strasbourg | 309 min, 125,16 € | le même | le même | le même | 2 |
| nantes-lyon | 392 min, 163,01 € | le même | le même | le même | 2 |
| brest-rennes | 160 min, 26,45 € | le même | le même | le même | 2 |
| grenoble-briancon | 117 min, 13,68 € | le même | le même | le même | 1 |
| metz-nancy | 48 min, 6,76 € | le même | le même | le même | 1 |
| lyon-grenoble | 72 min, 27,17 € | le même | le même | +45 min, -15,25 € | 2 |
| marseille-nice | 129 min, 45,36 € | le même | le même | +85 min, -24,47 € | 2 |
| rouen-lehavre | 63 min, 21,43 € | le même | le même | +28 min, -11,98 € | 2 |
| orleans-blois | 47 min, 14,71 € | le même | le même | +27 min, -8,56 € | 2 |
| paris-reims | 93 min, 31,06 € | le même | le même | +40 min, -13,61 € | 2 |
| amiens-boulogne | 80 min, 30,58 € | le même | le même | +52 min, -17,52 € | 2 |
| doullens-fruges | 52 min, 5,10 € | le même | le même | le même | 1 |
| amiens-arras | 70 min, 20,83 € | -1 min, -14,22 € | -1 min, -14,22 € | -1 min, -14,22 € | 1 |

### Temps de calcul

| Étape | Médiane | Pire trajet |
|---|---|---|
| Étudier un itinéraire (recharges, énergie, coût) | 2,0 ms | 381,0 ms |
| Classer les itinéraires et écrire les cartes | 0,0 ms | 0,2 ms |
| Autres façons de recharger | 0,0 ms | 1581,7 ms |
| Vitesses 110 et 120 km/h | 2,0 ms | 778,1 ms |

Machine de développement du cloud, meilleur de 3 passages. Ces calculs se font sur un fil à part, après l'affichage du trajet. Temps sur téléphone non mesuré.

## Recherche sans péage des longs trajets

Moteur C++, même machine, un passage. Le premier itinéraire s'affiche sans attendre la suite.

| Trajet | Premier itinéraire | Avec la recherche sans péage | Itinéraires avant | Itinéraires après |
|---|---|---|---|---|
| Paris-Lyon | 9,5 s | 56,1 s | 1 | 2 |
| Paris-Marseille | 18,2 s | 79,0 s | 1 | 2 |
| Paris-Bordeaux | 11,7 s | 28,7 s | 1 | 2 |
| Lille-Strasbourg | 8,0 s | 22,1 s | 1 | 2 |
| Nantes-Lyon | 15,1 s | 37,0 s | 1 | 2 |

Mémoire et temps sur téléphone non mesurés.

## Campagne

`SmartCampaignTest` : 20 situations (voitures électriques, batterie usée, froid, chaleur, vent, pluie, essence, diesel, hybrides, prix absents, péage inconnu, aucune borne, réserve de 30 %) sur chacun des 22 trajets, soit 440 configurations, chacune avec les 4 styles et 5 limites. Règles vérifiées : chiffres jamais échangés entre itinéraires, réserve gardée, durée égale à la conduite plus les arrêts, économie annoncée égale à la différence des coûts, protections tenues, limites respectées ou dites, énergie conservée.
