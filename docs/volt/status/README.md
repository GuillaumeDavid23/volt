# Suivi d'avancement de VoltNav

Source unique : `docs/volt/PROJECT_STATUS.json`. Pages générées (ne pas modifier à la main) :
`docs/volt/PROJECT_STATUS.md` (lisible sur GitHub) et `docs/volt/PROJECT_STATUS.html` (tableau de pilotage, même gabarit
`dashboard.html` que le serveur). Accès permanent depuis le PC et le téléphone : conteneur Docker privé (NAS + Tailscale),
voir `docs/volt/status/server/INSTALL.md`.

Tout est sous `docs/` : une mise à jour du suivi est une modification de documentation, la CI ne compile rien. Le
script est du Python standard, sans dépendance ni IA. Tous les calculs sont dans `status.py` (`view()`), la page ne fait
qu'afficher.

## Ce que montre la vue d'ensemble

Cinq réponses : où en est la version en préparation (étape de livraison actuelle), ce que font les agents Claude, ce
qui bloque vraiment (bugs bloquants confirmés seulement), si Guillaume doit intervenir, quelle APK installer (et la
dernière APK compilée si elle est différente et pas encore validée). Puis la chronologie des étapes de livraison, ce
qui peut être testé tout de suite et l'avancement par niveau de validation. Les détails techniques sont dans les pages
secondaires (Chantiers, APK, Historique).

## Formules (aucun pourcentage arbitraire)

Chaque pourcentage est un rapport de deux nombres affichés à côté (`fait/total`). Rien n'est pondéré à la main.

### Niveaux d'une sous-tâche

`todo` (à faire) → `developed` (code ou étude écrit) → `integrated` (branché dans l'app) → `auto_tested` (tests CI
verts) → `emulator` (rejeu émulateur conforme) → `phone` (essayé sur le S26) → `car` (essayé en voiture ou Android Auto).

Chaque sous-tâche a une cible (`target`) : `phone` ou `car` pour ce que voit le conducteur, `emulator` pour l'outillage
de test, `developed` ou `integrated` pour une étude ou un document. `claude_max` (défaut `emulator`) dit jusqu'où Claude
peut monter seul ; `auto_tested` pour ce qu'aucun émulateur ne peut exercer (OBD2 sur véhicule).

### Les six indicateurs

| Indicateur | Calcul |
|---|---|
| Développement | sous-tâches au moins `developed` ÷ sous-tâches dont la cible est au moins `developed` |
| Intégration dans l'app | au moins `integrated` ÷ cible au moins `integrated` |
| Validation automatisée | au moins `auto_tested` ÷ cible au moins `auto_tested` |
| Validation sur émulateur | au moins `emulator` ÷ cible au moins `emulator`, sans les sous-tâches dont `claude_max` est sous `emulator` |
| Validation physique | sous-tâches qui ont atteint leur cible ÷ sous-tâches dont la cible est `phone` ou `car` |
| Préparation de la livraison | étapes de livraison validées ÷ nombre d'étapes |

Ils sont calculés par chantier (page Chantiers) et pour la version en préparation (vue d'ensemble : toutes les
sous-tâches des chantiers dont `release` est la version). Ne comptent jamais : les sous-tâches `"deferred": "Alpha 4"`
et les chantiers d'une autre version (`release`). Un chantier reporté à l'Alpha 4 n'influence donc aucun indicateur
de l'Alpha 3.

Monter un niveau seulement sur preuve : test CI vert (`auto_tested`), compte rendu de rejeu émulateur (`emulator`),
retour de Guillaume après essai sur S26 (`phone`) ou en voiture / Android Auto (`car`). Un essai simulé reste `emulator`.

### États (étapes de livraison et problèmes)

