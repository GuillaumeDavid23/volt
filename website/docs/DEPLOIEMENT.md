# Plan de déploiement sécurisé du site VoltNav

**Statut : proposition. Rien n'est déployé.** Toute action sur le VPS attend l'accord explicite de Guillaume.

## 1. Ce qui existe aujourd'hui (vérifié le 18/12/2026)

| Élément | État | Source |
|---|---|---|
| `https://volt.hexoria.fr/` | répond `200`, `text/plain`, corps « VoltNav » (bloc `handle { respond "VoltNav" 200 }`) | `curl -sI` depuis le cloud, 18/12 14h10 UTC |
| `https://volt.hexoria.fr/telemetrie/` | télémétrie de test, conteneur `voltnav-telemetry:8090` derrière le Caddy commun | `tools/volt/telemetry/deploy/voltnav-telemetry.caddy`, mémoire du projet |
| `/robots.txt` | `200` (réponse « VoltNav » du bloc final, pas un vrai robots.txt) | `curl -sI` |
| DNS | `volt.hexoria.fr` et `hexoria.fr` → 31.70.130.254 | `getent hosts` |
| VPS | IONOS, 6 vCore, 8 Go, 240 Go NVMe, Espagne, Ubuntu 24.04, Caddy commun `mana-metric-caddy-1`, sites dans `/opt/caddy-sites/*.caddy`, autres applications hébergées | coordinateur du projet |
| Relevés en lecture seule du VPS (fichiers Caddy réels, réseaux Docker, espace disque) | **demandés, pas encore reçus** (PC de Guillaume occupé) ; arriveront dans `/mnt/project-files/site/vps-releves.txt` | — |

Le commentaire du fichier Caddy du dépôt dit que « le reste du domaine est gardé pour les cartes et les packs ». Aucun
chemin de ce type n'est servi aujourd'hui d'après le dépôt (le bloc final répond « VoltNav » à tout), mais **seuls les
relevés du VPS feront foi**.

## 2. Architecture proposée

```
Internet ─▶ Caddy commun (mana-metric-caddy-1, TLS Let's Encrypt)
              ├─ /telemetrie, /telemetrie/*  ─▶ voltnav-telemetry:8090   (INCHANGÉ, recopié à l'identique)
              ├─ [chemins réservés éventuels relevés sur le VPS] ─▶ inchangés, placés avant le site
              └─ tout le reste                ─▶ voltnav-site:8080        (NOUVEAU : nginx non privilégié, fichiers statiques)
```

Pourquoi un conteneur nginx plutôt que `file_server` dans Caddy : servir les fichiers depuis Caddy imposerait de
monter un volume dans le conteneur Caddy **commun** à d'autres applications, donc de le recréer. Le conteneur
`voltnav-site` s'ajoute sans toucher au Caddy, sauf le fichier de site du domaine, et se retire de la même façon.

Séparation stricte :

- `voltnav-site` ne contient que des fichiers statiques : ni Node, ni secret, ni jeton, ni volume de données. Système
  de fichiers en lecture seule, `cap_drop: ALL`, `no-new-privileges`, 64 Mo, 0,5 CPU, 64 processus, aucun port publié.
- Il ne voit pas `/opt/voltnav/telemetry` et ne peut pas joindre la base : le site n'a aucune dépendance au serveur de
  télémétrie. Le nginx du site répond `404` à `/telemetrie` au cas où une requête lui parviendrait par erreur.
- En-têtes : CSP stricte (`default-src 'self'`, aucun domaine tiers), `X-Frame-Options: DENY`, `nosniff`,
  `Referrer-Policy`, `Permissions-Policy` ; HSTS reste posé par Caddy. Limite connue : `script-src 'unsafe-inline'` à
  cause des deux petits scripts en ligne d'Astro (à remplacer par des empreintes `sha256-` dans une version suivante).

Fichiers : `Dockerfile`, `deploy/nginx.conf`, `deploy/compose.yaml`, `deploy/volt.hexoria.fr.caddy.proposal`.

## 3. Procédure (à exécuter seulement après accord)

Pré-requis : relevés du VPS reçus et relus ; `deploy/volt.hexoria.fr.caddy.proposal` complété si le VPS sert d'autres
chemins sur ce domaine ; nom du réseau Docker de Caddy connu (`docker inspect mana-metric-caddy-1 --format '{{json .NetworkSettings.Networks}}'`).

