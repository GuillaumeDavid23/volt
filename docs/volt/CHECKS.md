# Vérifier une modification : `quick`, `feature`, `release`

Une seule commande, trois niveaux. Les tests sont les mêmes partout, seul le choix change.

```bash
python3 tools/volt/check.py quick               # pendant qu'on écrit : fichiers non commités, tests qui les nomment, style, écrans
python3 tools/volt/check.py feature             # une fonctionnalité entière : tous les modules touchés, Kotlin, Python et C++
python3 tools/volt/check.py release             # tout, puis les trajets sur émulateur si la machine en a un
python3 tools/volt/check.py feature --plan      # dit seulement ce qui serait lancé
tools/volt-e2e/campaign.sh route.yaml           # un scénario, sur l'app déjà installée : données, cartes et émulateur gardés
```

## Ce que chaque niveau garantit

| Niveau | Tests choisis | Écrans | Ne prouve pas |
|---|---|---|---|
| `quick` | classes qui nomment un fichier modifié, les plus proches d'abord, dans 20 s de tests ; en C++, tests des fichiers qui incluent la modification | ceux des classes choisies | les modules voisins : la commande écrit ce qu'elle laisse à `feature` |
| `feature` | tous les tests des modules modifiés et de ceux qui les utilisent, suites C++ que la modification atteint | tous, une fois (344 images) | l'émulateur : les scénarios concernés sont nommés à la fin |
| `release` | tous les tests, tout le style, toutes les suites C++ | tous, dans toutes les classes de captures | le téléphone et la voiture |

La CI reste la référence avant fusion et ne dépend pas de ces commandes. Ses exigences n'ont pas baissé.

## Comment les tests sont choisis

Aucune liste n'est tenue à la main. `modules.py` lit dans le code qui utilise quoi, ressources Android comprises : un dessin mène à l'écran qui l'affiche, puis à son test. Un fichier qu'aucun test ne nomme est signalé.

## Un résultat acquis le reste

Chaque test réussi est noté avec l'empreinte de tout ce dont il dépend (`~/.cache/volt-checks/passed.json`). Tant que rien n'y change, il n'est pas rejoué, même après un changement de branche. `--fresh` ignore ces résultats.

- Test de `libs/ev` : son code, tout ce que ce code utilise, ses ressources, les fichiers qu'il ouvre par leur chemin, la construction.
- Test de l'app, d'Android Auto ou du SDK : tout le code et toutes les ressources Android, car un écran peut ouvrir une classe par son nom.
- Suite C++ : toutes les sources du moteur et les données.
- Trajets sur émulateur : l'app, le moteur, les données et les scénarios.

Dans le doute, l'empreinte prend plus que nécessaire. Un test qui ouvre un fichier du dépôt par son chemin doit aussi l'avoir dans `android/groovy/volt-checks.gradle`, sinon Gradle garderait un ancien résultat : `check_test.py` le vérifie.

## Écrans

Les captures vont dans `android/build/volt-checks/screens`. Celles qui ont bougé depuis la fois précédente sont dans `screens-changed` : avant, après, différences. Une nouvelle scène se range dans une classe `*Screenshots`, et rien d'autre n'est à déclarer. La carte elle-même n'y est pas : ces captures dessinent les vrais écrans sans le moteur.

## Règles

- Un défaut corrigé garde un test qui échoue sans la correction (METHODE.md §3).
- Dans un scénario, attendre un état, pas une durée. Une durée n'est permise que si elle fait partie de l'essai (temps passé en arrière-plan, réseau absent), et un commentaire le dit.
- `-Pvolt.checks` fixe la version et le commit pour que les tests ne dépendent plus de la date. Gradle refuse de construire une APK avec.

## Mesures

Du 26/12/2026. « Machine de 4 cœurs » : 14 Go de mémoire, sans émulateur. À chaud : Gradle déjà ouvert, compilation incrémentale. Une mesure par ligne, sauf mention contraire.

### Boucle de développement (machine de 4 cœurs)

| Étape | Avant | Après |
|---|---|---|
| Un fichier de l'app modifié : tests qui le nomment, style, captures | 19,4 s pour les tests, 24 s de plus pour le style, choix des tests à la main | `quick` : 8 à 15 s, tout compris |
| Un fichier du moteur C++ modifié, avec ses tests | 28 à 57 s | `quick` : 16 à 22 s |
| Style, rien à refaire | 24 s | 0,9 s |
| Module d'interface, le plus large (82 classes, 344 captures) | 5 min 44 : toute la suite (5 min 20) et le style (24 s), faute de choix automatique | `feature` : 2 min 33 |
| Tous les tests de l'app, d'Android Auto et du SDK | 5 min 20 | 3 min 13 |
| `map_tests` et `generator_tests` ensemble | 175 s | 62 à 70 s |
| Rejouer sans aucun changement | 5,8 s pour les tests de l'app et 24 s de style ; les suites C++ repartaient de zéro | 4,5 s, C++ compris |

Toutes les suites C++ après une modification du moteur : 3 min 09 (`feature`), au-dessus de la cible de 3 min.

`release` sans émulateur, sans aucun résultat acquis : 9 min (2 893 tests Kotlin et Java, 280 Python, 32 suites C++, 2 026 captures).

### CI

| Tâche | Avant (médiane) | Après |
|---|---|---|
| Trajets sur émulateur, compilation comprise | 39,9 min | 18,5 min : une compilation (4,1 min) puis quatre émulateurs en même temps, 8,5 à 14,3 min chacun |
| Démarrage et mise à jour sur émulateur | 6,9 min, l'un après l'autre | 6,2 min, en même temps |
| Tests de l'app et d'Android Auto | 5,9 min | 5,2 min, avec une centaine de tests de plus (montre, compteur de vitesse, assistant) |
| Tests rapides et style | 3,1 min | 2,7 à 3,2 min : pas de gain |
| Moteur C++, toutes les suites (`osm_auth_tests` échoue : le serveur d'essai d'OpenStreetMap coupe la connexion) | 6,5 min | 6,9 à 7,2 min : pas de gain, la compilation domine |

### Émulateur (PC, avant)

Campagne complète, compilation comprise : 69 min. Démarrage à froid de l'émulateur 15 à 17 s, avec installation et données 28 s, ouverture de la carte 1,6 à 5 s, un itinéraire Amiens-Reims 41 à 170 s. Pendant la campagne, 110 lectures d'écran ont pris 309 s et 100 attentes fixes 158 s. Capture 0,48 s, geste 0,17 s.

### Émulateur (PC, après)

`campaign.sh menu.yaml`, app compilée et émulateur déjà lancé : 52 et 53 s, dont 47 s de scénario et 3 à 4 s de compilation. La campagne complète n'a pas encore été chronométrée.

### Pièges

- Les programmes de test démarrent avec le compilateur léger de Java, dont la réserve de code (48 Mo) est trop petite pour toute la suite : une fois pleine, la suite ne finit plus. `volt-checks.gradle` en demande 256.
- Un programme de test de l'app prend jusqu'à 3,7 Go. Leur nombre suit la mémoire de la machine : 2 pour 14 à 16 Go, 3 pour 19 Go. `-Pvolt.testForks=1` le force.
- Android ignore un lien identique à celui qui a ouvert l'app : un essai par liens démarre d'abord l'app par son icône.
- Une app déjà ouverte ne voit pas une carte copiée après son démarrage.
