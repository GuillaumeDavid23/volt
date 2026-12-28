# V5 : prévisualisation, mise en production, retour arrière

**Statut : la V5 est en production depuis le 28/12/2026**, commit `56e0a341fb`, sur demande de Guillaume, par
`remote-update.sh install` puis `up` (Caddy non rechargé). Version précédente gardée sur le VPS : image
`voltnav-site:be66e5d8`. La prévisualisation `v5.volt.hexoria.fr` n'a pas été publiée (pas d'enregistrement DNS) ; son
conteneur d'essai a été retiré. Le serveur des testeurs n'est pas livré : les demandes restent fermées.
La procédure de base est `docs/DEPLOIEMENT.md` ; ce document ajoute ce qui est propre à la V5.

## 1. Voir la V5 sans le VPS

```bash
cd website
npm ci
npm run build
npm run preview        # http://127.0.0.1:4321
```

Les captures de la V5 à 390 et 1440 px sont dans `docs/v5/apres/`, celles de la V4 en ligne dans `docs/v5/avant/`.

## 2. Prévisualisation isolée sur le VPS

But : `https://v5.volt.hexoria.fr`, derrière un mot de passe, exclue des moteurs, sans effet sur les autres sites.

Ce que la prévisualisation ajoute au VPS : un conteneur `voltnav-site-v5` (64 Mo, lecture seule, aucun port publié)
et un fichier `/opt/caddy-sites/v5.volt.hexoria.fr.caddy`. Elle ne modifie aucun fichier existant et ne redémarre
aucun conteneur. Caddy est rechargé à chaud une fois, après `caddy validate`.

1. DNS : créer l'enregistrement A `v5.volt.hexoria.fr` vers le VPS.
2. Sur le VPS, récupérer la branche `claude/website-v5` au commit validé dans un dossier à part
   (`/opt/voltnav-site-v5`), jamais dans le dossier du site en service.
3. `CADDY_NETWORK=<réseau de Caddy> docker compose -p voltnav-site-v5 -f website/deploy/preview/compose.yaml up -d --build --wait`
4. Créer le mot de passe : `docker exec mana-metric-caddy-1 caddy hash-password`. Copier
   `deploy/preview/v5.volt.hexoria.fr.caddy.proposal` vers `/opt/caddy-sites/v5.volt.hexoria.fr.caddy` en remplaçant
   `EMPREINTE`.
5. `docker exec mana-metric-caddy-1 caddy validate --config /etc/caddy/Caddyfile`, puis `caddy reload` avec la même
   configuration. Si la validation échoue : supprimer le fichier, ne rien recharger.
6. Contrôles : `curl -I https://v5.volt.hexoria.fr/` répond 401 sans mot de passe ; avec, 200 et l'en-tête
   `X-Robots-Tag: noindex` ; `https://volt.hexoria.fr/` répond comme avant (`deploy/check-endpoints.sh`).

Les services réels sont coupés sur la prévisualisation : `/testeurs/*`, `/telemetrie/*`, `/updates/*`, `/packs/*`,
`/maps/*` et `/recherche/*` répondent 503. Le formulaire `/devenir-testeur` s'y affiche mais n'enregistre rien et
n'envoie aucun e-mail.

Retirer la prévisualisation : supprimer le fichier Caddy, `caddy validate`, `caddy reload`,
`docker compose -p voltnav-site-v5 down`, supprimer l'enregistrement DNS.

## 3. Avant la mise en production

- La PR de la V5 est fusionnée, la CI du site est verte sur le commit à livrer.
- `npm run check:data` et `npm run check:release` passent.
- Guillaume a relu la V5 (prévisualisation ou captures) et validé **ce commit**.
- Les pages légales ont été relues : la V5 touche `confidentialite.md` et `testeurs-confidentialite.md` (demande de
  place de testeur, conservation).
- Décision prise sur l'ouverture des demandes de testeur. Par défaut le serveur les refuse (`docs/v5/TESTEURS.md`) :
  la page explique alors que les demandes ne sont pas encore ouvertes.
- Les anciennes adresses répondent : `/`, `/fonctionnalites`, `/compatibilite`, `/versions`, `/assistance`,
  `/confidentialite`, `/suppression-donnees`, `/cgu`, `/mentions-legales`, `/testeurs-confidentialite`, `/invitation`,
  `/l/`, `/inscription-mises-a-jour`, `/.well-known/assetlinks.json` (vérifié par `npm run test:links` et les tests
  navigateur).

## 4. Mise en production

Comme une mise à jour ordinaire du site (`docs/DEPLOIEMENT.md` §6) : `remote-update.sh install <empreinte>` puis
`remote-update.sh up <empreinte>`. Caddy n'est pas rechargé, le bloc du domaine ne change pas : les chemins réservés
(`/telemetrie/*`, `/testeurs/*`, `/updates/*`, `/packs/*`, `/maps/*`, `/recherche/*`) restent servis par leurs services.

Le serveur des testeurs change dans la même PR (demandes de place). Il se livre à part, avec sa propre procédure et
une sauvegarde de sa base SQLite avant le redémarrage (`docs/v5/TESTEURS.md`). Tant qu'il n'est pas livré, la page
`/devenir-testeur` affiche que les demandes sont fermées.

Après la bascule : `deploy/check-endpoints.sh`, ouverture de l'accueil sur un téléphone, un lien `/l/#…`, un lien
`/invitation#…` de test, puis soumission du nouveau plan de site dans la Search Console.

## 5. Retour arrière

`CADDY_NETWORK=<réseau> sh remote-update.sh rollback <empreinte de la V4>` remet l'image précédente, restée sur le
VPS, en moins d'une minute. Le site ne porte aucune donnée. Noter l'empreinte de la V4 en service **avant** la bascule
(`docker inspect voltnav-site --format '{{.Config.Image}}'`).

Si le serveur des testeurs a été livré et pose problème : revenir à son image précédente. Sa nouvelle table est
additive, l'ancienne version l'ignore.

## 6. Non vérifié

Ce plan vient des fichiers du dépôt. Personne n'a relevé le VPS pendant ce travail : nom du réseau Docker de Caddy,
présence d'un DNS générique `*.volt.hexoria.fr`, espace disque. À relever en lecture seule avant l'étape 2.