1. **Sauvegardes** (lecture seule pour le reste) :
   `cp /opt/caddy-sites/<fichier du domaine>.caddy /root/backups/voltnav/site-$(date +%Y%m%d-%H%M).caddy`
2. **Référence avant changement** (tests de non-régression, §4) : lancer `deploy/check-endpoints.sh` et garder la sortie.
3. **Copie des sources** : `git archive <commit validé> website | ssh vps 'tar -x -C /opt/voltnav/site --strip-components=1'`
   (dossier neuf, propriétaire `voltnav`).
4. **Construction et démarrage** du conteneur, sans toucher au Caddy :
   `cd /opt/voltnav/site/deploy && CADDY_NETWORK=<réseau> VOLTNAV_SITE_TAG=<commit> docker compose -p voltnav-site up -d --build`
   puis `docker exec mana-metric-caddy-1 wget -qO- http://voltnav-site:8080/ | head -c 200` (le site répond sur le
   réseau interne, rien n'est encore public).
5. **Bascule** : remplacer le fichier du domaine dans `/opt/caddy-sites/` par la proposition relue, puis
   `docker exec mana-metric-caddy-1 caddy validate --config /etc/caddy/Caddyfile` et seulement si la validation passe,
   `docker exec mana-metric-caddy-1 caddy reload --config /etc/caddy/Caddyfile` (rechargement à chaud : les autres
   sites ne sont pas coupés). Chemin du Caddyfile à confirmer avec les relevés.
6. **Vérification** immédiate : `deploy/check-endpoints.sh` ; tout écart sur la télémétrie = retour arrière.

## 4. Tests de non-régression des points existants

`deploy/check-endpoints.sh [https://volt.hexoria.fr]` vérifie, sans jeton et sans écrire de données :

| Requête | Attendu |
|---|---|
| `GET /telemetrie` | `308` vers `/telemetrie/` |
| `GET /telemetrie/` | réponse du tableau de bord de télémétrie (pas le site) |
| `GET /telemetrie/healthz` | `200` (route de santé du serveur de télémétrie) |
| `GET /telemetrie/v1/stats` sans jeton | `401` (aucune donnée lisible sans jeton) |
| `DELETE /telemetrie/v1/sessions/x` | `403` (bloqué par Caddy) |
| `GET /` | `200`, `text/html`, contient « VoltNav » |
| `GET /cgu/` | `301` vers `/cgu` |
| `GET /page-inexistante` | `404` avec la page d'erreur du site |
| `GET /robots.txt`, `/sitemap-index.xml` | `200` |

## 5. Retour arrière (moins d'une minute)

1. Remettre le fichier sauvegardé à l'étape 1 dans `/opt/caddy-sites/`, `caddy validate` puis `caddy reload`.
2. `docker compose -p voltnav-site down` (le conteneur ne porte aucune donnée).
3. `deploy/check-endpoints.sh` : la télémétrie doit répondre comme dans la référence.

La télémétrie n'est modifiée ni à l'aller ni au retour.

## 6. Mises à jour du site

Nouvelle version = nouvelles sources dans `/opt/voltnav/site` puis `docker compose -p voltnav-site up -d --build`
(Caddy n'est pas rechargé). Le conteneur précédent reste disponible par son étiquette tant que la nouvelle n'est pas
vérifiée : `VOLTNAV_SITE_TAG=<ancien commit> docker compose -p voltnav-site up -d`.

## 7. Ce qui n'a pas pu être vérifié depuis le cloud

- La construction complète de l'image : l'étape `npm ci` échoue dans le bac à sable (réseau du conteneur de build sans
  le mandataire du cloud ; npm s'arrête sur « Exit handler never called »). L'étape de service a été vérifiée avec un
  `dist/` construit à côté : 8 routes en `200`, `404`, redirection `/cgu/` → `/cgu`, `/telemetrie/x` en `404`, en-têtes
  présents, `nginx -t` correct, conteneur en lecture seule sans capacités. À refaire sur le PC ou le VPS avant la bascule.
- Les fichiers Caddy réels, le réseau Docker et l'espace disque du VPS (relevés en attente).
