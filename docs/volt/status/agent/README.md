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
3. Il envoie à `https://projets.<tailnet>.ts.net:8443/ingest` (jeton) : identifiant de session, événement, branche et, pour
   les outils du projet, le texte de la checklist, des réponses et des questions de décision. Jamais les commandes,
   le contenu des fichiers ni les messages reçus.
4. Le NAS met à jour l'état des agents, journalise chaque événement (`dashboard-data/journal/AAAA-MM-JJ.jsonl`) et
   republie la page ; le navigateur la relit toutes les 5 s.
5. Les commandes `status.py` (set, step, tests, problem, agent, action…) sont aussi envoyées au NAS. Une fois
   `"declarations": "nas"` ajouté au projet dans `projects.json` (quand tous les fils actifs ont le canal), le NAS les
   applique à son unique document de déclarations : plus besoin de commit pour actualiser, plus de copies divergentes.
   Avant, Git reste la source et les commandes sont seulement journalisées.

Sans les trois variables ci-dessous, le hook et l'envoi ne font rien.

## Sécurité (exigences de Guillaume, 17/12)

| Exigence | Mise en œuvre |
|---|---|
| Tag dédié | `tag:voltnav-agent` pour les sessions, `tag:voltnav-dashboard` pour le nœud du tableau (`projets`) |
| Seul le port du collecteur | grant `tag:voltnav-agent` → `tag:voltnav-dashboard`, `tcp:8443` uniquement. Le port 8443 ne sert que `POST /ingest` (le tableau lui-même est sur 443, fermé aux agents) |
| Rien d'autre | aucune autre règle ne cite `tag:voltnav-agent` : ni SSH Tailscale, ni autres ports du nœud, ni autres machines. Le nœud `projets` est le conteneur Tailscale du tableau, pas le NAS : il n'annonce ni route vers le réseau local ni nœud de sortie |
| Clés éphémères et limitées | clé réutilisable (une par environnement, pas par session), **éphémère** (le nœud disparaît après la session), **pré-approuvée**, taguée, expiration 90 jours au plus |
| Secrets hors Git | `VOLT_TS_AUTHKEY` et `VOLT_STATUS_TOKEN` dans les variables de l'environnement cloud ; `ingest_token.txt` sur le NAS (ignoré par Git) |
| Jeton dédié, révocable, sans droit d'administration | `ingest_token.txt` ne sert qu'au collecteur : il permet d'écrire l'activité des agents (et, en mode `declarations: nas`, les déclarations du suivi), rien d'autre. Distinct du jeton GitHub en lecture seule |
| Pas de contenu de conversation ni de secret | envoyés : identifiant de session et de sous-agent, type d'événement, branche, nom d'outil, titres de la checklist (20 lignes de 120 caractères au plus), **première phrase** d'une réponse (160 caractères), question d'une décision (200 caractères). Jamais : messages reçus, commandes, fichiers, réponses complètes |
| Expiration des signes de vie | « Travaille » si un événement < 3 min, « Silencieux » au-delà, « Déconnecté ou arrêté » après 30 min, retiré de la page après 24 h (gardé au journal) |
| Identification séparée | une ligne par session et par sous-agent ; le chantier = titre de la checklist et branche Git |
| Événements anciens | chaque événement porte l'heure d'envoi ; un événement plus ancien que le dernier reçu est journalisé mais n'écrase rien |
| Collecteur indisponible | hook asynchrone, délais courts, toute erreur ignorée, puis 5 min de silence avant de réessayer : le développement n'est jamais bloqué |

## Règle Tailscale exacte

Console Tailscale › Access controls (fichier de politique). Ajouter ou fusionner :

```jsonc
"tagOwners": {
  "tag:voltnav-agent":     ["autogroup:admin"],
  "tag:voltnav-dashboard": ["autogroup:admin"]
},
"grants": [
  // Sessions Claude VoltNav : le collecteur du tableau, port 8443, rien d'autre.
  {"src": ["tag:voltnav-agent"], "dst": ["tag:voltnav-dashboard"], "ip": ["tcp:8443"]}
],
"tests": [
  {"src": "tag:voltnav-agent", "accept": ["tag:voltnav-dashboard:8443"],
   "deny": ["tag:voltnav-dashboard:443", "tag:voltnav-dashboard:22"]}
]
```

Si la politique contient encore la règle par défaut qui ouvre tout (`"src": ["*"]` dans `acls` ou `grants`), y
remplacer `"*"` par `"autogroup:member"` : `*` inclut les nœuds tagués, donc les agents. Laisser la section `ssh`
sans `tag:voltnav-agent`. Les `tests` font refuser l'enregistrement de la politique si un agent pouvait joindre autre
chose que le port 8443.

Machines › `projets` › Edit ACL tags › `tag:voltnav-dashboard`.

Settings › Keys › Generate auth key : Reusable, **Ephemeral**, **Pre-approved**, Tags `tag:voltnav-agent`, Expiration
90 jours (renouveler ensuite).

## Activer (après validation de la règle)

1. NAS, dans `docker/projets/status/server` : `openssl rand -hex 32 > ingest_token.txt && chmod 600 ingest_token.txt`,
   puis `docker compose up -d --build --force-recreate` (le collecteur ne démarre que si ce fichier existe).
2. claude.ai › environnement cloud « Default » › variables : `VOLT_TS_AUTHKEY` (la clé) et `VOLT_STATUS_TOKEN`
   (contenu de `ingest_token.txt`, lu par toi sur le NAS). `VOLT_STATUS_INGEST` et le script de démarrage sont déjà
   en place ; les nouvelles sessions les appliquent.

## Révoquer (chaque étape suffit seule à couper le flux)

1. Tailscale › Settings › Keys : révoquer la clé → aucune nouvelle session ne rejoint le tailnet.
2. Tailscale › Access controls : supprimer le grant `tag:voltnav-agent` → les nœuds encore présents ne joignent plus
   rien. Machines : filtrer `tag:voltnav-agent` et supprimer les nœuds restants (éphémères, ils partent seuls).
3. NAS : supprimer ou régénérer `ingest_token.txt`, puis `docker compose up -d --force-recreate` → le collecteur
   refuse tout (ancien jeton) ou ne démarre plus (fichier absent ; retirer alors `ingest_token` de `compose.yaml`).
4. claude.ai : supprimer `VOLT_TS_AUTHKEY` / `VOLT_STATUS_TOKEN` et le script de démarrage → le hook ne fait plus rien.

## Vérifier

- Page « Agents » : les sessions apparaissent « en direct » dès leur premier outil.
- Dans une session : `cat /tmp/volt-ts/hook.log` (erreurs d'envoi) et `/tmp/volt-ts/tailscaled.log`.
- Sur le NAS : `tail dashboard-data/journal/$(date +%F).jsonl`.
