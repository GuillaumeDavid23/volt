# Packs Places et adresses pour le programme de testeurs (22/12 soir)

Ce document répond à la demande de Guillaume du 22/12 à 18 h 38. q3g reste la référence de l'Alpha 5 et q3h est réservée à l'Alpha 6. Aucune génération n'a été lancée pour ce travail. Les mesures portent sur les vrais packs q3g 80/62, dans le cloud, sur un seul cœur. Elles ne valent pas pour un téléphone tant qu'elles n'ont pas été refaites dessus.

## 1. Ce que fait déjà l'app (code du fil Application, gm7j0x)

- `DataPackInstaller` (libs/ev) gère le téléchargement repris depuis le fichier `.part` grâce aux requêtes Range. Il vérifie le SHA-256 du fichier compressé, puis la taille et le SHA-256 du fichier décompressé, puis demande au code natif s'il sait lire le pack. Le pack installé n'est remplacé qu'à la fin, par un renommage atomique. En cas d'échec, l'ancien pack reste en place, et les restes de décompression sont nettoyés au démarrage.
- `PackImport` gère l'import manuel. Il classe chaque fichier : nouveau, identique, remplace, même date ou plus ancien. Les deux derniers cas sont refusés. Il détecte aussi un schéma plus récent que l'app (« mise à jour de l'app nécessaire »).
- `PackLayers` n'utilise une couche `places-osm` qu'avec le cœur de sa zone et de même `build`.

## 2. Ce que Places recommande d'ajouter, sans nouvelle génération

| # | Constat | Proposition |
|---|---|---|
| F1 | Les packs q3g n'ont pas de `meta.build`. Si un cœur q3g plus récent est installé alors que l'ancienne couche reste, `PackLayers` ne voit rien. | Quand `build` manque des deux côtés, comparer `version` et `source_date`, qui sont égales dans q3g (vérifié : 80 et 62). |
| F2 | Une fois le pack renommé, l'ancien est perdu. Si le moteur natif n'arrive pas ensuite à le charger (mémoire, verrou, bogue), il ne reste rien. | Garder l'ancien sous `<nom>.prev` jusqu'à ce que la recherche native ait ouvert le nouveau une fois, puis le supprimer. En cas d'échec, restaurer `.prev`. C'est le seul moyen de conserver vraiment la dernière version qui marche. |
| F3 | Pendant l'installation coexistent sur le disque le `.part`, le `.tmp` décompressé et le pack en place : environ 2,5 à 3,5 fois la taille compressée (FR-62 : 15,8 Mo gz, 44 Mo installé). | Vérifier l'espace libre avant de commencer (`size` + 2 × `installed_size`), et l'annoncer avec la taille dans l'écran de téléchargement. |
| F4 | Le cœur et sa couche s'installent en deux étapes. Entre les deux, `PackLayers` écarte bien la couche, mais la recherche perd les lieux OSM jusqu'à la fin. | Installer la paire cœur puis couche dans la même tâche, et annoncer « mise à jour en cours » plutôt qu'une baisse de résultats. |
| F5 | Les `id` entiers de `place` recommencent à 1 dans chaque fichier : les 6 101 et 15 428 id des couches existent aussi dans les cœurs. `places.cpp` ne s'en sert que pack par pack. | Règle à garder sur Android et iOS : ne jamais fusionner, dédupliquer ou mettre en cache par `m_id` entre deux packs. La clé stable est `sid`. |

## 3. Mises à jour indépendantes

Chaque fichier a son `id` (`places/FR-80`, `places-osm/FR-80`, `addresses/FR-80+FR-62`) et sa `version`. Il se met à jour sans toucher aux cartes ni aux autres types (DATA_CONTRACT §3). Le seul lien entre types est `requires` : la couche OSM suit son cœur. Pour Places, les cartes ne sont qu'un filtre : un pack est proposé pour les régions de carte de son champ `mwm`. Mettre à jour une carte n'oblige pas à mettre à jour les packs, et l'inverse non plus. Le manifeste `alpha5/vps-packs/FR/manifest.json` suit déjà ce schéma.

## 4. Zones voisines

Proposition : une seule règle, celle des cartes, tenue par Maps. Les packs suivent les régions de carte installées ou proposées, par leur champ `mwm`, sans seconde règle pour Places. Un utilisateur proche d'une limite de département reçoit ainsi les packs des cartes voisines que la règle de Maps lui propose. La recherche d'une commune voisine sans pack passe déjà par l'index national embarqué. Places ne fournit qu'une donnée en plus : le champ `mwm` de chaque pack, qui ne doit jamais être vide.

## 5. Rapidité de recherche (packs seuls, un cœur du cloud, mesure du 22/12)

| Pack | Taille installée | Ouverture et lecture des communes | Requête « ca* » (11 839 résultats) classée | La même sans classement | « carrefour » | Première requête à froid |
|---|---|---|---|---|---|---|
| FR-80 | 19 Mo | 291 ms | — | — | 0,8 ms | 190 ms |
| FR-62 | 44 Mo | 166 ms | 18 ms | 0,03 ms | 0,7 ms | 240 ms |

- Avec 2 à 3 lettres, la recherche FTS classe toutes les correspondances (bm25) avant de garder les 50 premières, ce qui coûte 15 à 20 ms par pack. Le coût suit le nombre de lieux et le nombre de packs ouverts. Dès 4 lettres, c'est moins de 5 ms.
- La première requête et l'ouverture sont dominées par le disque, à environ 200 ms par pack.
- Pistes côté app, sans changer les packs : ouvrir les packs en arrière-plan au démarrage, ce que l'Alpha 5 fait déjà pour l'index national ; pour 1 à 2 lettres, limiter la recherche au pack de la position, ou ne pas classer et trier ensuite par distance.
- **Non mesuré : un téléphone de milieu de gamme.** Je propose de refaire ce tableau avec le banc natif sur l'émulateur limité à 2 cœurs, puis sur le S26. Pour des chiffres de milieu de gamme, il faudrait un téléphone de ce type, qu'on n'a pas.

## 6. Compatibilité Android et iPhone

- Formats neutres : SQLite, gzip, manifeste JSON et SHA-256. Aucune dépendance à Android.
- **Point pour iOS (traité dans la PR 78 du fil iPhone, pas encore compilé sur macOS).** Les packs utilisent FTS5 avec `contentless_delete=1` (SQLite ≥ 3.43) et le tokenizer `trigram` (≥ 3.34). Sur Android, le moteur embarque `3party/sqlite`, en version 3.55.0 avec FTS5. Or ce fichier n'est dans aucun projet Xcode. Si l'iPhone se sert du SQLite du système, sa version dépend de celle d'iOS, et les packs risquent de ne pas s'ouvrir. Recommandation : ajouter `3party/sqlite` au projet Xcode avec les mêmes options (SQLITE_ENABLE_FTS5…), pour avoir la même version sur les deux plateformes.
- Le SQLite embarqué n'a pas R*Tree. La table `geo` des packs ne doit donc être lue sur aucune des deux plateformes, et elle ne l'est pas aujourd'hui.

## 7. Mesurer la qualité des recherches à partir des retours des testeurs

Principe : mesurer sans collecter la requête ni la position. La mesure n'est faite qu'avec le consentement, dans le cadre de la télémétrie des testeurs (PR 77).

- **Compteurs locaux, envoyés agrégés par jour :**
  - recherches lancées ;
  - rang de la ligne touchée (1, 2-3, 4-10, au-delà) ;
  - recherche abandonnée sans choix ;
  - requête reformulée dans les 30 s ;
  - type du résultat choisi (lieu Places, carte, adresse, commune) ;
  - version des packs installés.
- **Jamais :** le texte de la requête, le lieu choisi, la position ou l'historique.
- **Signalement volontaire :** un bouton « Ce résultat n'est pas le bon » envoie la requête, les 5 premiers résultats et la zone, après affichage du contenu et accord à chaque envoi. Ce sont ces cas qui alimentent le corpus de développement. Le corpus gelé ne change pas.
- **Indicateurs :** part des choix au rang 1, part d'abandons et de reformulations, par version de pack. Ils permettent de vérifier qu'une génération apporte un gain mesurable avant d'en publier une autre.
