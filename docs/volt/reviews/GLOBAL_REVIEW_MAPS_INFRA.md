# Infrastructure de cartes indépendante d'Organic Maps : étude

Étude seulement : rien n'est déployé, loué ni payé. Base : `integration/alpha-2` après #19. Demande de Guillaume (16/12/2026, 12h17) : « privilégier à terme une infrastructure indépendante d'Organic Maps ; étudier les ressources nécessaires, les licences et les coûts avant déploiement ». Cette étude ne retarde pas la livraison Android de l'Alpha 2 : l'Alpha 2 continue de télécharger les cartes Organic Maps (voir §1).

## 1. Pourquoi

- Les `.mwm`, `.twm` et `.bin` d'Organic Maps sont sous la « Organic Maps Binary Data License » (`DATA_LICENSE.txt`) : pas de rebranding sans accord écrit, mention imposée. Détail : `GLOBAL_REVIEW_MAPS.md` §2.
- Ce n'est pas seulement le téléchargement : **l'APK embarque déjà des fichiers Organic Maps** (`World.mwm` 65 Mo, `WorldCoasts.mwm` 8 Mo via `:sdk:maps:world`, et `packed_polygons.bin` 5,6 Mo). Une indépendance complète doit donc régénérer aussi ces trois fichiers, et `countries.txt` (liste, tailles, empreintes).
- Le code (générateur, moteur, format `.mwm`) reste sous Apache 2.0 : on peut produire nos propres fichiers avec le même outil, à partir des données OpenStreetMap.

## 2. Ce qu'il faut produire

| Fichier | Source | Fréquence proposée | Remarque |
|---|---|---|---|
| Cartes régionales `.mwm` (France : 95 régions, ≈ 4,6 Go) | Extraits OSM (ODbL) | Mensuelle | Même découpage que `data/borders` : l'app, « Cartes autour de vous » et Places Engine gardent les mêmes ids |
| `World.mwm`, `WorldCoasts.mwm` | Planète OSM entière | Annuelle | Les plus coûteux ; trait de côte valide sur toute la planète |
| Trait de côte `latest_coasts.geom` | Planète OSM | Annuelle | Nécessaire pour les régions côtières (Somme, Pas-de-Calais) ; piste moins chère à tester : ne lire que `natural=coastline` (extrait de ≈ 1 Go) |
| `packed_polygons.bin` | `data/borders/*.poly` du dépôt | À chaque changement de découpage | Produit par le générateur (`--generate_packed_borders`) |
| `countries.txt` | Sortie de la génération | À chaque version | Tailles et empreintes de NOS fichiers |
| Relief `.twm` (optionnel) | SRTM (domaine public) ou Copernicus DEM | Rare | Sert aux courbes de niveau ; l'altitude utile au calcul d'énergie est lue par le générateur depuis SRTM (`SRTM_PATH`) |
| Packs Places (Places Engine) | Overture, SIRENE, OSM | Mensuelle | Même découpage et même manifeste (accord avec le fil Places) |
| Section `vehicle_restrictions` (gabarit) | OSM (`maxheight`, `maxwidth`, `maxlength`, `maxweight`, `maxaxleload`, `hgv`, `goods`, `motorhome`, variantes `:conditional`) | Avec les cartes | Voir §5 |

Règle du générateur (`tools/python/maps_generator/README.md`) : l'app ne lit pas des cartes produites par un générateur plus récent qu'elle. Il faut donc générer avec le `generator_tool` de la version de VoltNav distribuée, et versionner les deux ensemble.

## 3. Mesure réelle (16/12/2026, environnement cloud, 4 vCPU, 15 Go)

`generator_tool` compilé depuis notre dépôt (cible seule, Release : ≈ 6 min). Entrée : extrait OSM de la Somme d'openstreetmap.fr (50 Mo, données du 15/12 3h28 UTC, MD5 vérifié). Commande : `python -m maps_generator --countries="France_Picardy_Somme" --skip="Coastline" --without_countries="World*"`.

