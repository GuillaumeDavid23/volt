# Runbook VPS : héberger les données VoltNav en privé (cartes, packs, catalogue)

Accord de Guillaume du 22/12 9h13 : VPS IONOS existant, distribution privée pour les testeurs de l'Alpha 5,
aucune option payante, aucune clé privée sur le VPS, ses autres sites et la télémétrie intacts. Le fil
Application exécute ce runbook ; c'est lui seul qui agit sur le VPS et le PC.

Ce runbook ne recrée aucun conteneur existant. Le Caddy principal (`mana-metric-caddy-1`) reçoit seulement
un `import` dans le bloc `volt.hexoria.fr`, puis il est **rechargé sans redémarrage**. Les fichiers sont
servis par un petit conteneur dédié, `voltnav-data`, qui n'a aucun port sur l'hôte.

Fichiers du dépôt (ewlifn) :
- `tools/volt/maps_pipeline/vps/voltnav-data.Caddyfile` : configuration du conteneur ;
- `vps/voltnav-data.inc` : bloc à importer dans le Caddy principal ;
- `vps/voltmaps_vps.py` et `vps/voltmaps-ssh-gate` ;
- `vps/check_endpoints.sh` ;
- `pc/publish.sh`, `pc/data_key.sh` et `catalog_countries.py`.

Chaque étape donne sa commande de retour arrière (RA). En cas de doute, on s'arrête là : rien n'est encore
servi tant que l'étape 8 n'est pas faite.

## 0. Variables et état initial (lecture seule)

```bash
TS=$(date -u +%Y%m%d-%H%M%S); B=/root/backups/voltnav-data-$TS; sudo mkdir -p "$B"
REPO=<copie de ewlifn sur le VPS ou fichiers copiés par scp>/tools/volt/maps_pipeline
CADDY=mana-metric-caddy-1
docker ps --format '{{.Names}} {{.Status}}' | sudo tee "$B/docker-ps-avant.txt"
df -h / /srv 2> /dev/null | sudo tee "$B/df-avant.txt"
# Caddyfile du conteneur, montages et API d'administration (le rechargement en a besoin)
docker inspect -f '{{range .Mounts}}{{.Source}} -> {{.Destination}} {{.Mode}}{{"\n"}}{{end}}' $CADDY | sudo tee "$B/caddy-mounts.txt"
docker exec $CADDY caddy version
# 127.0.0.1 et non localhost : dans le conteneur, localhost résout vers ::1 (faux ADMIN-OFF).
docker exec $CADDY sh -c 'wget -qO- http://127.0.0.1:2019/config/ > /dev/null && echo admin-ok || echo ADMIN-OFF'
# Si ADMIN-OFF : STOP. Le rechargement serait un redémarrage, donc une coupure de tous les sites : à décider avec Guillaume.
grep -n 'import' /opt/mana-metric/docker/caddy/Caddyfile.prod
# Si un import est un motif (sites/*.caddy) : nos fichiers .inc et .users n'y entrent pas, c'est voulu.
NET=$(docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}' voltnav-updates | awk '{print $1}'); echo "$NET"   # relevé du 22/12 : mana-metric_default
# Le réseau doit aussi être celui du Caddy principal :
docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}' $CADDY
# Les sites dont l'adresse est une variable ({$DOMAIN}) ne sont pas lus dans la configuration : les ajouter ici.
printf '%s\n' https://volt.hexoria.fr/ https://volt.hexoria.fr/updates/v1/ https://volt.hexoria.fr/telemetrie/ \
  https://mana-metric.hexoria.fr/ \
  | sudo tee "$B/extra-urls.txt" > /dev/null
EXTRA_URLS_FILE=$B/extra-urls.txt bash $REPO/vps/check_endpoints.sh | sudo tee "$B/endpoints-avant.txt"
```

## 1. Sauvegardes datées

