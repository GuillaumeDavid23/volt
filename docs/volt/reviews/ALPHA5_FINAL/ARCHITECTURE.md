# Architecture finale de l'Alpha 5

Vue d'ensemble de ce qui a changé depuis la 4.5.3. Le détail des points d'accroche dans le code d'Organic Maps est
tenu dans [`docs/volt/ARCHITECTURE.md`](../../ARCHITECTURE.md). Règle de portabilité iOS respectée : les algorithmes
sont en C++ (`libs/`) ou en Kotlin pur (`android/libs/ev`), le JNI ne fait que convertir.

## 1. Données hors ligne : un seul contrat pour trois chantiers

```
PC de Guillaume (génération)            VPS volt.hexoria.fr (après accord)          Téléphone
 Maps   : cartes .mwm ─┐                 /maps/<AAMMJJ>/countries.json              storage OM (inchangé)
 Places : places-FR-xx ┼─ signés Ed25519 → /packs/<pays>/manifest.json   ──────→   VoltDataManager (libs/ev plan)
 App    : addresses-…  ┘  (clé « données »)  catalog.json signé                       → PlacesIndex / AddressIndex (C++)
```

- Contrat : [`DATA_CONTRACT.md`](../../DATA_CONTRACT.md). Région de référence = région `.mwm` ; zones nommées en
  ISO 3166-2 (`places-FR-80`) ; identifiants de sources `espace:id` ; prêt pour l'Europe.
- `libs/ev` : `DataCatalog`, `DataPackManifest`, `DataPackPlan` (voulu / inutile), `InstalledDataPack.idOf`,
  `BundledPack.shouldInstall` (une copie embarquée ne remplace jamais une plus récente).
- Types de packs : `places`, `places-osm` (couche ODbL séparée, exige `places`), `addresses`, `places-index`
  (index national, zone pays).
- L'index national `places-index-FR` (communes ADMIN EXPRESS + codes postaux La Poste, 4,5 Mo) est **embarqué dans
  l'APK** et se met à jour à part. Les autres packs s'importent ou se téléchargent.

## 2. Recherche unifiée

```
Saisie ─► 1 lettre : historique + catégories (pas de moteur)
       ─► ≥ 2 lettres : affinage local immédiat de la liste précédente, puis moteur (fil unique, liste avant fenêtre)
Moteur natif (Geocoder) ─ SelectVoltMwms : l'index national choisit les cartes à parcourir (commune nommée,
                          position, fenêtre) ; un dernier mot de 1-2 lettres reste sur les cartes proches
       ─ Ranker (automates de fautes en cache, 220da194)
       ─ Fusion (search/volt/places_merge) : commune tapée en entier en tête ; lieux Places et adresses BAN insérés
         selon leur score, jamais au-dessus d'une ville nommée ; distances comptées depuis la commune demandée
Si une commune n'a pas sa carte : bandeau « … pas encore téléchargée » + téléchargement (VoltMissingMapBar)
Complément en ligne : éteint par défaut, sans service
```

## 3. Planificateur de recharges

`libs/ev` `TripPreparation` + glue `VoltTripPrep` (app). Ajouts : D4 (`UnreachableStop`, 3 passes), D7 (nouveau
plan sur l'itinéraire construit), D1 (`RouteCorridor` côté de la voie rapide, puis `StationAccess` : accès réel
calculé par `volt::ComputeAccess` sur un routeur dédié, via `RoutingManager::RequestVoltAccess` / JNI), D3, D5.
Contrôles regroupés dans `VoltStopChecks`.

## 4. Énergie

Inchangée depuis la 4.5.3 (`energy-2.1`, `PhysicsEnergyModel`). Ajout d'outils d'analyse (télémétrie des trajets,
`tools/volt/telemetry/energy_decomposition.py`).

## 5. Stabilité et diagnostic

Garde-fou de caméra dans `drape_frontend` (`UserEventStream`, `math::is_finite` car `-ffast-math`) ; `app_exit`
relie chaque fin anormale à son rapport ; chronologie de chaque calcul d'itinéraire dans la télémétrie.
