# Séparation ODbL et attributions côté application (contre-expertise du 21/12, P2)

Relevé technique, **pas une conclusion juridique** : ce document dit ce que fait le code, les points à faire
valider restent marqués comme tels. Côté données, la séparation est vérifiée par le fil Places
(`tools/volt/places/tests/test_odbl_separation.py`, cœur identique avec ou sans OSM, alias OSM dans `places-osm`
depuis q3g).

## 1. Où passent les données OSM dans l'app

| Chemin | Ce que fait le code | Base dérivée persistante ? |
|---|---|---|
| Chargement | Chaque pack est un fichier SQLite à part dans `files/places` (`places-FR-xx`, `places-osm-FR-xx`) ; l'import remplace le fichier du même nom (`VoltPlacesStore.import`) | Non : les fichiers restent séparés, jamais fusionnés sur disque |
| Recherche et dédoublonnage | Fusion en mémoire, requête par requête (`places_merge.cpp`), cœur, couche OSM et cartes | Non |
| Cache | 32 dernières recherches **en mémoire** (`PlacesIndex::m_cache`), vidé au rechargement | Non |
| Attributs du cœur depuis OSM (horaires) | Lus à la volée par `sid` dans `places-osm` (`Pack::GetAttribute`) | Non |
| Historique de recherche | Texte tapé seulement (fonction Organic Maps) | Non |
| Favoris | Un favori est un signet Organic Maps : nom + coordonnées copiés au moment du choix, **aucun id Places** | Extrait ponctuel choisi par l'utilisateur ; à faire valider (« insubstantial ») |
| Export KML des favoris | Exporte ces signets | Idem |
| Télémétrie et rapports de plantage | Aucun événement de recherche ni nom de lieu (`TelemetryTypes`) | Non |

## 2. Attributions

| Où | Texte | État |
|---|---|---|
| Carte (toujours visible) | « © OpenStreetMap · Organic Maps », un appui ouvre À propos (`VoltMapAttributionView`) | Fait |
| À propos | Sources des lieux | **Corrigé ce jour** : il disait encore « Packs sous ODbL, sans données OpenStreetMap » (texte de l'ancien format). Il cite maintenant le cœur (Overture, SIRENE, carburants, IRVE, service-public.fr) et la couche séparée OSM + horaires La Poste sous ODbL, comme `meta.attribution` des packs q3g |
| Écran Lieux hors ligne | Rappel des sources et de la couche OSM séparée (`volt_places_hint`) | Fait |
| Liste des packs installés | `meta.attribution` de chaque pack | Fait |
| Résultat ou fiche d'un lieu venu de `places-osm` | Aucune mention par lieu | **À décider** : l'attribution de la carte reste à l'écran derrière la fiche, mais pas derrière la liste plein écran des résultats. Proposition après l'APK candidate : une ligne « © OpenStreetMap » sur la fiche d'un lieu ou d'un horaire OSM |

## 3. Profil commercial et versions

- L'app ne lit pas `meta.profile` : elle cherche dans ce qui est installé. Le profil commercial (sans ATP) se choisit
  à la génération et au catalogue, pas dans l'app. Rien à changer pour l'Alpha.
- Le lecteur ne vérifie pas que `places-osm` et le cœur d'une zone ont la même version : avec un cœur q3g et une
  couche OSM q3f, la recherche marche (mêmes `sid`), mais les alias OSM seraient ceux de q3f. Consigne : importer les
  quatre fichiers ensemble (sélection multiple). Le catalogue (`DataPackPlan`, `requires`) les livre ensemble.

## 4. Points à faire valider (Guillaume, conseil juridique)

1. Favoris et export KML d'un lieu issu de `places-osm` : extrait non substantiel ?
2. Mention par lieu (§2, dernière ligne) nécessaire ou non.
3. Horaires La Poste sous ODbL dans la même couche que OSM : attribution conjointe suffisante ?
