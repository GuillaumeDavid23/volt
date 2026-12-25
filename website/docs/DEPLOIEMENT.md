# Plan de déploiement sécurisé du site VoltNav

**Statut : proposition. Rien n'est déployé.** Toute action sur le VPS attend l'accord explicite de Guillaume.

## 0. Mise en ligne express (19/12/2026)

`deploy/mise-en-ligne.sh` enchaîne la procédure du §3 sur le VPS, lancée à la main par Guillaume, en quatre commandes :
`releve` (lecture seule, sortie à renvoyer à Claude), `installer` (conteneur `voltnav-site` construit depuis le commit
validé, joignable seulement par Caddy), `basculer` (sauvegarde du fichier Caddy du domaine, remplacement de la seule ligne
`respond "VoltNav" 200` par `reverse_proxy voltnav-site:8080`, validation, rechargement à chaud, `check-endpoints.sh`
complet ; retour automatique à l'ancien fichier au moindre échec) et `retour`. Le bloc `/telemetrie` n'est jamais réécrit.
Image vérifiée dans le cloud le 19/12 (construction Docker + 105 contrôles e2e contre le conteneur nginx).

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

Fichiers : `Dockerfile`, `deploy/nginx.conf`, `deploy/compose.yaml`, `deploy/remote-update.sh`, `deploy/volt.hexoria.fr.caddy.proposal`.

## 3. Procédure (à exécuter seulement après accord)

Pré-requis : relevés du VPS reçus et relus ; `deploy/volt.hexoria.fr.caddy.proposal` complété si le VPS sert d'autres
chemins sur ce domaine ; nom du réseau Docker de Caddy connu (`docker inspect mana-metric-caddy-1 --format '{{json .NetworkSettings.Networks}}'`).

1. **Sauvegardes** (lecture seule pour le reste) :
   `cp /opt/caddy-sites/<fichier du domaine>.caddy /root/backups/voltnav/site-$(date +%Y%m%d-%H%M).caddy`
2. **Référence avant changement** (tests de non-régression, §4) : lancer `deploy/check-endpoints.sh` et garder la sortie.
3. **Copie des sources** dans un dossier par version, pour que le retour arrière automatique (§8) retrouve la
   précédente : `scp deploy/remote-update.sh vps:/opt/voltnav/site/` puis
   `git archive <commit validé> website | ssh vps 'sh /opt/voltnav/site/remote-update.sh install <empreinte courte>'`
   (crée `/opt/voltnav/site/releases/<empreinte>`, propriétaire `voltnav`).
4. **Construction et démarrage** du conteneur, sans toucher au Caddy :
   `ssh vps 'CADDY_NETWORK=<réseau> sh /opt/voltnav/site/remote-update.sh up <empreinte courte>'`
   (équivaut à `VOLTNAV_SITE_TAG=<empreinte> docker compose -p voltnav-site -f releases/<empreinte>/deploy/compose.yaml up -d --build --wait`)
   puis `docker exec mana-metric-caddy-1 wget -qO- http://voltnav-site:8080/ | head -c 200` (le site répond sur le
   réseau interne, rien n'est encore public). L'étiquette de l'image doit être une empreinte de commit : la mise à
   jour automatique refuse de partir d'une autre étiquette (`local`…), faute de pouvoir y revenir.
5. **Bascule** : remplacer le fichier du domaine dans `/opt/caddy-sites/` par la proposition relue, puis
   `docker exec mana-metric-caddy-1 caddy validate --config /etc/caddy/Caddyfile` et seulement si la validation passe,
   `docker exec mana-metric-caddy-1 caddy reload --config /etc/caddy/Caddyfile` (rechargement à chaud : les autres
   sites ne sont pas coupés). Chemin du Caddyfile à confirmer avec les relevés.
6. **Vérification** immédiate : `deploy/check-endpoints.sh` ; tout écart sur la télémétrie = retour arrière.

## 4. Tests de non-régression des points existants

`deploy/check-endpoints.sh [https://volt.hexoria.fr]` vérifie, sans jeton et sans écrire de données (`SITE_ONLY=1`
saute les contrôles `/telemetrie`, pour tester le conteneur seul) :

| Requête | Attendu |
|---|---|
| `GET /telemetrie` | `308` vers `/telemetrie/` |
| `GET /telemetrie/` | réponse du tableau de bord de télémétrie (pas le site) |
| `GET /telemetrie/healthz` | `200` (route de santé du serveur de télémétrie) |
| `GET /telemetrie/v1/stats` sans jeton | `401` (aucune donnée lisible sans jeton) |
| `DELETE /telemetrie/v1/sessions/x` | `403` (bloqué par Caddy) |
| `GET /` | `200`, `text/html`, contient « VoltNav » |
| `GET /cgu/` | `301` vers `/cgu` |
| `GET /cgu.html` | `301` vers `/cgu` (une seule adresse par page) |
| `GET /404` | `404` (la page d'erreur n'est jamais servie en `200`) |
| `GET /page-inexistante` | `404` avec la page d'erreur du site |
| `GET /robots.txt`, `/sitemap-index.xml` | `200` |

## 5. Retour arrière (moins d'une minute)

1. Remettre le fichier sauvegardé à l'étape 1 dans `/opt/caddy-sites/`, `caddy validate` puis `caddy reload`.
2. `docker compose -p voltnav-site down` (le conteneur ne porte aucune donnée).
3. `deploy/check-endpoints.sh` : la télémétrie doit répondre comme dans la référence.

La télémétrie n'est modifiée ni à l'aller ni au retour.

## 6. Mises à jour du site

Nouvelle version = `remote-update.sh install <empreinte>` puis `remote-update.sh up <empreinte>` (Caddy n'est pas
rechargé), à la main ou par le workflow `website-deploy.yaml` (§8). L'image précédente reste sur le VPS sous son
étiquette : `CADDY_NETWORK=<réseau> sh remote-update.sh rollback <ancienne empreinte>` la remet en service sans
reconstruire. Ménage à faire de temps en temps à la main : garder les 3 dernières versions dans `releases/` et leurs
images `voltnav-site:<empreinte>`.

## 7. Ce qui n'a pas pu être vérifié depuis le cloud

- La construction complète de l'image est **validée** dans le bac à sable (18/12/2026, détail des commandes et
  résultats dans [`RAPPORT_DOCKER.md`](RAPPORT_DOCKER.md)) : image, conteneur lancé par `compose.yaml` avec ses
  réglages de production, routes, en-têtes, tests e2e sur les trois moteurs contre le conteneur, mise à jour et retour
  arrière simulés. Seule différence avec le VPS : le bac à sable a besoin de son certificat de mandataire, passé en
  secret de construction (jamais dans l'image).
- Les fichiers Caddy réels, le réseau Docker et l'espace disque du VPS (relevés en attente).
- Les deux workflows n'ont jamais tourné sur GitHub (Actions désactivé sur le dépôt) : relus avec `actionlint` 1.7.12
  et `shellcheck`, et chacune de leurs commandes a été exécutée en local.

## 8. CI/CD du site (indépendante de l'application)

### Intégration continue : `.github/workflows/website.yaml`

Déclenchée **uniquement** par un changement sous `website/**` ou dans les deux workflows du site (push sur `main`,
`integration/**`, `release/**` ; toute pull request), ou à la main. Ne construit jamais l'application, ne publie rien.

| Tâche | Étapes |
|---|---|
| `Build and tests (Node)` | `npm ci`, `npm run build` (`astro check` + build), tests unitaires, liens et routes sur `dist/`, Chromium (Playwright, installé par `npx playwright install --with-deps chromium`, sans cache comme le recommande Playwright) sur 9 pages × 8 tailles |
| `Docker image and container` | `compose.yaml` de production : `config`, `up --build --wait` sur un faux réseau Caddy ; contrôle lecture seule / utilisateur 101 / `cap_drop: ALL` ; `check-endpoints.sh` en `SITE_ONLY=1` ; en-têtes de sécurité et de cache ; liens et e2e Chromium **contre le conteneur** (`BASE_URL`) ; aucune image poussée |

Effet sur les workflows de l'application :

- `build-cmake.yaml` et `build-sailfish.yaml` se lançaient sur toute pull request touchant un fichier hors des
  exclusions, donc sur `website/**` : ajout d'**une ligne** `'!website/**'` dans leurs chemins de pull request.
- `volt-android.yaml` **n'est pas modifié**. Il porte la vérification obligatoire « Ready to merge » de la règle
  « main, integration, release : CI obligatoire ». Un `paths-ignore: website/**` empêcherait ce workflow de démarrer, la
  vérification obligatoire n'arriverait jamais et une pull request du site ne pourrait plus être fusionnée. Aujourd'hui
  une pull request du site déclenche donc encore la construction complète de l'APK (inutile mais sans risque).
  **Proposition, à décider par Guillaume** : dans l'étape `plan`, traiter `website/` comme la documentation
  (`docs_only() { ! grep -qvE '^docs/|^website/|\.md$|^LICENSE'; }` et le même ajout dans la ligne `code=`) : le
  workflow démarre, « Ready to merge » passe en quelques secondes sans construire l'APK. Éventuellement ajouter
  ensuite les deux tâches de `website.yaml` aux vérifications obligatoires.
- Les autres workflows de l'application ne réagissent pas à `website/**` (chemins explicites ou branche `master`).

### Déploiement : `.github/workflows/website-deploy.yaml` (préparé, **non activé**)

Lancement manuel uniquement (`workflow_dispatch`), et seulement si **toutes** ces conditions sont réunies :

1. branche `main` (vérifié deux fois : condition du job et script) ;
2. saisie exacte de « deployer volt.hexoria.fr » au lancement ;
3. variable de dépôt `SITE_DEPLOY_ENABLED` = `true` (absente aujourd'hui : tout est ignoré) ;
4. l'environnement GitHub `site-production` **existe**, exige au moins un relecteur et limite les branches. Une tâche
   de garde le vérifie par l'API avant d'y entrer, car GitHub créerait sinon l'environnement à la volée, sans
   protection ;
5. approbation manuelle du relecteur dans GitHub au moment du déploiement.

Déroulé : clé SSH et empreinte d'hôte épinglée (`StrictHostKeyChecking yes`) ; `check-endpoints.sh` complet sur
https://volt.hexoria.fr **avant** (la production doit déjà passer) ; relevé de la version en service
(`remote-update.sh current`) ; envoi de `git archive HEAD website` dans `releases/<empreinte>` ; `remote-update.sh up`
(`docker compose -p voltnav-site up -d --build --wait`) ; `check-endpoints.sh` complet **après** (télémétrie
comprise). En cas d'échec après l'envoi : `remote-update.sh rollback <version précédente>` (image déjà construite,
sans reconstruction), nouvelle vérification, et le workflow finit en échec.

**Caddy reste manuel** : la première bascule (§3, étape 5) et toute modification du bloc du domaine. Raisons : le
Caddy est commun à d'autres applications et à la télémétrie ; une erreur de rechargement les toucherait toutes ;
ce fichier change rarement ; et donner à GitHub le droit de recharger Caddy élargirait beaucoup les droits de la clé.
Le workflow ne fait donc que remplacer le conteneur `voltnav-site`. Il refuse de démarrer si aucun conteneur
`voltnav-site` ne tourne ou si son étiquette n'est pas une empreinte de commit (première installation = §3, à la main).

À créer par Guillaume, le jour où il souhaite activer le déploiement (rien n'est créé par Claude) :

| Élément | Où | Contenu |
|---|---|---|
| Environnement `site-production` | Settings → Environments | relecteur obligatoire (Guillaume), branches de déploiement : `main` uniquement |
| Secret `SITE_DEPLOY_SSH_KEY` | secrets de l'environnement | clé privée ed25519 dédiée, sans phrase de passe |
| Secret `SITE_DEPLOY_HOST` | secrets de l'environnement | nom ou adresse du VPS |
| Secret `SITE_DEPLOY_USER` | secrets de l'environnement | utilisateur de déploiement (ex. `voltnav`) |
| Secret `SITE_DEPLOY_KNOWN_HOSTS` | secrets de l'environnement | sortie de `ssh-keyscan -t ed25519 <hôte>` **vérifiée** contre l'empreinte affichée sur le VPS |
| Variable `SITE_CADDY_NETWORK` | variables de l'environnement | nom du réseau Docker de Caddy (relevés du VPS) |
| Variable `SITE_DEPLOY_ENABLED` | variables du dépôt | `true` pour activer ; la supprimer pour désactiver |
| Sur le VPS | — | utilisateur dédié, clé publique dans son `authorized_keys`, écriture sur `/opt/voltnav/site` uniquement |

Point d'attention : pour lancer `docker compose`, cet utilisateur doit appartenir au groupe `docker`, ce qui revient à
des droits root sur le VPS. Pour limiter ce risque : clé dédiée à ce seul usage, rotation régulière, et suppression de
`SITE_DEPLOY_ENABLED` entre deux mises en production (une restriction `from=` dans `authorized_keys` n'est pas
praticable : les adresses des runners GitHub changent).

La permission `actions: read` sert uniquement à lire la configuration de l'environnement ; aucun jeton n'est écrit dans
le dépôt.

Retour arrière manuel (si le workflow lui-même échoue) : `ssh vps 'CADDY_NETWORK=<réseau> sh
/opt/voltnav/site/remote-update.sh rollback <empreinte précédente>'` puis `deploy/check-endpoints.sh`. Dernier
recours : §5 (retrait complet du site, la télémétrie n'est pas touchée).

Si une nouvelle version ajoute des contrôles à `check-endpoints.sh` que la version en service ne passe pas encore, le
contrôle « avant » échoue et rien n'est déployé : faire cette mise à jour-là à la main (§6).

## Contrôle avant toute mise en ligne (depuis l'Alpha 6)

Après `npm run build`, lancer `npm run check:release`. Il refuse la mise en ligne tant qu'une page juridique est en brouillon, qu'il reste un passage « à vérifier », qu'une page testeurs ou suppression manque, ou que l'ancienne adresse de contact apparaît. Le site Alpha 6 part en même temps que le service des testeurs, jamais seul (accord de Guillaume du 22/12).
