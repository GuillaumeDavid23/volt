# Banc d'essai de la recherche (Somme / Pas-de-Calais)

77 recherches réelles rejouées sur le moteur hors ligne, comme l'app les envoie : position de l'utilisateur, zone affichée de 10 km autour, requête tapée sans espace final, langue `fr`.

- `scenarios.tsv` : une requête par ligne (identifiant, type, requête, position de l'utilisateur, nom attendu, position attendue, rayon de tolérance, note). Positions relevées dans OpenStreetMap le 16/12/2026. `-` = nom quelconque.
- `run.sh <dossier de build> [dossier des cartes]` : télécharge les cartes 261110 (Somme, Pas-de-Calais, World, WorldCoasts, environ 200 Mo) si elles manquent, compile `volt_search_bench` et affiche le rang du lieu attendu (`-` = absent des 30 résultats) et les 5 premiers résultats.
- `results-261110-baseline.txt` : mesure de référence sur `ad48bc9f` (Alpha 1).

Compilation de bureau, une seule fois : voir `docs/volt/BUILD.md` ou la mémoire du projet (`cmake --preset debug -B build-claude -DCMAKE_BUILD_TYPE=Release -DSKIP_QT_GUI=ON`, puis `cmake --build build-claude --target volt_search_bench`). Rien de ce banc n'entre dans l'APK.

Pour mesurer une modification du moteur : relancer `run.sh`, comparer la ligne `TOTAL` et les lignes dont le rang change avec `results-261110-baseline.txt`.
