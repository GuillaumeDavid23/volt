# Étude de faisabilité : planificateur d'itinéraires VoltNav dans le navigateur

Date : 28/12/2026. Étude seule : rien n'est codé, déployé ni mesuré pour ce document. Aucune connexion au VPS.

Notation : **[V]** = vérifié dans le dépôt (chemin:ligne cité, chemins relatifs à la racine du dépôt).
**[H]** = hypothèse ou connaissance générale, à confirmer. « Non mesuré » = aucun chiffre dans le dépôt.

## 1. Résumé

- Le site V5 sort avec les scénarios précalculés (solution A). Aucune autre solution n'est prête, et aucune
  ne doit le retarder.
- Seule la solution B (le vrai routeur C++ et `libs/ev` sur un serveur) donne à la fois des trajets libres et
  les mêmes résultats que l'application. Deux mesures manquent pour la décider : la mémoire du routeur avec la
  France chargée, et le temps d'un plan complet (plusieurs appels au routeur par demande).
- Le VPS actuel a 7,7 Gio de mémoire, 5,2 disponibles, pas de swap, et 17 conteneurs d'autres sites
  [V] `docs/volt/DATA_HOSTING.md:12-15` (relevé du 20/12). Un service de calcul y est le seul scénario de cette
  étude capable de gêner les autres applications.
- C (routeur en WebAssembly) est écartée. D (routeur tiers) donne un tracé différent de celui de l'app.
- « Envoyer vers l'application » fonctionne aujourd'hui pour **un lieu**. Pour un trajet, l'app accepte
  `om://route` avec deux points exactement. Les étapes, le véhicule et le niveau de batterie demandent un
  nouveau format de lien côté Android.

## 2. Ce que le dépôt établit

### 2.1 Chaîne de calcul d'un trajet

| Fait | Source |
|---|---|
| Le site ne calcule rien : itinéraires du routeur C++, énergie, recharges et coûts de `android/libs/ev`, dans l'ordre de `VoltTripPrep` | [V] `website/docs/DEMO_PIPELINE.md:7-10` |
| Un plan = itinéraire sans arrêt, choix des bornes, **nouvel itinéraire par les bornes**, contrôle, et jusqu'à 2 replanifications | [V] `DEMO_PIPELINE.md:109-119` |
| Le routeur fournit par point `[lat, lon, distM, timeS, altM]`, plus distance, durée, longueur à péage | [V] `DEMO_PIPELINE.md:79-81` |
| Le pilote ne reproduit pas : alternatives du routeur, disponibilité temps réel, bornes épinglées, **montant des péages** (`VoltTolls` est dans `app/`, il lit les gares de péage sur la carte) | [V] `DEMO_PIPELINE.md:257-261`, `android/app/src/main/java/fr/hexoria/volt/app/VoltTolls.kt` |
| Coût total publié : `null`, faute de péages | [V] `DEMO_PIPELINE.md:270-271` |
| Météo de l'app : MET Norway (`api.met.no`), position à 2 décimales | [V] `android/libs/ev/src/main/java/fr/hexoria/volt/ev/energy/Weather.kt:59,105` |
| L'itinéraire dépend des cartes chargées (Royan : 653 km avec l'Île-de-France, 702 km sans) | [V] `DEMO_PIPELINE.md:98-100` |

### 2.2 Chiffres disponibles

