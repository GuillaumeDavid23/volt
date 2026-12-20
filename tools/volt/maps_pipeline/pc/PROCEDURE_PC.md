# Génération France sur le PC (WSL2 + Docker Desktop, VHDX ext4 sur D:)

Aucun World/WorldCoasts ici (`PLANET` non défini). Rien ne sort du PC (`publish_remote` = null).
Ne jamais lancer en même temps une compilation lourde ou l'émulateur.

0. Préalables
   `mountpoint -q /mnt/wsl/voltmaps || exit 1` (sinon `D:\VoltNavMaps\Remonter-VoltMaps.ps1` en administrateur)
   `docker info > /dev/null || exit 1` (Docker Desktop démarré)
   `mkdir -p /mnt/wsl/voltmaps/{night,secrets,work,publish,archive,tmp,src}` avec l'utilisateur WSL (la racine
   du VHDX appartient à root : si refusé, créer ces dossiers une fois avec les droits de l'utilisateur)
   Windows : mise en veille sur secteur sur « Jamais » pendant la génération ; garder WSL actif (une
   veille ou un arrêt de WSL démonte le VHDX et coupe la génération)
1. Code isolé sur le VHDX (jamais dans `~/project/VoltNav/volt`)
   `cd /mnt/wsl/voltmaps/src && git clone --depth 1 --branch claude/project-thread-ewlifn https://github.com/GuillaumeDavid23/volt.git && cd volt && git log --oneline -1`
   Si le clone demande une authentification :
   `git -C ~/project/VoltNav/volt-a452t fetch origin claude/project-thread-ewlifn && git -C ~/project/VoltNav/volt-a452t worktree add /mnt/wsl/voltmaps/src/volt FETCH_HEAD`
2. Docker voit le VHDX
   `docker run --rm -v /mnt/wsl/voltmaps:/b mirror.gcr.io/library/busybox:latest sh -c "touch /b/work/.t && ls -la /b/work/.t && rm /b/work/.t"`
3. Lancement détaché (depuis `/mnt/wsl/voltmaps/src/volt`)
   ```
   export VOLTMAPS_HOME=/mnt/wsl/voltmaps TMPDIR=/mnt/wsl/voltmaps/tmp VOLTMAPS_VERSION=261220 \
          VOLTMAPS_CPUS=12 VOLTMAPS_MEM_GB=17 DEADLINE_UTC=none GUARD_DIR=/mnt/d GUARD_MIN_GB=15 \
          REQUIRE_MOUNT=/mnt/wsl/voltmaps
   tools/volt/maps_pipeline/pc/night.sh start
   ```
   `night.sh` plafonne la mémoire à « RAM vue par WSL − 3 Go » (16 Go avec memory=20GB).
   Étapes, chacune sautée une fois faite : image (compile le générateur, 30 à 60 min estimées), altitudes
   IGN (en parallèle), côtes France (fichiers du dépôt), config, fetch France Geofabrik, generate (toutes
   les zones), validate.
4. Suivi : `tools/volt/maps_pipeline/pc/night.sh status` ; journal `/mnt/wsl/voltmaps/night/night.log`.
   Arrêt : `night.sh stop`.
5. Reprise après coupure : remonter le VHDX, réexporter les MÊMES variables (même `VOLTMAPS_VERSION`),
   `night.sh start`. Chaque étape et chaque région reprend où elle en était, sauf les raccordements
   (leaps) de la région en cours, recalculés de zéro : éviter d'arrêter pendant cette phase.
6. Garde-fous : arrêt propre si D: passe sous 15 Go libres (le VHDX dynamique ne rétrécit pas). L'image
   Docker se construit dans le disque de Docker Desktop sur C:, que ce garde-fou ne surveille pas.
7. Durée estimée : plusieurs heures par zone ; la France entière en une à deux nuits.
8. À rapporter au fil Maps : `night.sh status`, `tail -30 /mnt/wsl/voltmaps/night/generate.log`,
   `ls /mnt/wsl/voltmaps/work/staging/261220 | wc -l`, `du -sh /mnt/wsl/voltmaps/work/staging/261220`,
   `df -h /mnt/wsl/voltmaps /mnt/d`. En cas d'échec : les 50 dernières lignes du `.log` de l'étape.

9. Contrôles de routage après génération ET validation (`validate.done` présent, aucune génération en cours)
   `tools/volt/maps_pipeline/pc/validate_france.sh 261220 [dossier de référence contenant <version>/*.mwm]`
   Image voltmaps existante (pas de reconstruction), 4 CPU, scripts de ce dépôt. Durée estimée : 30 à 60 min
   (non mesurée sur le PC). Ne pas lancer en même temps que l'émulateur ni qu'une compilation lourde.
   Contrôle : cas permanents de routage, accès aux bornes d'autoroute, accès destinations (Quick Abbeville,
   Lidl Hesdin, 4 directions), 23 trajets réels / interdépartementaux / longs (`validation/france_trips.tsv`),
   banc de 108 trajets, 24 trajets d'Abbeville ; avec une référence, écarts de distance et de temps de calcul.
   Résultat : `$VOLTMAPS_HOME/night/checks-261220/SUMMARY.txt` (à rapporter au fil Maps avec `rc.txt`).
   Sans faketime dans l'image, les cas dépendant de l'heure (marchés) tournent à l'heure réelle.
