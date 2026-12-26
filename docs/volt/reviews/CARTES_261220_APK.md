# Cartes VoltNav 261220 dans l'APK : diagnostic et modification minimale (22/12/2026)

Demande de Guillaume du 22/12 : comprendre pourquoi l'APK reste sur le catalogue 261110, puis rendre nos
cartes France 261220 utilisables, d'abord dans une APK de développement, puis depuis le VPS en privé. Les
contrôles d'intégrité restent en place et le retour à 261110 reste possible. Code lu : gm7j0x 7c40259e
(`libs/storage`, `libs/platform`, `android/sdk`).

## 1. Pourquoi l'APK ne voit que 261110

| Point | Ce que fait le code | Conséquence |
|---|---|---|
| Catalogue | `data/countries.json` de l'APK : `"v": 261110`, 1 166 feuilles, dont `World`, `WorldCoasts` et 92 régions France. **Une seule version pour tout l'arbre.** Le stockage garde le plus récent entre le fichier de l'APK et celui du dossier écrivable (`country_tree.cpp`). | Sans catalogue 261220, l'app ne connaît pas nos fichiers. |
| Dossiers de version | `FindAllLocalMapsAndCleanup` ignore un dossier plus récent que le catalogue (`local_country_file_utils.cpp`). | Les 89 mwm copiés dans `files/261220/` ont été ignorés. |
| Taille | Un fichier du dossier de la version courante dont la taille ≠ `"s"` du catalogue donne `LOG(LERROR, "Inconsistent MWM and version")`. En debug, LERROR arrête l'app. | Nos fichiers renommés en 261110 ont été comparés aux tailles d'Organic Maps : arrêt. Ce n'est pas une incompatibilité de format. |
| Format | `mwm_version`, `indexer`, `generator`, `cross_mwm` sont identiques entre ewlifn (image du générateur) et gm7j0x. La version d'une carte est celle de son **dossier** (`MwmInfo::GetVersion` = `LocalCountryFile`), pas la date interne du fichier. | Nos fichiers sont lisibles par l'APK, ce qui était déjà vérifié par les bancs. |
| URL | Chaque région se télécharge en `<serveur>/maps/<v>/<Région>.mwm`. Le serveur vient de `meta.json`, à défaut de `DefaultUrlsJSON`. Avec `-Pvolt.mapsBaseUrl` (4f499cf0), c'est notre serveur, et `data_version.json` y est lu au démarrage (`RunCountriesCheckAsync`). | Tout l'arbre, World compris, est demandé à **un seul** serveur et dans **une seule** version. |
| Intégrité | Après téléchargement : taille, puis BLAKE3 tronqué à 9 octets (`"h"`, `CalculateMwmBase64`). Les diffs sont désactivés (`DIFF_LIST_URL` vide). | Notre `countries.json` doit porter les `s`/`h` exacts de nos fichiers, ce que le générateur fait déjà (`hierarchy_to_countries`). |
| Reprise | Morceaux de 512 Ko demandés en `Range`, avec **206 exigé** (`http_request.cpp`) et fichier `.resume`. | `python3 -m http.server` (protocole du 19/12) ne convient pas : il répond 200. |
| World, WorldCoasts | Ce sont des feuilles du catalogue, téléchargées au premier lancement et jamais marquées périmées (`IsWorldCountryID`). Elles ne sont pas dans l'APK. | Elles doivent rester servies dans la version 261220. Nous ne les générons pas. |

`staging/261220/countries.json` ne contient que nos 89 régions. Publié tel quel, il **retirerait de l'app
tous les autres pays, World et WorldCoasts**. Nos 89 régions couvrent la métropole et la Corse. Les trois autres feuilles « France_ » du catalogue
(`France_French Guiana`, `France_New Caledonia`, `France_Southern Islands`) et les autres territoires
(Guadeloupe, Martinique…, feuilles à part) restent ceux d'Organic Maps.

## 2. Modification minimale

1. **Catalogue mondial 261220** (`tools/volt/maps_pipeline/catalog_countries.py`). On garde l'arbre de
   l'APK et on remplace `s`/`h` des régions présentes dans la version. Les valeurs sont recalculées sur les
   fichiers et doivent être identiques à celles du générateur. `v` passe à 261220. Les 1 077 autres feuilles
   gardent les valeurs 261110 d'Organic Maps et sont listées dans `fallback.json`. `pc/publish.sh maps` le fait
   avant le manifeste signé.
2. **Régions que nous ne produisons pas** (World, WorldCoasts, autres pays, 3 territoires). Le serveur répond
   `302` vers `https://cdn.organicmaps.app/maps/261110/<Région>.mwm`. Le CDN sert toujours 261110 avec `Range`
   (vérifié le 22/12). L'app contrôle leur hash d'Organic Maps comme aujourd'hui : rien n'est contourné, et nous
   n'hébergeons aucun fichier d'Organic Maps. Il faudra changer la version de repli quand la base de l'APK
   changera, et il y a un risque le jour où Organic Maps retirera 261110 (voir §4).
