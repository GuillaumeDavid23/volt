# Distribution des packs de données de recherche

Les packs d'adresses (BAN, [ADDRESS_PACK_FORMAT.md](ADDRESS_PACK_FORMAT.md)) et de lieux
([PLACES_PACK_FORMAT.md](PLACES_PACK_FORMAT.md)) se mettent à jour indépendamment des cartes `.mwm` : un manifeste
JSON et des fichiers `.sqlite.gz` servis en HTTPS statique (chemin réservé `https://volt.hexoria.fr/packs/`,
voir `website/docs/DOMAINE.md`). **Rien n'est encore hébergé** : la mise en ligne de `/packs/` est un
changement du VPS qui attend l'accord de Guillaume. D'ici là, les packs s'importent depuis un fichier.

## Manifeste (`schema` 1)

```json
{"schema": 1, "issued_at": "2026-12-20T15:18:14+00:00", "packs": [
  {"kind": "addresses", "region": "FR-80-62", "schema": 1, "source_date": "2026-12-18",
   "generated": "2026-12-20T15:01:03+00:00", "url": "https://volt.hexoria.fr/packs/addresses-FR-80-62.sqlite.gz",
   "size": 9814028, "sha256": "4274e8a5…", "installed_size": 24510464, "installed_sha256": "c1ff8937…"}]}
```

- `source_date` : date du lot source (BAN : en-tête Last-Modified des fichiers), affichée à l'utilisateur ;
  `generated` : date de construction. Aucune des deux n'est une vérification sur le terrain.
- `size`/`sha256` : fichier compressé téléchargé ; `installed_size`/`installed_sha256` : fichier SQLite installé.
- Une URL non HTTPS rend le manifeste invalide ; un `kind` inconnu est ignoré (serveur plus récent que l'app).
- Générateur : `tools/volt/packs/make_manifest.py --base-url https://volt.hexoria.fr/packs/ --out manifest.json *.sqlite.gz`
  (lit `kind`, `region`, `schema`, `source_date` dans la table `meta` de chaque pack).

## Côté téléphone (`android/libs/ev/.../ev/packs`)

- `DataPackPlan` (sans entrée/sortie) : seulement les régions choisies ; schéma de pack plus récent que l'app →
  « mise à jour de l'app nécessaire », le pack installé reste ; même `source_date` → à jour ; `source_date` plus
  ancienne que l'installée → jamais de retour en arrière silencieux ; réseau facturé avec « Wi-Fi seulement » →
  attente ; place insuffisante (fichier compressé + décompressé + réserve de 200 Mo) → refus avec le manque.
- `DataPackInstaller` : téléchargement repris depuis le `.part` (requête `Range`, redémarrage à zéro si le serveur
  l'ignore), SHA-256 du compressé puis du décompressé, contrôle par le moteur natif (`PlacesPacks.nativeInspect`),
  puis un seul `rename` atomique. Tout échec ou une annulation laisse le pack précédent en place.
- Fichiers installés : `files/places/<kind>-<region>.sqlite`, chargés par `VoltPlacesStore` avec les packs importés.

Le contrat commun à tous les types de données (cartes, relief, bornes, Europe) est [DATA_CONTRACT.md](DATA_CONTRACT.md) ; ce document décrit le schéma 1, lu pendant l'Alpha 5.

Reste à faire : branchement de l'écran « Cartes et données » (date par type de données, Wi-Fi seulement) et
hébergement `/packs/` (accord requis), signature du manifeste à aligner sur celle des mises à jour
([UPDATES.md](UPDATES.md)) avant toute diffusion hors des testeurs.
