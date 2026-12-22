# Distribution des packs de données de recherche

Les packs d'adresses (BAN, [ADDRESS_PACK_FORMAT.md](ADDRESS_PACK_FORMAT.md)) et de lieux
([PLACES_PACK_FORMAT.md](PLACES_PACK_FORMAT.md)) se mettent à jour indépendamment des cartes `.mwm` : un manifeste
JSON et des fichiers `.sqlite.gz` servis en HTTPS statique (chemin réservé `https://volt.hexoria.fr/packs/`,
voir `website/docs/DOMAINE.md`). **Rien n'est encore hébergé** : la mise en ligne de `/packs/` est un
changement du VPS qui attend l'accord de Guillaume. D'ici là, les packs s'importent depuis un fichier.

## Manifeste

Le manifeste suit le contrat commun [DATA_CONTRACT.md](DATA_CONTRACT.md) (schéma 2 : un manifeste par pays, champ
`mwm` des régions de carte couvertes, `id` stable, licence par fichier). Le schéma 1 de la première version de ce
document n'a jamais été publié et n'est plus lu.

- Générateur : `tools/volt/packs/make_manifest.py --country FR --zones zones.json --base-url https://volt.hexoria.fr/packs/FR/ --out manifest.json *.sqlite.gz`
  (lit `kind`, `region` ou `zones`, `schema`, `source_date` dans la table `meta` de chaque pack ; `zones.json` vient
  du chantier Maps). Le pack BAN de l'Alpha 5 (`region` = `FR-80-62`) devient `addresses/FR-80+FR-62`.
- Exemple réel : `/mnt/project-files/alpha5/packs/manifest.example.json` (zones.json du chantier Maps, 936ecd15).

## Côté téléphone (`android/libs/ev/.../ev/packs`)

- `DataPackPlan` (sans entrée/sortie) : seulement les fichiers qui couvrent une région de carte choisie, chacun une
  fois même s'il est listé par plusieurs régions ; `unused` liste ceux qu'aucune région ne demande plus ; schéma de pack plus récent que l'app →
  « mise à jour de l'app nécessaire », le pack installé reste ; même `source_date` → à jour ; `source_date` plus
  ancienne que l'installée → jamais de retour en arrière silencieux ; réseau facturé avec « Wi-Fi seulement » →
  attente ; place insuffisante (fichier compressé + décompressé + réserve de 200 Mo) → refus avec le manque.
- `DataPackInstaller` : téléchargement repris depuis le `.part` (requête `Range`, redémarrage à zéro si le serveur
  l'ignore), SHA-256 du compressé puis du décompressé, contrôle par le moteur natif (`PlacesPacks.nativeInspect`),
  puis un seul `rename` atomique. Tout échec ou une annulation laisse le pack précédent en place.
- Fichiers installés : `files/places/<kind>-<region>.sqlite`, chargés par `VoltPlacesStore` avec les packs importés.


Reste à faire : branchement de l'écran « Cartes et données » (date par type de données, Wi-Fi seulement) et
hébergement `/packs/` (accord requis), signature du manifeste à aligner sur celle des mises à jour
([UPDATES.md](UPDATES.md)) avant toute diffusion hors des testeurs.

## Index national (`places-index-FR`, Alpha 5)

Fichier du pipeline Places (`docs/volt/places/NATIONAL_INDEX.md`) : communes, communes déléguées, départements, régions, codes postaux, enseignes et catégories, sans aucune carte détaillée. Le moteur (`libs/search/volt/national_index.*`) s'en sert pour choisir les cartes à fouiller (« carrefour roy » → Royan, Roye) et l'app pour proposer la carte d'une commune trouvée mais non téléchargée (`VoltMissingMapBar`).

- Embarqué dans l'APK : `assets/volt/places-index-FR.sqlite.gz` + `places-index-FR.version` (date de génération). Au démarrage, `VoltPlacesStore` le copie dans `files/places/places-index-FR.sqlite` sauf si le téléphone en a déjà un aussi récent (`BundledPack.shouldInstall`).
- Mis à jour sans nouvelle APK : entrée `kind: places-index`, id `places-index/FR`, zone `FR` du manifeste du pays ; `make_manifest.py` lui donne toutes les régions de carte du pays, donc tout utilisateur d'une carte française reçoit la mise à jour. Une copie téléchargée plus récente n'est jamais écrasée par celle de l'APK.
- Licences : etalab-2.0 (IGN ADMIN EXPRESS, base officielle des codes postaux de La Poste) et Apache-2.0 (enseignes) ; pas d'ODbL. Attribution dans `assets/volt/places-index-FR_LICENSES.txt` et la table `meta`.

## Essai local (campagne émulateur)

`tools/volt/packs/local_catalog.sh <zones.json> <pack.sqlite.gz>…` construit un manifeste FR et un catalogue (cartes
absentes : le stockage d'Organic Maps garde son propre serveur) et les sert sur `http://10.0.2.2:8788/catalog.json`,
l'hôte vu depuis l'émulateur Android. Dans un build de test, Réglages › Recherche hors ligne › « Mises à jour des
données » : saisir cette adresse, Vérifier, puis Télécharger. Seuls les builds de test acceptent `http://10.0.2.2:`
(manifeste, catalogue et `network_security_config` de debug) ; un build de production n'a aucune adresse de catalogue.
`catalog.json` est écrit par `make_catalog.py` (lit le `manifest.json` signé des cartes publié par `voltmaps publish`).
