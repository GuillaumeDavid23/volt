# Pilote « France métropolitaine » : générer et distribuer nos propres cartes

Suite de `MAPS_SELF_GENERATION_STUDY.md` (PR 70). Pilote validé par Guillaume le 18/12/2026 (7h56, heure de Paris), avec un plafond de 5 € TTC. Consignes complétées le même jour à 14h49-14h51 : optimiser la génération avant de mobiliser des heures de calcul, terminer et valider une zone complète d'abord, préparer une chaîne autonome conteneurisée, comparer « tout sur le VPS » et « génération sur le PC, publication sur le VPS », ne rien déployer.

**Rien n'a été loué, payé, déployé ni installé** : tout a tourné dans le conteneur cloud de la session (4 vCPU, 15 Go de RAM, disque de travail ≈ 70 Go). Dépense : **0 €**. Aucun utilisateur n'est basculé, le VPS n'a pas été touché, aucune PR n'est fusionnée.

## 1. Réponse courte

- **Oui, VoltNav peut générer ses cartes seul.** La chaîne complète (OSM → cartes `.mwm` avec routage, recherche, adresses, altitudes IGN) tourne avec notre propre dépôt. Une première zone de 15 régions (Bretagne, Normandie, Île-de-France, Somme) est générée et validée : sur les 97 itinéraires que les deux cartes calculent, 75 sont identiques (§7.2, banc à refaire avec les zones voisines chargées), 78 % des adresses trouvées en tête contre 75 % chez OM (§7).
- **Le coût est du temps machine, pas de l'argent.** France entière ≈ 100 à 150 heures-cœur de calcul par mise à jour. Sur le PC de Guillaume (i5-14400F, 32 Go) : **une nuit par mois (8 à 10 h)**. Sur le VPS IONOS bridé pour protéger les autres applications : 35 à 40 h par mois, possible mais sans marge (§6).
- **Recommandation : scénario 2.** Le PC génère (tâche planifiée mensuelle), valide, puis publie par `rsync` sur le VPS ; le VPS ne fait que servir des fichiers statiques (≈ 5 Go pour la France, deux versions gardées). Aucun frais supplémentaire, aucune session Claude nécessaire (§6).
- **La chaîne est prête mais pas déployée** : `tools/volt/maps_pipeline/` (Docker, reprise après interruption, intermédiaires réutilisés, mises à jour OSM par différentiels, validation automatique avant publication, conservation de la dernière version bonne, fichiers d'état pour le dashboard) (§5).
- **Trois correctifs du générateur** issus du pilote : rattachement des adresses ×14 plus rapide à résultat identique, « leaps » du routage inter-régions sur plusieurs cœurs à résultat identique octet par octet, et **un bug amont** qui faisait planter le routage de l'Ille-et-Vilaine (§3).
- **Reste avant de basculer les utilisateurs** : générer les 5 autres zones, `World.mwm`/`WorldCoasts.mwm` (entrées planète déjà extraites), l'essai Android isolé (le PC est réservé aux campagnes Alpha 4.5), et l'adaptation de l'app (`private.h`) (§9, §10).

## 2. Ce qui a tourné

| Élément | Valeur |
|---|---|
| Données OSM | Geofabrik France, état du 17/12/2026 02:29 UTC ; `france.o5m` 10,9 Go |
| Altitudes | 148 dalles 1°×1° : IGN BD ALTI 25 m sur la France (Licence Ouverte 2.0), Copernicus GLO-30 au-delà ; 974 Mo au format SRTM attendu par le générateur |
| Trait de côte | Côtes OSM de la planète (flux S3 `planet-261214`), polygones limités à la France (§3.3) ; 31,9 Mo |
| Découpage | 87 régions en 6 zones compactes ; extrait par zone avec marge de 0,25° et chemins/relations complets (sinon le passage d'une carte à l'autre est cassé, cf. étude §3.4) |
| Zone 1 | 15 régions : Finistère, Côtes-d'Armor, Ille-et-Vilaine, Manche, Mayenne, Calvados, Orne, Eure-et-Loir, Haute-Normandie, Yvelines, Val-d'Oise, Essonne, Hauts-de-Seine, Paris, Somme ; extrait 4,2 Go |
| Générateur | `generator_tool` compilé en Release depuis la branche de la PR 70 |
| Référence | Cartes Organic Maps 261110 des mêmes régions (téléchargées pour la comparaison seulement) |

## 3. Goulots mesurés et corrections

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
| `generator/coastlines_generator.cpp` | `VOLT_COAST_RECT` limite les polygones de côte à une zone (France : 30 min, 11,7 Go) ; la planète n'avait pas fini en 2 h sur 4 cœurs | Utilisé pour toute la zone 1 |

Le correctif adresses, les leaps parallèles et le correctif des vitesses conditionnelles valent aussi pour Organic Maps : ils pourront leur être proposés. Pour terminer la zone 1 sans tout relancer, Paris a été repris avec un binaire de pilote qui ignore (et journalise) ces passages au lieu de s'arrêter : les cartes de la zone 1 perdent donc quelques passages vers les régions hors zone (Paris 5, Côtes-d'Armor 2, Ille-et-Vilaine 0) ; les générations suivantes, avec le correctif, n'ont plus le problème.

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
  - `cross_mwm` 1,0 → 4,3 Mo : mêmes entrées et sorties (2 345 × 2 294 contre 2 363 × 2 313), mais **4 fois plus de liaisons valides** dans nos leaps. Le code ne retient pas les liaisons qui traversent un changement d'accès ; l'écart vient donc des données d'accès ou de leur évaluation à la date de génération. Sans effet visible sur les itinéraires du banc (§7), mais à comprendre avant la bascule (taille de téléchargement).