| Grandeur | Valeur | Conditions | Source |
|---|---|---|---|
| Cartes France | 92 fichiers `France_*`, 4 610 Mo au total, de 13 à 104 Mo pièce | version 261110 | [V] somme des tailles de `data/countries.json` ; « ≈ 4,6 Go » dans `docs/volt/reviews/GLOBAL_REVIEW_MAPS_INFRA.md:15` |
| Cartes du jeu public | 39 fichiers, ≈ 2,1 Go | Amiens vers 7 destinations | [V] `DEMO_PIPELINE.md:89-95` |
| Mémoire maximale du routeur | 223 à 256 Mo selon le profil | **4 cartes** (Somme, Pas-de-Calais, Nord, Lille), trajets ≤ 150 km | [V] `docs/volt/ROUTING_ENGINE_REVIEW.md:137,155-159` ; 242 Mo dans `tools/volt/routing_bench/results-2026-12-16-alpha2/volt-fast.jsonl` (`max_rss_kb`) |
| Temps d'un calcul d'itinéraire | 0,19 s (5,5 km) à 8,1 s (149 km sans péage), médiane 0,44 s sur 38 calculs | conteneur 4 cœurs, Release, 4 cartes | [V] même fichier `.jsonl`, champ `build_s` |
| Variabilité des temps | ±15 % entre deux séries sur la même machine | machine partagée | [V] `ROUTING_ENGINE_REVIEW.md:417` |
| Jeu public complet | 194 itinéraires, ≈ 65 min sur 4 cœurs, soit ≈ 20 s en moyenne (division, pas une mesure par trajet) ; l'essentiel du temps dans les longs trajets sans autoroute | 39 cartes | [V] `DEMO_PIPELINE.md:122-123,186-187` |
| Compilation du binaire | ≈ 10 min sur 4 cœurs, Qt 6 Core/Network requis | | [V] `DEMO_PIPELINE.md:23,164-168` |
| Poids des données publiées | `demo.json` 430 Ko pour 420 combinaisons (budget 450 Ko), fonds de carte 97 à 147 Ko | | [V] `DEMO_PIPELINE.md:131,150` |
| Données `libs/ev` | bornes IRVE 1,3 Mo, tarifs de recharge 36 Ko, catalogue véhicules 1,1 Mo, tarifs de péage 0,5 Mo | fichiers de l'APK | [V] `android/app/src/main/assets/volt/` |
| Taille de `libs/ev` | 317 fichiers Kotlin, ≈ 40 700 lignes | `src/main` | [V] comptage local |
| Tas JVM du pilote | plafond Gradle `-Xmx3g` (plafond, pas une consommation) | | [V] `website/tools/demo-pipeline/gradle.properties:1` |

Non mesuré, et nécessaire à la décision :

| Inconnue | Comment la mesurer |
|---|---|
| Mémoire du routeur avec les 92 cartes France, en processus long | `volt_routing_bench` sur le PC avec les 92 cartes : lire `max_rss_kb` après 50 trajets répartis sur la France. Puis le même essai sous `systemd-run -p MemoryMax=…` pour voir le comportement au plafond |
| Temps par itinéraire selon la distance, à froid et à chaud | les fichiers `WORK/run-public/routes/*.json` du pipeline gardent la durée de calcul (`DEMO_PIPELINE.md:16,123`) : en tirer médiane et 95e centile par tranche de distance |
| Nombre d'appels au routeur par demande, et temps du plan complet | journal de chaque préparation dans `WORK/run-<jeu>/results.json` (`DEMO_PIPELINE.md:123-124`) |
| Mémoire et temps de `libs/ev` en JVM pour un plan | `/usr/bin/time -v` sur le pilote limité à un trajet, avec `-Xmx` décroissant |
| `libs/ev` en JavaScript : fichiers qui compilent, taille du paquet, écarts numériques | ajouter une cible `js(IR)` à `android/libs/ev-kmp-poc`, rejouer `tools/volt/compare_model_traces.py` |
| Processeurs du VPS face à la machine de mesure | un seul trajet de référence chronométré sur le VPS, hors heures d'usage, **avec l'accord de Guillaume** |
| Quota de trafic IONOS | contrat (`DATA_HOSTING.md:17`) |

### 2.3 Services VoltNav sur le VPS

| Service | État d'après le dépôt | Source |
|---|---|---|
| Site statique `voltnav-site` | nginx, lecture seule, 64 Mo, 0,5 CPU, 64 pids, derrière le Caddy commun | [V] `website/deploy/compose.yaml:9-16` |
| Télémétrie, mises à jour | en service (`/telemetrie/*`, `/updates/*`) | [V] `DATA_HOSTING.md:16` |
| Testeurs | conteneur limité à 256 Mo et 128 pids | [V] `tools/volt/testers/deploy/compose.yaml:27-28` |
| Cartes et packs | accord du 20/12 pour un conteneur `voltnav-data` ; serveur public « prepared, not in service » | [V] `DATA_HOSTING.md:3,60` ; `tools/volt/maps_server/README.md:1-5` |
| Recherche en ligne | **prototype local, rien n'est déployé** ; adresses seulement (packs BAN ou IGN) ; 23 à 37 ms par requête | [V] `docs/volt/ONLINE_SEARCH.md:3,29-30,37` |
| Relais trafic | conception seule, rien de déployé | [V] `docs/volt/reviews/pr11-relais-vps.md:3` |
| Caddy | conteneur commun `mana-metric-caddy-1`, partagé avec Brindille, Hexoria, Alpyra, Mana-Metric et d'autres ; on le recharge, on ne le recrée pas | [V] `DATA_HOSTING.md:15-16,19-21` |

