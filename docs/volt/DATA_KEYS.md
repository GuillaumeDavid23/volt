# Clé de signature des données (cartes, packs, catalogue)

Accord de Guillaume du 20/12/2026 (16h59 Paris). Une seule clé **Ed25519 « données »** signe `catalog.json`, le
`manifest.json` de chaque version de cartes et le `manifest.json` de packs de chaque pays
([DATA_CONTRACT.md](DATA_CONTRACT.md) §6). Elle est **indépendante** des clés d'APK K1/M1 ([UPDATES_KEYS.md](UPDATES_KEYS.md)).

## Règles

- La clé privée n'existe que sur le PC de Guillaume (et dans sa sauvegarde chiffrée sur le NAS). Jamais dans Git, dans
  un journal, dans une conversation, sur le VPS ni dans le cloud.
- Seule la clé publique entre dans l'app (`android/app/src/main/assets/volt/data-keys/`) et sur le VPS
  (`/srv/voltmaps/keys/data-<empreinte>.pub.pem`, pour vérifier avant de servir).
- Rien n'est publié sans signature valide, ni sans validation complète de la génération (§4).

## 1. Procédure (fil Maps, `tools/volt/maps_pipeline/pc/data_key.sh` et `pc/PUBLICATION.md`)

- La clé privée est chiffrée par DPAPI pour le compte Windows de Guillaume
  (`%USERPROFILE%\voltnav-keys\data\data-ed25519-1.dpapi`) et n'est déchiffrée que dans un tube, le temps d'une
  signature : jamais en clair sur un disque, ni dans le conteneur de génération.
- `data_key.sh create` (une fois, après la génération des cartes) affiche la clé publique ; `backup` écrit la
  sauvegarde chiffrée sur le NAS (AES-256, PBKDF2 600 000 tours, phrase de passe tapée par Guillaume) ; `check`
  vérifie que la clé signe encore (après une mise à jour de Windows) ; `restore` la remet sur un nouveau PC.
- Chaîne : `night.sh` génère et valide sans clé, puis `publish.sh maps`, `publish.sh packs FR`, `publish.sh catalog`
  signent (seule étape qui touche la clé), vérifient localement comme le VPS, envoient et activent. Une version non
  validée, incomplète ou modifiée depuis la validation est refusée avant la signature.

## 2. Côté application

- Clés publiques dans `android/app/src/main/assets/volt/data-keys/data-ed25519-<n>.pub.pem` (au plus deux).
- `VoltDataManager` vérifie `catalog.json.sig` et chaque `manifest.json.sig` (Ed25519 en Kotlin, Android n'a
  Ed25519 qu'à partir de l'API 33) ; une signature fausse arrête tout, les données installées restent.
- Sans clé publique dans l'APK, seule une version de test accepte un catalogue non signé et l'affiche.

## 3. Rotation et récupération

- `data_key.sh create data-ed25519-2`, puis une version de l'app qui embarque les deux clés publiques ; quand elle
  est installée (champ `min_app`), signer avec la nouvelle et changer la clé publique du VPS ; retirer l'ancienne de
  l'app à la version suivante.
- Perte du PC ou profil Windows recréé : `data_key.sh restore` depuis le NAS, comparer la clé publique affichée à
  celle de l'app.
- Clé compromise : arrêter les publications, même chemin en urgence, et une version de l'app sans l'ancienne clé.
