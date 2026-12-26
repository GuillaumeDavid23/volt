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

