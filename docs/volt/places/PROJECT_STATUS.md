# VoltNav Places : état d'avancement

Mis à jour le 20/12/2026, 18h40 (heure de Paris). Niveaux : **fait** (code + tests unitaires ou banc sur données
réelles), **écrit** (code sans mesure complète), **prévu**. Rien n'est validé sur téléphone, en voiture ni dans
Android Auto.

| Priorité | Sujet | État | Preuve |
|---|---|---|---|
| P0 | Audit, architecture, contrat avec le fil Application | fait | [ARCHITECTURE.md](ARCHITECTURE.md), [INTEGRATION.md](INTEGRATION.md) |
| P0 | Sources et licences | fait (4 points à confirmer avant diffusion publique) | [SOURCES.md](SOURCES.md), [LICENSES.md](LICENSES.md) |
| P1 | Collecte réelle 80/62 | fait | Overture, SIRENE, carburants, IRVE, IGN, OSM du 16-20/12 |
| P2 | Normalisation, rapprochement, ids stables | fait | 21 tests ; 2 générations : 56 647/56 647 ids identiques |
| P3 | Packs schéma 2 FR-80, FR-62 + couche ODbL | fait | `/mnt/project-files/places/2026-12-20/`, [PACK_FORMAT.md](PACK_FORMAT.md) |
| P3 | Garde-fou de publication | fait | `voltplaces/validate.py` |
| P4 | Recherche locale (moteur de référence Python) | fait | 96 % top 5 (25 scénarios à la main), 84 % (312 requêtes), [BENCHMARKS.md](BENCHMARKS.md) |
| P4 | Recherche locale native sur le téléphone | à faire par le fil Application | lecteur C++ : accepter le schéma 2 |
| P5 | API complémentaire | écrit, non déployé | [API.md](API.md), `server/` |
| P6 | Accès voiture | fait (1re version) | 99,5 % des lieux avec un candidat, 78-83 % ≥ 0,6 ; non vérifié sur le terrain |
| P7 | Recherche sur itinéraire | écrit | couloir, « dans 100 km », « ouvert à mon arrivée » ; détour routier réel = rappel du routeur de l'app |
| P8 | Services autour des bornes | écrit | `charger_link` (vol d'oiseau), filtre « près d'une borne » ; distance à pied réelle prévue |
| P9 | France | prévu | estimation 0,7-1,0 Go gzip (cœur), génération par région sur le PC |

## Limites connues

- Horaires : 10-12 % des lieux (OSM et carburants seulement). Prochaines sources : annuaire service-public,
  DATAtourisme (compte diffuseur à créer avec Guillaume).
- Doublons Foursquare périmés (ex. Intermarché Doullens à 940 m) : non fusionnés exprès, rang abaissé à étudier.
- Recherche avec fautes : 200-500 ms dans le moteur Python (trigrammes) ; mesure native à faire.
- Marques : 110 dans `data/brands.tsv` ; Name Suggestion Index à brancher pour l'Europe.
- Détour routier réel et distance à pied : dépendent du routeur de l'application (interface prévue, pas branchée).

## Prochaines étapes

1. Script de préparation reproductible des sources (`prepare.py`) et vérification quotidienne des sources.
2. Annuaire service-public (mairies, services publics, horaires).
3. Mesures natives avec le fil Application ; comparaison avec la recherche OM.
4. Génération France complète sur le PC (quand la file du PC le permet), puis estimation remplacée par la mesure.
