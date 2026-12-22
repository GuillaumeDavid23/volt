# Pilote « France métropolitaine » : générer et distribuer nos propres cartes

Suite de `MAPS_SELF_GENERATION_STUDY.md` (PR 70). Pilote validé par Guillaume le 18/12/2026 à 7h56 (heure de Paris), plafond 5 € TTC. Le même jour à 19h27, il a validé le **scénario 2 (génération sur son PC, distribution depuis son VPS)** et demandé de poursuivre en autonomie : toutes les zones, `World`, `WorldCoasts`, `countries`, priorité Somme / Pas-de-Calais, image Docker testée réellement, génération mensuelle automatique, distribution signée avec retour arrière, différentiels, raccordements, relief IGN et énergie, packs IRVE quotidiens, indépendance vis-à-vis d'Organic Maps, essai Android isolé.

**Rien n'a été loué, payé, déployé ni installé** : tout a tourné dans le conteneur cloud de la session (4 vCPU, 15 Go de RAM, ≈ 70 Go de disque). Dépense : **0 €**. Aucun utilisateur basculé, le VPS de production n'a pas été touché (le « VPS » des essais est un conteneur local), aucune PR fusionnée, le PC de Guillaume n'a pas été utilisé.

## 1. Réponse courte

- **Le scénario 2 est prêt à installer, rien n'est déployé.** L'image Docker `voltmaps` génère, valide, signe (Ed25519) et publie ; le VPS n'active une version qu'après contrôle des empreintes et de la signature, garde la précédente et revient en arrière seul en cas d'échec ; une tâche planifiée Windows et une minuterie systemd lancent la génération mensuelle, rattrapée au démarrage si le PC était éteint. Tout cela a été exécuté réellement dans le conteneur cloud (le « VPS » des essais est un conteneur local) ; l'installation sur le PC et le VPS attend l'accord de Guillaume.
- **Zones 1 et 2 terminées (23 régions, 925 Mo : Bretagne, Normandie, Île-de-France, Picardie, Nord-Pas-de-Calais…).** Un défaut grave du générateur a été trouvé et corrigé en chemin : deux zones générées séparément ne se raccordaient pas (Amiens → Beauvais : 320 km au lieu de 62). Après correctif et régénération, les **94 trajets de frontière** trouvés par Organic Maps sont trouvés aussi, 90 avec moins de 0,5 % d'écart, aucun au-delà de 10 %.
- **Somme / Pas-de-Calais : mêmes itinéraires qu'Organic Maps** pour Boufflers → Hesdin (14,9 km), Abbeville (25,8 km), Amiens (59,5 km contre 59,9) et Berck (51,1 km), énergie prévue +0,5 à +3 % avec le relief IGN.
- **Pas encore faits** : zones 3 à 7, `World.mwm` et `WorldCoasts.mwm`. La machine cloud s'arrête dès que la session est inactive (une génération de nuit y a été tuée) ; ces ≈ 20 h de calcul doivent tourner sur le PC (estimation 8 à 10 h pour toute la France), sans session Claude, avec la chaîne livrée.
- **Différentiels mesurés** : une mise à jour mensuelle de la Somme pèse 8,2 Mo au lieu de 47,5 (17 %), appliquée en 0,4 s avec un résultat identique au bit près. Il reste à brancher l'app (index statique).
- **Énergie** : avec l'IGN, dénivelé +12 à +17 % et énergie prévue +1 à +2 % en médiane. Laquelle est juste : à trancher avec des trajets OBD2 réels (outil prêt, aucun trajet mesuré à ce jour).
- **Essai Android isolé** : APK prêt à compiler avec l'option `-Pvolt.mapsBaseUrl`, serveur de test prêt (`maps-pilot/serveur-test/`, deux versions pour tester la mise à jour) ; il attend le PC, après la campagne Alpha 4.5 et la PR 72.

## 2. Mesuré, estimé, à tester

**Mesuré** (exécuté réellement, chiffres de ce rapport)