```bash
sudo tar -C / -czf "$B/caddy-sites.tgz" opt/caddy-sites
sudo cp -a /opt/mana-metric/docker/caddy/Caddyfile.prod "$B/"
sudo sh -c "crontab -l -u root > '$B/crontab-root.txt' 2> /dev/null || true"
ls -la "$B"
```

RA : aucun changement à cette étape.

## 2. Utilisateur `voltmaps`, dossiers, outils, clé publique

```bash
id voltmaps 2> /dev/null || sudo useradd -r -m -s /bin/sh voltmaps
sudo install -d -o voltmaps -g voltmaps -m 755 /srv/voltmaps /srv/voltmaps/publish
sudo install -d -m 755 /etc/voltmaps
sudo install -m 755 $REPO/vps/voltmaps_vps.py /usr/local/bin/voltmaps-vps
sudo install -m 755 $REPO/vps/voltmaps-ssh-gate /usr/local/bin/voltmaps-ssh-gate
which rrsync || ls /usr/share/doc/rsync/scripts/ 2> /dev/null   # la porte attend /usr/bin/rrsync
# Clé PUBLIQUE data-ed25519-1, la même que l'APK (9ba58a0e) : comparer l'empreinte avec celle du PC.
sudo install -m 644 data-ed25519-1.pub /etc/voltmaps/release_ed25519.pub
openssl pkey -pubin -in /etc/voltmaps/release_ed25519.pub -outform DER | sha256sum
# meta.json statique (l'app le lit en premier ; sans lui elle prend les mêmes valeurs par défaut)
echo '{"servers":["https://volt.hexoria.fr/"],"terrainServers":["https://cdn.organicmaps.app/"]}' \
  | sudo -u voltmaps tee /srv/voltmaps/publish/meta.json > /dev/null
sudo -u voltmaps voltmaps-vps list        # vide, sans erreur
```

RA :
```bash
sudo rm -f /usr/local/bin/voltmaps-vps /usr/local/bin/voltmaps-ssh-gate /etc/voltmaps/release_ed25519.pub
sudo userdel -r voltmaps
sudo rm -rf /srv/voltmaps
```
Rien d'autre ne dépend de ces fichiers.

## 3. Accès SSH du PC (envoi seulement)

La clé d'envoi `voltmaps_publish` est une **clé privée**. Elle se crée sur le PC, en présence de Guillaume,
et seule sa partie publique vient ici.

```bash
sudo install -d -o voltmaps -g voltmaps -m 700 ~voltmaps/.ssh
echo 'command="/usr/local/bin/voltmaps-ssh-gate",restrict ssh-ed25519 AAAA… voltmaps-publish' \
  | sudo -u voltmaps tee ~voltmaps/.ssh/authorized_keys > /dev/null
sudo chmod 600 ~voltmaps/.ssh/authorized_keys
sudo sshd -T | grep -Ei '^(allowusers|allowgroups|passwordauthentication) '   # voltmaps doit être admis
```

Contrôle depuis le PC :
- `ssh -i …/voltmaps_publish voltmaps@<vps> voltmaps-vps list` doit répondre ;
- `ssh … ls` doit répondre `refused: ls`.

Si `AllowUsers` existe, il faut y ajouter `voltmaps` (dans `sshd_config.d/`, puis `sshd -t` et
`systemctl reload ssh`). Cette modification se décide avec Guillaume.

RA : `sudo rm ~voltmaps/.ssh/authorized_keys`, et retirer `voltmaps` d'AllowUsers si on l'y a ajouté.

## 4. Conteneur `voltnav-data`

