# Installer la chaîne cartographique VoltNav (PC → VPS)

Procédure reproductible du scénario 2 validé le 18/12/2026 : **le PC génère, le VPS distribue**.
Rien de ce document n'a été exécuté sur le PC ni sur le VPS : chaque étape qui touche une machine de
production se fait sur validation de Guillaume. La chaîne elle-même a été essayée dans un conteneur
(génération, coupure et reprise, publication signée vers un VPS de test, retour arrière, envoi altéré
refusé) : voir `docs/volt/reviews/MAPS_PILOT_FRANCE.md`.

Code : `tools/volt/maps_pipeline/` (`voltmaps.py` côté PC, `vps/` côté VPS, `schedule/` pour
l'automatisation, `assets/` pour les fichiers préparés une fois).

## 1. Ce qu'il faut

| Machine | Besoin |
|---|---|
| PC Windows 11 | WSL2 Ubuntu 24.04, Docker (moteur dans WSL ou Docker Desktop), 120 Go libres sur le disque WSL, 32 Go de RAM dont 20 à 24 donnés à WSL |
| VPS IONOS | Ubuntu 24.04, `python3`, `openssl`, `rsync` (fournit `rrsync`), 15 Go pour trois versions de la France ; Caddy existant |
| NAS (facultatif) | Un partage monté dans WSL ou joignable en `rsync`/SSH |

### État constaté du PC de Guillaume (inventaire du 19/12/2026, 23h25 UTC, lecture seule)

| Besoin | Constaté | Conséquence |
|---|---|---|
| 120 Go libres sur le disque WSL | `ext4.vhdx` sur C:, **20 Go réels** libres (D: 141 Go, NAS Z: 94 Go) | génération impossible en l'état ; remplir C: gênerait aussi Windows et l'émulateur |
| 20 à 24 Go de RAM pour WSL | `memory=12GB` | la phase « features » d'une zone a mesuré 12,8 Go dans le cloud : risque d'échec |
| Docker | moteur 29.10.1 dans WSL, déjà utilisé par un autre projet | ne pas redémarrer WSL sans prévenir |

Trois façons de débloquer, à choisir par Guillaume (aucune n'a été faite) :
1. **Disque virtuel ext4 dédié sur D:** (`New-VHD` ou Gestion des disques, puis `wsl --mount --vhd D:\voltmaps.vhdx --bare`,
   `mkfs.ext4`, montage sur `~/voltmaps`) : demande les droits administrateur, ne touche pas C:. **Recommandé.**
2. Déplacer toute la distribution WSL sur D: (`wsl --export` / `--import`) : plus lourd, arrête Docker.
3. Libérer 100 Go sur C:.
Dans tous les cas, passer `memory=20GB` dans `.wslconfig` demande un `wsl --shutdown` (Docker et ses conteneurs
s'arrêtent) : à faire à un moment choisi par Guillaume. `/mnt/d` (partage Windows) n'est pas une solution : trop lent
pour les accès aléatoires du générateur.

En attendant, la génération tourne dans le conteneur cloud (4 vCPU, environ 4 h par zone).

## 2. PC : WSL2 et Docker

1. Limiter WSL (fichier `%UserProfile%\.wslconfig`, puis `wsl --shutdown`) :
   ```ini
   [wsl2]
   memory=24GB
   processors=12
   swap=8GB
   ```
   Sans ce fichier, WSL ne voit que la moitié de la RAM (BUILD.md mentionne 11 Go visibles).
2. Docker : le plus simple et sans licence est le moteur Docker dans WSL avec systemd
   (`/etc/wsl.conf` : `[boot]` `systemd=true`, puis `apt install docker.io docker-compose-v2`).
   Docker Desktop fonctionne aussi (backend WSL2) ; il est gratuit pour une petite entreprise.
3. **Tout le travail reste sur le disque ext4 de WSL** (`/home/<vous>/...`), jamais sous `/mnt/c` :
   l'accès aux fichiers Windows depuis WSL est beaucoup plus lent pour le générateur.

## 3. PC : image et dossiers

```bash
git clone https://github.com/GuillaumeDavid23/volt ~/volt && cd ~/volt
git submodule update --init --depth 1
docker build -f tools/volt/maps_pipeline/Dockerfile -t voltmaps:latest .
# Si Docker Hub limite les téléchargements : --build-arg BASE=mirror.gcr.io/library/ubuntu:24.04
mkdir -p ~/voltmaps/{work,publish,secrets,archive}
sudo chown -R 990 ~/voltmaps        # utilisateur non privilégié de l'image
```

Fichiers préparés une seule fois, à copier dans `~/voltmaps/work/` :

- `srtm/` : dalles d'altitude IGN + Copernicus (`assets/build_altitudes.sh`, ≈ 1,5 h, 974 Mo) ;
- `coasts/latest_coasts.geom` et `.rawgeom` : trait de côte (`assets/build_coasts.sh`).

Les deux peuvent aussi être copiés depuis une génération précédente : ils changent rarement.

## 4. PC : clés

```bash
cd ~/voltmaps/secrets
openssl genpkey -algorithm ed25519 -out release_ed25519.key      # signe les versions, ne quitte jamais le PC
openssl pkey -in release_ed25519.key -pubout -out release_ed25519.pub
ssh-keygen -t ed25519 -N "" -f voltmaps_publish -C voltmaps-publish   # envoi vers le VPS seulement
ssh-keyscan -t ed25519 <vps> > known_hosts
sudo chown 990 * && chmod 600 release_ed25519.key voltmaps_publish
```

Sauvegarder `release_ed25519.key` hors du PC (NAS chiffré). Sa perte oblige à changer la clé publique
attendue par le VPS (et par l'app quand elle vérifiera les signatures).

## 5. PC : configuration

`~/voltmaps/work/voltmaps.json` : partir de `tools/volt/maps_pipeline/voltmaps.example.json`, puis
renseigner `publish_remote.host` (`voltmaps@<vps>`), `publish_remote.dir` (`/` avec la porte SSH
ci-dessous), et `archive_target` (`/archive` si le NAS est monté là, sinon `null`).

`~/.config/voltmaps.env` (lu par le planificateur et par Docker Compose) :

```bash
VOLTMAPS_DIR=$HOME/volt/tools/volt/maps_pipeline
VOLTMAPS_WORK=$HOME/voltmaps/work
VOLTMAPS_PUBLISH=$HOME/voltmaps/publish
VOLTMAPS_SECRETS=$HOME/voltmaps/secrets
VOLTMAPS_ARCHIVE=$HOME/voltmaps/archive
VOLTMAPS_CPUS=12        # la nuit ; 6 pour garder le PC confortable pendant qu'on l'utilise
VOLTMAPS_MEM_GB=20
```

La chaîne lit les limites du conteneur et règle seule le nombre de régions en parallèle et les fils
des « leaps » : `docker compose -f $VOLTMAPS_DIR/compose.yaml run --rm voltmaps resources` affiche ce
qu'elle utilisera.

## 6. Premier essai, puis première France

```bash
set -a; . ~/.config/voltmaps.env; set +a
C="docker compose -f $VOLTMAPS_DIR/compose.yaml run --rm voltmaps"
$C plan                                   # découpe en zones
$C fetch                                  # France Geofabrik (≈ 5 Go), puis différentiels quotidiens
$C generate --regions France_Picardy_Somme --version 270101   # essai court
$C generate                               # toute la France (8 à 10 h estimées sur le PC)
$C validate --version <AAMMJJ>
$C publish --version <AAMMJJ>
```

Une coupure (PC éteint, mise à jour Windows) n'est pas grave : relancer la même commande reprend à
l'étape interrompue de chaque région.

## 7. Automatisation mensuelle

- Linux / WSL avec systemd : copier `schedule/voltmaps.service` et `voltmaps.timer` dans
  `/etc/systemd/system/` (adapter `User=` et le chemin), puis `systemctl enable --now voltmaps.timer`.
- Windows : `Register-ScheduledTask -TaskPath "\VoltNav\" -TaskName VoltMaps -Xml (Get-Content -Raw schedule\VoltMaps-Daily.xml)`
  (adapter le nom de la distribution WSL). La tâche tourne chaque jour à 2 h 30 et à l'ouverture de
  session ; « exécuter dès que possible » rattrape un démarrage manqué.

Chaque jour, `schedule/voltmaps-daily-check.sh` demande `voltmaps due` : rien ne se passe si la
version du mois est déjà publiée. Sinon il lance `voltmaps run`, qui reprend la version en cours si
une génération a été interrompue (mêmes données OSM, zones finies sautées). Journal :
`work/state/scheduler.log` ; état : `work/state/status.json` et `events.jsonl`.

## 8. VPS (sur validation, rien n'est installé aujourd'hui)

```bash
sudo useradd -r -m -s /bin/sh voltmaps
sudo mkdir -p /srv/voltmaps/publish /etc/voltmaps && sudo chown voltmaps /srv/voltmaps/publish
sudo install -m 755 vps/voltmaps_vps.py /usr/local/bin/voltmaps-vps
sudo install -m 755 vps/voltmaps-ssh-gate /usr/local/bin/voltmaps-ssh-gate
sudo install -m 644 release_ed25519.pub /etc/voltmaps/release_ed25519.pub
# ~voltmaps/.ssh/authorized_keys, une ligne :
# command="/usr/local/bin/voltmaps-ssh-gate",restrict ssh-ed25519 AAAA... voltmaps-publish
```

La clé du PC ne peut que déposer des fichiers sous `/srv/voltmaps/publish` (via `rrsync`) et appeler
`voltmaps-vps activate|rollback|list|verify`. Le VPS refuse toute version dont la signature ou un
fichier ne correspond pas, et continue alors de servir la précédente.

Service des fichiers : conteneur `voltnav-data` (`vps/voltnav-data.Caddyfile`, `/srv/voltmaps/publish` en lecture
seule) derrière le Caddy commun, qui ne reçoit qu'un `import` de `vps/voltnav-data.inc` (accès des testeurs) et
un rechargement sans redémarrage : `docs/volt/reviews/VPS_DONNEES_RUNBOOK.md`.
L'app lira `current.json`, puis les fichiers sous `releases/<version>/` (immuables, donc jamais un
mélange de deux versions pendant une bascule).

Retour arrière manuel : `ssh vps sudo -u voltmaps voltmaps-vps rollback`, ou depuis le PC
`$C rollback`.

## 9. Archive NAS (facultatif)

Monter le partage dans WSL (`/etc/fstab`, type `cifs` ou `nfs`) sur `~/voltmaps/archive` et mettre
`"archive_target": "/archive"`. Chaque version publiée y est copiée, signature comprise ; un échec
d'archive n'empêche jamais la publication.

## 10. Ce qui reste à faire avant la bascule des utilisateurs

Voir le rapport (§ « À tester ») : essai Android complet, vérification de la signature dans l'app,
remplacement des serveurs Organic Maps dans `private.h`, validation physique sur trajets réels.