| Étape | Durée | Remarque |
|---|---|---|
| Conversion et prétraitement | 4 s | |
| Features (lecture OSM, découpage) | 51 s | 4 fils |
| Géométrie + index + index de recherche | ≈ 20 s | `.mwm` déjà écrit : 29,1 Mo |
| Rattachement des adresses aux rues (`BuildSearchIndexFromDataFile`, `ReverseGeocoderBase::GetNearbyStreets`) | **> 20 min CPU, un seul fil** | Étape la plus longue, voir ci-dessous |
| Routage, altitudes, sections finales | voir §3.1 | |

Mémoire : < 1 Go pour une région. Disque de travail : 415 Mo pour une région.

Comparaison de taille : la carte Organic Maps de la Somme (version 261110) fait 42,2 Mo ; la nôtre 29,1 Mo à ce stade, sans trait de côte, sans altitudes SRTM, sans Wikipédia ni sections finales. Elle n'est **pas** encore équivalente.

### 3.1 Résultat final de la mesure

À compléter à la fin de la génération (durée totale, taille finale, chargement dans l'app de bureau). Si l'étape des adresses reste aussi lente, la France entière (95 régions) demande un serveur à plus de cœurs, les régions étant générées en parallèle.

### 3.2 Extrapolation

| Périmètre | Entrée OSM | Matériel conseillé | Durée estimée | Source |
|---|---|---|---|---|
| Une région française | 50-150 Mo | 4 vCPU, 8 Go | 20-40 min (adresses comprises) | Mesure §3 |
| France (95 régions) | 4,8 Go (Geofabrik, 15/12/2026) | 16 cœurs, 64 Go | quelques heures, régions en parallèle | Extrapolation, à vérifier |
| Europe | 33,3 Go (Geofabrik, 15/12/2026) | 16-48 cœurs, 128-192 Go | une nuit | Extrapolation, à vérifier |
| Planète (World, WorldCoasts, trait de côte) | 96 Go (planet-261207) | 256 Go de RAM, 1 To de disque | « 40+ heures » | Commentaire du fichier `map_generator.ini.default` du dépôt |

## 4. Coûts (prix publics relevés le 15-16/12/2026, hors TVA)

| Poste | Option | Prix | Commentaire |
|---|---|---|---|
| Génération mensuelle France | Hetzner Cloud CCX63 (48 vCPU, 188 Gio), à l'heure | ≈ 1,25 $/h ([sparecores](https://sparecores.com/server/hcloud/ccx63)) | Quelques heures par mois : ≈ 5-15 $/mois |
| Génération mensuelle (régions seules) | Hetzner CX43 (8 vCPU, 16 Go), à l'heure | 16,49 €/mois max (chiffre du fil Places) | Suffit pour 1 à quelques régions ; lent pour la France |
| Génération planète (annuelle) | Serveur dédié 256 Go, ou location ponctuelle | AX102 (128 Go) : 259 €/mois + 129 € d'installation ([Hetzner](https://www.hetzner.com/dedicated-rootserver/ax102?country=DE)) | 128 Go ne suffit pas pour la planète d'après le dépôt ; à louer seulement le temps de la génération |
| Stockage + diffusion | Cloudflare R2 | 0,015 $/Go-mois (0,0185 $ dès le 01/01/2027 pour les nouveaux comptes), 10 Go gratuits, sortie gratuite ([Cloudflare](https://developers.cloudflare.com/r2/pricing/)) | France + monde + packs Places ≈ 6 Go : dans la gratuité |
| Diffusion | bunny.net CDN | 0,01 $/Go en Europe ([bunny.net](https://bunny.net/docs/cdn/pricing.md)) | 1 000 utilisateurs × 300 Mo/mois = 300 Go = 3 $/mois |
| Diffusion | VPS IONOS existant de Guillaume | Déjà payé | Suffisant pour l'alpha privée ; débit et trafic à vérifier sur son offre |

Ordre de grandeur pour une diffusion France seule : **0 à 20 €/mois** en génération à l'heure + stockage gratuit, tant que les utilisateurs restent peu nombreux. Le poste le plus lourd est la génération annuelle de la planète (World, WorldCoasts) ; une alternative à étudier est de la faire rarement, ou de produire un `World.mwm` réduit à l'Europe.

## 5. Restrictions de gabarit dans nos cartes (coordination avec le fil Routing, #13)

Constat du fil Routing : `generator/road_access_generator.cpp` ne garde pour la voiture que `access`, `vehicle`, `motor_vehicle`, `motorcar`, leurs variantes conditionnelles et les barrières. Les tags de gabarit ne sont ni dans les `.mwm` ni lus par le moteur.

Cible convenue :

- Alpha 2 : paquet hors ligne séparé (fil Routing), avertissements seulement, « restriction connue » ≠ « pas de données », aucune garantie de compatibilité.
- Nos cartes : nouvelle section optionnelle `vehicle_restrictions` par `.mwm`, écrite par le générateur au même passage que `road_access`, indexée par (featureId, segment), valeurs entières en cm et kg, valeur explicite « inconnu », même schéma de valeurs que le paquet JSON documenté par le fil Routing. Le moteur la lit comme `RoadAccess`. Une carte sans section (cartes Organic Maps actuelles) = « pas de données », jamais « autorisé ».
- Code C++ commun Android / iOS, pas de logique en JNI. Taille attendue faible (seuls les tronçons étiquetés), à mesurer sur la Somme avant de coder.

## 6. Licences et attributions

- **OpenStreetMap (ODbL 1.0)** : usage commercial permis ; mention « © les contributeurs d'OpenStreetMap » avec lien vers openstreetmap.org/copyright (déjà dans À propos). Nos `.mwm` doivent être considérés comme une base dérivée : à redistribuer sous ODbL (les rendre téléchargeables librement, ce que fait déjà le serveur), et fournir sur demande la méthode de production (le générateur est public dans le dépôt). Une version payante de VoltNav reste possible : on fait payer l'app et le service, pas les données ([FAQ OSMF](https://osmfoundation.org/wiki/Licence_and_Legal_FAQ)). Avis juridique à confirmer avant diffusion publique.
- **SRTM** (altitudes) : domaine public (NASA). Aucune contrainte de diffusion.
- **Wikipédia** (descriptions de lieux) : CC BY-SA ; à **ne pas** inclure pour commencer (attribution par article, partage à l'identique).
- **Relief Copernicus / Sonny** utilisés par Organic Maps : licences avec attribution ; inutiles pour l'Alpha (courbes de niveau non prioritaires).
- **Plus aucune mention Organic Maps imposée** pour les données, une fois nos propres fichiers en place (le code reste attribué selon Apache 2.0).

## 7. Portabilité Android / iOS (contrainte du 16/12, 12h26)

- Le format reste le `.mwm` du moteur C++ commun aux deux plateformes ; les packs Places et le manifeste sont des formats documentés (SQLite, JSON), lisibles partout.
- La logique de sélection des cartes (rayon, plafonds, marge d'espace) est en Kotlin pur dans `libs/ev/maps` (aucune API Android), testée en JVM. Pour iOS : soit Kotlin Multiplatform, soit un portage direct (≈ 150 lignes) ; la recherche de régions par point utilise déjà le C++ commun (`CountryInfoGetter`).
- Les cartes manquantes le long d'un itinéraire sont détectées par le C++ (`AbsentRegionsFinder`), déjà commun.

## 8. Cartes manquantes le long d'un itinéraire (état Alpha 2)

Vérifié dans le code : le dialogue upstream (`RoutingErrorDialogFragment`, `BaseRoutingErrorDialogFragment`) affiche déjà la liste des cartes manquantes et leur taille totale (`nativeGetRemainingDownloadSize`), puis passe par `MapManagerHelper.warnOn3g` (espace libre, données mobiles) avant de télécharger. Aucun développement supplémentaire n'est donc nécessaire pour l'Alpha 2 ; le couloir de 10 km autour du tracé (détours) reste une proposition, reportée après l'Alpha 2 (périmètre figé). Non essayé sur téléphone.

## 9. Proposition de mise en œuvre (après l'Alpha 2, sur validation)

1. Générer la France sur une machine louée à l'heure, comparer avec les cartes Organic Maps sur le banc de recherche (#21) et le banc de routage (#13).
2. Produire `World`, `WorldCoasts` et le trait de côte une fois (location ponctuelle 256 Go).
3. Héberger sur R2 ou sur le VPS IONOS, changer `METASERVER_URL` / `DEFAULT_URLS_JSON` dans `private.h` de la CI.
4. Ajouter la section `vehicle_restrictions`.

Chaque étape avec dépense ou mise en ligne : accord préalable de Guillaume.
