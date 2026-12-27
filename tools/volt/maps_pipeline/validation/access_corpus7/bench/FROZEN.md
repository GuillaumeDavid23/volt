# Entrée gelée du banc corpus 7

Construite le 21/12/2026 sans lire aucun résultat de routage du corpus 7.

- `cand.tsv` : 2 770 candidats pour 400 sites.
  - `pin` (400) : position du corpus, identique en q3g et q3h.
  - `access` (1 878) et `restreint` (43) : couche d'accès q3h gelée par Places, `/mnt/project-files/places/corpus7-base/acces-q3h/lot_access.tsv`. La colonne confidence porte `conf`. SHA256SUMS.txt de ce dossier : ffeb1d861981cd6b6ed23cfe92a0591bf7bd85f92430cc02043d786677fa25d3.
  - `survey` (449) : accès relevés (client, client?, urbain) de `corpus7_entrances.tsv`, utilisés pour les variantes C et D seulement.
- Départs : centrés sur le premier accès client relevé, sinon client?, sinon urbain, sinon le pin.
- Règle B = R (PREREG) : seuil 0,8 sur `access` seulement. Aucun accès q3h n'atteint 0,8 (calibration C6), donc B = A' attendu.
- Mesure : `tools/volt/maps_pipeline/pc/reach_corpus7.sh` sur les cartes France 261220 validées, une seule fois.