3. **Accès privé** (patch `maps-pilot/cartes-261220/0001-…patch`, à appliquer sur gm7j0x). Le stockage
   natif envoie l'identifiant du testeur, le même que celui de `/updates` (`VoltUpdates` login et mot de passe),
   en HTTP Basic, à toutes les URL sous `VOLT_MAPS_BASE_URL`, et à aucune autre. OkHttp le retire sur la
   redirection vers le CDN. Aucun secret dans le dépôt ni dans l'APK. Révocation par testeur côté Caddy.
4. **Serveur** : conteneur statique `voltnav-data` (`vps/voltnav-data.Caddyfile`) derrière le Caddy principal,
   qui ne porte que le `basic_auth` et un `reverse_proxy` (`vps/voltnav-data.inc`). Runbook :
   `VPS_DONNEES_RUNBOOK.md`.
5. **Rien d'autre à changer dans le stockage.** La taille affichée vient de `s`, la reprise de `Range`/`.resume`,
   le contrôle du BLAKE3 après téléchargement, et les mises à jour de `data_version.json`. Le relief reste sur
   le CDN d'Organic Maps (`terrainServers`).

## 3. Migration et retour arrière

- **Depuis 261110** : au démarrage, `data_version.json` annonce 261220. L'app charge `maps/261220/countries.json`
  et l'enregistre dans le dossier écrivable. Les cartes installées passent « à mettre à jour » et restent
  utilisables tant qu'elles ne sont pas mises à jour. Une carte mise à jour remplace l'ancienne seulement
  après la vérification du hash. Pour les pays étrangers installés, une mise à jour retélécharge le même
  fichier 261110 depuis le CDN : c'est inutile mais sans risque.
- **Raccords aux frontières** : les transitions entre cartes se retrouvent par identifiant OSM de la voie et
  numéro de segment (`cross_mwm_index_graph.hpp`). Entre notre France (OSM du 18/12) et les voisins 261110,
  une voie modifiée entre les deux dates perd son raccord, et l'itinéraire passe alors par un autre point de
  passage. Organic Maps vit la même situation quand les cartes d'un utilisateur ont des versions mélangées.
  **Ce n'est pas testé** : voir les contrôles C9.
- **Retour à 261110** : un catalogue plus récent gagne toujours. Il y a deux voies :
  1. APK de développement en variante `web` (`fr.hexoria.volt.web.debug`), installée à côté de l'Alpha, qui
     reste intacte ;
  2. sur le serveur, publier une version plus récente, par exemple 261223, dont toutes les régions sont
     renvoyées vers 261110 (catalogue = celui de l'APK avec seulement `v` changé, pas de mwm). L'app
     retélécharge alors les cartes d'Organic Maps, avec leur contrôle d'intégrité.

  Remettre `data_version.json` à 261110 ne fait rien : l'app garde 261220.
- Ce que l'injection ADB ne vérifie pas : des fichiers posés dans le dossier ne sont pas hachés, seule leur
  taille est lue. Elle reste donc un recours de diagnostic, pas une validation.

## 4. Réserves

- World et WorldCoasts restent ceux d'Organic Maps 261110. Les produire nous-mêmes demande une génération
  (pas maintenant).
- La dépendance au CDN d'Organic Maps pour les régions de repli vaut pour un test privé. Avant une diffusion
  publique, il faudra décider s'il faut produire aussi les autres régions utiles (voisins, World), et vérifier
  les licences.
- L'accès HTTP Basic coûte un contrôle bcrypt par morceau de 512 Ko. Cela fait environ 100 contrôles pour une
  carte de 50 Mo, ce qui reste raisonnable sur 6 vCPU. Si besoin, on peut baisser le coût du hachage du compte
  des testeurs.

## 5. Contrôles à l'émulateur (après recompilation, variante web, serveur local `pc/serve_maps.py`)

| | Contrôle | Attendu |
|---|---|---|
| C1 | Installation propre, sans carte | World et WorldCoasts téléchargés via 302 vers le CDN, hash accepté |
| C2 | Somme, puis Pas-de-Calais | Taille affichée = `s` de 261220, version 261220, journal du serveur = morceaux en 206 |
| C3 | Coupure réseau à 50 %, puis reprise | Reprise au morceau suivant (`.resume`), pas depuis 0 |
| C4 | Fichier altéré sur le serveur (copie modifiée d'un octet) | Échec d'intégrité, fichier supprimé, aucune carte installée |
| C5 | Mode avion : Boufflers → Amiens, Abbeville, Hesdin ; recherche d'une rue d'Abbeville | Itinéraires et recherche avec nos cartes |
| C6 | Mise à jour : partir de 261110 (Somme d'Organic Maps), puis serveur en 261220 | « Mise à jour » proposée ; ancienne carte utilisable avant ; remplacement après hash |
| C7 | Retour arrière : version 261223 = tout vers 261110 | Les cartes repassent en 261110 sans erreur |
| C8 | Sans identifiant / mauvais mot de passe (serveur `--auth`) | 401, aucune carte, l'app ne plante pas ; avec le bon identifiant, tout passe |
| C9 | Frontière : Lille → Tournai (Belgique 261110), Strasbourg → Kehl, Menton → Monaco | Itinéraire trouvé, pas de détour anormal |
| C10 | Redémarrage de l'app | Version et cartes conservées, pas de nouveau téléchargement |
