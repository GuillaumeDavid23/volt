# Validation complète de la construction Docker du site

**Date : 18/12/2026, bac à sable cloud (Docker 29.9.3, Compose 5.7.1, BuildKit).** Rien n'a été déployé ; aucun
serveur, aucune configuration de production, ni la télémétrie n'ont été touchés.

## 1. Commande de construction

Dans ce bac à sable, le trafic HTTPS sortant est intercepté et re-signé par un mandataire : `npm ci` dans le conteneur
de build échouait (« Exit handler never called! », en réalité `SELF_SIGNED_CERT_IN_CHAIN`). Correction sans rien
inscrire dans l'image ni dans les valeurs par défaut du Dockerfile : le certificat est passé en **secret BuildKit
facultatif**, monté seulement pendant `npm ci`.

```sh
# Bac à sable (certificat du mandataire, jamais copié dans une couche) :
docker build --secret id=extra_ca,src=$HOME/.ccr/ca-bundle.crt -t voltnav-site:local website
# Production, VPS, GitHub Actions : rien de plus
docker build -t voltnav-site:<commit> website        # ou docker compose ... up -d --build
```

Sans le secret, `/run/secrets/extra_ca` n'existe pas et npm n'utilise que les autorités publiques. Le réseau du build
n'a pas besoin d'être `host`. Vérifié : ni le certificat ni un mandataire n'apparaissent dans l'image
(`docker history --no-trunc`, `Config.Env`, recherche de `BEGIN CERTIFICATE` dans `/etc/nginx` et le site).

Reproductibilité : les deux images de base sont maintenant **épinglées par empreinte** (`node:22-alpine@sha256:83d9…`,
Node 22.24.0 ; `nginx-unprivileged:1.29-alpine@sha256:0c79…`, nginx 1.29.8) et `npm ci` suit `package-lock.json`.
`MIRROR` (défaut `mirror.gcr.io/`, Docker Hub répondant 429) sert les mêmes empreintes ; `--build-arg MIRROR=` tire
depuis Docker Hub. Mise à jour des bases : changer les empreintes à la main (relever la nouvelle par `docker pull`).

## 2. Résultats

