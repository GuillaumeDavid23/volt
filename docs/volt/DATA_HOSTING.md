# Hébergement des cartes et des packs sur le VPS

Accord de Guillaume du 20/12/2026 (16h59 Paris) : héberger cartes et packs sur le VPS existant, sous `volt.hexoria.fr`,
France d'abord, sans coût supplémentaire et sans perturber les services en place. Contrat des fichiers :
[DATA_CONTRACT.md](DATA_CONTRACT.md) ; signature : [DATA_KEYS.md](DATA_KEYS.md) ; outils serveur : `tools/volt/maps_pipeline/vps/`
(fil Maps).

## 1. Relevé du VPS (20/12 16h00 UTC, lecture seule, rien modifié)

| | |
|---|---|
| Système | Ubuntu 24.04.4, 6 vCPU AMD EPYC-Milan, charge 0,4, en service depuis 113 jours |
| Mémoire | 7,7 Gio, 5,2 disponibles, pas de swap |
| Disque | `vda1` 232 Go : 85 utilisés, **148 libres**, inodes 4 % |
| Docker | 17 conteneurs actifs (VoltNav site/télémétrie/mises à jour, Brindille, Hexoria, Alpyra, un site communal, mariage, Mana-Metric) ; images 24,6 Go, cache de build 19,7 Go (non nettoyés : partagés) |
| Caddy | conteneur commun `mana-metric-caddy-1` ; sites dans `/opt/caddy-sites` monté en lecture seule ; bloc `volt.hexoria.fr` dans `voltnav-telemetry.caddy` : `/telemetrie/*` → télémétrie, `/updates/*` → `voltnav-updates`, le reste → `voltnav-site` |
| Trafic | aucun compteur ni quota visible sur le serveur (57 Go reçus, 9 Go envoyés depuis le démarrage). **À vérifier dans le contrat IONOS** avant d'ouvrir les téléchargements aux testeurs |

Le Caddy commun ne voit ni `/srv` ni `/opt/voltnav`, et lui ajouter un volume obligerait à le recréer, ce qui couperait
tous les sites. Les cartes suivent donc le modèle de `/updates/` : un petit conteneur dédié qui sert un dossier en
lecture seule, et un `handle_path` de plus dans le bloc VoltNav, appliqué par un rechargement de Caddy (sans coupure).

## 2. Besoins estimés

| Données | France | Europe |
|---|---|---|
| Cartes `.mwm` + `countries.json` par version | 3 à 5 Go (13 régions = 477 Mo, M ; extrapolé, E) | ≈ 25 Go (E, fil Maps) |
| Adresses BAN | ≈ 260 Mo compressés (80/62 = 9,8 Mo pour 0,97 M d'adresses, × 27 ; E) | selon les sources ouvertes de chaque pays |
| Lieux (fil Places) | inconnu : à mesurer sur FR-80 | idem |
| Bornes IRVE | ≈ 1 Mo par jour, 7 jours gardés | — |
| **Avec la conservation du §3 (3 versions)** | **≈ 15 Go + < 1 Go de packs** | **≈ 75 Go + ≈ 5 Go de packs** (50 Go avec 2 versions) |

Le disque libre (148 Go) suffit pour la France, et pour l'Europe en gardant près de 70 Go aux autres sites (plus avec
2 versions). La mémoire
et le processeur ne sont presque pas sollicités : un serveur de fichiers statiques.

## 3. Conservation des versions

- Cartes : 3 versions valides (`VOLTMAPS_KEEP`), jamais la version servie supprimée ; retour arrière `rollback`.
- Packs : 3 publications par pays ; un fichier reste tant qu'une publication gardée le cite (`activate-packs` supprime
  les autres) ; retour arrière `rollback-packs FR`.
- Catalogue : 3 publications, retour arrière `rollback-catalog`. Le VPS refuse un catalogue qui ne décrit pas
  exactement ce qu'il sert.
- Procédure et commandes : `tools/volt/maps_pipeline/pc/PUBLICATION.md` (fil Maps).

## 4. Téléchargements et doublons

- Fichiers statiques servis avec `Range` (reprise) et `ETag`/`Last-Modified` ; fichiers immuables en cache long, seuls
  `catalog.json`, `zones.json`, `data_version.json` et les manifestes en cache court.
- Un pack déjà publié n'est jamais renvoyé ni réécrit (`rsync --ignore-existing`, noms immuables) ; les cartes
  changent à chaque version.
- Sur le téléphone, chaque fichier n'est téléchargé qu'une fois (DATA_CONTRACT.md §4).

## 5. Déploiement (France), étapes

1. PC : fin de la génération et de la validation des cartes (estimée le 21/12), `data_key.sh create` + `backup`
   (DATA_KEYS.md §1).
2. VPS : `/srv/voltmaps/{publish,keys}` (propriétaire `voltmaps`, clé publique seulement), utilisateur `voltmaps` avec
   la clé SSH de dépôt du PC limitée par `voltmaps-ssh-gate`.
3. VPS : conteneur `voltnav-data` (serveur statique non privilégié, `/srv/voltmaps/publish` monté en lecture seule)
   sur le réseau du Caddy commun, sans port publié.
4. Caddy : dans `voltnav-telemetry.caddy`, avant le `handle` final du site, `handle /catalog.json`, `/zones.json`,
   `/data_version.json`, `handle_path /maps/*`, `/packs/*`, `/irve/*` → `voltnav-data` ; sauvegarde du fichier,
   `caddy validate`, puis `caddy reload`. `/telemetrie/`, `/updates/` et le site ne changent pas ; contrôle de non-
   régression `deploy/check-endpoints.sh` avant et après.
5. PC : première publication (cartes France, adresses BAN, catalogue signés), vérifiée par le VPS avant bascule.
6. App : clé publique dans `assets/volt/data-keys/`, adresse du catalogue par défaut dans les versions de test.
