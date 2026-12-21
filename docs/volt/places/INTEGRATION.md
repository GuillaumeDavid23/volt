# VoltNav Places : contrat d'intégration avec l'application

Destinataire : fil Application (gestionnaire de téléchargements, manifeste, barre de recherche unique,
lecteur natif `libs/search/volt/places.cpp`). Places ne touche pas au code de l'application ; il produit les
packs et ce document.

**Packs de référence de l'Alpha 5 : q3g** (validée par Guillaume le 21/12/2026,
`/mnt/project-files/places/2026-12-21-q3g/alpha/`, code 2a925446, registre dans `registre/`, empreintes dans
`alpha/SHA256SUMS.txt`). q3f (`2026-12-20-q3f/`, 9051abce) reste gelée : référence historique et retour arrière.
Les évolutions suivantes vont dans une candidate q3h. Toute autre version citée ici (q2 à q3e) est historique.

Ce qui change pour le lecteur entre q3f et q3g : rien dans le schéma (meta.schema 2, mêmes tables) ; les alias
d'ids issus d'OSM sont dans la table `alias` de `places-osm` et non plus du cœur, et chaque cœur ne porte que les
alias de sa zone. Un favori ou un historique enregistré avec un id ancien se résout donc par `alias` du cœur, puis
`alias` de `places-osm` (ID_STABILITY.md) ; sans couche ODbL installée, garder la copie de la fiche.

## 1. Lecteur natif : changement minimal

- Accepter `meta.schema` 1 **ou** 2 (aujourd'hui `schema != kSchemaVersion` refuse le pack).
- Ignorer un pack dont `meta.kind` n'est pas `places` (le fichier `places-osm` a aussi une table `place` et la
  même `region` : sans ce filtre il remplacerait le cœur).
- Rien d'autre n'est obligatoire : toutes les tables et colonnes du schéma 1 sont présentes avec le même sens.
- `place.sid` = id stable `vn:FR-80:0001234`. À utiliser pour les favoris, l'historique et le dédoublonnage
  avec l'API. Un id fusionné est dans `alias(old, new)` (du cœur, ou de `places-osm` s'il vient d'OSM) :
  résolution et cas non résolus dans ID_STABILITY.md.

## 2. Ce qui s'ajoute quand l'application est prête (facultatif, dans cet ordre)

1. `commune` : pivot de ville, communes déléguées incluses (« intermarche hesdin » → Hesdin-la-Forêt).
2. `catword` + `category` : catégories multilingues (« bakery », « Bäckerei » → `food.bakery`).
3. `geo` (R-tree) : « boulangerie » autour d'une position ou le long d'un itinéraire sans balayer la table.
4. `place.status` et `flags` 16/64 : afficher `meta.possibly_closed_label` / `meta.stale_label`.
5. `charger_link` : services à pied d'une borne (`station` = `id_station_itinerance` du flux `chargers`).
6. Fichier `places-osm` : `attr` (`opening_hours`, `wheelchair`, `toilets`…) par `sid` du cœur, et
   `access` : naviguer vers le meilleur candidat (`max(conf)`) plutôt que vers le pin du lieu ; garder le pin
   en secours si aucun candidat. **Un candidat n'est jamais une entrée** : ne pas l'afficher comme « entrée
   voiture ». Un résultat Ok de `volt::ComputeAccess` (fil Maps) veut dire seulement « route atteignable à
   proximité », pas « entrée » ni « accès automobile ». Seconde campagne du fil Maps (20/12,
   `docs/volt/reviews/ACCES_DESTINATIONS_CAMPAGNE2.md`, 100 sites complexes relevés à la main) : l'entrée client
   est atteinte par les 4 directions depuis le pin dans 68 % des cas, depuis le candidat rang 1 dans 57 % ;
   **router vers le pin, pas vers le candidat rang 1** (les candidats « edge » sont souvent du mauvais côté du
   bâtiment, les `entrance` OSM souvent des portes piétonnes). Niveaux calculés sur le pin : « vérifiée »
   (corpus seulement), « probable » (juste à 76 % sur le corpus : à afficher comme probable, jamais comme sûr),
   « proche seulement » (0/13 juste : ne rien promettre). Voir aussi `attr.pin` (PACK_FORMAT §4) : ne pas router
   directement au pin quand il vaut `rue`, `commune` ou `douteuse`. Appel conseillé : au plus 24 appels par lot
   (≈ 0,24 s mesuré), résultat valable pour la version de cartes installée seulement (jamais figé dans le pack).
   Depuis le 20/12 soir : `attr.pin_on_road` (`roundabout` / `carriageway` / `median`) : ne pas dépasser le niveau
   « route atteignable à proximité » (sauf parkings et bornes pour `carriageway`), règle du fil Maps. Les arrivées depuis les 4 directions restent testées par le fil Maps.
   Depuis q3e : `attr.pin_check` (couche OSM) ou `attr.pin = douteuse` → pas de niveau « probable », message
   « position à vérifier » ; `attr.pin = releve_ortho` → router vers `attr.entrances` (relevées sur orthophoto
   IGN, niveau « relevée orthophoto », pas « vérifiée sur place »). Plus de porte de parking dans les packs :
   destination par défaut = le pin (mesure du fil Maps sur 3 corpus).
7. `place.status = 'moved'` : le lieu a déménagé, `attr.moved_to` donne le `sid` du nouveau lieu ; à montrer
   comme « a déménagé » et à classer après le nouveau.
8. `attr.pay_at_pump_24_7` (carburant) : paiement par carte à la pompe 24 h/24 d'après le registre ; ce n'est
   pas l'horaire de la boutique.

## 3. Contrat de données (proposition)

- Type `places` : inchangé (`places-FR-80`, `mwm` obligatoire, `source_date`, licences dans `meta`).
- **Nouveau type `places-osm`** : `places-osm-FR-80`, licence `odbl-1.0`, `meta.requires = ["places/FR-80"]`,
  facultatif. Le gestionnaire le propose avec le cœur et le supprime avec lui.
- Ni BAN ni IRVE brute dans les packs Places (flux `addresses` et `chargers`).

## 4. Recherche unique et dédoublonnage

- Clé de dédoublonnage Places ↔ API : `sid`. Places ↔ OM : nom plié + distance, comme les règles de fusion
  actuelles de l'Alpha 5 ; la table `ref` donne aussi l'id OSM pour les lieux rattachés (`places-osm`, table
  `link`), ce qui permet un dédoublonnage exact avec les objets OM.
- Places ↔ BAN : un lieu n'est jamais une adresse ; si l'utilisateur tape une adresse, BAN passe devant.

## 5. Publication

- Packs livrés dans `/mnt/project-files/places/<date>/` avec `SHA256SUMS.txt` et le registre des ids.
- Avant signature : `python3 -m voltplaces.validate <dossier> --previous <version publiée>
  --corpus bench/corpus_manual.tsv` doit renvoyer 0 (intégrité, méta, ids uniques, ±15 % de lieux,
  ids disparus sans alias ≤ 15 %, top 5 ≥ 80 %).
- Le registre `registry-<date>.sqlite` n'est pas distribué mais doit être sauvegardé à chaque version.

## 6. Bancs à passer côté natif

`tools/volt/places/bench/corpus_manual.tsv` (25 scénarios à la main) et `corpus_osm.tsv` (312), mêmes
colonnes que `tools/volt/search_bench/scenarios.tsv` plus `expected_cat`. Le champ `note` peut contenir
`alt:lat,lon|lat,lon` : autres réponses également justes (autres magasins de la marque dans la ville nommée).
À mesurer : OM seul, puis OM + packs.