```bash
sudo install -d -m 755 /opt/voltnav-data
sudo install -m 644 $REPO/vps/voltnav-data.Caddyfile /opt/voltnav-data/Caddyfile
docker run --rm -v /opt/voltnav-data/Caddyfile:/etc/caddy/Caddyfile:ro caddy:2.11.4-alpine \
  caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
docker run -d --name voltnav-data --network "$NET" --restart unless-stopped \
  --read-only --tmpfs /data --tmpfs /config --cap-drop ALL --cap-add NET_BIND_SERVICE \
  --memory 128m --cpus 0.5 --pids-limit 100 \
  --log-opt max-size=1m --log-opt max-file=2 \
  -v /srv/voltmaps/publish:/srv/voltmaps/publish:ro -v /opt/voltnav-data/Caddyfile:/etc/caddy/Caddyfile:ro \
  caddy:2.11.4-alpine
docker exec $CADDY wget -qSO- http://voltnav-data/meta.json 2>&1 | head -3        # 200 + meta.json
docker exec $CADDY wget -qSO- http://voltnav-data/state/x 2>&1 | grep HTTP        # 404
```

Pas de journal d'accès (il garderait les IP des testeurs) ; les erreurs restent bornées à 2 × 1 Mo.

Si l'étiquette `2.11.4-alpine` n'existe pas, prendre `caddy:2-alpine` et noter son empreinte
(`docker image inspect -f '{{.Id}}'`).

RA : `docker rm -f voltnav-data` ; `sudo rm -rf /opt/voltnav-data`. Rien n'y renvoie encore.

## 5. Fichier des testeurs (mêmes comptes que `/updates`)

Les hash sont copiés directement de fichier à fichier : rien ne s'affiche, rien n'entre dans un journal.

```bash
F=/opt/caddy-sites/voltnav-telemetry.caddy
sudo awk '/handle(_path)?[[:space:]]+\/updates/{u=1} u && /basic_?auth/{b=1; next} b && /}/{exit} b{print}' "$F" \
  | sed 's/^[[:space:]]*//' | sudo tee /opt/caddy-sites/voltnav-testers.users > /dev/null
sudo chmod 644 /opt/caddy-sites/voltnav-testers.users
sudo awk 'NF != 2 {bad++} END {print NR " comptes, " bad + 0 " lignes mal formées"}' /opt/caddy-sites/voltnav-testers.users
```

Il faut au moins 1 compte et 0 ligne mal formée. Si `/updates` importe déjà un fichier d'utilisateurs, on
importe ce même fichier dans `voltnav-data.inc` au lieu d'en faire une copie.

RA : `sudo rm /opt/caddy-sites/voltnav-testers.users`.

## 6. Bloc dans le Caddy principal

```bash
sudo install -m 644 $REPO/vps/voltnav-data.inc /opt/caddy-sites/voltnav-data.inc
sudo cp -a "$F" "$B/voltnav-telemetry.caddy.avant"
```

Ensuite, éditer `$F` à la main : ajouter **une** ligne dans le bloc `volt.hexoria.fr { … }`, après les
`handle /telemetrie/*` et `handle /updates/*`, et **avant** le `handle { … }` sans chemin du site :

```
	import /etc/caddy/sites/voltnav-data.inc
```

Puis contrôler :

```bash
diff "$B/voltnav-telemetry.caddy.avant" "$F"    # une seule ligne ajoutée
docker exec $CADDY caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
```

RA : `sudo cp -a "$B/voltnav-telemetry.caddy.avant" "$F"` ; `sudo rm /opt/caddy-sites/voltnav-data.inc`.

## 7. Rechargement (sans redémarrage)

```bash
docker exec $CADDY caddy reload --address 127.0.0.1:2019 --config /etc/caddy/Caddyfile --adapter caddyfile
EXTRA_URLS_FILE=$B/extra-urls.txt bash $REPO/vps/check_endpoints.sh | sudo tee "$B/endpoints-apres.txt"
diff "$B/endpoints-avant.txt" "$B/endpoints-apres.txt" && echo "AUCUN SITE CHANGÉ"
curl -s -o /dev/null -w '%{http_code}\n' https://volt.hexoria.fr/data_version.json     # 401
curl -s -o /dev/null -w '%{http_code}\n' -u '<testeur>' https://volt.hexoria.fr/meta.json  # 200
```

