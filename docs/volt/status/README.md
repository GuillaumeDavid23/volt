# Suivi d'avancement de VoltNav

Source unique : `docs/volt/PROJECT_STATUS.json`. Pages générées (ne pas modifier à la main) :
`docs/volt/PROJECT_STATUS.md` (lisible sur GitHub) et `docs/volt/PROJECT_STATUS.html` (tableau de bord, à ouvrir dans un
navigateur après téléchargement, ou depuis les fichiers du projet).

Tout est sous `docs/` : une mise à jour du suivi est une modification de documentation, la CI ne compile rien.
Le script est du Python standard, sans dépendance ni IA.

## Niveaux de validation

| Niveau | Clé | Compte pour (si la cible est la voiture) |
|---|---|---|
| À faire | `todo` | 0 % |
| Développé | `developed` | 30 % |
| Intégré | `integrated` | 45 % |
| Testé automatiquement | `auto_tested` | 60 % |
| Validé sur émulateur | `emulator` | 75 % |
| Validé sur téléphone | `phone` | 90 % |
| Validé en voiture | `car` | 100 % |

Chaque sous-tâche a un niveau cible (`target`) : `phone` ou `car` pour tout ce que voit le conducteur, `emulator` pour
l'outillage de test, `integrated` ou `developed` pour une étude ou un document. Elle ne compte entièrement qu'à ce niveau :
avancement = score du niveau atteint ÷ score de la cible. Du code écrit mais jamais essayé ne peut donc pas afficher 100 %.

- Avancement d'un chantier : moyenne des sous-tâches (poids `weight`, 1 par défaut).
- Validation réelle d'un chantier : niveau le plus bas parmi les sous-tâches commencées et pas encore à leur cible, avec le
  nombre de sous-tâches encore à faire.
- Avancement global : moyenne des chantiers pondérée par `importance × complexity` (1 à 5 chacun).

Monter un niveau seulement sur preuve : test CI vert (`auto_tested`), compte rendu de rejeu émulateur (`emulator`),
retour de Guillaume après essai sur S26 (`phone`) ou en voiture / Android Auto (`car`). Un essai simulé reste `emulator`.

## Mettre à jour (fils de discussion)

À un événement important seulement (PR ouverte ou fusionnée, APK livré, rejeu émulateur fait, retour d'essai, blocage
levé ou apparu), depuis la racine du dépôt :

```bash
python3 docs/volt/status/status.py set alpha3 step="Rejeux émulateur faits" next_action="Essai routier" \
  "sub:J4 plan de recharge et accompagnement borne=emulator" blockers="" pr=43
```

- Clés simples : `step`, `next_action`, `status` (`active`, `blocked`, `waiting`, `paused`, `done`), `commit`, `branch`,
  `tests`, `build_state`, `build_run`.
- Listes : `pr=43,50` (séparateur virgule), `blockers=…;…` et `dependencies=…;…` (séparateur point-virgule, vide = aucun).
- Sous-tâche : `"sub:<nom exact>=<niveau>"` ; un nom inconnu crée la sous-tâche avec la cible `phone`
  (pour une autre cible, éditer le JSON).
- `set` horodate `last_activity` et régénère les deux pages.

Puis commiter les trois fichiers `docs/volt/PROJECT_STATUS.*` avec le reste de la PR du fil, ou dans une petite PR de
documentation. En cas de conflit sur les pages générées : garder le JSON fusionné et relancer `render`.

## Actualiser depuis GitHub (coordinateur)

```bash
python3 docs/volt/status/status.py refresh
```

Lit, pour la dernière PR de chaque chantier, son état, son commit de tête et le dernier run du workflow
« VoltNav Android » (en cours, vert, en échec, annulé), puis régénère. Les niveaux de validation ne changent jamais
automatiquement : seuls les fils et Guillaume les montent. `render` régénère sans réseau.
