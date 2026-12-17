# Activité des agents Claude en direct

But : que le tableau de suivi montre en 5 à 15 secondes ce que fait chaque session Claude (tâche en cours, étapes
restantes, dernier résultat, décision attendue, fin de tour), et que les fils déclarent étapes, tests et problèmes
sans commit Git. Rien ne passe par Internet en clair ni par un service tiers : uniquement le tailnet privé.

## Ce qui existe réellement (audit du 17/12/2026)

| Mécanisme | Utilisable ? |
|---|---|
| API officielle listant les sessions Claude et leur activité | Non : aucune API publique. |
| Hooks Claude Code (`SessionStart`, `UserPromptSubmit`, `PostToolUse`, `Stop`, `SessionEnd`) | Oui. Ils voient chaque mise à jour de checklist, chaque réponse et chaque demande de décision d'un fil. |
| Écrire dans GitHub sans commit depuis les sessions cloud (statuts de commit, variables, gists, tickets) | Non : refusé par le proxy GitHub des sessions, et les tickets sont désactivés sur le dépôt. |
| Joindre le NAS depuis une session cloud | Seulement si la session rejoint le tailnet : Tailscale en espace utilisateur, nœud éphémère (vérifié : le serveur de contrôle Tailscale est joignable depuis le cloud). |
| GitHub (PR, CI, fusions, pushes) | Oui, lu par le NAS chaque minute (requêtes conditionnelles). |

## Chaîne

1. Le script de démarrage de l'environnement cloud (`cloud-setup.sh`) installe Tailscale (binaire statique, sans
   service root) et `hook.py` dans `~/.volt-ts/`, puis déclare le hook dans `~/.claude/settings.json` (asynchrone : il
   ne ralentit jamais l'agent).
2. Au premier événement, `hook.py` démarre `tailscaled` en espace utilisateur avec la clé éphémère : le nœud disparaît
   du tailnet avec la session.
3. Il envoie à `https://projets.<tailnet>.ts.net/ingest` (jeton) : identifiant de session, événement, branche et, pour
   les outils du projet, le texte de la checklist, des réponses et des questions de décision. Jamais les commandes,
   le contenu des fichiers ni les messages reçus.
4. Le NAS met à jour l'état des agents, journalise chaque événement (`dashboard-data/journal/AAAA-MM-JJ.jsonl`) et
   republie la page ; le navigateur la relit toutes les 5 s.
5. Les commandes `status.py` (set, step, tests, problem, agent, action…) sont aussi envoyées au NAS. Une fois
   `"declarations": "nas"` ajouté au projet dans `projects.json` (quand tous les fils actifs ont le canal), le NAS les
   applique à son unique document de déclarations : plus besoin de commit pour actualiser, plus de copies divergentes.
   Avant, Git reste la source et les commandes sont seulement journalisées.

Sans les trois variables ci-dessous, le hook et l'envoi ne font rien.

## Réglages à faire par Guillaume (une fois)

### 1. Tailscale : étiquette, droits et clé

Console Tailscale › Access controls. Ajouter l'étiquette et limiter les sessions Claude au seul tableau :

```jsonc
"tagOwners": {
  "tag:claude-agent": ["autogroup:admin"],
  "tag:projets":      ["autogroup:admin"]
},
"grants": [
  // tes appareils gardent l'accès à tout
  {"src": ["autogroup:member"], "dst": ["*"], "ip": ["*"]},
  // les sessions Claude ne voient que le port HTTPS du tableau
  {"src": ["tag:claude-agent"], "dst": ["tag:projets"], "ip": ["tcp:443"]}
]
```

Si la politique contient encore la règle par défaut `{"src": ["*"], "dst": ["*"], …}` (ou `acls` équivalent),
remplacer `"*"` en source par `"autogroup:member"` : sinon les nœuds étiquetés pourraient joindre tous tes appareils.

Machines › `projets` › Edit ACL tags › ajouter `tag:projets`.

Settings › Keys › Generate auth key : **Reusable**, **Ephemeral**, **Pre-approved**, Tags `tag:claude-agent`,
expiration 90 jours.

### 2. Jeton du canal sur le NAS

Dans `docker/projets/status/server` : `openssl rand -hex 32 > ingest_token.txt && chmod 600 ingest_token.txt`, puis
redéployer (`docker compose up -d --build --force-recreate`). Le tableau affiche alors « Activité des agents en
direct » au lieu de « Canal non installé ».

### 3. Environnement cloud Claude

claude.ai › Claude Code › environnement « Default » › Variables d'environnement :

```text
VOLT_STATUS_INGEST=https://projets.tail3fd63b.ts.net/ingest
VOLT_STATUS_TOKEN=<contenu de ingest_token.txt>
VOLT_TS_AUTHKEY=<clé tskey-auth-… de l'étape 1>
```

Le script de démarrage (`cloud-setup.sh`) est proposé par Claude sur une carte d'approbation. Les nouvelles
sessions l'appliquent ; une session déjà ouverte le prend au prochain démarrage de son conteneur.

Les sessions Claude peuvent lire ces variables : c'est pourquoi la clé est éphémère, étiquetée et limitée par les
droits ci-dessus au seul port du tableau, et le jeton ne permet que d'écrire l'état des agents.

## Vérifier

- Page « Agents » : les sessions apparaissent « en direct » dès leur premier outil.
- Dans une session : `cat /tmp/volt-ts/hook.log` (erreurs d'envoi) et `/tmp/volt-ts/tailscaled.log`.
- Sur le NAS : `tail dashboard-data/journal/$(date +%F).jsonl`.
