# Méthode : modifier VoltNav sans rouvrir les acquis

Valable pour toute modification, et surtout à partir de l'Alpha 7. La 6.1 sert de référence : ce qui y est validé le reste, sauf si une modification touche ce dont il dépend.

## 1. Avant de coder

Une branche par fonctionnalité, tirée de la branche d'intégration en cours. Son texte de PR dit, en quelques lignes :

1. **Le périmètre** : ce qui change, et ce qui ne change pas.
2. **Les critères d'acceptation** : ce qu'on doit voir ou mesurer pour dire que c'est fini, écrits avant le code.
3. **Les impacts** : le résultat de la commande du §2.
4. **Les tests** ajoutés, et ce qu'aucun test ne peut juger.
5. **Le retour arrière** : l'interrupteur qui coupe la fonction, ou « annuler la PR suffit ». Une donnée enregistrée dans un nouveau format demande une réponse : que fait la version précédente devant ce fichier ? `SavedDataTest` relit les fichiers des versions livrées : on y ajoute ceux de la nouvelle, sans toucher aux anciens.

Pas de modification transversale sans raison écrite. Un composant stable ne se réécrit pas en passant : c'est une PR à part, avec son bénéfice.

## 2. Connaître les impacts

`tools/volt/modules.json` range chaque fichier dans un module. Les liens entre modules sont calculés depuis le code.

```bash
python3 tools/volt/modules.py impact --since origin/main --text   # modules modifiés, dépendants, tests, essais à la main
python3 tools/volt/modules.py check                               # fichier sans module, lien nouveau entre deux modules
python3 tools/volt/modules.py links --write                       # accepte les liens actuels, après réflexion
```

Un lien nouveau entre deux modules est signalé. Il n'est pas interdit : il se justifie dans la PR, car il allonge pour toujours la liste des contrôles.

| Un acquis du cahier des charges… | Ce qu'on fait |
|---|---|
| son module n'est ni modifié ni dépendant | rien, il reste validé |
| son module dépend d'un module modifié | les tests automatiques suffisent s'ils le couvrent |
| son module est modifié | tests automatiques, puis revue du point et essai à la main seulement si `by_hand` le demande |

`tools/volt/cahier.py --review COMMIT` donne la liste des demandes concernées.

## 3. Les tests

- Un défaut corrigé vient avec un test qui échoue sans la correction. Si c'est impossible, la PR dit pourquoi.
- Un test vérifie un résultat attendu, pas qu'une fonction existe ou ne plante pas.
- Un test qui ne tourne pas ne protège rien : `test_report.py` affiche ce qui a tourné et ce qui s'est ignoré tout seul, et échoue si une suite est vide.
- On ne désactive pas un test pour faire passer une PR.
- Sur sa machine, une seule commande : `python3 tools/volt/check.py quick`, `feature` ou `release` ([CHECKS.md](CHECKS.md)). Elle choisit les tests d'après les fichiers modifiés et ne rejoue pas ce qui est déjà prouvé.

| Niveau | Ce qui tourne | Quand |
|---|---|---|
| Contrôles rapides | tests Kotlin, app, Android Auto, SDK, serveurs, style, modules | chaque PR |
| Tests ciblés | tests C++ des bibliothèques que la modification peut atteindre | PR qui touche le moteur |
| Avant fusion | APK, démarrage sur émulateur, mise à jour depuis les versions en service | PR prête |
| Après fusion dans la candidate | tout ce qui précède, tests C++ complets, trajets sur émulateur, version Google Play | automatique ; sur une PR avec les étiquettes `e2e` et `bundle` |
| Campagne | écrans, cartes réelles, bancs de recherche et d'itinéraires, Android Auto | avant une livraison, sur le PC |
| Essai physique | téléphone, voiture, boîtier OBD2 | une seule campagne regroupée par version |

Contrats entre l'application et les serveurs : `TesterServerTest` et `TelemetryServerTest` lancent le vrai serveur et lui parlent avec le code de l'application.

Plafonds de taille et de durée : `tools/volt/budgets.json`. On relève un plafond dans la PR qui en a besoin, avec la raison. Les durées sont celles de l'émulateur de la CI, elles ne disent rien d'un téléphone.

## 4. Interrupteurs

Une fonction expérimentale est coupée par défaut, derrière un réglage ou un `buildConfigField`. Elle ne change rien tant qu'elle est coupée, et un test le vérifie. L'interrupteur disparaît quand la fonction est validée ou abandonnée : il n'est pas fait pour rester.

Inutile pour une correction ou un écran retouché.

## 5. La version de référence

```bash
python3 tools/volt/reference.py write 6.1 --commit SHA --evidence DOSSIER
python3 tools/volt/reference.py check 6.1 --stable
```

Le script lit dans le commit les versions des outils, des bibliothèques, des sources du moteur, des cartes et des formats échangés avec les serveurs. Il prend dans `DOSSIER` un fichier JSON par preuve : APK, bundle, tests, émulateur, captures, performances, trajets, énergie, cartes, serveurs, téléphone, voiture. **Une version n'est appelée stable que si `--stable` passe** : toutes les preuves sont là, faites sur ce commit, sans échec, et les limites connues sont écrites.

Le dossier des preuves reste hors du dépôt, qui est public : ni lieu, ni date, ni heure d'un vrai trajet, ni donnée de testeur. Le dépôt garde l'empreinte de chaque fichier.

Puis : étiquette Git sur le commit, APK et bundle conservés, commit ajouté au registre [RELEASES.json](releases/RELEASES.json). Une étiquette de version ne se déplace jamais.