Écart avec la demande : le dépôt ne montre **aucun relais de recherche en service**. L'adresse
`https://volt.hexoria.fr/recherche/v1/search` n'apparaît que dans un test
(`android/libs/ev/src/test/java/fr/hexoria/volt/ev/search/OnlineSearchTest.kt:33`). L'état réel du VPS n'a pas été
contrôlé.

### 2.4 Kotlin Multiplatform

- [V] `libs/ev` compile en natif (iOS, Linux) sans copie : `android/libs/ev-kmp-poc/build.gradle.kts:18-22`.
  1 049 tests réussis en natif Linux, 966 nombres identiques au bit près entre JVM et natif :
  `docs/volt/IOS.md:14,17`.
- [V] 42 fichiers restent réservés à la JVM (`android/libs/ev-kmp-poc/jvm-only.txt`).
- [V] Aucune cible `js` ni `wasmJs` dans ce module. Aucune cible Emscripten dans les `CMakeLists.txt` du dépôt
  (recherche de `EMSCRIPTEN`, aucun résultat).
- [H] Les équivalents écrits pour le natif (horloge, `Math`, `String.format`) existent aussi côté JS, donc le
  cœur énergie et planificateur devrait compiler en JS. L'identité bit à bit n'est pas acquise : `Double` est le
  même type, mais `Long` et les fonctions mathématiques suivent d'autres chemins. À mesurer (§2.2).

## 3. Les solutions

Effort : **S** = quelques jours, un seul composant. **M** = une à trois semaines, deux composants et leurs
tests. **L** = plus d'un mois, ou une chaîne de compilation nouvelle à maintenir. [H] pour les trois.

### A. Scénarios précalculés étendus

Le pipeline actuel avec plus de départs, de destinations et de véhicules. Variante **A2** : les itinéraires
restent précalculés, et `libs/ev` compilé en JS recalcule l'énergie dans le navigateur pour un niveau de
batterie, une température ou un véhicule libres.