| Clé | Libellé |
|---|---|
| `blocking_bug` | Bug bloquant confirmé |
| `in_progress` | En cours de traitement |
| `waiting_previous` | En attente d'une étape précédente |
| `waiting_guillaume` | En attente de ton intervention |
| `validated` | Validé |
| `deferred` | Reporté |
| `next` | Prochaine étape (calculé : rien n'est en attente avant elle) |

Une étape de livraison non réalisée n'est jamais un blocage. Pour une étape, l'état se déduit de `status` (`met` →
Validé, `in_progress` → En cours, `failed` → Bug bloquant, `todo` → En attente d'une étape précédente si une étape
antérieure n'est pas validée, sinon Prochaine étape), sauf si `state` est donné. Seuls les problèmes
`blocking_bug` apparaissent dans « Qu'est-ce qui bloque ? ».

### Tests

Chaque test garde ses résultats par commit (`results`). Pour le commit testé actuel (`release.tests.commit`) :

- **Dernier commit** : réussis / échoués / en cours parmi les tests émulateur, sur ce commit seulement ;
- **À rejouer après modification** : réussis sur un ancien commit mais pas encore sur l'actuel, plus ceux jamais passés ;
- **Essais physiques restants** : tests `where: vehicle` pas encore réussis ;
- **Historique** : tests réussis au moins une fois, tous commits confondus. Changer de commit n'efface rien.

Un ancien succès ne valide jamais le nouveau commit, sauf commit déclaré au même code applicatif
(`same_code_as`, par exemple un commit de documentation seule).

### Agents

Chaque fil déclare sa tâche (`agent`). Sans nouvelle depuis plus de 2 h, la ligne est marquée ancienne ; « reste »
n'est affiché que s'il est déclaré. Rien n'est extrapolé.

## Mettre à jour (fils de discussion)

À un événement important seulement (étape franchie, rejeu fait, APK livrée, retour d'essai, bug confirmé ou corrigé),
depuis la racine du dépôt, puis commiter les trois fichiers `docs/volt/PROJECT_STATUS.*` :

```bash
S=docs/volt/status/status.py
python3 $S agent alpha3 status=working task="Non-régression Android Auto" remaining=4 last_result="Voix conforme"
python3 $S step regressions status=in_progress evidence="Voix et Garage conformes, AA en cours"
python3 $S step merge status=met evidence="PR 43 fusionnée (abc12345)"
python3 $S tests commit=abc12345 "item:Boufflers → Royan à 20 %=passed"
python3 $S tests same_code_as=6353e7ce          # seulement si le code applicatif est identique
python3 $S problem crash-garage title="Plantage à l'ouverture du Garage" state=blocking_bug ws=alpha3
python3 $S problem crash-garage state=validated evidence="Corrigé en def45678, rejoué conforme"
python3 $S action new what="Installer l'APK finale" priority=now kind=test after=apk ws=alpha3
python3 $S action 2 priority=later               # numéro = ordre dans la page « Ton intervention »
python3 $S action 2 done=1                       # action faite : retirée, tracée dans l'historique
python3 $S set alpha3 step="…" next_action="…" "sub:J4 plan de recharge et accompagnement borne=emulator"
python3 $S backlog "Nouvelle idée non bloquante" alpha3
python3 $S log delivery "APK finale Alpha 3 livrée" alpha3
```

- `set` : `step`, `next_action`, `status` (`active`, `waiting`, `paused`, `done`), `release`, `local`, `commit`,
  `branch`, `tests`, `pr=43,50`, `"sub:<nom exact>=<niveau>"` (un nom inconnu crée la sous-tâche, cible `phone`).
- `step` (ancien nom `criterion`, toujours accepté) : `status`, `state`, `evidence`, `text`, `short`.
- Actions : `priority` = `now` (indispensable maintenant), `parallel` (possible en parallèle), `later` (peut attendre
  une prochaine version) ; `after=<étape>` affiche l'action comme « après » tant que l'étape n'est pas validée.
- APK : la liste vient du registre des livraisons `docs/volt/releases/RELEASES.json` (procédure
  `docs/volt/RELEASES.md`), lu par `refresh` sur toutes les branches protégées et fusionné comme le fait
  `tools/volt/release_guard.py` (un état « obsolete » déclaré sur une branche l'emporte). État → affichage :
  `current` = Recommandée, `fallback` = Secours, `test` = Expérimentale, `obsolete` = liste repliée « ne pas
  installer ». Verdict d'installation par APK (« s'installe par-dessus… », « refusée par-dessus… ») calculé sur les
  versionCode des APK en service. On ne déclare plus une livraison dans ce fichier : on l'inscrit au registre.
  `deliveries` (JSON, un objet par APK) ne sert plus que de repli quand aucun registre n'est trouvé, et pour les
  notes `changes` / `tests` rattachées par commit.
- `migrate` met un ancien fichier au format actuel (sans rien perdre) ; les anciens fichiers restent lisibles.

En cas de conflit sur les pages générées : garder le JSON fusionné et relancer `render`.

## Actualiser depuis GitHub

`refresh` (coordinateur) ou le serveur du NAS lisent, pour la dernière PR de chaque chantier, son état, son commit de
tête, ce qui est poussé sans être fusionné et le dernier run du workflow « VoltNav Android », ainsi que les
compilations et fusions récentes (Historique, « dernière APK compilée »). Les niveaux et les étapes ne changent jamais
automatiquement.

Le serveur lit le fichier de suivi sur la branche configurée et sur les branches des PR ouvertes, et affiche la copie
la plus récente (champ `updated`) : un fil peut donc mettre à jour le suivi sur sa propre PR. La branche retenue est
affichée en bas de la barre latérale.

## Sources et fraîcheur

Chaque information indique sa source et son âge (page d'accueil, « Fraîcheur des sources ») :

| Source | Contenu | Rafraîchissement | Obsolète après |
|---|---|---|---|
| GitHub | PR, fusion de la PR de livraison (`release.merge_pr`), CI du commit fusionné, compilations, derniers pushes par branche | 60 s (ETag) | 5 min |
| Activité des agents en direct | hooks des sessions Claude via le tailnet (`agent/README.md`) | immédiat, page relue toutes les 5 s | 10 min |
| Déclarations des fils | étapes, tests, problèmes, actions (`status.py`) | à chaque déclaration | 2 h |
| Résultats de tests | déclarés par les fils | à chaque rejeu | 6 h |

Ce que GitHub établit l'emporte sur la déclaration : la fusion de la PR de livraison valide l'étape « fusion », l'état
de la CI du commit fusionné donne l'étape « vérifications finales » (échec = bug bloquant). Une source absente ou
périmée s'affiche « État inconnu » ou « Données obsolètes », jamais « aucun agent » ni « rien à faire ».

Les contradictions entre sections (étape antérieure non confirmée alors qu'une suivante est validée, bug bloquant
ouvert alors que l'étape « aucun bug » est validée, essais réels restants sans action de test, déclarations de plus
de 2 h…) sont listées en tête de page.

Tests de cohérence : `python3 -m unittest docs/volt/status/test_status.py` (sans réseau).
