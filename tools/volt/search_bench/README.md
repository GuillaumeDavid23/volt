# Banc d'essai de la recherche (Somme / Pas-de-Calais)

83 recherches réelles (77 d'origine, puis cuisines et abréviations) rejouées sur le moteur hors ligne, comme l'app les envoie : position de l'utilisateur, zone affichée de 10 km autour, requête tapée sans espace final, langue `fr`.

- `scenarios.tsv` : une requête par ligne (identifiant, type, requête, position de l'utilisateur, nom attendu, position attendue, rayon de tolérance, note). Positions relevées dans OpenStreetMap le 16/12/2026. `-` = nom quelconque.
- `run.sh <dossier de build> [dossier des cartes]` : télécharge les cartes 261110 (Somme, Pas-de-Calais, World, WorldCoasts, environ 200 Mo) si elles manquent, compile `volt_search_bench` et affiche le rang du lieu attendu (`-` = absent des 30 résultats) et les 5 premiers résultats.
- `results-261110-baseline.txt` : mesure de référence sur `ad48bc9f` (Alpha 1) ; `results-261110-r1-cuisine.txt` puis `results-261110-st-saint.txt` : après chaque correctif du moteur.

Compilation de bureau, une seule fois : voir `docs/volt/BUILD.md` ou la mémoire du projet (`cmake --preset debug -B build-claude -DCMAKE_BUILD_TYPE=Release -DSKIP_QT_GUI=ON`, puis `cmake --build build-claude --target volt_search_bench`). Rien de ce banc n'entre dans l'APK.

Pour mesurer une modification du moteur : relancer `run.sh`, comparer la ligne `TOTAL` et les lignes dont le rang change avec `results-261110-baseline.txt`.

## Frappe en temps réel (`--typing --keystroke_ms=N`)

Simule une personne qui tape un caractère toutes les N ms, avec le lancement de l'application : attente de 200 ms
(400 après un mot d'une lettre, `SearchRefine.debounceMs`), pas de recherche sous 2 caractères significatifs,
recherche en cours gardée au moins 800 ms (`SearchThrottle`), puis annulée par la suivante. Les temps sont comptés
**depuis la dernière frappe** : `first` (première liste), `relevant_top5` (le lieu attendu dans les 5 premiers),
`stable` (les 5 premiers dans leur ordre final), `end`. `--paste` : la requête arrive d'un coup (collage, voix,
historique). `--backspace=K` : puis K effacements, un par frappe. `--warm` reste valable. La recherche pendant le
guidage (routeur actif) ne se simule pas ici : à mesurer sur l'appareil.
