# Suivi d'avancement de VoltNav

Source unique : `docs/volt/PROJECT_STATUS.json`. Pages générées (ne pas modifier à la main) :
`docs/volt/PROJECT_STATUS.md` (lisible sur GitHub) et `docs/volt/PROJECT_STATUS.html` (tableau de bord, à ouvrir dans un
navigateur après téléchargement, ou depuis les fichiers du projet).

Accès permanent depuis le PC et le téléphone : conteneur Docker privé (NAS + Tailscale), voir
`docs/volt/status/server/INSTALL.md`.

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

- Développement d'un chantier : part des sous-tâches dont le code ou l'étude existe (niveau ≥ développé). Une
  fonction peut être développée à 100 % et validée à 60 %.
- Validation d'un chantier : moyenne des sous-tâches (poids `weight`, 1 par défaut).
- Validation réelle d'un chantier : niveau le plus bas parmi les sous-tâches commencées et pas encore à leur cible, avec le
  nombre de sous-tâches encore à faire.
- Avancement global : moyenne des chantiers pondérée par `importance × complexity` (1 à 5 chacun).

## Qui doit agir

Chaque sous-tâche tombe dans une seule des quatre listes affichées en tête des pages :

| Liste | Règle |
|---|---|
| Claude doit développer | niveau `todo` |
| Claude doit intégrer ou tester | commencée, sous le plafond de Claude et sous la cible |
| Attend une intervention physique de Guillaume | plafond de Claude atteint, cible `phone` ou `car` pas encore atteinte |
| Entièrement validé | cible atteinte |

Le plafond de Claude est `emulator` par défaut ; `"claude_max": "auto_tested"` pour ce qu'aucun émulateur ne peut
exercer (OBD2 sur véhicule, Bluetooth réel). Chaque chantier affiche aussi l'heure de sa dernière actualisation
(`refreshed`, posée par `set` et `refresh`), en heure de Paris.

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

## Actions, livraisons et historique

- `human_actions` (JSON) : ce que Claude attend de Guillaume (`ws`, `what`, `why`, `how`, `since`). Retirer l'entrée
  dès que l'action est faite. Les essais physiques en attente sont ajoutés automatiquement (sous-tâches « Attend
  Guillaume »).
- `deliveries` : un objet par APK (`channel` = `recommended`, `experimental` ou `fallback`, `version`, `version_code`,
  `commit`, `branch`, `run`, `url`, `tests`, `sha256`, `file`, `date`, `changes`). Un seul `recommended` à la fois.
- `events` : chronologie manuelle (livraison, blocage, note), via
  `python3 docs/volt/status/status.py log delivery "Livraison Alpha 3 …" alpha3`. `set` y ajoute seul les changements
  de niveau et les nouveaux blocages. Les compilations, tests et fusions de PR viennent de GitHub (`refresh`).

La page `PROJECT_STATUS.html` et le serveur du NAS utilisent le même gabarit `docs/volt/status/dashboard.html`
(HTML, CSS et JavaScript sans dépendance) ; tous les calculs sont faits dans `status.py` (`view()`).

## Livraison (périmètre gelé)

`release` décrit la livraison en préparation (Alpha 3, gelée le 17/12) : le pourcentage « prête à livrer » est la part
des critères bloquants satisfaits (en cours = moitié). Les sous-tâches marquées `"deferred": "Alpha 4"` sortent du
calcul et apparaissent dans le backlog ; une nouvelle idée non bloquante n'entre jamais dans le périmètre :

```bash
python3 docs/volt/status/status.py criterion merge status=met evidence="PR 43 fusionnée (abc12345)"
python3 docs/volt/status/status.py tests commit=abc12345 "item:Boufflers → Royan à 20 %=passed"
python3 docs/volt/status/status.py backlog "Nouvelle idée non bloquante" alpha3
python3 docs/volt/status/status.py set alpha3 local="2 commits locaux non poussés"
```

Statuts de critère : `met`, `in_progress`, `todo`, `failed`. Statuts de test : `passed`, `failed`, `running`,
`remaining` ; `where` = `emulator` (Claude) ou `vehicle` (Guillaume). « Poussé, non fusionné » est calculé sur GitHub
par `refresh` ; « local » n'est connu que si le fil le déclare.

## Actualiser depuis GitHub (coordinateur)

```bash
python3 docs/volt/status/status.py refresh
```

Lit, pour la dernière PR de chaque chantier, son état, son commit de tête et le dernier run du workflow
« VoltNav Android » (en cours, vert, en échec, annulé), puis régénère. Les niveaux de validation ne changent jamais
automatiquement : seuls les fils et Guillaume les montent. `render` régénère sans réseau.