| Sujet | Résultat |
|---|---|
| Zones 1 et 2 | 23 régions générées, validées (`voltmaps validate`), 925 Mo ; zone 2 : 2 h 03 de reprise après redémarrage du conteneur, zone 1 : 3 h 52 sur 4 vCPU |
| Raccordements | 94 / 94 frontières (sur les 97 du banc, les 3 mêmes échecs qu'OM : 2 points en mer, 1 trajet Essonne / Val-de-Marne), 28 / 28 trajets Nord ; banc des 120 trajets de la zone 1 refait : 120 / 120 des deux côtés, 103 identiques (§11.5) |
| Image Docker | Construite et lancée ; limites CPU / RAM lues dans le cgroup ; arrêt brutal puis reprise ; 7 défauts corrigés (§5) |
| Distribution | Publication signée vers un VPS de test, activation atomique, envoi altéré refusé, retour arrière (§6) |
| Différentiels | Somme 261116 → 261217 : 8,2 Mo / 47,5, création 42 s, application 0,4 s, identique |
| App | Option de compilation `VOLT_MAPS_BASE_URL` (compilée) : métadonnées et cartes chez nous, vérification de version au démarrage |
| Relief IGN | Dénivelé et énergie comparés à OM sur 120 + 97 + 28 trajets |

**Estimé** (calcul ou extrapolation, pas encore observé)

| Sujet | Estimation |
|---|---|
| France complète sur le PC | 8 à 10 h, ≈ 40 Go de disque temporaire, 12 Go de RAM par zone |
| Volume servi par le VPS | ≈ 5 Go par version, deux versions gardées |
| Différentiels France | ≈ 17-25 % d'une version complète par mois (mesuré sur une seule région) |
| Coût | 0 € : PC et VPS existants |

**À tester**

| Sujet | Où |
|---|---|
| Zones 3 à 7, `World`, `WorldCoasts` | PC (Docker WSL2) |
| Docker sous Windows 11 / WSL2, tâche planifiée Windows | PC ; testé seulement sous Linux |
| App Android avec nos cartes (téléchargement, hors ligne, recherche, changement de région, mise à jour) | Émulateur du PC, protocole `maps-pilot/ESSAI_ANDROID_CARTES.md` |
| Prévision d'énergie IGN contre OBD2 réel | Trajets autour de Boufflers |
| Installation VPS réelle, archivage NAS | Sur accord |
| IRVE quotidien sur la vraie source | data.gouv.fr est bloqué depuis le conteneur |

## 3. Génération : goulots mesurés et corrections

### 3.1 Où part le temps (zone 1, 4 vCPU)

| Étape | Durée | CPU | Mémoire max | Disque | Parallélisme |
|---|---|---|---|---|---|
| Extrait de zone (`osmconvert -b`) | 2 min 22 | 1 cœur | 1,4 Go | 4,2 Go | 1 fil |
| Trait de côte de la zone | 35 s | | | | |
| Prétraitement | 1 min 11 | | | | |
| Features (lecture OSM, découpage en régions) | 27 min 52 | ≈ 3,6 cœurs | 12,8 Go (surtout des fichiers projetés en mémoire) | intermédiaires 8,1 Go | 4 fils |
| Par région : index + recherche + adresses | 9 à 66 min (Paris 66, Essonne 27, Haute-Normandie 19, Yvelines 15) | 1 cœur | 0,4 à 0,6 Go | | 1 région par cœur |
| Par région : altitudes | 1 à 3 s | | | | |
| Par région : routage + **leaps** | 36 min (Yvelines) à plus de 2 h (Haute-Normandie, Calvados) | 1 cœur | 0,4 à 0,6 Go | | 1 région par cœur |

Constats :

1. **Le premier goulot est le calcul des « leaps »** (`FillWeights`, section `cross_mwm`) : une propagation de Dijkstra sur tout le graphe de la région pour chaque entrée frontière (2 115 entrées pour la Haute-Normandie, 2 363 pour les Yvelines), à 2-5 s chacune, sur un seul fil. Son coût croît comme « nombre d'entrées × taille de la région ».
2. **Le second est le rattachement des adresses aux rues**, sur un seul fil lui aussi (≈ 290 adresses par seconde et par cœur).
3. **La mémoire** n'est critique qu'à l'étape Features (une passe pour toute la zone). Les régions, elles, tiennent dans 0,6 Go chacune : le nombre de régions en parallèle se règle sur le nombre de cœurs, pas sur la RAM.
4. **Le disque** : France brute 11 Go + extrait de zone 4 Go + intermédiaires 8 Go + cartes ≈ 5 Go. Les intermédiaires d'une zone peuvent être supprimés dès qu'elle est finie.
5. **Les E/S ne limitent pas** : lecture/écriture moyennes de quelques Mo/s, CPU saturé (charge 4 à 7 sur 4 vCPU).

### 3.2 Corrections apportées au générateur

| Fichier | Effet | Vérification |
|---|---|---|
| `generator/search_index_builder.cpp` | Rattachement des adresses **×14 plus rapide** (les tranches de travail étaient fixes et un seul fil restait actif) | Sections `addr`, `ft2place`, `sdx` identiques octet par octet sur la Somme |
| `generator/routing_index_generator.cpp` | Leaps sur plusieurs cœurs : `VOLT_LEAPS_THREADS=N`, chaque fil avec son propre graphe. Non défini = code amont inchangé | Yvelines : 36 min → 18 min 48 sur 2 fils (machine seule), 572 Mo. **Carte identique octet par octet** sur 1 et 2 fils, à horloge figée |
| `libs/routing/maxspeeds_serialization.hpp` | **Bug amont corrigé** : une vitesse conditionnelle dont l'horaire est valide mais refusé par le sérialiseur (`Mo-Fr 19:00-07:00,Sa,Su`, en Ille-et-Vilaine) laissait la section `maxspeeds` désynchronisée, et le routage plantait (`Reader::SizeException`). La conditionnelle est maintenant abandonnée proprement | Test `MaxspeedsSerializer_ConditionalNotSerializable`, qui échoue sans le correctif |
| `generator/mini_roundabout_transformer.cpp` | **Piège propre à la génération par zones, corrigé** : une route frontière avec un mini-giratoire en son milieu était coupée en deux parce que la région voisine, hors de la zone, est inconnue du générateur ; ses points de passage entre cartes, comptés sur la route OSM entière, tombaient alors au-delà du premier morceau, et le calcul des leaps lisait hors de la route (Paris : avenue à Champigny-sur-Marne, temps de parcours de 10^189 s, arrêt du générateur). Une route qui sort des cartes construites n'est plus coupée | Test `Manage_MiniRoundabout_RoadLeavingBuiltMwms` ; contrôle des 6 régions déjà finies : 0 passage hors route |
| `generator/routing_index_generator.cpp` | Contrôle ajouté : un passage entre cartes au-delà de sa route arrête la génération à la source au lieu de produire des leaps faux | |
| `tools/python/maps_generator/generator/env.py` | **Piège propre à la génération par zones, corrigé le 18/12 au soir** : le générateur ne recevait que les frontières des régions de la zone. Son index d'affiliation attribue une case de grille entière (0,2 unité Mercator) au seul polygone qu'elle touche : sans le voisin, une région « déborde » sur une bande au-delà de sa frontière, et ses points de passage entre cartes tombent chez le voisin (l'Oise en avait le long d'une ligne droite à 49,80° de latitude, dans la Somme). Ils ne correspondent jamais à ceux du voisin généré dans une autre zone : Amiens → Beauvais faisait 320 km au lieu de 62. `VOLT_ALL_BORDERS` donne toutes les frontières au générateur ; seules les régions demandées sont construites | Sonde des points de passage (Oise : 87 sur la bande Somme/Oise, tous hors de la frontière) ; banc des frontières (§11) après régénération |
| `generator/coastlines_generator.cpp` | `VOLT_COAST_RECT` limite les polygones de côte à une zone (France : 30 min, 11,7 Go) ; la planète n'avait pas fini en 2 h sur 4 cœurs | Utilisé pour toute la zone 1 |

Le correctif adresses, les leaps parallèles et le correctif des vitesses conditionnelles valent aussi pour Organic Maps : ils pourront leur être proposés. Toutes les zones sont régénérées avec ces correctifs (§11) : les cartes de la première passe de la zone 1 (binaire de pilote, frontières voisines absentes) sont abandonnées.

### 3.3 Parallélisme adaptatif

Les régions sont indépendantes après l'étape Features. La chaîne lance `min(cœurs, RAM ÷ 1 Go)` régions à la fois et donne les cœurs restants aux leaps de chaque région (`VOLT_LEAPS_THREADS = cœurs ÷ régions actives`). Les leaps multi-fils servent surtout à **la fin d'une zone**, quand il ne reste que quelques grosses régions : c'est là que la zone 1 perd le plus de temps aujourd'hui (Haute-Normandie et Calvados seules sur la machine pendant plus d'une heure).

### 3.4 Reproductibilité : la sortie dépend de l'horloge

Le générateur évalue les accès et vitesses conditionnels (« interdit de nov. à mars ») à l'heure de génération (`GetCurrentTimestamp`). Deux générations du même OSM à des heures différentes peuvent donc différer dans `cross_mwm` et `maxspeeds`. C'est voulu en amont, mais il faut le savoir pour comparer : nos comparaisons octet par octet tournent à horloge figée (`faketime`).

## 4. Bugs et écarts trouvés en chemin

- **Organic Maps plante sur Champigny-sur-Marne → Clisson sans péage** (`CHECK` dans `directions_engine.cpp:193`, cartes OM 261110). Signalé ; c'est un bug du moteur amont, présent aussi avec leurs cartes.
- **Boufflers → Paris : « itinéraire introuvable »** avec les cartes OM 261110 dans notre banc (106 trajets sur 108 trouvés).
- **Tailles par section** (Yvelines, Organic Maps → nous) : total 52,5 → 40,4 Mo.
  - `descriptions` 7,0 → 0 Mo : extraits Wikipédia, non générés (inutiles à VoltNav ; licence CC BY-SA s'ils étaient ajoutés).
  - `sdx` 6,3 → 1,1 Mo et `idx` 2,4 → 1,0 Mo : **notre dépôt écrit le nouveau format d'index (v2)**, plus compact que celui des cartes 261110. Conséquence : nos cartes demandent une app compilée depuis ce code ou plus récente (c'est le cas de VoltNav).
  - `transit` 0,9 → 0 Mo : transports en commun, alimentés par un flux Organic Maps non public ; inutile à VoltNav.
  - `popularity` 0,2 → 0 Mo : statistiques de popularité d'Organic Maps, non publiques ; elles ne servent qu'au classement de la recherche.
  - `relations` 0,4 → 0 Mo : à vérifier (itinéraires de randonnée, non utilisés par VoltNav).
  - `cross_mwm` 1,0 → 4,3 Mo : mêmes entrées et sorties (2 345 × 2 294 contre 2 363 × 2 313), mais **4 fois plus de liaisons valides** dans nos leaps. Le code ne retient pas les liaisons qui traversent un changement d'accès ; l'écart vient donc des données d'accès ou de leur évaluation à la date de génération. Sans effet visible sur les itinéraires du banc (§11), mais à comprendre avant la bascule (taille de téléchargement).

- **Raccordements entre zones** (corrigé, §3.2) : trouvé par le banc Somme / Oise ; c'est le défaut le plus important du pilote, invisible tant qu'on ne teste qu'une zone.
- **Les 23 « échecs » d'Organic Maps du banc de la zone 1** étaient des points en Seine-Saint-Denis et Val-de-Marne, absents du banc : avec ces cartes, OM les calcule tous (§11).

## 5. La chaîne `voltmaps` (image Docker)

Code : `tools/volt/maps_pipeline/`. Python sans dépendance + `Dockerfile` + `compose.yaml`. Procédure d'installation pas à pas (Windows 11 / WSL2, VPS, NAS) : `docs/volt/MAPS_PIPELINE_INSTALL.md`.

| Besoin | Réponse | Statut |
|---|---|---|
| Génération complète ou ciblée | `voltmaps generate` (tout), `--zone 2,3`, `--regions A,B` ; zones planifiées automatiquement au premier lancement | **Mesuré** (Somme dans l'image, zones 1 et 2 hors image) |
| OSM automatique | `voltmaps fetch` : France complète la première fois (contrôle md5), puis `osmupdate` avec les différentiels quotidiens | Complet **mesuré** ; différentiels **à tester** (Geofabrik refuse les connexions depuis ce conteneur) |
| Limites CPU et RAM | `VOLTMAPS_CPUS` / `VOLTMAPS_MEM_GB` dans `.env` : limites Docker (`cpus`, `mem_limit`, pas de swap en plus) **et** budget de la chaîne, qui lit aussi le cgroup (v1 et v2) pour ne jamais prévoir plus que ce que le conteneur reçoit | **Mesuré** : conteneur à 2 CPU / 6 Go → la chaîne lit 2 CPU / 6 Go et lance 2 régions |
| Reprise après interruption | Version figée dans `state/run_version` ; une exécution reprise ne retélécharge pas OSM et continue la même version à l'étape atteinte par chaque région | **Mesuré** : `docker kill` pendant l'index de la Somme, relance → « run_resumed 261217 », Features sautée, index repris ; 422 s au total |
| Validation avant publication | Sections obligatoires, `cross_mwm` non anormalement petit, taille à ±15 % de la version précédente, `countries.json`, banc de fumée ≥ 95 % | **Mesuré** (0 problème sur la Somme ; les défauts injectés sont détectés par les tests) |
| Journal et suivi | `state/status.json`, `state/events.jsonl` (durée et mémoire max par étape), `state/scheduler.log` | **Mesuré** |
| Priorité basse | `nice -n 15`, `ionice -c 3` | En place |
| Tests | 13 tests chaîne, 6 tests VPS (vraies clés Ed25519), 1 test IRVE | Verts |

**Sept défauts trouvés en faisant réellement tourner l'image**, tous corrigés : fichiers temporaires d'`osmconvert` écrits dans un dossier non inscriptible ; sortie XML au lieu d'o5m à cause d'une extension `.new` ; plan de zones absent au premier lancement ; modules Python du générateur manquants (`filelock`, `requests`, `blake3`) ; `pip` bloqué par le proxy TLS (certificat passé en secret de construction, jamais dans l'image) ; bibliothèque `libQt6Network` manquante ; et surtout **l'app lit `countries.json`, pas `countries.txt`** : la chaîne publiait un fichier que l'app n'aurait jamais lu.

**Compatibilité Windows 11 / WSL2** : l'image est une image Linux standard (Ubuntu 24.04), lancée par Docker dans WSL2. Points vérifiés dans la procédure : `.wslconfig` (`memory=24GB`, `processors=12`, `swap=8GB` ; par défaut WSL ne voit que la moitié de la RAM), dossier de travail sur le disque ext4 de WSL et pas sur `/mnt/c` (10 à 20 fois plus lent pour ces millions de petits accès), utilisateur 990 propriétaire des dossiers. **Non essayé sur le PC lui-même** (réservé aux campagnes Alpha 4.5).

## 6. Distribution sur le VPS

| Exigence | Mise en œuvre | Statut |
|---|---|---|
| Versionnement | `releases/<AAMMJJ>/` ; l'app télécharge `maps/<version>/<Région>.mwm` et lit `data_version.json` | **Mesuré** sur le VPS de test |
| Manifestes signés | `manifest.json` (taille + SHA-256 par fichier) signé Ed25519 sur le PC ; clé privée seulement sur le PC, clé publique sur le VPS | **Mesuré** |
| Contrôle d'intégrité | Le VPS revérifie signature, tailles, empreintes, et refuse tout fichier non listé avant d'activer | **Mesuré** : version 261219 altérée refusée (empreinte), `current` inchangé |
| Publication atomique | Envoi `rsync --partial --delay-updates` dans `<v>.partial`, vérification, renommage, puis bascule de `current` et de `data_version.json` par `rename(2)` | **Mesuré** (261217 puis 261218 activées) |
| Retour automatique | Si la vérification échoue après bascule, retour à la version précédente valide ; `voltmaps rollback` saute les versions abîmées | **Mesuré** (261218 → 261217) |
| Accès limité | Clé SSH dédiée avec commande forcée `voltmaps-ssh-gate` : `rrsync` dans le dossier de publication et les commandes `activate/rollback/list/verify` seulement | **Mesuré** : commande arbitraire refusée |
| Service HTTP | `voltnav-data.Caddyfile` : fichiers statiques, cache « immutable » pour les cartes versionnées, `no-cache` pour `data_version.json`, fichiers cachés et `state/` refusés | Écrit, **à tester** sur le vrai VPS (Caddy = production, sur validation) |
| Archive NAS | `archive_target` (dossier monté ou `rsync`) après chaque publication | **Mesuré** sur un dossier local |
| Place | ≈ 5 Go par version France, 3 versions gardées = 15 Go sur 240 | Estimé |

## 7. Génération mensuelle sans intervention

- **Déclencheur quotidien, travail mensuel.** Une tâche vérifie chaque jour à 2h30 si la version du mois est publiée (`voltmaps due`) ; sinon elle lance `voltmaps run`. Un PC éteint le 1er rattrape donc le lendemain, ou 15 min après la prochaine ouverture de session.
- **Windows** : tâche planifiée `VoltMaps-Daily.xml` (« exécuter dès que possible après un démarrage manqué », limite 36 h, pas sur batterie) qui appelle `wsl.exe … voltmaps-daily-check.sh`. **Linux** : `voltmaps.timer` avec `Persistent=true`.
- Une génération interrompue (veille, redémarrage) reprend à la prochaine vérification, sans retélécharger OSM ni refaire les étapes finies.
- Aucune session Claude n'est nécessaire. **Non installé** sur le PC.

## 8. Mises à jour différentielles

**Mesuré sur la Somme**, deux versions générées par l'image Docker à un mois d'écart d'OSM (16/11 et 17/12/2026) :

| | Valeur |
|---|---|
| Carte complète 261217 | 47,5 Mo (35,8 Mo compressée gzip pour le transfert) |
| Différentiel 261116 → 261217 (`mwm_diff_tool make`) | **8,2 Mo, soit 17 % de la carte** (23 % du transfert gzip) |
| Calcul du différentiel | 42 s sur un cœur, 325 Mo de RAM |
| Application sur le téléphone (`apply`, même code que l'app) | 0,4 s, 69 Mo de RAM ; **fichier reconstruit identique octet par octet** à la carte 261217 |

**Estimé pour la France** : ≈ 0,9 Go de différentiels par mois au lieu de ≈ 5 Go de cartes ; calcul ≈ 75 min sur un cœur, moins de 10 min sur les 12 cœurs du PC ; un utilisateur avec 5 régions télécharge ≈ 40 Mo au lieu de ≈ 250 Mo. Un différentiel par version de départ : garder ceux des deux versions précédentes suffit (≈ 2 Go sur le VPS) ; au-delà, l'app retélécharge la carte complète.

**Côté app, le code existe mais n'est pas branché** : l'app sait appliquer un `.mwmdiff` (`libs/storage/diff_scheme`, URL `diffs/<version>/<version du diff>/<Région>.mwmdiff`), et repasse automatiquement à la carte complète si l'application échoue. Elle demande la liste des différentiels par un `POST` JSON vers `DIFF_LIST_URL`, vide dans notre `private.h`. Deux options : un petit service qui répond à ce `POST` (simple, mais du code dynamique sur le VPS), ou **une petite modification de l'app** pour lire un index statique `diffs/<version>/index.json` publié par la chaîne (recommandé : le VPS reste en fichiers statiques). Rien de ceci n'est encore codé : à faire après l'essai Android des cartes complètes. Les différentiels deviennent utiles dès la deuxième version publiée.

## 9. Bornes, disponibilités et tarifs : packs indépendants

Les bornes restent **hors des cartes** : un pack IRVE se met à jour chaque jour, une carte chaque mois. `vps/irve_daily.py` (sur le VPS, minuterie quotidienne) télécharge le fichier IRVE consolidé de data.gouv.fr (et, quand les adresses seront fixées, les flux statiques et tarifs QualiCharge), construit les packs avec les outils existants (`tools/volt/irve_pack.py`, `charge_tariffs.py`), refuse une chute de plus de 10 % du nombre de points (source tronquée), signe le manifeste avec une clé propre au VPS et publie sous `irve/` avec la même bascule atomique. Sans tarifs du jour, les précédents sont repris. Test unitaire vert ; **non lancé sur la vraie source** (data.gouv.fr coupe les connexions depuis ce conteneur). La disponibilité temps réel reste lue en direct par l'app (jamais présentée comme certaine).

## 10. Indépendance vis-à-vis d'Organic Maps

| Élément | État | Statut |
|---|---|---|
| Cartes régionales | Produites par nous | **Mesuré** (zones générées, cf. §3) |
| `countries.json` (arbre des régions, tailles, empreintes) | Produit par la chaîne pour chaque version | **Mesuré** |
| `packed_polygons.bin` (frontières embarquées) | Régénéré depuis `data/borders` (3,7 Mo contre 5,6 Mo pour celui d'OM, qui couvre aussi d'autres découpages) | **Mesuré** (fichier produit), lecture par l'app **à tester** |
| `World.mwm`, `WorldCoasts.mwm` | Entrées extraites de la planète (flux S3) ; génération enchaînée après les zones 1 et 2. Le trait de côte reste limité à la France ici | En cours |
| Trait de côte planète | France seulement ici ; la planète demande > 12 Go et > 2 h : à faire sur le PC (`assets/build_coasts.sh`) | À faire |
| Serveurs de téléchargement | Option de compilation `VOLT_MAPS_BASE_URL` (Gradle `-Pvolt.mapsBaseUrl=…`) : cartes, `meta.json` et `data_version.json` lus chez nous | Code compilé hors app ; APK **à tester** |
| Nouvelle version sans mise à jour de l'app | Organic Maps ne vérifie jamais le serveur (`RunCountriesCheckAsync` n'est appelé nulle part) : les nouvelles cartes n'arrivent qu'avec un nouvel APK. Avec l'option, l'app lit `data_version.json` au démarrage et propose la mise à jour | **À tester** (essai Android) |
| Relief `.twm` (courbes de niveau) | Encodeur non publié par Organic Maps : reste téléchargé chez eux même avec l'option. À désactiver ou à remplacer avant une diffusion publique | Dépendance restante |
| `private.h` | Identifiant OAuth OpenStreetMap d'Organic Maps (éditeur OSM, retiré par le fil confidentialité, PR 72), `KAYAK_AFFILIATE_ID` (rémunère Organic Maps), IP de test du réseau = `cdn.organicmaps.app` | À retirer avant diffusion publique |
| `data/countries.json` embarqué | Celui d'OM (version 261110, empreintes OM) : à remplacer par le nôtre dans l'APK qui basculera | À faire avec la bascule |

**Licences et attributions** : OpenStreetMap (ODbL : « © OpenStreetMap contributors », lien, base dérivée partageable à l'identique, ce que permet la chaîne en publiant les cartes) ; IGN BD ALTI (Licence Ouverte 2.0 : « IGN – BD ALTI ») ; Copernicus GLO-30 (« © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA ») ; IRVE (Licence Ouverte 2.0) ; générateur Organic Maps (Apache 2.0). Nos cartes ne sont **pas** couvertes par la licence des données Organic Maps (qui interdit le changement de marque) : c'est l'intérêt du chantier. Outils serveur copyleft (`osmctools`, AGPL) utilisés seulement sur le PC, jamais livrés dans l'APK. L'écran « À propos » doit citer OSM, IGN et Copernicus quand les cartes basculeront.

**Identité cartographique.** Voir l'étude détaillée en annexe B. En bref : les couleurs, icônes et polices se changent sans régénérer (c'est le travail de l'Alpha 4.5) ; les zooms d'apparition et les nouveaux types d'objets demandent nos propres cartes ; les bornes restent mieux hors du `.mwm` (pack IRVE/QualiCharge, mis à jour bien plus souvent qu'une carte) ; la section `vehicle_restrictions` (gabarit) convenue avec le fil Routing ne peut être écrite que par notre génération.

## 11. Résultats et raccordements

§11.1 à §11.4 décrivent la première passe de la zone 1 (avant le correctif des raccordements, cartes abandonnées) ; **les résultats à retenir sont en §11.5**.

**La zone 1 a d'abord été terminée et validée seule** : 15 cartes, 648 Mo (Organic Maps 261110 : 740 Mo pour les mêmes régions).

### 11.1 Génération

| Mesure | Valeur |
|---|---|
| Première passe complète (4 vCPU, 15 Go) | 4 h 20, dont 3 h 51 pour les cartes par région ; mémoire max 13,9 Go (étape Features) |
| Reprise après arrêt (`--continue`) | 5 s pour sauter toutes les étapes terminées ; seules les régions en échec repartent de leur étape |
| Régions reprises | Ille-et-Vilaine (bug maxspeeds), Paris et Côtes-d'Armor (mini-giratoire hors zone) : routage seul relancé, sans refaire index ni adresses |
| Intermédiaires gardés | 8,1 Go (réutilisables pour reprendre une région) |
| Validateur `voltmaps validate` | Toutes les sections obligatoires présentes dans les 15 cartes ; il signale les écarts de taille par rapport à OM (Val-d'Oise 43,9 contre 35,0 Mo, les autres plus petites, cf. §4) et l'absence de `countries.txt` (à produire avec World) |

### 11.2 Banc de 120 itinéraires dans la zone

60 courts et 60 longs, entre adresses OSM tirées au hasard dans les 15 régions, mêmes paramètres (voiture électrique, moteur de cette branche) sur nos cartes et sur les cartes OM 261110.

| | Organic Maps 261110 | VoltNav (zone 1) |
|---|---|---|
| Itinéraires trouvés | 97 / 120 | 120 / 120 (**non significatif**, voir ci-dessous) |
| Temps de calcul médian | 3,57 s | 3,62 s |

**Correction (18/12 soir).** Les 23 « échecs » d'OM ne sont pas des faiblesses de leurs données : les 23 trajets ont un point en Seine-Saint-Denis ou dans le Val-de-Marne, départements absents du banc. Avec ces deux cartes chargées, OM les calcule tous. Nos « 120 sur 120 » sont un artefact : une route qui traverse une frontière est gardée en entier dans la carte voisine, et notre moteur s'est accroché à ces tronçons (z1-013 : 32,2 km chez nous contre 41,3 km avec la bonne carte ; z1-022 : 73 contre 19 km). Le banc doit être refait avec les zones 1 et 2 chargées (§11.5).

Sur les 97 trouvés des deux côtés : 75 identiques (moins de 0,5 % d'écart en distance et en durée) ; distance médiane +0,0 %, durée médiane −0,1 % (pire écart 5,1 %), énergie médiane +1,3 % (p90 +4,6 %). Les plus gros écarts (par exemple 34,4 → 24,4 km sur z1-008) sont des choix d'itinéraire différents, non analysés un par un.

**Dénivelé positif : +15 % en médiane (p90 +49 %)** avec les altitudes IGN BD ALTI par rapport à celles d'OM. L'énergie ne bouge que de +1,3 % parce que la descente récupère une partie de la montée. L'IGN est plus fin (25 m) : c'est probablement plus juste, mais seul un relevé OBD2 en côte peut le trancher.

### 11.3 Banc de 252 adresses dans la zone

14 adresses par département (18 départements), position de l'utilisateur à 5 km de l'adresse.

| | Organic Maps 261110 | VoltNav (zone 1) |
|---|---|---|
| Bonne adresse en 1ʳᵉ position | 190 (75 %) | **197 (78 %)** |
| Dans les 5 premiers | 199 (79 %) | **208 (83 %)** |
| Temps de réponse médian / p90 | 915 / 3 548 ms | **735 / 2 478 ms** |

8 adresses gagnées (rues absentes des données OM), 1 perdue (65 quai de l'Orge à Athis-Mons, en 2ᵉ position chez nous). Biais à connaître : les adresses sont tirées de notre extrait OSM, ce qui favorise nos cartes. Conclusion prudente : **la recherche d'adresses est au moins au niveau d'OM** malgré l'absence de la section `popularity`, et l'index v2 répond plus vite.

### 11.4 Ce que la première passe de la zone 1 ne prouvait pas

- Les itinéraires qui sortent de la zone (Boufflers → Royan, Strasbourg, Marseille) : il faut les 6 zones.
- La lecture par l'app Android (essai isolé non fait, PC réservé).
- La durée sur le PC : extrapolée (§13), pas mesurée.



### 11.5 Zones 1 et 2 régénérées avec le correctif des raccordements

Après la découverte du défaut de raccordement entre zones (§3.2), les deux zones ont été entièrement régénérées avec `VOLT_ALL_BORDERS` : 23 régions, 925 Mo (Bretagne, Basse et Haute-Normandie, Mayenne, Eure-et-Loir, Île-de-France, Picardie, Nord-Pas-de-Calais). Durées sur 4 vCPU : zone 2, étape Features 39,6 min (+18 % à cause des frontières supplémentaires), puis 2 h 03 de reprise par `--continue` après un redémarrage du conteneur ; zone 1, 3 h 52 au total (Features 60 min, mémoire juste, un peu d'échange disque). Conséquence visible : les cartes ne débordent plus sur les voisines (Somme 38 Mo contre 47 avant).

Contrôle à la source : les points de passage de l'Oise ne sont plus dans la Somme, et les deux cartes partagent 382 routes frontalières appariées.

| Banc (moteur de cette branche, véhicule électrique) | Organic Maps 261110, zones 1 + 2 | VoltNav, zones 1 + 2 |
|---|---|---|
| 97 trajets de frontière, 2 par frontière (`border_routes.py`) | 94 trouvés | **94 trouvés** (les 3 mêmes échecs : 2 points en mer entre Pas-de-Calais et Haute-Normandie, 1 trajet Essonne / Val-de-Marne) ; 90 identiques (< 0,5 %), aucun écart > 10 %, énergie +2,3 % et dénivelé +11,8 % en médiane |
| 30 trajets Nord autour de Boufflers | 28 trouvés | **28 trouvés** (mêmes échecs : Boufflers → Paris, Laon → Reims hors zone), 22 identiques, aucun écart > 10 %, énergie +1,2 % |
| 120 trajets de la zone 1 (refaits, §11.2) | 120 trouvés, calcul médian 3,2 s | **120 trouvés**, calcul médian 2,9 s ; 103 identiques ; distance et durée médianes 0,0 % ; un seul écart > 2 % (z1-110 : 416 km contre 384, choix d'itinéraire) ; énergie +1,6 % et dénivelé +17 % en médiane |

Les 13 « gros écarts » de la première comparaison (jusqu'à 278 km chez OM contre 149 chez nous) venaient du banc OM, lancé sans l'Oise ni la Seine-Saint-Denis : OM devait contourner. Avec les mêmes cartes chargées des deux côtés, ils disparaissent.

**Somme / Pas-de-Calais, trajets de Guillaume** (moteur de bureau, pas encore la voiture) :

| Trajet | VoltNav | Organic Maps | Énergie prévue (VoltNav / OM) |
|---|---|---|---|
| Boufflers → Hesdin | 14,9 km | 14,9 km | 2,14 / 2,08 kWh |
| Boufflers → Abbeville | 25,8 km | 25,8 km | 3,26 / 3,21 kWh |
| Boufflers → Amiens | 59,5 km | 59,9 km | 10,19 / 10,16 kWh |
| Boufflers → Berck | 51,1 km | 51,1 km | 8,16 / 8,10 kWh |
| Berck → Boufflers | 51,7 km | 51,7 km | |
| Boufflers → Lille | 123,7 km | 123,7 km | |
| Amiens → Beauvais (Somme → Oise, deux zones) | 62,0 km | 62,0 km | (320 km avant correctif) |

### 11.6 Ce qui reste à prouver

- Les raccordements avec les zones 3 à 7 (Boufflers → Royan, Strasbourg, Marseille) : à générer sur le PC.
- La lecture par l'app Android : serveur de test prêt (`maps-pilot/serveur-test/`), essai sur l'émulateur du PC.

### 11.7 Nuit du 19 au 20/12

- Le PC n'a pas pu générer (20 Go libres sur C:, WSL limité à 12 Go, voir `MAPS_PIPELINE_INSTALL.md` §1) ; la
  génération a repris dans le conteneur cloud (4 vCPU, 15 Go) : zone 3, puis zones 4 à 7.
- Zone 3 (16 régions, de la Bretagne sud au Limousin) : extraction 4 min, Features 1 h 22 (mesurés). L'étape
  qui domine est le calcul des raccordements entre cartes (leaps) : 1 889 à 3 890 « vagues » par région à
  ~3,5 s chacune, soit ~2 à 4 h par région et **~12 h pour la zone** sur 4 cœurs (estimation tirée des
  journaux). Les zones 4 à 7 ne peuvent pas finir dans le conteneur cloud en une nuit : il faut le PC
  (16 fils) ou plusieurs nuits.
- World / WorldCoasts : **non produits**. Le sous-ensemble planète préparé le 18/12 (`Cw`) est inutilisable :
  le filtrage en 3 passes a gardé 457 M de nœuds et **0 chemin, 0 relation** (journal `pass3`). La première
  tentative s'est arrêtée faute de mémoire (13,9 Go). Refaire ce sous-ensemble demande la planète (~80 Go de
  disque, absents du conteneur) : c'est une tâche pour le PC. En attendant, l'app garde World et WorldCoasts
  d'Organic Maps livrés avec l'APK.
- Recherche : 200 adresses tirées de la Base Adresse Nationale : 56 % en tête sur nos cartes comme sur celles
  d'Organic Maps ; voir `MAPS_OPEN_DATA_FR.md`.

## 12. Relief IGN et prévisions d'énergie

**Ce que nos cartes changent.** Le moteur de VoltNav calcule l'énergie d'un itinéraire avec l'altitude stockée dans la carte (section `altitudes`). Organic Maps utilise des données SRTM/ASTER de 30 à 90 m ; nos cartes utilisent l'IGN BD ALTI à 25 m en France (Copernicus GLO-30 au-delà).

| Mesure | Résultat | Statut |
|---|---|---|
| Dénivelé positif, 120 trajets de la zone 1 (zones 1 + 2 chargées) | **+17 % en médiane** (p90 +49 %) avec l'IGN | Mesuré |
| Énergie prévue, mêmes trajets | **+1,6 % en médiane** (p90 +4,6 %) : la descente récupère une partie de la montée | Mesuré |
| Boufflers → Hesdin, Abbeville, Amiens, Berck | Mêmes itinéraires qu'OM ; dénivelé +4 à +13 %, énergie +0,5 à +3 % (Hesdin : 2,14 contre 2,08 kWh ; Berck : 8,16 contre 8,10 kWh) | Mesuré (moteur, pas voiture) |
| Jeu de validation distinct (115 trajets identiques sur les deux cartes, 20/12) | Dénivelé positif **+15 %**, énergie prévue **+2,0 %** au total (médiane +1,7 %, p90 6,6 %) | Mesuré |
| Laquelle est la plus juste | L'IGN est plus fin et sans « marches » de 30 m, donc probablement plus juste, mais seul un relevé réel peut trancher | **À tester** |

**Confrontation avec l'OBD2, prête mais pas faite.** `tools/volt/maps_pipeline/energy_vs_obd.py` calcule, pour une liste de trajets réels (départ, arrivée, kWh mesurés), l'énergie prévue avec les cartes Organic Maps et avec les nôtres, puis l'erreur de chaque prévision (médiane, moyenne des écarts absolus). Il manque les données : aucun trajet n'a encore été enregistré avec l'énergie mesurée par l'OBD2 (le relevé du 17/12 est un relevé à l'arrêt, et le signe du courant n'a été établi que le 18/12). Trajets proposés, aller et retour pour annuler le vent et la pente nette : Boufflers ↔ Hesdin (15 km, +213 m prévus), Boufflers ↔ Abbeville (26 km), Boufflers ↔ Amiens (60 km), Boufflers ↔ Berck (51 km), avec l'énergie OBD2 intégrée (tension × courant) et la température extérieure. L'erreur avant / après se calcule en une commande dès que 6 à 10 trajets sont enregistrés. Les écarts prévus entre les deux cartes (0,5 à 3 %) sont plus petits que l'effet de la température ou du chauffage : il faudra comparer à conditions semblables.

## 13. Ressources et scénarios

Les besoins se mesurent en heures-cœur (zone 1 : ≈ 25 heures-cœur sur des vCPU cloud ; France ≈ 6 zones de taille comparable).

| | Conteneur du pilote | **PC de Guillaume** | **VPS IONOS** (bridé) |
|---|---|---|---|
| Matériel | 4 vCPU, 15 Go | i5-14400F 10 cœurs / 16 fils, 32 Go DDR5 | 6 vCore, 8 Go, 240 Go NVMe (Espagne) ; bridé à 4 vCore / 6 Go pour les autres applications |
| Découpage | 6 zones | 2 à 3 zones (Features ≈ 12 Go par zone de 4 Go) | 12 à 15 zones (Features doit tenir dans 6 Go) |
| Régions en parallèle | 4 | 12 (+ leaps multi-fils en fin de zone) | 4 |
| France complète | 30 à 40 h | **8 à 10 h** | 35 à 40 h |
| Disque temporaire | ≈ 30 Go | ≈ 40 Go | ≈ 30 Go (zones plus petites) |
| Bande passante | | ≈ 1 Go/mois en différentiels OSM, 5 Go/mois vers le VPS | ≈ 1 Go/mois en différentiels |

Points d'attention :

- **WSL2 ne voit par défaut que la moitié de la RAM** du PC (16 Go) : à régler dans `.wslconfig` (le fil d'infrastructure mesure justement le PC). La génération ne doit pas tourner pendant une campagne d'émulateur (le PC a déjà gelé sous la charge de l'émulateur aujourd'hui).
- **Sur le VPS**, l'étape Features d'une petite zone reste la plus gourmande ; avec 6 Go et 15 zones, elle passe, mais une hausse d'OSM la fera sortir de la limite. Les autres applications perdent ≈ 4 cœurs pendant un à deux jours par mois.

**Scénario 1, tout sur le VPS** : aucune dépendance au PC, mais 35-40 h de CPU par mois prises aux autres applications, aucune marge mémoire, et chaque échec coûte une journée.

**Scénario 2, génération sur le PC, publication sur le VPS (recommandé)** : une nuit par mois sur le PC (tâche planifiée Windows → `wsl docker compose … run`), validation sur le PC, puis `rsync` avec une clé SSH dédiée limitée au dossier de publication. Le VPS ne fait que servir des fichiers statiques derrière Caddy (≈ 5 Go par version, deux versions gardées = 10 Go sur 240). Si le PC est éteint, la version précédente reste servie.

Procédure d'installation reproductible : `tools/volt/maps_pipeline/README.md` (construction de l'image, dossiers, configuration, minuterie mensuelle, clé de publication, service Caddy). **Non exécutée** : elle attend la validation de Guillaume.


## 14. Ce qui reste

Dans l'ordre proposé. Rien de ce qui touche le PC, le VPS ou les utilisateurs ne se fait sans l'accord de Guillaume.

1. **Installer la chaîne sur le PC** (procédure `docs/volt/MAPS_PIPELINE_INSTALL.md`) et y générer `World`, `WorldCoasts` (trait de côte planète) et les zones 3 à 7. La machine cloud de ce chantier s'arrête dès que la session est inactive : une génération de 20 heures ne peut pas y tourner sans surveillance. Sur le PC : ≈ 8 à 10 h pour toute la France (estimation), sans session Claude.
2. **Essai Android isolé** (`maps-pilot/ESSAI_ANDROID_CARTES.md`) avec les zones 1 et 2 : téléchargement, navigation hors ligne, recherche, changement de région, mise à jour sans nouvel APK. Après la campagne Alpha 4.5 et la PR 72, via le coordinateur.
3. **Confrontation OBD2** : 6 à 10 trajets réels aller-retour autour de Boufflers, puis `energy_vs_obd.py`.
4. **Installation VPS** (utilisateur dédié, clé d'envoi limitée, Caddy) puis première publication : sur validation.
5. **Différentiels** : index statique côté app (petite modification) et publication des `.mwmdiff` par la chaîne, à partir de la deuxième version.
6. **Bascule** : APK avec `-Pvolt.mapsBaseUrl`, notre `countries.json`, `World`/`WorldCoasts`, `packed_polygons.bin` embarqués ; relief Organic Maps désactivé ou remplacé ; mentions OSM / IGN / Copernicus dans « À propos » ; `private.h` nettoyé (Kayak, adresse de test du réseau).
7. **Écart `cross_mwm`** (§4) : nos leaps restent ≈ 4 fois plus gros que ceux d'OM, sans effet mesuré sur les itinéraires ; à comprendre pour la taille des téléchargements.

## Annexe B. Identité cartographique (détail)

Ce que la génération autonome permet, et ce que chaque changement coûte. Rien n'est développé.

### B.1 Trois couches indépendantes

| Couche | Fichiers | Modifiable sans régénérer les cartes ? | Remarque |
|---|---|---|---|
| Couleurs, icônes, épaisseurs, polices | `data/styles/*/*.mapcss` → `drules_*.bin` (`tools/unix/generate_drules.sh`) | **Oui** | Déjà fait pour nos styles. Aucune incidence sur les `.mwm`, qu'ils viennent d'Organic Maps ou de nous. |
| Niveaux de zoom d'apparition | mêmes fichiers MapCSS (`z14-`) | **Non, régénération** | Le générateur lit la visibilité (union des styles) pour décider quels objets et quelles géométries simplifiées entrent dans chaque échelle du `.mwm`. Avancer l'apparition d'un objet sans régénérer le fait manquer aux zooms où il n'a pas été écrit. |
| Types d'objets (classificateur) | `data/mapcss-mapping.csv` → `classificator.txt`, `types.txt` | **Non, régénération + même classificateur dans l'app** | Le `.mwm` stocke l'indice de type. Ajouter des types **à la fin** garde la lecture des anciennes cartes ; le vrai risque est la **collision d'indices** quand Organic Maps ajoute ses propres types en amont : à chaque fusion amont, il faudra renuméroter les nôtres et régénérer. Recommandation : n'ajouter des types que lorsque nous générons toutes les cartes, et les garder groupés en fin de fichier. |

### B.2 Ce qu'on peut obtenir

- **Un style « VoltNav »** (carte, nuit, Android Auto) : faisable dès aujourd'hui, même avec les cartes Organic Maps ; c'est le travail des directions A1-A3 du fil Alpha 4.5. La génération autonome ajoute seulement la maîtrise des zooms d'apparition (ex. bornes visibles plus tôt, routes secondaires mises en avant pour le mode Économique).
- **Des POI propres aux VE.** Aujourd'hui le `.mwm` contient `amenity-charging_station-motorcar` sans puissance ni prises : la liste des métadonnées (`libs/indexer/feature_meta.hpp`, 51 champs) n'a rien pour les prises, la puissance ou le paiement ; seuls opérateur, réseau et capacité existent. Deux voies :
  1. **Garder les bornes hors du `.mwm`** (pack IRVE/QualiCharge actuel, mis à jour indépendamment des cartes, quotidiennement si besoin). Recommandé : la disponibilité et les tarifs changent bien plus vite qu'une carte.
  2. Ajouter des métadonnées (`FMD_CHARGE_SOCKETS`, puissance) en fin d'énumération : lisible seulement par notre app, utile pour la recherche hors ligne (« borne 150 kW »), mais figé à la date de la carte.
- **Données véhicule dans le `.mwm`** : section `vehicle_restrictions` (gabarit, poids) déjà convenue avec le fil Routing, même schéma que `VEHICLE_RESTRICTIONS.md` ; seule la génération autonome permet de l'écrire.
- **Altitude de meilleure qualité** pour l'énergie : IGN BD ALTI en France (§3.5 de l'étude, §12 du pilote), Copernicus ailleurs.
- **Recherche** : nos packs Places (Overture + SIRENE) restent séparés ; la génération permet en plus de corriger l'index d'adresses (§3.2 du pilote).

### B.3 Dépendances Organic Maps hors cartes, repérées pendant le pilote

Dans `private.h` (compilé dans l'APK) : `METASERVER_URL` et les serveurs de téléchargement/relief d'Organic Maps, `DEFAULT_CONNECTION_CHECK_IP` (adresse de `cdn.organicmaps.app`), l'identifiant OAuth OpenStreetMap d'Organic Maps (éditeur OSM intégré) et `KAYAK_AFFILIATE_ID` (lien de réservation d'hôtels qui rémunère Organic Maps). Les deux derniers ne relèvent pas de la licence des données mais doivent être remplacés ou retirés avant une diffusion publique sous la marque VoltNav.