| Critère | Évaluation |
|---|---|
| Fidélité | Celle du moteur, au commit cité, avec les limites de `DEMO_PIPELINE.md:253-277` [V]. A2 : l'énergie est fidèle si l'essai JS le confirme ; le plan de recharge ne l'est plus tout à fait, car l'étape « itinéraire par les bornes » et son contrôle (`DEMO_PIPELINE.md:114-117`) demandent le routeur [V] |
| CPU, mémoire | Nuls sur le VPS. Calcul sur le PC : ≈ 65 min pour 7 trajets depuis un départ [V]. 10 départs, 10 véhicules au lieu de 3 : de l'ordre de 30 fois plus de combinaisons [H] ; le cache des itinéraires réduit le routage, pas le nombre de plans |
| Temps de réponse | Instantané (fichier statique) |
| Maintenance | Relancer `run.sh` à chaque version du moteur ou des données. Au-delà de 450 Ko, découper `demo.json` par trajet et le charger à la demande |
| Confidentialité | Le serveur ne voit que `GET` de fichiers statiques |
| Charge VPS, risque pour les autres sites | Aucun |
| Effort | **S** pour étendre. **M** pour A2 (cible JS, essai d'identité, interface) |
| Limite | Pas de départ ni de destination libres. Ce n'est pas un planificateur |

### B. Service de calcul sur le VPS avec le moteur réel

Un conteneur dédié : le routeur C++ en processus long avec les cartes France en lecture seule, et `libs/ev` en
JVM qui rejoue `VoltTripPrep` comme `DemoPipeline.kt`. Caddy lui envoie un seul chemin, par exemple
`/planifier/v1/*`, comme pour la télémétrie (`website/deploy/volt.hexoria.fr.caddy.proposal:20-31`).

| Critère | Évaluation |
|---|---|
| Fidélité | La meilleure : mêmes binaires que le pipeline. Restent les écarts de `DEMO_PIPELINE.md:257-261` (alternatives, péages) et l'effet des cartes chargées, ici favorable : la France entière [V] |
| CPU | Un itinéraire : 0,2 à 8 s pour ≤ 150 km sur 4 cartes ; un plan complet en demande plusieurs [V]. Amiens-Annecy sans autoroute : non mesuré par trajet, mais c'est là que passent les 65 min du jeu public [V]. Un cœur occupé à 100 % par calcul [H] |
| Mémoire | Non mesurée. Plancher connu : ≈ 240 Mo avec 4 cartes [V]. [H] Les `.mwm` sont lus par projection en mémoire : la mémoire résidente suit les régions traversées, pas les 4,6 Go, mais elle compte dans le plafond du conteneur. S'ajoute le tas JVM, non mesuré |
| Disque | 4,6 Go par version de cartes ; 148 Go libres le 20/12 [V] `DATA_HOSTING.md:14` |
| Temps de réponse | [H] Quelques secondes pour un trajet régional, de l'ordre de la minute ou plus pour une traversée de la France avec arrêts. Il faut une réponse asynchrone (ticket, puis interrogation) et un affichage de progression |
| Maintenance | Reconstruire l'image à chaque version du moteur, mettre à jour les cartes, surveiller. `bench.patch` vit hors de `main` (`DEMO_PIPELINE.md:75`) : il faut en faire une cible maintenue. Compiler ailleurs que sur le VPS |
| Confidentialité | Le serveur voit départ, arrivée, étapes, véhicule, niveau de batterie. Rien de cela n'existe aujourd'hui sur le site (`nginx.conf:43-44` : GET et HEAD seulement) [V]. Politique de confidentialité à modifier avant ouverture, comme pour la recherche en ligne (`ONLINE_SEARCH.md:5-7`) |
| Charge VPS | La seule solution qui consomme CPU et mémoire à la demande d'inconnus |
| Risque pour les autres sites | **Élevé sans plafonds stricts** : 5,2 Gio disponibles, pas de swap [V]. Un dépassement mémoire non borné fait tuer un conteneur par le noyau, pas forcément le nôtre. Avec les garde-fous du §4 : faible sur la mémoire, modéré sur le CPU (2 cœurs sur 6 au plus) |
| Licence | Les cartes Organic Maps sont téléchargées « pour usage de calcul uniquement, non redistribuées » (`DEMO_PIPELINE.md:85-87`) et leur licence binaire a des conditions (`GLOBAL_REVIEW_MAPS_INFRA.md:7`) [V]. Un service public bâti dessus est à faire valider, ou à faire tourner sur les cartes VoltNav quand elles seront publiées |
| Effort | **L** : service routeur (file, délais, annulation), service JVM, API, conteneur durci, interface asynchrone, géocodage (§3.5), tests de charge, exploitation |

### C. WebAssembly dans le navigateur

Le routeur C++ compilé avec Emscripten, `libs/ev` en Kotlin/Wasm ou Kotlin/JS, cartes `.mwm` téléchargées par
le navigateur.

| Critère | Évaluation |
|---|---|
| Fidélité | Théoriquement identique à l'app si le portage est exact ; non démontré |
| Données à télécharger | Amiens-Annecy : 39 cartes, ≈ 2,1 Go [V]. Un trajet régional : 40 à 100 Mo par carte traversée [V] `data/countries.json` |
| CPU, mémoire | Sur l'appareil du visiteur. ≥ 240 Mo de mémoire pour le routeur seul [V], sans compter les cartes gardées en mémoire faute de projection de fichier dans le navigateur [H]. Plafond de 4 Go d'un module wasm32 [H] |
| Temps de réponse | Dominé par le téléchargement des cartes. Calcul plus lent qu'en natif, facteur non mesuré |
| Maintenance | Chaîne Emscripten à créer : aucune dans le dépôt [V]. Le routeur dépend de la couche `platform` et de Qt dans le banc (`DEMO_PIPELINE.md:23,164`) [V] ; fils d'exécution, fichiers et réseau sont à adapter [H] |
| Confidentialité | La meilleure : le serveur ne voit que la liste des cartes téléchargées, donc les régions traversées |
| Charge VPS | Bande passante : jusqu'à 2 Go par visiteur curieux. Quota IONOS inconnu [V] `DATA_HOSTING.md:17` |
| Risque pour les autres sites | Saturation du lien réseau ; les limites par adresse de `tools/volt/maps_server/nginx.conf:32-35,51-52` s'appliqueraient [V] |
| Licence | Redistribuer les `.mwm` au public : attend la validation des cartes VoltNav (`maps_server/README.md:4-5`) [V] |
| Effort | **L**, avec un risque d'échec technique |

Verdict : écartée pour le routeur. La partie « `libs/ev` en JS » garde un intérêt, c'est la variante A2.

### D. Hybride : routage tiers, énergie par `libs/ev` en JS

Géocodage et routage par un service auto-hébergé (Valhalla ou OSRM) ou existant, puis énergie, recharges et
coûts dans le navigateur.

| Critère | Évaluation |
|---|---|
| Fidélité | **Le tracé n'est plus celui de l'app, et rien ne garantit qu'il s'en approche.** Autre graphe, autres vitesses, autres pénalités. Durée, distance, part d'autoroute et longueur à péage diffèrent, donc l'énergie et les arrêts aussi. Le site afficherait un trajet que le téléphone ne proposera pas. Contraire à l'esprit de `CLAUDE.md` (« ne jamais présenter du simulé comme mesuré ») si ce n'est pas écrit à côté de chaque résultat |
| Altitude | `libs/ev` attend l'altitude par point (`DEMO_PIPELINE.md:79-80`) [V]. OSRM n'en fournit pas ; Valhalla a un service d'altitude qui demande ses propres tuiles de relief [H] |
| CPU, mémoire | Non mesurés. Un moteur de plus à dimensionner sur le même VPS ; les projets annoncent plusieurs Go pour la France, à vérifier avant d'y croire [H] |
| Temps de réponse | [H] Routage en moins d'une seconde (graphes précalculés), énergie instantanée dans le navigateur |
| Maintenance | Un second moteur, ses mises à jour de données OSM, ses profils. Deux sources de vérité pour « l'itinéraire VoltNav » |
| Confidentialité | Auto-hébergé : identique à B. Service tiers : départ et arrivée partent chez un tiers, à exclure |
| Charge VPS, risque | Proches de B, avec une mémoire permanente plus élevée [H] |
| Effort | **M à L** : installation et exploitation du moteur, `libs/ev` en JS, adaptation du format de route, mentions d'écart |

Le prototype de recherche (`tools/volt/search_server`) ne fait que du géocodage d'adresses [V] : il sert le
champ « départ / destination » dans B comme dans D, il ne route pas.

### 3.5 Besoins communs à B, C et D

| Besoin | État |
|---|---|
| Saisie libre d'une adresse | `search_server` : `POST /v1/search`, rien d'écrit dans les journaux, limites de taille, `prlimit` 512 Mo [V] `tools/volt/search_server/server.py:4-10,26-28`, `run.sh:7-9`. Non déployé. Le serveur voit le texte saisi |
| Fond de carte | Les fonds actuels sont trois fichiers légers limités aux trajets du jeu (`DEMO_PIPELINE.md:145-150`) [V]. Un trajet libre demande un fond France entier ou des tuiles : à concevoir, non chiffré |
| Météo | Température choisie par le visiteur, comme les deux saisons actuelles (`DEMO_PIPELINE.md:56-60`). Appeler `api.met.no` depuis le site enverrait des positions à un tiers |
| Péages en euros | Absents partout tant que la logique de `VoltTolls` reste dans `app/` (§2.1). La longueur à péage est disponible |
| CSP | `connect-src 'self'` (`website/deploy/nginx.conf:41`) [V] : tout service doit vivre sous `volt.hexoria.fr` |

### 3.6 Comparatif

| | A | A2 | B | C | D |
|---|---|---|---|---|---|
| Trajets libres | non | non | oui | oui | oui |
| Tracé identique à l'app | oui | oui | oui | à prouver | **non** |
| Plan de recharge identique | oui | approché | oui | à prouver | non |
| Le serveur voit départ et arrivée | non | non | **oui** | non | **oui** |
| CPU et mémoire sur le VPS | 0 | 0 | élevés, bornables | 0 | élevés |
| Risque pour les autres sites | nul | nul | à maîtriser | réseau | à maîtriser |
| Maintenance | faible | moyenne | forte | très forte | forte |
| Effort | S | M | L | L | M à L |
| Bloque la V5 | non | non | non | non | non |

## 4. Garde-fous d'un service public de calcul (B ou D)

Tous obligatoires avant ouverture. Les valeurs sont des **propositions de départ**, à caler sur les mesures
du §2.2.

| Garde-fou | Mise en œuvre | Valeur proposée |
|---|---|---|
| Débit par adresse IP | Caddy ou nginx du conteneur, réponse 429 avec `Retry-After`, comme `maps_server/nginx.conf:32-35` | 6 calculs par heure, 2 par minute |
| Calculs simultanés | sémaphore dans le service ; le routeur est mono-fil par calcul [H] | 2, soit 2 cœurs sur 6 au plus |
| File d'attente bornée | file en mémoire ; pleine = 503 immédiat avec `Retry-After` | 8 demandes |
| Délai maximal | horloge par demande, annulation du calcul du routeur (mécanisme à vérifier dans `libs/routing`) | 30 s par itinéraire, 90 s par plan |
| Distance maximale | refus avant calcul, sur la distance à vol d'oiseau | 400 km à l'ouverture, France métropolitaine seulement |
| Étapes | nombre maximal de points | 3 étapes |
| Limites du conteneur | `mem_limit`, `memswap_limit` égal, `cpus`, `pids_limit`, `read_only`, `cap_drop: [ALL]`, `no-new-privileges`, comme `website/deploy/compose.yaml:9-16` | mémoire : pic mesuré + 30 %, et jamais plus de 2 Gio ; `cpus: 2` ; `pids_limit: 128` |
| Priorité | `cpu_shares` bas et `oom_score_adj` élevé : en cas de tension, c'est ce conteneur que le noyau sacrifie | |
| Cache des résultats | en mémoire seulement, clé = empreinte des entrées arrondies, durée courte, taille bornée ; vidé au redémarrage | 15 min, 200 entrées |
| Journaux | aucune coordonnée, aucun texte saisi, aucune adresse IP : méthode, chemin, statut, durée, comme `search_server/server.py:8,94-95` [V]. Corps en `POST`, jamais dans l'URL. Journal d'accès de Caddy pour ce chemin : à vérifier sur le VPS | test automatique qui échoue si une coordonnée apparaît dans la sortie |
| Coupe-circuit | après N délais dépassés ou M redémarrages en 10 min, le service répond 503 pendant une durée fixe ; le site retombe sur les scénarios précalculés avec un message clair | N = 5, M = 3, pause 15 min |
| Arrêt manuel | un fichier drapeau ou `docker stop` ; le site reste complet sans le service | |
| Entrées | schéma strict, bornes sur chaque nombre, 2 Ko au plus (`request_body` de Caddy, comme `caddy.proposal:21-23`) | |
| Robots | jeton à usage unique délivré par la page, ou preuve de travail légère ; pas de service tiers de captcha | à décider selon l'abus constaté |
| Surveillance | compteurs agrégés (demandes, refus, durées, mémoire), sans donnée de trajet | |

Le Caddy commun reste intouché en dehors d'un `handle_path` de plus et d'un rechargement
(`DATA_HOSTING.md:19-21`) [V].

## 5. Envoyer le trajet vers l'application

### 5.1 Ce qui existe

| Lien | Ce qu'il porte | Source |
|---|---|---|
| `https://volt.hexoria.fr/l/#lat,lon[,zoom[,nom]]` | **un lieu**. Le fragment ne part jamais au serveur. Lien d'application vérifié (`autoVerify`) | [V] `website/src/lib/place-link.ts:1-3` ; `libs/ge0/geo_url_parser.cpp:383` ; `android/app/src/main/AndroidManifest.xml:155-163` ; tests `libs/ge0/ge0_tests/geo_url_tests.cpp:304-342` |
| `geo:lat,lon?q=…` et `intent:…;package=fr.hexoria.volt` | un lieu, repli construit par la page `/l/` | [V] `place-link.ts:74-84` |
| `om://route?sll=lat,lon&saddr=nom&dll=lat,lon&daddr=nom&type=vehicle` | **deux points exactement**, paramètres dans cet ordre | [V] `libs/map/mwm_url.cpp:50-53,142-156` ; schéma `om` déclaré `BROWSABLE` : `AndroidManifest.xml:113-123` ; traitement : `android/app/src/main/java/app/organicmaps/intent/Factory.java:95-103` |
| `https://volt.hexoria.fr/l/#r=lat,lon;lat,lon` | trajet : **prévu, pas codé** | [V] `docs/volt/reviews/APP_LINKS_VOLTNAV.md:12` (« trajet, plus tard ») |

Conséquences :

- La V5 peut livrer sans toucher à Android un bouton « Ouvrir la destination dans VoltNav » avec le lien `/l/`
  de la destination. L'app recalcule alors l'itinéraire depuis la position du téléphone, avec son véhicule et
  son niveau de batterie réels. C'est le comportement le plus honnête : le téléphone fait foi.
- `om://route` transmet départ et arrivée, sans étape, sans véhicule, sans niveau de batterie, sans préférence
  de péage. Non vérifié : que ce lien ouvre l'écran de préparation VoltNav plutôt que l'écran d'origine, et son
  comportement depuis Chrome. À essayer sur téléphone avant de l'afficher sur le site.
- Les arrêts de recharge ne se transmettent pas, et ne doivent pas l'être : l'app les recalcule avec la
  batterie du moment.

### 5.2 Ce qu'il faudrait ajouter côté Android (description seulement)

1. Format dans le fragment, sans stockage serveur, dans la suite de `APP_LINKS_VOLTNAV.md` :
   `https://volt.hexoria.fr/l/#r=<lat,lon>;<lat,lon>[;…]&v=<id véhicule du catalogue>&soc=<0-100>&p=<préférences>`.
   Points à 5 décimales, 5 points au plus, noms facultatifs.
2. Lecture en C++ dans `libs/ge0` à côté de `ParseVoltNavLink`, avec tests dans `geo_url_tests.cpp`. La règle
   de portabilité iOS l'impose (`CLAUDE.md`) : pas de lecture en JNI ni dans `app/`.
3. Passage des points intermédiaires au contrôleur d'itinéraire. `Factory.java:98-103` ne lit aujourd'hui que
   `mPoints[0]` et `mPoints[1]` [V].
4. Véhicule et niveau de batterie reçus comme **propositions** : écran de confirmation, jamais d'écrasement
   silencieux du garage ni de la valeur lue par OBD2. Aucun démarrage automatique de la navigation.
5. Même lecture dans la page `/l/` du site (`place-link.ts`) pour le repli quand l'app n'est pas installée.
6. Essai sur téléphone et sur Android Auto avant toute mention sur le site.

Effort [H] : **M** (C++, JNI mince, Kotlin, page `/l/`, tests, essai réel).

### 5.3 QR code

- [V] `tools/volt/testers/admin/qr.js` génère un QR code dans le navigateur, sans code tiers ni service
  extérieur. Il est figé en version 4, niveau M, **62 octets au plus** (`qr.js:1-5`).
- Un lien de lieu sans nom tient dans 62 octets. Un lien de trajet à deux points en 5 décimales fait 62 octets
  tout juste, sans nom ni option ; avec une étape ou un véhicule, il dépasse.
- À faire : étendre ce module à des versions plus grandes (tables de la norme ISO/IEC 18004 : positions des
  motifs d'alignement, blocs de correction, information de version à partir de la version 7) et choisir le
  masque. [H] La version 10 niveau M porte ≈ 210 octets, à vérifier dans la norme. Effort **S**, avec un test
  de relecture par un décodeur dans la suite du site.
- Le QR code d'un lien `/l/` ne révèle rien au serveur : le fragment reste sur l'appareil.

## 6. Recommandation par étapes

| Étape | Contenu | Dépend de | Effort | Touche le VPS |
|---|---|---|---|---|
| 0. V5 | Scénarios précalculés actuels. Bouton « Ouvrir dans VoltNav » et QR code sur la destination, avec le lien `/l/` existant | rien | S | non |
| 1. Après la V5 | A étendu : quelques départs (grandes villes), tout le catalogue utile, `demo.json` découpé par trajet | temps de calcul PC | S | non |
| 2. Mesures | Les sept lignes « non mesuré » du §2.2, sur le PC. Une seule mesure sur le VPS, avec accord | rien | S | lecture seule |
| 3. Lien de trajet | Format `#r=` côté Android (§5.2), QR étendu (§5.3). Utile aussi au partage d'un trajet entre téléphones | décision de Guillaume sur le format | M | non |
| 4. Selon l'essai JS | A2 : véhicule, niveau de batterie et température libres sur les trajets précalculés | mesure « `libs/ev` en JS » | M | non |
| 5. Décision B | Service de calcul, ouvert d'abord aux testeurs invités, France, 400 km | critères ci-dessous, accord de Guillaume, politique de confidentialité | L | oui |

Les étapes 1 à 5 sont indépendantes de la mise en ligne de la V5. L'étape 3 ne dépend d'aucune autre.

### 6.1 Critères de décision pour B (seuils proposés, à valider)

| Critère | Seuil | Si le seuil n'est pas tenu |
|---|---|---|
| Mémoire maximale routeur + JVM, France chargée, 2 calculs en parallèle | ≤ 2 Gio, et le VPS garde ≥ 2,5 Gio disponibles | serveur dédié à l'heure ou au mois (les prix relevés dans `GLOBAL_REVIEW_MAPS_INFRA.md:59-60` sont à revérifier), ou abandon |
| Plan complet, trajet ≤ 400 km | 95e centile ≤ 30 s | baisser la distance maximale, ou réponse différée assumée |
| Plan complet, trajet le plus long autorisé | ≤ 90 s | idem |
| Essai de charge au plafond (file pleine, 2 calculs) | aucun effet mesurable sur les temps de réponse des autres sites | serveur séparé |
| Licence des cartes pour un service public | avis favorable, ou cartes VoltNav publiées | attendre les cartes VoltNav |
| Politique de confidentialité | mise à jour publiée avant l'ouverture | pas d'ouverture |
| Journaux | test « aucune coordonnée écrite » vert, Caddy compris | pas d'ouverture |

D n'est retenue dans aucun cas tant que B reste possible : elle coûte presque autant à exploiter et perd la
fidélité, qui est l'argument du site. C n'est pas reprise.

### 6.2 Risques

| Risque | Probabilité [H] | Gravité | Parade |
|---|---|---|---|
| B épuise la mémoire du VPS et un autre site tombe | moyenne sans plafonds, faible avec | forte | §4 : `mem_limit`, `oom_score_adj`, essai de charge avant ouverture |
| Temps de calcul trop longs pour le web sur les grands trajets | forte | moyenne | distance maximale, réponse asynchrone, scénarios précalculés pour les grands trajets |
| Abus (robots, calculs en boucle) | moyenne | moyenne | débit par IP, file bornée, coupe-circuit, ouverture par invitation d'abord |
| Fuite de coordonnées dans un journal | faible | forte | test automatique, `POST`, revue de la configuration Caddy |
| Le site et le téléphone donnent deux résultats différents | certaine à petite échelle (cartes, version du moteur, batterie réelle, apprentissage) | moyenne | afficher version du moteur et hypothèses, comme aujourd'hui ; le lien vers l'app fait recalculer sur le téléphone |
| `libs/ev` en JS s'écarte de la JVM | inconnue | moyenne | comparaison de traces avant toute publication ; sinon A2 est abandonnée |
| Charge de maintenance d'un service de plus pour une seule personne | forte | moyenne | n'ouvrir B que si l'étape 1 montre une demande réelle |
| Lien `#r=` mal lu par une ancienne version de l'app | certaine | faible | la page `/l/` affiche le trajet et propose la mise à jour |

## 7. Limites de cette étude

- Aucun chiffre nouveau : tout vient du dépôt, sur des machines autres que le VPS.
- État du VPS repris du relevé du 20/12 (`DATA_HOSTING.md`), non recontrôlé.
- Les seuils du §4 et du §6.1 sont des propositions, pas des résultats.
- Les efforts S/M/L sont des estimations sans découpage détaillé.
- `om://route` et le comportement des liens depuis un navigateur mobile n'ont pas été essayés.