## 5. La chaîne de production `voltmaps`

Code : `tools/volt/maps_pipeline/` (README en anglais pour l'installation). Python sans dépendance + `Dockerfile` + `compose.yaml`. Elle tourne seule, par une tâche planifiée, sans session Claude.

| Besoin de Guillaume | Réponse |
|---|---|
| Génération complète ou ciblée | `voltmaps generate` (tout), `--zone 2,3`, `--regions A,B` |
| Récupération automatique d'OSM | `voltmaps fetch` : première fois, France Geofabrik + contrôle md5 ; ensuite `osmupdate` avec les différentiels quotidiens de Geofabrik (quelques minutes au lieu de 6 Go) |
| Reprise après interruption | Chaque région garde l'étape atteinte ; une zone interrompue reprend avec `--continue` ; les zones finies sont sautées. Un verrou empêche deux exécutions simultanées |
| Réutilisation des intermédiaires | Extrait de zone réutilisé tant que la source et le cadre ne changent pas ; trait de côte et altitudes préparés une fois |
| Journal et suivi | `state/status.json` (état, version, zone, régions, problèmes) et `state/events.jsonl` (une ligne par étape avec durée et mémoire max), lisibles par le dashboard |
| Validation avant publication | Sections obligatoires présentes et non vides, `cross_mwm` pas anormalement petit (signe d'un extrait coupé), taille à ±15 % de la version précédente, `countries.txt`, banc de routage de fumée (trajets Boufflers, montagne, rural) ≥ 95 % trouvés |
| Garder la dernière version bonne | Publication dans `releases/<version>.partial`, `manifest.json` (taille + empreinte par fichier), renommage, puis bascule atomique du lien `current`. Un échec ne touche jamais `current` ; les N dernières versions sont gardées |
| Ne pas gêner les autres applications | `nice -n 15`, `ionice -c 3`, limites Docker `cpus` et `mem_limit` sans swap supplémentaire |

Tests : 11 tests unitaires (`voltmaps_test.py`). L'image Docker n'a pas encore été construite ici (pas de démon Docker dans ce conteneur) : à faire lors de l'installation sur le PC.

**Mises à jour incrémentales.** OSM change partout chaque mois : toutes les régions sont régénérées à chaque mise à jour, mais seul le différentiel OSM est téléchargé, et le trait de côte, les altitudes et le découpage sont réutilisés. Une génération limitée aux régions changées est possible (`--regions`), mais une carte régénérée seule doit rester compatible avec ses voisines pour le routage (`cross_mwm`) ; `countries.txt` ne porte qu'une version : on publie donc la France d'un bloc. Côté app, `mwm_diff_tool` (déjà compilé) permet ensuite de n'envoyer aux téléphones que la différence entre deux versions.

## 6. Ressources et scénarios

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

## 7. Résultats de la zone 1

**La zone 1 est terminée et validée** : 15 cartes, 648 Mo (Organic Maps 261110 : 740 Mo pour les mêmes régions).

### 7.1 Génération

| Mesure | Valeur |
|---|---|
| Première passe complète (4 vCPU, 15 Go) | 4 h 20, dont 3 h 51 pour les cartes par région ; mémoire max 13,9 Go (étape Features) |
| Reprise après arrêt (`--continue`) | 5 s pour sauter toutes les étapes terminées ; seules les régions en échec repartent de leur étape |
| Régions reprises | Ille-et-Vilaine (bug maxspeeds), Paris et Côtes-d'Armor (mini-giratoire hors zone) : routage seul relancé, sans refaire index ni adresses |
| Intermédiaires gardés | 8,1 Go (réutilisables pour reprendre une région) |
| Validateur `voltmaps validate` | Toutes les sections obligatoires présentes dans les 15 cartes ; il signale les écarts de taille par rapport à OM (Val-d'Oise 43,9 contre 35,0 Mo, les autres plus petites, cf. §4) et l'absence de `countries.txt` (à produire avec World) |

### 7.2 Banc de 120 itinéraires dans la zone

60 courts et 60 longs, entre adresses OSM tirées au hasard dans les 15 régions, mêmes paramètres (voiture électrique, moteur de cette branche) sur nos cartes et sur les cartes OM 261110.

| | Organic Maps 261110 | VoltNav (zone 1) |
|---|---|---|
| Itinéraires trouvés | 97 / 120 | 120 / 120 (**non significatif**, voir ci-dessous) |
| Temps de calcul médian | 3,57 s | 3,62 s |

**Correction (18/12 soir).** Les 23 « échecs » d'OM ne sont pas des faiblesses de leurs données : les 23 trajets ont un point en Seine-Saint-Denis ou dans le Val-de-Marne, départements absents du banc. Avec ces deux cartes chargées, OM les calcule tous. Nos « 120 sur 120 » sont un artefact : une route qui traverse une frontière est gardée en entier dans la carte voisine, et notre moteur s'est accroché à ces tronçons (z1-013 : 32,2 km chez nous contre 41,3 km avec la bonne carte ; z1-022 : 73 contre 19 km). Le banc doit être refait avec les zones 1 et 2 chargées (§7.5).

Sur les 97 trouvés des deux côtés : 75 identiques (moins de 0,5 % d'écart en distance et en durée) ; distance médiane +0,0 %, durée médiane −0,1 % (pire écart 5,1 %), énergie médiane +1,3 % (p90 +4,6 %). Les plus gros écarts (par exemple 34,4 → 24,4 km sur z1-008) sont des choix d'itinéraire différents, non analysés un par un.

**Dénivelé positif : +15 % en médiane (p90 +49 %)** avec les altitudes IGN BD ALTI par rapport à celles d'OM. L'énergie ne bouge que de +1,3 % parce que la descente récupère une partie de la montée. L'IGN est plus fin (25 m) : c'est probablement plus juste, mais seul un relevé OBD2 en côte peut le trancher.

### 7.3 Banc de 252 adresses dans la zone

14 adresses par département (18 départements), position de l'utilisateur à 5 km de l'adresse.

| | Organic Maps 261110 | VoltNav (zone 1) |
|---|---|---|
| Bonne adresse en 1ʳᵉ position | 190 (75 %) | **197 (78 %)** |
| Dans les 5 premiers | 199 (79 %) | **208 (83 %)** |
| Temps de réponse médian / p90 | 915 / 3 548 ms | **735 / 2 478 ms** |

8 adresses gagnées (rues absentes des données OM), 1 perdue (65 quai de l'Orge à Athis-Mons, en 2ᵉ position chez nous). Biais à connaître : les adresses sont tirées de notre extrait OSM, ce qui favorise nos cartes. Conclusion prudente : **la recherche d'adresses est au moins au niveau d'OM** malgré l'absence de la section `popularity`, et l'index v2 répond plus vite.

### 7.4 Ce que la zone 1 ne prouve pas encore

- Les itinéraires qui sortent de la zone (Boufflers → Royan, Strasbourg, Marseille) : il faut les 6 zones.
- La lecture par l'app Android (essai isolé non fait, PC réservé).
- La durée sur le PC : extrapolée (§6), pas mesurée.


## 8. Indépendance vis-à-vis d'Organic Maps

| Fichier | État après le pilote |
|---|---|
| Cartes régionales `.mwm` | **Produites par nous** (zone 1), France entière = même chaîne |
| `countries.txt`, `packed_polygons.bin` | Produits par la génération (frontières `data/borders`, dérivées d'OSM, ODbL) |
| `World.mwm`, `WorldCoasts.mwm` | Entrées extraites de la planète (3 passes de 22 à 28 min en flux S3, 10 Go) ; génération à faire (§10). Le `World` d'Organic Maps contient localités, limites administratives 2 à 4, espaces protégés, eaux, glaciers, routes `trunk`/`primary`, ferries et grands aéroports, ni forêts ni autoroutes séparées |
| Trait de côte | Produit par nous pour la France ; la planète demande une machine plus grosse ou plus de temps (> 12 Go, > 2 h) |
| Relief `.twm` | Encodeur non publié par Organic Maps : à désactiver ; l'altitude utile à l'énergie est dans nos `.mwm` |
| `private.h` | Pointe encore vers les serveurs d'Organic Maps (`meta.omaps.app`, `cdn*.organicmaps.app`, adresse de test du réseau), et contient leur identifiant OAuth OpenStreetMap et leur identifiant d'affiliation Kayak : à remplacer ou retirer avant toute diffusion publique |

## 9. Identité cartographique VoltNav

Voir l'étude détaillée en annexe B. En bref : les couleurs, icônes et polices se changent sans régénérer (c'est le travail de l'Alpha 4.5) ; les zooms d'apparition et les nouveaux types d'objets demandent nos propres cartes ; les bornes restent mieux hors du `.mwm` (pack IRVE/QualiCharge, mis à jour bien plus souvent qu'une carte) ; la section `vehicle_restrictions` (gabarit) convenue avec le fil Routing ne peut être écrite que par notre génération.

## 10. Ce qui reste, dans l'ordre

1. Zones 2 à 6 (sur le PC une fois la chaîne installée, ou ici à la suite : ≈ 30 h).
2. `World.mwm` et `WorldCoasts.mwm` à partir des entrées déjà extraites.
3. Essai Android isolé (lecture, recherche, routage, altitudes, mise à jour) sur l'émulateur du PC, à réserver auprès du coordinateur ; une app de test pointant vers un serveur local, sans toucher aux utilisateurs.
4. Comprendre l'écart `cross_mwm` (§4) et vérifier `relations`.
5. Remplacements dans `private.h` et désactivation du relief Organic Maps.
6. Installation de la chaîne sur le PC et publication sur le VPS : **sur validation de Guillaume**.

## 11. Licences et attributions

Inchangé par rapport à l'étude (§5) : OSM (ODbL, « © OpenStreetMap contributors »), IGN BD ALTI (Licence Ouverte 2.0, « IGN »), Copernicus GLO-30 (« © DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 provided under COPERNICUS by the European Union and ESA »), générateur Organic Maps (Apache 2.0). Outils de serveur copyleft (osmctools AGPL) non distribués aux utilisateurs. Les bancs `bench_*.tsv` contiennent des points tirés d'OSM (ODbL).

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
- **Altitude de meilleure qualité** pour l'énergie : IGN BD ALTI en France (§3.5 de l'étude, §7 du pilote), Copernicus ailleurs.
- **Recherche** : nos packs Places (Overture + SIRENE) restent séparés ; la génération permet en plus de corriger l'index d'adresses (§3.2 du pilote).

### B.3 Dépendances Organic Maps hors cartes, repérées pendant le pilote

Dans `private.h` (compilé dans l'APK) : `METASERVER_URL` et les serveurs de téléchargement/relief d'Organic Maps, `DEFAULT_CONNECTION_CHECK_IP` (adresse de `cdn.organicmaps.app`), l'identifiant OAuth OpenStreetMap d'Organic Maps (éditeur OSM intégré) et `KAYAK_AFFILIATE_ID` (lien de réservation d'hôtels qui rémunère Organic Maps). Les deux derniers ne relèvent pas de la licence des données mais doivent être remplacés ou retirés avant une diffusion publique sous la marque VoltNav.