| Contrôle | Commande | Résultat |
|---|---|---|
| Construction complète (2 étapes, sans cache) | `docker build --no-cache --secret … website` | OK en 15 s ; `astro check` 0 erreur, 10 pages |
| Taille de l'image | `docker image ls` | 83,6 Mo sur disque, 23,6 Mo compressés ; site : 1,4 Mo, 23 entrées |
| Pas de Node ni de sources à l'exécution | `docker history` | seule l'étape nginx + `nginx.conf` + `dist/` |
| Utilisateur non root | `docker exec voltnav-site id` | `uid=101(nginx)`, tous les processus en `nginx` |
| Compose : syntaxe | `docker compose -f deploy/compose.yaml config` | sans `CADDY_NETWORK` : refus explicite (voulu) ; avec : OK |
| Compose : démarrage réel | `docker network create caddy-test-net` puis `CADDY_NETWORK=caddy-test-net docker compose -f deploy/compose.yaml -p voltnav-site up -d --wait` | conteneur `healthy` en < 3 s |
| Racine en lecture seule | `touch /etc/x`, `touch` dans le site | « Read-only file system » ; nginx écrit seulement dans le tmpfs `/tmp` (pid, temp) |
| Durcissement | `docker inspect` | `ReadonlyRootfs=true`, `CapDrop=[ALL]`, `no-new-privileges`, 64 Mo, 0,5 CPU, 64 PID, **aucun port publié** |
| Consommation | `docker stats` | 4,3 Mo de mémoire, 5 processus |
| Healthcheck | `wget` (busybox) sur `127.0.0.1:8080` | `healthy` |
| Journaux | `docker logs` | seulement les messages d'entrée de l'image (« ipv6 not available »), aucune erreur |
| 8 pages | `curl` | `200 text/html; charset=utf-8` |
| `/cgu/`, `/fonctionnalites/` | `curl` | `301` → `/cgu`, `/fonctionnalites` (Location relative) |
| `/index`, `/index.html`, `/cgu.html` | `curl` | `301` → `/`, `/`, `/cgu` |
| Adresse inconnue | `curl /page-inexistante-voltnav` | `404` avec la page « Page introuvable · VoltNav » |
| `/404`, `/500`, `/404.html` | `curl` | `404` (pages d'erreur jamais servies en `200`) |
| `/telemetrie`, `/telemetrie/`, `/telemetrie/healthz` | `curl` | `404` (garde : seul Caddy route la télémétrie) |
| `/demo/demo.json`, `/demo/basemap-amiens.json` | `curl` | `200 application/json` |
| `/robots.txt`, `/sitemap-index.xml`, `/sitemap-0.xml`, `/site.webmanifest` | `curl` | `200` (`text/plain`, `text/xml`, `application/manifest+json`) |
| Méthodes | `POST`, `DELETE`, `OPTIONS` | `405` |
| En-têtes HTML (`/`, pages, 404, 301, JSON) | `curl -I` | CSP, `X-Frame-Options: DENY`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`, `Cache-Control: no-cache` |
| Cache des fichiers à empreinte | `curl -I /_assets/*.css`, `/fonts/*.woff2` | un seul `Cache-Control: public, max-age=31536000, immutable` |
| Version du serveur masquée | `curl -I` | `Server: nginx` sans numéro (Caddy retire l'en-tête en production) |
| Compression | — | **non faite par nginx, voulu** : Caddy compresse (`encode gzip` dans la proposition). Accueil : 153 820 o → 44 117 o en gzip -9 |
| Redirection ouverte | `curl --path-as-is '/%5Cevil.example/'`, `'//evil.example/'` | `404` et `301 → /evil.example` (même site) |
| Contrôles de non-régression | `SITE_ONLY=1 sh deploy/check-endpoints.sh http://<ip>:8080` | 7/7 OK (les 5 contrôles `/telemetrie` exigent Caddy et la télémétrie : sautés ici, 404 attendu sans eux) |
| Liens contre le conteneur | `BASE_URL=http://<ip>:8080 node tests/check-links.mjs` | 8 routes, 58 liens internes, aucune ressource tierce |
| E2E contre le conteneur | `BASE_URL=http://<ip>:8080 BROWSER=<moteur> node tests/run-e2e.mjs` | Chromium 75/75, Firefox 75/75, WebKit 75/75 |
| E2E sur `dist/` (inchangé) | `BROWSER=chromium node tests/run-e2e.mjs` | 75/75 |
| Mise à jour puis retour arrière | `deploy/remote-update.sh install/up/rollback` dans `/tmp/site-sim`, puis simulation des étapes de `website-deploy.yaml` avec un contrôle forcé en échec | nouvelle version en service, puis version précédente remise sans reconstruction, contrôles OK |

## 3. Défauts trouvés et corrigés

1. **Redirection ouverte** : la règle « barre finale » renvoyait `Location: /\evil.example` pour `/%5Cevil.example/`,
   que les navigateurs lisent comme `//evil.example`. La règle n'accepte plus de `\`.
2. **Pages en double** : `/cgu.html` et `/index.html` répondaient `200` à côté de `/cgu` et `/` → `301`.
3. **Pages d'erreur servies en 200** : `/404` et `/500` répondaient `200` → `404`.
4. **Fichier de l'image de base servi** : `50x.html` de nginx restait dans `/usr/share/nginx/html` → le site a son
   propre dossier `/usr/share/nginx/voltnav`.
5. **`/` sans `Cache-Control`** (la règle `location = /` n'héritait d'aucun en-tête de cache) et **double
   `Cache-Control`** sur `/_assets/` et `/fonts/` (`expires` + `add_header`) : en-têtes posés une seule fois au niveau
   du serveur, valeur unique `public, max-age=31536000, immutable` pour les fichiers à empreinte.
6. **Construction impossible derrière un mandataire TLS** : secret BuildKit facultatif (§1).
7. **Images de base non épinglées** : empreintes ajoutées.
8. **Compose** : premier healthcheck après 60 s → `start_period: 20s`, `start_interval: 2s` (`up --wait` voit le
   conteneur sain en quelques secondes, utile au déploiement).

`tests/serve-dist.mjs` (serveur des tests) applique les mêmes règles que nginx ; `check-links.mjs` vérifie les
nouveaux cas.

## 4. Non vérifié

- Construction sur le VPS et sur un runner GitHub (Actions désactivé sur le dépôt) : attendue identique, sans secret.
- Réseau Docker réel de Caddy et passage par Caddy (TLS, HSTS, compression, retrait de `Server`) : relevés du VPS en
  attente ; les 5 contrôles `/telemetrie` ne peuvent passer qu'en production.
- `worker_processes auto` donnera 6 processus nginx sur les 6 vCore du VPS : compatible avec `pids_limit: 64` et
  64 Mo (4,3 Mo mesurés ici avec 4).
