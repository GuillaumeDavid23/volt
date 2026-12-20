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

## 1. Création (une fois, sur le PC, quand la génération des cartes est terminée)

Dans WSL, sur le disque VoltNav Maps (déjà prévu par `PROCEDURE_PC.md`, dossier `secrets/` réservé) :

```sh
umask 077
cd /mnt/wsl/voltmaps/secrets
openssl genpkey -algorithm ed25519 -out data_ed25519.key          # privée, 600, jamais affichée
openssl pkey -in data_ed25519.key -pubout -out data_ed25519.pub.pem
openssl pkey -pubin -in data_ed25519.pub.pem -outform DER | sha256sum | cut -c1-16 > data_ed25519.fingerprint
ln -sf data_ed25519.key release_ed25519.key                       # chemin lu par voltmaps (signing_key)
```

Seuls `data_ed25519.pub.pem` et l'empreinte sortent du PC (commit dans l'app, copie sur le VPS).

## 2. Sauvegarde chiffrée sur le NAS

```sh
cd /mnt/wsl/voltmaps/secrets
tar -c data_ed25519.key data_ed25519.pub.pem data_ed25519.fingerprint \
  | openssl enc -aes-256-cbc -pbkdf2 -iter 600000 -salt -out /mnt/z/voltnav-keys-sauvegarde/data-ed25519-$(date +%Y%m%d).tar.enc
```

La phrase de passe est tapée par Guillaume et rangée dans son gestionnaire de mots de passe, avec les secrets des clés
K1/M1. Contrôle de la sauvegarde : déchiffrer dans un dossier temporaire, comparer l'empreinte, effacer le dossier.

## 3. Rotation et récupération

- L'app embarque **jusqu'à deux** clés publiques : l'actuelle et la suivante. Une signature est acceptée si l'une
  des deux la vérifie.
- Rotation prévue : créer la clé suivante (§1, autre nom), publier une version de l'app qui contient les deux clés
  publiques, attendre qu'elle soit installée par les testeurs, puis signer avec la nouvelle et retirer l'ancienne à la
  version suivante.
- Perte du PC : restaurer la sauvegarde (§2) sur une autre machine, vérifier l'empreinte, reprendre.
- Clé compromise : arrêter toute publication, créer une nouvelle clé, publier une version de l'app qui ne contient
  plus l'ancienne ; le VPS refuse ensuite toute version signée par l'ancienne (clé publique retirée de
  `/srv/voltmaps/keys/`).

## 4. Chaîne de publication automatique (PC)

`voltmaps run` (fil Maps) puis la publication des packs enchaînent, sans intervention et sans exposer la clé :

1. générer (cartes, packs) dans `work/` ;
2. valider : `voltmaps validate` pour les cartes, `make_manifest.py` + contrôle natif de chaque pack (le moteur doit
   l'ouvrir) ; une seule erreur arrête la chaîne, rien n'est envoyé ;
3. signer les manifestes avec `secrets/data_ed25519.key` (lecture par le seul processus de signature, jamais copiée,
   jamais écrite dans les journaux) ;
4. envoyer par `rsync` vers `releases/<version>.partial` sur le VPS (clé SSH de dépôt limitée par
   `voltmaps-ssh-gate` : rsync et commandes `voltmaps-vps` seulement) ;
5. le VPS revérifie signature, tailles et SHA-256 avant de basculer le lien `current` ; en cas d'échec, l'ancienne
   version reste servie.

Une génération incomplète ou refusée par la validation n'atteint jamais l'étape 3.
