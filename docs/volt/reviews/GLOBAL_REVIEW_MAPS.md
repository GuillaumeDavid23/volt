# Chantier 1 — Cartes hors ligne intelligentes : étude et propositions

Base auditée : `main` à `ad48bc9f` (alpha privée consolidée). **Décisions de Guillaume (16/12, 11h30)** : rayon 25 km par défaut, 50 ou 100 km au choix ; taille affichée et confirmation avant téléchargement ; téléchargement automatique éteint par défaut tant que la question des serveurs (§2) n'est pas réglée. Le §2 reste ouvert. Implémentation en cours (§10), sur `integration/alpha-2` ; l'entrée dans l'interface est placée par le chantier UX 2.1 (#20).

Retour d'origine (Guillaume, 16/12/2026) : il habite à la limite Somme / Pas-de-Calais ; télécharger la seule carte de la position actuelle ne suffit pas.

Retours couverts (registre `docs/volt/USER_FEEDBACK.md`, PR #18) : FB-006 régions voisines (§6.1), FB-007 cartes manquantes sur l'itinéraire (§6.2), FB-008 espace, Wi-Fi/données, pas de téléchargement silencieux (§6.3 à 6.5).

## 1. Résumé

1. **Bloquant avant toute automatisation : la licence des fichiers de carte.** Les `.mwm` téléchargés par VoltNav viennent des serveurs Organic Maps et sont couverts par la « Organic Maps Binary Data License » (fichier `DATA_LICENSE.txt` du dépôt). Elle interdit tout usage sous une autre marque sans autorisation écrite de l'équipe Organic Maps, et impose une mention précise. VoltNav est une application renommée, avec une version payante prévue. Ce point dépasse l'automatisation : il concerne déjà l'alpha diffusée aux proches. Voir §2.
2. **Une bonne partie existe déjà dans le moteur.** Le stockage sait trouver les régions qui touchent un rectangle, donner leur taille, vérifier l'espace libre et respecter la politique Wi-Fi / données mobiles. Le routage sait déjà lister les cartes manquantes d'un trajet et proposer leur téléchargement. Il manque surtout une proposition « autour de moi » et un écran de confirmation groupé.
3. **Proposition** : un seul écran « Cartes utiles autour de vous », déclenché par l'utilisateur ou proposé une fois (jamais lancé seul), rayon 0 / 25 / 50 / 100 km, liste cochable avec taille par région, total, espace libre, réseau utilisé. Plus une amélioration du dialogue « cartes manquantes » du trajet (taille totale, couloir optionnel). Aucun téléchargement groupé sans confirmation explicite.

## 2. Conditions d'usage des serveurs et des fichiers Organic Maps (à trancher en premier)

### 2.1 Ce que fait l'APK aujourd'hui

`private.h` (tel que compilé par la CI) :

- `METASERVER_URL = https://meta.omaps.app/maps` : le métaserveur qui distribue la liste des serveurs de téléchargement ;
- `DEFAULT_URLS_JSON` : repli sur `cdn-nl1`, `cdn-uk1` et `cdn.organicmaps.app` (cartes et relief) ;
- `DEFAULT_CONNECTION_CHECK_IP` : IP de `cdn.organicmaps.app`.

Chaque téléchargement de carte de VoltNav sollicite donc l'infrastructure d'Organic Maps, financée par ses dons.

### 2.2 Ce que disent les textes

`DATA_LICENSE.txt` (dans notre dépôt, hérité d'upstream) :

- les `.mwm`, `.twm` (relief) et `.bin` sont sous une licence distincte du code (le code reste Apache 2.0) ;
- **attribution obligatoire** : « Map data © OpenStreetMap and Organic Maps » sur la carte, dans À propos et dans le menu principal, avec liens cliquables vers organicmaps.app et openstreetmap.org/copyright ;
- **pas de white-labeling ni de suppression de la marque sans autorisation écrite** de l'équipe Organic Maps (contact : legal@organicmaps.app) ;
- « si vous n'êtes pas d'accord, n'utilisez pas les fichiers ».

Contexte public :

- le code du métaserveur a été publié fin 2024 ; la raison donnée pour l'avoir gardé privé était d'empêcher des forks non autorisés d'utiliser leurs serveurs ([isitreallyfoss.com](https://isitreallyfoss.com/projects/organic-maps/)) ;
- cette licence de données date d'août 2025 ; sa compatibilité avec l'ODbL d'OpenStreetMap est contestée devant le groupe de travail Licences de l'OSMF ([compte rendu du 10/11/2025](https://osmfoundation.org/wiki/Licensing_Working_Group/Minutes/2025-11-10)), sans conclusion publiée à ma connaissance. Tant que rien n'est tranché, on doit la considérer comme applicable ;
- le fork CoMaps génère ses propres cartes à partir d'OpenStreetMap ([isitreallyfoss.com](https://isitreallyfoss.com/projects/comaps/)).

Je n'ai trouvé aucune page de conditions d'usage des serveurs (quotas, limite de débit) autre que ces éléments. Il n'y a donc pas de « droit d'usage » écrit pour un fork tiers.

### 2.3 État de VoltNav au regard de ces textes

| Exigence | État actuel | Commentaire |
|---|---|---|
| Mention « © OpenStreetMap and Organic Maps » sur la carte | Non vérifié sur téléphone | Le moteur affiche une mention OSM ; à vérifier |
| Même mention dans À propos | Partielle | « VoltNav est construit sur Organic Maps… » + « © OpenStreetMap contributors, ODbL » ; pas la phrase exigée ni le lien organicmaps.app à cet endroit |
| Même mention dans le menu principal | Absente | L'entrée Organic Maps du menu a été retirée (DECISIONS.md, 16/12) |
| Pas de rebranding sans autorisation écrite | **Non conforme** | L'application s'appelle VoltNav, sans autorisation connue |

### 2.4 Conséquences et options

L'automatisation demandée multiplierait les téléchargements sur leurs serveurs. Je recommande de **ne rien automatiser contre les serveurs Organic Maps** et de ne pas élargir la diffusion de l'APK tant que ce point n'est pas réglé. Options, non exclusives :

| Option | Coût | Délai | Effet |
|---|---|---|---|
| A. Écrire à legal@organicmaps.app pour demander l'autorisation (usage VoltNav, volumes, version payante) | Gratuit | Réponse inconnue | Seule voie pour garder leurs cartes et leurs serveurs. Courriel à envoyer par Guillaume (ou Hexoria), **je ne l'envoie pas** ; brouillon possible sur demande |
| B. Générer nos propres `.mwm` depuis OpenStreetMap (`generator_tool` du dépôt, extraits Geofabrik sous ODbL) et les héberger | Serveur de génération + stockage + bande passante (à chiffrer ; France seule ≈ 4,6 Go de cartes en version 261110) | Plusieurs jours de mise au point | Indépendance totale, mention ODbL seulement. **Nouveau service et dépense : validation requise** |
| C. Mettre la mention exigée (carte, À propos, menu) | Nul | Court | Nécessaire dans tous les cas tant qu'on utilise leurs fichiers ; ne règle pas le rebranding |
| D. Statu quo limité à l'alpha privée, sans automatisation | Nul | Immédiat | Risque juridique faible mais réel ; incompatible avec une diffusion publique ou payante |

Recommandation : **C tout de suite + A en parallèle**, D pour l'alpha d'ici la réponse, B étudié seulement si A échoue ou avant toute diffusion publique. Le chantier « cartes intelligentes » ci-dessous est conçu pour fonctionner à l'identique quelle que soit la source (le moteur lit l'URL des serveurs dans `private.h` / le métaserveur).

## 3. Ce qui existe déjà dans le code

| Besoin | Existant | Où |
|---|---|---|
| Région de la position | `MapManager.nativeFindCountry(lat, lon)` | sdk `downloader/MapManager.java` |
| Régions touchant une zone | `CountryInfoGetter::GetRegionsCountryIdByRect(rect, rough)` (C++, pas de JNI) | `libs/storage/country_info_getter.hpp:80` |
| Emprise d'une région | `GetLimitRectForLeaf(id)` | idem `:104` |
| Taille à télécharger (cartes ± relief) | `nativeGetDownloadSize(ids[], withTerrain)`, `nativeGetRemainingDownloadSize` | `MapManager.java:168-171` |
| Espace libre | `nativeHasSpaceToDownloadAmount(bytes)` | `MapManager.java:159` |
| Wi-Fi / données mobiles / itinérance | `NetworkPolicy` (Toujours / Demander / Aujourd'hui / Jamais + itinérance), déjà appelée avant chaque téléchargement | sdk `util/NetworkPolicy.java` |
| File de téléchargement | `Storage` télécharge une région après l'autre, reprise et relance automatique | `libs/storage` |
| Cartes manquantes d'un trajet | `AbsentRegionsFinder` (graphe des régions) → code `NEED_MORE_MAPS` + liste → dialogue « Télécharger / Plus tard » | `libs/routing/absent_regions_finder.cpp`, app `routing/RoutingErrorDialogFragment.java`, `RoutingMapsDownloadFragment.java` |
| Téléchargement automatique | Oui, **activé par défaut** : la région de la position est téléchargée seule si on la regarde sur la carte, en Wi-Fi, avec assez de place | app `downloader/OnmapDownloader.java:158`, réglage `pref_autodownload` |

Remarque : le dernier point est un téléchargement silencieux d'une région (40 à 100 Mo en France). Il reste limité (une région, Wi-Fi seulement), mais il sollicite les serveurs Organic Maps sans geste explicite. Je propose de le **désactiver par défaut dans VoltNav** (décision 6.5).

Tailles de référence (version 261110, cartes seules, sans relief) : Somme 42 Mo, Pas-de-Calais 83 Mo, Nord 53 Mo, Lille 67 Mo, Oise 56 Mo, Aisne 43 Mo, Haute-Normandie 99 Mo ; France entière ≈ 4,6 Go. Le relief (`.twm`) s'ajoute si l'option est cochée ; `nativeGetDownloadSize(…, withTerrain)` le compte.

## 4. Causes du problème constaté

Il n'y a pas de bug : le comportement est celui prévu par Organic Maps.

- Le premier lancement et l'invite sur la carte ne proposent que la région sous la position ou sous l'écran.
- Aucune fonction ne raisonne en « voisinage » : la notion de rayon n'existe pas dans l'app, même si le C++ sait chercher par rectangle.
- Le dialogue des cartes manquantes n'apparaît qu'au calcul d'un trajet, après échec, et sans taille totale visible avant de confirmer.
- En France, les régions Organic Maps sont des départements : à la limite de deux départements, il en faut au minimum deux, souvent trois ou quatre.

## 5. Contraintes retenues

1. Jamais de téléchargement groupé sans confirmation explicite ; la confirmation montre la liste, la taille de chaque région, le total, l'espace libre et le réseau qui sera utilisé.
2. La politique réseau existante (`NetworkPolicy`) s'applique à chaque lot ; en données mobiles, le total est rappelé avant de démarrer ; en itinérance, refus par défaut.
3. Aucun téléchargement en arrière-plan déclenché par un minuteur, un trajet ou un changement de position.
4. Plafond par lot (proposé : 10 régions ou 1 Go) ; au-delà, l'utilisateur passe par le gestionnaire de cartes classique.
5. Ménagement du serveur : file séquentielle existante, aucune vérification périodique en plus, aucune préchauffe.
6. Hors ligne d'abord : tout le calcul (régions, tailles) se fait sur l'appareil avec `countries.txt` et les polygones embarqués ; aucune position n'est envoyée.
7. Le moteur ne présente jamais une région comme « disponible hors ligne » si elle est obsolète ou incomplète : état affiché tel que `Storage` le rapporte.

## 6. Propositions (à valider)

### 6.1 « Cartes utiles autour de vous » (prioritaire)

- **Déclencheurs** : bouton dans Cartes hors ligne ; proposition unique après le premier téléchargement de la région courante (« Vous êtes à 8 km du Pas-de-Calais. Ajouter les régions voisines ? »), avec « Ne plus proposer ».
- **Calcul** : cercle de rayon R autour de la position (ou du centre de la carte si pas de GPS) → rectangle englobant → `GetRegionsCountryIdByRect(rect, rough = false)` → on garde les régions dont le polygone passe à moins de R (distance au polygone, pas à l'emprise) → tri par distance.
- **Rayon** : 25 km (défaut), 50 km, 100 km (validé). Les régions françaises font 40 à 120 km de large ; un rayon libre n'apporterait rien de plus que ces paliers.
- **Écran** : liste cochable (déjà présentes grisées, obsolètes signalées « mise à jour »), taille par région, total, espace libre après téléchargement, réseau (Wi-Fi / mobile), case « avec relief ». Bouton principal « Télécharger N cartes (X Mo) ».
- **Exemple attendu** pour Guillaume (à confirmer par le calcul réel) : 25 km → Somme + Pas-de-Calais ≈ 125 Mo ; 50 km → + Nord, Oise, Haute-Normandie ≈ 330 Mo.

### 6.2 Cartes manquantes le long d'un itinéraire

- Garder `AbsentRegionsFinder` (déjà juste pour le trajet direct).
- Améliorer le dialogue existant : taille totale et espace libre avant le bouton, réseau utilisé, liste repliable.
- Option « couloir » (défaut éteint) : une fois le trajet calculé, proposer les régions à moins de 10 km du tracé, pour les détours (bouchons, recharge, évitement). Calcul : échantillonnage du polyligne du trajet tous les 5 km + même requête qu'en 6.1.
- Option « mettre à jour les cartes du trajet » si certaines sont obsolètes.

### 6.3 Estimation d'espace

- `nativeGetRemainingDownloadSize` pour le total (reprend les téléchargements partiels), `nativeHasSpaceToDownloadAmount` pour le contrôle ; affichage « X Mo à télécharger, Y Go libres après ».
- Marge : refuser si l'espace libre après téléchargement passe sous 500 Mo (le moteur a besoin de place pour décompresser et pour les mises à jour).

### 6.4 Respect Wi-Fi / données mobiles

- Réutiliser `NetworkPolicy.checkNetworkPolicy` avant chaque lot (aucune politique parallèle).
- En données mobiles avec la politique « Demander », le dialogue rappelle le total du lot, pas seulement « utiliser les données mobiles ? ».
- Si le Wi-Fi tombe pendant un lot en mode « Wi-Fi seulement », le lot se met en pause (comportement `Storage` à vérifier sur téléphone) et reprend au retour du Wi-Fi, sans nouveau téléchargement ajouté.

### 6.5 Téléchargement automatique upstream

- Passer `pref_autodownload` à **désactivé par défaut** dans VoltNav (une ligne dans `Config.isAutodownloadEnabled`, ou valeur par défaut Volt), le réglage restant disponible. Justification : contrainte « aucun téléchargement silencieux » et ménagement des serveurs (§2).

## 7. Découpage technique (si validé)

| Lot | Contenu | Où | Build natif ? |
|---|---|---|---|
| M1 | `RegionSuggestionPlanner` (Kotlin pur) : tri, plafond, total, marge d'espace, règle réseau → tests JVM | `android/libs/ev` | Non |
| M2 | Petit crochet JNI `nativeGetCountriesNear(lat, lon, radiusKm)` et `nativeGetCountriesAlongRoute(corridorKm)` (C++ `storage` existant) | `android/sdk/src/main/cpp` + `MapManager.java`, listé dans ARCHITECTURE.md | Oui, une fois (CI) |
| M3 | Écran « Cartes utiles autour de vous » + proposition unique | `fr/hexoria/volt/app/maps/` | Non (après M2) |
| M4 | Dialogue cartes manquantes enrichi + couloir optionnel | crochet dans `RoutingMapsDownloadFragment` | Non (après M2) |
| M5 | `pref_autodownload` éteint par défaut | `Config` | Non |

Ordre proposé : M5 et M1 d'abord (sans risque pour l'alpha), puis M2 en une seule compilation native, puis M3 et M4. Tout sur une branche à part, sans fusion dans l'alpha.

## 8. Critères d'acceptation et non-régression

- Rayon 25 km à Crécy-en-Ponthieu (50,25 N ; 1,88 E) → Somme et Pas-de-Calais proposées, rien d'autre hors de 25 km (test unitaire du planner + test C++ de la requête).
- Aucune requête réseau avant l'appui sur « Télécharger » (vérifié par un test sur le planner et, sur téléphone, avec le mode avion).
- En données mobiles avec « Jamais » : aucun octet téléchargé, message explicite.
- Lot de 11 régions → bloqué par le plafond, message clair.
- Espace insuffisant → bouton désactivé, montant manquant affiché.
- Dialogue « cartes manquantes » d'upstream toujours fonctionnel (Abbeville → Lille sans Nord installé).
- L'alpha (`main`) ne change pas tant que ces lots ne sont pas validés sur le S26 Ultra.
- Rien n'est déclaré « testé sur téléphone » sans l'avoir fait.

## 9. Décisions demandées à Guillaume

1. Source des cartes (§2.4) : C + A recommandées ; B seulement si A échoue ou avant diffusion publique.
2. Valider les propositions 6.1 à 6.5 et le découpage du §7 avant tout code.
3. Plafond par lot (10 régions / 1 Go) et rayon par défaut (25 km).

## 10. Implémentation (Alpha 2)

| Lot | État | Détail |
|---|---|---|
| M5 | Fait | `Config.isAutodownloadEnabled()` vaut `false` par défaut ; le réglage reste dans Réglages. Un utilisateur qui l'avait déjà activé le garde. |
| M1 | Fait, testé en JVM | `fr.hexoria.volt.ev.maps` : `NearbyRegions` (grille de 25 pas par rayon + cercle de 72 points, distance la plus proche par région), `MapBatchPlanner` (régions absentes ou obsolètes seulement, plafond, marge d'espace, hors ligne bloquant, données mobiles signalées). 9 tests `NearbyMapsTest`. |
| M2 | Écrit | JNI `MapManager.nativeFindCountries(lats, lons)` : version groupée de `nativeFindCountry` (≈ 2 000 points par recherche). Compilation native par la CI seulement. |
| M3 | Compilé, non essayé sur téléphone | `fr.hexoria.volt.app.maps.VoltNearbyMapsActivity` : rayon 25/50/100 km mémorisé, recherche en tâche de fond, liste cochable (absentes et obsolètes cochées, présentes grisées), taille par région, total, espace libre ensuite, Wi-Fi ou données mobiles, bouton « Télécharger N cartes (X Mo) ». Au clic : contrôles existants d'upstream (`MapManagerHelper.warnOn3g` : espace puis question des données mobiles), puis file de téléchargement et ouverture de Cartes hors ligne. Sans relief. Pas d'entrée dans l'interface : le chantier UX 2.1 (#20) l'ajoute (Plus, Réglages > Cartes) avec `VoltNearbyMapsActivity.intent(context)`. |
| M4 | Couvert par upstream, aucun code | Le dialogue des cartes manquantes affiche déjà la liste et la taille totale, puis applique les contrôles d'espace et de données mobiles (`BaseRoutingErrorDialogFragment`, `RoutingErrorDialogFragment`). Couloir de 10 km reporté après l'Alpha 2 (périmètre figé). Voir `GLOBAL_REVIEW_MAPS_INFRA.md` §8. |

Choix technique : plutôt que de calculer la distance aux polygones en C++, on échantillonne le disque et on demande la région de chaque point. Le natif reste une simple recherche de point (déjà utilisée par upstream), et toute la logique est testable en JVM. Précision : un pas de grille (1 km à 25 km, 4 km à 100 km), plus un cercle de 72 points au bord pour ne pas manquer une région qui ne touche que la limite.

### 10.1 Compléments du 16/12 midi (Guillaume)

- **Plafonds dépassables** : au-delà de 10 cartes ou 1 Go, le lot n'est plus bloqué ; une seconde confirmation explicite rappelle le nombre de cartes et le total (« Télécharger quand même »), utile pour un long trajet de vacances. La marge de 500 Mo, l'absence de connexion et la politique données mobiles / itinérance (`warnOn3g`, `NetworkPolicy`) restent bloquantes. Planificateur : `MapBatchPlan.overLimits` (REGIONS, SIZE) au lieu de deux blocages ; 10 tests JVM.
- **Proposition au premier démarrage** : `VoltNearbyMapsActivity.shouldOffer(context)` / `markOffered(context)` exposés ; le placement (quand, où) appartient au chantier UX 2.1 (#20).
- **Roadmap** : cartes autour de vous au premier démarrage ; détection et téléchargement des cartes manquantes le long d'un itinéraire (M4, vague 3) ; coordination future avec VoltNav Places Engine pour des packs régionaux de commerces et points d'intérêt, qui suivraient le même découpage en régions, la même confirmation et les mêmes protections d'espace et de réseau.
- **Toujours ouvert** : infrastructure et droits d'utilisation des cartes (§2), à régler avant toute automatisation à grande échelle ou diffusion publique.

### 10.2 Infrastructure indépendante (16/12, 12h17)

Guillaume a tranché la question du §2 : à terme, une infrastructure de cartes indépendante d'Organic Maps. Étude des ressources, licences et coûts : `GLOBAL_REVIEW_MAPS_INFRA.md` (mesure réelle de génération de la Somme, gabarit OSM avec le fil Routing, mutualisation avec Places Engine). L'Alpha 2 garde les cartes Organic Maps ; le téléchargement automatique reste éteint.
