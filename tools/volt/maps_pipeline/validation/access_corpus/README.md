# Corpus d'accès automobile (100 établissements complexes, 80/62)

- `corpus.tsv` : id Places q2 (2026-12-20), groupe, nom, catégorie, département, ville, pin.
- `corpus_verified.tsv` : relevé manuel (20/12/2026) sur orthophoto IGN (Licence Ouverte,
  data.geopf.fr) + surcouche OSM, rendue par `access/render_site.py` (260 m, grille de 13 m,
  lettres ouest→est, chiffres nord→sud, centrée sur le pin). Codes : `client:`, `client?:`,
  `livraison:`, `pieton:`, `prive:`, `urbain:` (commerce sans parking : arrivée = rue en
  façade), `incertain:` ; statuts `pin_faux`, `non_identifie`, `pas_client`.
  Confiance haute / moyenne / basse. Vérification au bureau, pas sur le terrain.
- `corpus_entrances.tsv` : les mêmes entrées en WGS84 (`access/corpus_entrances.py`).

Ne pas utiliser ce corpus pour régler des seuils : il sert à mesurer.
Rapport : `docs/volt/reviews/ACCES_DESTINATIONS_CAMPAGNE2.md`.
