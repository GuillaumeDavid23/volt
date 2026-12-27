# Corpus d'accès n° 2 (indépendant)

50 lieux Places q3b (Somme, Pas-de-Calais) tirés au hasard (graine 20261221, quotas par
catégorie), relevés à l'orthophoto IGN (Licence Ouverte) avant toute mesure.

- `corpus2.tsv` : lieux tirés (id, nom, catégorie, coordonnées du pin).
- `corpus2_verified.tsv` : entrées relevées (cellules de la grille 13 m de
  `render_site.py`), confiance, notes ; `pin_faux` / `non identifié` signalés.
- `corpus2_entrances.tsv` : entrées converties en coordonnées (`corpus_entrances.py`).

Relevé au bureau, pas sur le terrain. Ne pas s'en servir pour régler une règle : il a
servi deux fois (rapport ACCES_DESTINATIONS_CAMPAGNE2.md §10 et §11).
