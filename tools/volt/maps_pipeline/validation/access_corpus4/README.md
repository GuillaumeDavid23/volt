# Corpus d'accès n° 4 (indépendant)

50 lieux Places q3f alpha (Somme, Pas-de-Calais), tirés par `access/sample_corpus.py --seed 20261223`
(mêmes quotas que les corpus 2 et 3, à plus de 300 m des sites des corpus 1 à 3). Relevés à
l'orthophoto IGN (BD ORTHO, Licence Ouverte 2.0) avant toute mesure. Protocole écrit avant le
tirage dans `PREREG.txt` : pin seul, critère strict et critère v2 (`--aisle_counts_as_parking`).

- `corpus4.tsv` : lieux tirés ; `corpus4_verified.tsv` : entrées relevées (grille 13 m de
  `render_site.py`), statut `pin_faux` / `non_identifie` / `pas_client`, confiance, notes ;
  `corpus4_entrances.tsv` : entrées en coordonnées.

Relevé au bureau, pas sur le terrain. A servi une fois (rapport ACCES_DESTINATIONS_CAMPAGNE2.md §12,
strict 32/41, v2 33/41) : ne plus s'en servir pour régler.
