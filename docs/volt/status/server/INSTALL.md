# Tableau de bord privé sur le NAS (Docker + Tailscale)

Un petit conteneur relit `docs/volt/PROJECT_STATUS.json` sur GitHub toutes les 60 secondes, ajoute l'état réel des
PR et de la CI, et sert le tableau de bord (le même rendu que `PROJECT_STATUS.html`). La page se met à jour seule.
Il n'est joignable que depuis votre réseau Tailscale : aucun port n'est ouvert sur le réseau du NAS ni sur Internet.

- Python standard, aucune dépendance, aucune IA, aucune compilation déclenchée (lecture seule de l'API GitHub).
- Requêtes conditionnelles (ETag) : une donnée inchangée ne consomme pas de quota. Environ 8 requêtes par minute pour
  VoltNav, pour un quota de 5 000 par heure ; en dessous de 300 requêtes restantes, la synchronisation attend la
  remise à zéro du quota.
- Si GitHub est indisponible, le dernier état reste affiché (il est aussi gardé sur disque) avec l'erreur et l'heure de
  la dernière synchronisation réussie (point vert, orange si en retard ou en erreur, rouge si le NAS ne répond plus).

## 1. Jeton GitHub en lecture seule

GitHub › Settings › Developer settings › Fine-grained personal access tokens › Generate new token :

- Repository access : « Only select repositories » › `GuillaumeDavid23/volt` (ajouter les autres projets plus tard).
- Permissions du dépôt, toutes en **Read-only** : Contents, Pull requests, Actions, Metadata.
- Expiration : au choix (un an par exemple, à renouveler).

Le jeton ne peut rien écrire, rien fusionner ni lancer aucun workflow.

## 2. Clé Tailscale

Console Tailscale › Settings › Keys › Generate auth key (réutilisable non nécessaire ; elle ne sert qu'au premier
démarrage). Pour l'adresse HTTPS : Console › DNS › activer MagicDNS et « HTTPS Certificates ».

## 3. Fichiers sur le NAS

Sur le NAS Ugreen (UGOS Pro), créer un dossier, par exemple `docker/projets`, et y copier le dossier
`docs/volt/status/` du dépôt (il contient `status.py` et `server/`). Puis dans `status/server/` :

```text
.env               ← copie de env.example avec TS_AUTHKEY=tskey-auth-…
github_token.txt   ← le jeton de l'étape 1, seul sur une ligne
ingest_token.txt   ← jeton du canal des agents : openssl rand -hex 32 > ingest_token.txt (voir agent/README.md)
projects.json      ← copie de projects.example.json
```

Dans `.env`, `DASH_UID` et `DASH_GID` sont l'identifiant du compte du NAS qui possède ce dossier (`id -u` et `id -g`
en SSH) : le conteneur tourne sous ce compte pour lire `projects.json` et le jeton (fichier en droits 600). Si
`dashboard-data` a été créé par root au premier démarrage : `sudo chown -R <uid>:<gid> dashboard-data`.

Ces trois fichiers restent sur le NAS (ils sont ignorés par git). Restreindre leurs droits au compte administrateur.

## 4. Démarrer

Avant le premier démarrage : console Tailscale › DNS › activer MagicDNS puis « Enable HTTPS », sinon le certificat de
`https://projets.<tailnet>.ts.net/` ne peut pas être émis (journal : « not able to issue TLS certs »).

Application Docker d'UGOS › Projet › Créer › chemin `docker/projets/status/server` (le `compose.yaml` est repris
automatiquement) › Déployer. En SSH, équivalent : `docker compose up -d --build` dans ce dossier.

Le NAS apparaît dans Tailscale sous le nom `projets`. Depuis le PC ou le téléphone connectés à Tailscale :
`https://projets.<votre-tailnet>.ts.net/` (le premier chargement HTTPS peut prendre quelques secondes, le temps
d'obtenir le certificat).

### Variante : Tailscale déjà installé sur le NAS

Si l'application Tailscale du centre d'applications UGOS tourne déjà, on peut se passer du service `tailscale` :
supprimer ce service et `network_mode`, puis dans `dashboard` mettre `LISTEN_HOST: 0.0.0.0` et
`ports: ["<IP Tailscale du NAS>:8080:8080"]` (l'adresse 100.x.y.z du NAS, jamais `0.0.0.0`). La page est alors à
`http://<nom-du-nas>:8080/`, chiffrée par le tunnel Tailscale.

## 5. Mettre à jour

- Le tableau partage le réseau du conteneur Tailscale : après un redémarrage de `tailscale` seul, recréer aussi le
  tableau (`docker compose up -d --force-recreate`), sinon la page répond 502.

- Les données : rien à faire, elles viennent de GitHub chaque minute.
- Les branches lues : `ref` dans `projects.json`, `refs` (liste facultative) et les branches protégées
  (`integration/*`, `main`…, `"follow_protected": false` pour les ignorer) ; la copie la plus récente est affichée. Les
  branches de PR ne sont plus suivies par défaut (`"follow_open_prs": true` pour les ajouter) : chacune porte sa propre
  copie, parfois ancienne. Quand le canal des agents est en place (`ingest_token.txt`), le NAS garde un seul document
  de déclarations (`dashboard-data/<id>-declarations.json`), amorcé une fois depuis Git puis modifié seulement par les
  commandes `status.py` des fils, sans commit.
- Le code du tableau (après une modification de `status.py` ou `server.py` dans le dépôt) : recopier le dossier
  `status/` puis « Recréer » le projet (`docker compose up -d --build`).

## 6. Ajouter un autre projet GitHub

1. Dans le dépôt de ce projet, créer un `PROJECT_STATUS.json` au même format (copier celui de VoltNav et remplacer les
   chantiers ; `repo` et éventuellement `workflow`, le nom du workflow de CI à suivre).
2. Ajouter le dépôt au jeton GitHub (mêmes permissions en lecture).
3. Ajouter une entrée dans `projects.json` (`id`, `name`, `repo`, `ref`, `path`) et redémarrer. La page d'accueil
   liste alors les projets ; chacun est sous `/p/<id>/`.

## Adresses utiles

| Adresse | Contenu |
|---|---|
| `/p/<id>/` | tableau de bord |
| `/p/<id>/state` | état de la synchronisation (JSON) |
| `/p/<id>/status.json` | dernières données complètes |
| `/healthz` | contrôle de santé Docker |