Pour le second `curl`, le mot de passe est demandé au clavier : on ne le tape pas dans la ligne de commande.

Si un site a changé, faire le RA de l'étape 6, puis le même `caddy reload` (avec `--address 127.0.0.1:2019`) : l'ancienne configuration
revient sans redémarrage. Un `caddy reload` qui échoue laisse la configuration en cours intacte.

## 8. Publication depuis le PC (WSL, `~/volt` à jour sur ewlifn)

La clé `data-ed25519-1` existe et sa publique est dans l'APK (9ba58a0e). Toutes les signatures passent par
`data_key.sh sign`, appelé par `publish.sh` : elle n'est déchiffrée que dans un tube.

```bash
export VPS_HOST=voltmaps@<vps> VOLTMAPS_TAG=<image> DATA_KEY_NAME=data-ed25519-1
P=~/volt/tools/volt/maps_pipeline/pc
bash $P/data_key_test.sh && $P/data_key.sh check   # signature de contrôle
# 1. Cartes : arbre mondial (catalog_countries.py), manifeste, signature, contrôle local, envoi --partial,
#    puis activate sur le VPS (qui revérifie tout et bascule current + data_version.json).
$P/publish.sh maps 261220
ssh -i ~/voltmaps/secrets/voltmaps_publish voltmaps@<vps> voltmaps-vps list
# 2. Packs (fil Application : dossier avec manifest.json schéma 2 de make_manifest.py)
$P/publish.sh packs FR <dossier-packs>
# 3. Catalogue en dernier. zones.json part avec les cartes (voltmaps manifest le copie dans la version,
#    servi en /zones.json par current/). make-catalog lit les empreintes du manifeste de cartes signé et
#    du manifeste de packs signé à l'étape 2 (make_catalog.py du dépôt de l'app, gm7j0x).
VOLT_APP_REPO=<clone gm7j0x> $P/publish.sh make-catalog 261220 <dossier-packs>/manifest.json <dossier>
$P/publish.sh catalog <dossier>/catalog.json
```

`publish.sh maps` remplace `staging/261220/countries.json` par l'arbre mondial. La liste du générateur
reste à côté, dans `countries.generated.json`. Le contrôle « validé » ne regarde que les `.mwm`, donc la
version reste publiable. L'envoi fait 89 fichiers, soit `du -sh staging/261220`. Il reprend là où il
s'était arrêté.

RA :
- cartes : `voltmaps-vps rollback`, qui remet la version précédente ; sans version précédente, il ne fait
  rien, et l'app reste en 261110 tant qu'aucune 261220 n'est active ;
- packs : `rollback-packs FR` ;
- catalogue : `rollback-catalog`.

Retour complet des téléphones à 261110 : publier une version 261223 sans mwm, c'est-à-dire
`catalog_countries.py --stage <vide> --version 261223`, pour laquelle tout est renvoyé vers le CDN 261110.

## 9. Contrôle final

```bash
curl -s -u '<testeur>' https://volt.hexoria.fr/data_version.json        # [{"0": 261220}]
curl -s -u '<testeur>' -r 0-524287 -o /dev/null -w '%{http_code} %header{content-range}\n' \
  'https://volt.hexoria.fr/maps/261220/France_Picardy_Somme.mwm'       # 206 bytes 0-524287/…
curl -s -u '<testeur>' -o /dev/null -w '%{http_code} %header{location}\n' \
  'https://volt.hexoria.fr/maps/261220/World.mwm'                      # 302 …/maps/261110/World.mwm
docker stats --no-stream voltnav-data $CADDY
```

Puis, à l'émulateur, les contrôles C1 à C10 de `CARTES_261220_APK.md` §5, avec l'APK construite avec
`-Pvolt.mapsBaseUrl=https://volt.hexoria.fr/`.
