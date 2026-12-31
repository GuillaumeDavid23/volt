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

## Optimisations de la PR 416

Avant `ab6ed9c33`, après `06024796b` (`32efecf63` sur émulateur : même calcul). Médiane, puis pire cas entre parenthèses.

Moteur C++, machine de développement du cloud, cartes 261110, cinq passages, les deux versions en même temps :

| Trajet | Premier itinéraire, avant | Après | Avec la recherche sans péage, avant | Après |
|---|---|---|---|---|
| Paris-Lyon | 11,9 s (16,8) | 11,9 s (16,5) | 72,5 s (82,3) | 72,6 s (82,4) |
| Paris-Marseille | 16,0 s (18,8) | 16,3 s (19,0) | 71,7 s (88,8) | 77,0 s (88,9) |
| Paris-Bordeaux | 12,9 s (15,7) | 12,9 s (15,9) | 29,9 s (36,2) | 30,0 s (36,2) |
| Lille-Strasbourg | 8,5 s (10,3) | 8,5 s (10,1) | 23,3 s (29,5) | 22,9 s (28,8) |
| Nantes-Lyon | 20,0 s (30,6) | 19,8 s (29,6) | 45,7 s (65,3) | 45,9 s (65,4) |

Machine partagée avec d'autres calculs : à comparer entre colonnes, pas au tableau précédent. Durées, distances, péages et tracés identiques sur ces cinq trajets et sur les trajets de `tools/volt/routing_bench`. Mémoire : écart de 6 Mo au plus.

Application sur émulateur GitHub, e-208, profil économique et planificateur ensemble, sans réseau, six passages après chauffe par version ([exécution 52926823986](https://github.com/GuillaumeDavid23/volt/actions/runs/52926823986)). « Moteur » est `36f03560d` : la colonne suivante ajoute l'application.

| Étape | Météo | Trajet | Avant | Moteur | Après |
|---|---|---|---|---|---|
| Jusqu'à « Démarrer » | sans | Abbeville-Boulogne, 32 % | 7,7 s (10,3) | 7,8 s (9,9) | 7,9 s (9,3) |
| | sans | Paris-Lille, 80 % | 43,9 s (48,8) | 46,0 s (51,8) | 42,7 s (45,2) |
| | inventée | Abbeville-Boulogne | 8,9 s (11,3) | 9,4 s (10,4) | 9,4 s (11,8) |
| | inventée | Paris-Lille | 48,5 s (52,0) | 47,2 s (51,5) | 46,2 s (51,0) |
| Recherche des autres itinéraires | sans | Abbeville-Boulogne | 6,4 s (8,1) | 6,2 s (7,9) | 6,2 s (7,5) |
| | sans | Paris-Lille | 58,0 s (72,7) | 60,6 s (73,4) | 53,0 s (57,6) |
| | inventée | Abbeville-Boulogne | 7,8 s (8,4) | 7,6 s (8,0) | 7,5 s (8,8) |
| | inventée | Paris-Lille | 67,0 s (75,4) | 63,4 s (69,7) | 62,8 s (73,8) |
| Fin des études, depuis la demande | sans | Abbeville-Boulogne | 18,5 s (23,0) | 19,5 s (22,8) | 18,2 s (21,5) |
| | sans | Paris-Lille | 52,7 s (59,3) | 54,6 s (61,0) | 51,1 s (53,3) |
| | inventée | Abbeville-Boulogne | 23,6 s (24,5) | 22,8 s (24,2) | 23,5 s (25,2) |
| | inventée | Paris-Lille | 66,0 s (71,0) | 65,6 s (69,2) | 63,9 s (71,0) |

Les passages d'une même version varient autant que les versions entre elles : aucun gain n'est démontré. 108 préparations, aucun plantage, aucune pause de plus d'une seconde. Mémoire médiane de 496 à 538 Mo, sans écart net. Ces temps d'émulateur ne disent rien d'un téléphone.

Études sur ordinateur, mêmes 1 000 configurations du corpus (six voitures, départ à 32 et 80 %, trois météos) et 3 000 bifurcations tirées au hasard, résultats identiques au caractère près :

| Étude | Processeur, avant | Après | Mémoire allouée, avant | Après |
|---|---|---|---|---|
| Autres façons de recharger | 208 s | 195 s | 149,6 Go | 139,6 Go |
| Vitesses 110 et 120 km/h | 55,5 s | 55,9 s | 40,6 Go | 40,6 Go |
| Bifurcation en guidage | 79 ms | 55 ms | 152 Mo | 69 Mo |

Un seul passage : 7 % de mémoire en moins pour les recharges et moitié moins pour la bifurcation sont sûrs, les temps sont indicatifs. L'arrêt des études périmées n'est pas chiffré.

Script des mesures sur émulateur : `tools/volt-e2e/prep_bench.py`, sur la branche `claude/project-thread-tpz7bs`.

## Campagne

`SmartCampaignTest` : 20 situations (voitures électriques, batterie usée, froid, chaleur, vent, pluie, essence, diesel, hybrides, prix absents, péage inconnu, aucune borne, réserve de 30 %) sur chacun des 22 trajets, soit 440 configurations, chacune avec les 4 styles et 5 limites. Règles vérifiées : chiffres jamais échangés entre itinéraires, réserve gardée, durée égale à la conduite plus les arrêts, économie annoncée égale à la différence des coûts, protections tenues, limites respectées ou dites, énergie conservée.
