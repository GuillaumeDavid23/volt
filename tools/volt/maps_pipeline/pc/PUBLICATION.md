# Publier les données VoltNav depuis le PC (cartes, packs, catalogue)

Accord de Guillaume du 20/12 : hébergement sur le VPS existant sous `volt.hexoria.fr`, France d'abord,
aucun coût ; clé Ed25519 « données » générée sur son PC, indépendante des clés d'APK.

## 1. La clé « données » (`pc/data_key.sh`, dans WSL)

- Stockage : `%USERPROFILE%\voltnav-keys\data\data-ed25519-1.dpapi`, chiffrée par DPAPI pour l'utilisateur
  Windows. Jamais en clair sur un disque, jamais dans Git, un journal, un conteneur ou le VPS : elle n'est
  déchiffrée que dans un tube, le temps d'une signature (`openssl pkeyutl -sign -inkey /dev/stdin`).
- Création (une fois) : `data_key.sh create` → affiche la clé publique. La copier dans
  `$VOLTMAPS_HOME/secrets/data_ed25519.pub` (PC), `/etc/voltmaps/release_ed25519.pub` (VPS) et dans l'app
  (fil Application). Seule la clé publique circule.
- Sauvegarde chiffrée sur le NAS : `data_key.sh backup 'Z:\voltnav-keys-sauvegarde\data-ed25519-1.pem.enc'`
  (AES-256, PBKDF2 600 000 tours, phrase de passe tapée par Guillaume et notée hors du PC).
- Phrases de passe : lues au clavier (`/dev/tty`), demandées deux fois à la sauvegarde (12 caractères minimum),
  transmises à openssl par l'environnement, jamais sur la ligne de commande. `backup` relit le fichier écrit et
  vérifie qu'il redonne la même clé publique ; il refuse d'écraser un fichier existant ; `restore` ne stocke rien
  si la phrase est fausse. Test sans Windows : `pc/data_key_test.sh`.
- Contrôle : `data_key.sh check` (déchiffre, signe, vérifie). À faire après chaque mise à jour de Windows.
- Récupération (nouveau PC, profil Windows recréé) : `data_key.sh restore '<sauvegarde>'` puis comparer la
  clé publique affichée à celle de l'app.
- Rotation : `data_key.sh create data-ed25519-2` ; une version de l'app embarque les DEUX clés publiques ;
  quand elle est installée partout (champ `min_app` du catalogue), signer avec la nouvelle
  (`DATA_KEY_NAME=data-ed25519-2`) et changer la clé publique du VPS ; retirer l'ancienne de l'app ensuite.
  Clé compromise : même chemin, en urgence, et révocation de l'ancienne dans l'app.

## 2. Chaîne générer → valider → signer → publier

1. `night.sh start` : génération puis `validate` (sections, taille ±15 %, `cross_mwm`, bancs, et **toutes les
   régions de `regions_france.txt`** présentes). Automatique, sans clé.
2. `publish.sh maps <AAMMJJ>` :
   - `catalog_countries.py` remplace le `countries.json` de la version par l'arbre mondial de l'APK, avec nos
     régions (`s`/`h` recalculés) et les autres en version de base, listées dans `fallback.json` et renvoyées par
     le serveur vers le CDN d'Organic Maps (`docs/volt/reviews/CARTES_261220_APK.md`) ;
   - `voltmaps manifest` refuse une version non validée, incomplète ou modifiée depuis la validation ;
   - signature par `data_key.sh` (seule étape qui touche la clé) ;
   - vérification locale identique à celle du VPS (signature + taille + SHA-256 de chaque fichier) ;
   - envoi `rsync` (reprise `--partial`) dans `releases/<v>.partial/`, puis `voltmaps-vps activate` :
     le VPS revérifie tout et bascule `current` atomiquement, ou garde la version précédente.
3. `publish.sh packs FR <dossier>` (fil Application) : fichiers immuables envoyés avec `--ignore-existing`
   (un fichier déjà publié n'est jamais renvoyé ni réécrit), puis le manifeste signé ; `activate-packs` vérifie
   tout avant bascule et supprime les fichiers qu'aucune des versions gardées ne cite.
4. `publish.sh make-catalog 261220 <packs>/manifest.json <dossier>` écrit `catalog.json` depuis les deux manifestes
   signés (`zones.json` voyage avec les cartes), avec `make_catalog.py` du dépôt de l'app (`VOLT_APP_REPO`).
5. `publish.sh catalog catalog.json` en dernier : le VPS refuse un catalogue qui ne correspond pas exactement à
   ce qu'il sert (version de cartes courante, `zones.json`, manifeste courant de chaque pays).

Automatisable : 1 tourne seul ; 2 à 4 s'enchaînent dans une tâche planifiée de la session Windows de Guillaume
(DPAPI n'ouvre la clé que pour son compte, session ouverte). Le conteneur ne voit jamais ni la clé de
signature ni la clé SSH d'envoi (`secrets/voltmaps_publish`, limitée par `voltmaps-ssh-gate` à rsync dans
l'arborescence publiée et aux commandes `voltmaps-vps`).

## 3. Serveur

Arborescence `/srv/voltmaps/publish` (Caddy : `vps/voltnav-data.Caddyfile`) : `releases/<AAMMJJ>/` + `current`,
`packs/<CC>/<kind>/<fichier>` + `packs/<CC>/releases/<id>/` + `current`, `catalog/releases/<id>/` + `current`,
`data_version.json`, `zones.json`, `irve/`. Téléchargements en HTTP Range (reprise) servis par `file_server`
(fichiers non recompressés). Conservation : 3 versions de cartes (`VOLTMAPS_KEEP`), 3 publications de packs
par pays, 3 catalogues ; la version courante n'est jamais supprimée ; retour arrière : `rollback`,
`rollback-packs FR`, `rollback-catalog` (puis republier un catalogue cohérent).

Besoins disque (estimations) : France ~4 à 5 Go par version de cartes → ~15 Go pour 3 versions, + packs
France < 1 Go ; Europe ~25 Go par version → ~75 Go pour 3 versions (2 versions = 50 Go si le disque manque),
+ packs ~5 Go. Les différences `.mwm` (outil `mwm_diff_tool` déjà dans l'image) réduiraient le trafic des
mises à jour, pas le stockage.
