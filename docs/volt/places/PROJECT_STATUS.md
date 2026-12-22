# VoltNav Places : état d'avancement

Mis à jour le 20/12/2026, 20h35 (heure de Paris). Niveaux : **fait** (code + tests unitaires ou banc sur données
réelles), **écrit** (code sans mesure complète), **prévu**. Rien n'est validé sur téléphone, en voiture ni dans
Android Auto.

| Priorité | Sujet | État | Preuve |
|---|---|---|---|
| P0 | Audit, architecture, contrat avec le fil Application | fait | [ARCHITECTURE.md](ARCHITECTURE.md), [INTEGRATION.md](INTEGRATION.md) |
| P0 | Sources et licences | fait (4 points à confirmer avant diffusion publique) | [SOURCES.md](SOURCES.md), [LICENSES.md](LICENSES.md) |
| P1 | Collecte réelle 80/62 | fait | Overture, SIRENE, carburants, IRVE, IGN, annuaire service-public, OSM du 16-20/12 ; `fetch_sources.sh` + `prepare.py` |
| P2 | Normalisation, rapprochement, ids stables | fait | 24 tests ; 2e itération qualité : enseigne d'abord, entrepôts et sièges sans public écartés, fermetures datées, déménagements, doublons d'enregistrement |
| P3 | Packs schéma 2 FR-80, FR-62 + couche ODbL (OSM, horaires La Poste) | fait | **référence q3g** (21/12) : `/mnt/project-files/places/2026-12-21-q3g/alpha/` (2a925446) ; q3f gelée = retour arrière ; q2 à q3e = historique ; suivante = q3h, [PACK_FORMAT.md](PACK_FORMAT.md) |
| P3 | Garde-fou de publication | fait | `voltplaces/validate.py` |
| P4 | Recherche locale (moteur de référence Python) | fait, objectifs pas atteints | corpus gelé 534 : 82,4 % en tête, 91,6 % top 5, 93,1 % trouvés (objectif 90 / 98 / 99) ; générique 89 / 97 / 97 % ; [BENCHMARKS.md](BENCHMARKS.md) § 2 ter |
| P4 | Recherche locale native sur le téléphone | intégrée par le fil Application | banc natif du fil Application |
| P5 | API complémentaire | écrit, non déployé | [API.md](API.md), `server/` |
| P6 | Accès voiture | candidats faits ; jonction au réseau mesurée par le fil Maps (97-100 % au rang 1) | candidats ≠ entrées validées ; validation à refaire à chaque version de cartes |
| P7 | Recherche sur itinéraire | écrit | couloir, « dans 100 km », « ouvert à mon arrivée » |
| P8 | Services autour des bornes | écrit | `charger_link` (vol d'oiseau, 3 bornes max) |
| P9 | France | préparé, rien lancé | registre par zone fait ; 1 h à 1 h 30 sur le PC en 4 lots ; [FRANCE_INDUSTRIALISATION.md](FRANCE_INDUSTRIALISATION.md) |

## Limites connues

- Horaires : 12,1 % des lieux (mairies 85 %, pharmacies 60 %, bureaux de poste 59 %, carburant 40 %,
  supermarchés 30 %, restauration rapide 6 %, hôtels 0,5 %). La Poste intégrée (ODbL, couche séparée) ;
  AllThePlaces suspendu (LICENSES.md § 5). Aucun horaire n'est déduit.
- AllThePlaces via Overture : 2,4 % des lieux n'ont que cette source ; décision (a/b/c) attendue.
- Recherche : rappel insuffisant sur les parcs, aires, parkings et services publics sans nom commercial dans le
  cœur ; les fautes de frappe coûtent 15 points en cœur seul.
- Marques : 110 dans `data/brands.tsv` ; Name Suggestion Index à brancher pour l'Europe.

## Prochaines étapes

1. Rappel : catégories sans nom (parkings, aires, toilettes) depuis la base nationale des lieux de stationnement
   et la BPE ; rang des résultats avec fautes.
2. Horaires : décision sur La Poste (ODbL) et AllThePlaces ; DATAtourisme région par région pour la France.
3. Accès : validation par `ComputeAccess` au moment de la génération, avec la version de cartes publiée.
4. France : registre par zone, génération par lots sur le PC après la génération des cartes.
