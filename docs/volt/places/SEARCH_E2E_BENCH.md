# End-to-end search bench (Alpha 6, testers' phones)

Guillaume, 22/12: measure the whole time from the user's typing to the results shown, with several regions
installed, searches of 2-3 characters, rapid typing, typos, national searches, low-resource phones and the
cancellation of stale searches. This file gives the corpus and the runs. The Application thread runs them
(volt_search_bench, then the grouped emulator campaign). Nothing here is a measurement yet. Protocol validated
by Guillaume on 22/12 at 19:10 Paris, with p50/p95/p99, memory and the check of stale-search cancellation added.

## 1. Corpus

`/mnt/project-files/places/corpus/e2e/e2e_search.tsv` (SHA-256 in `SHA256SUMS.txt`), built by
`tools/volt/places/bench/make_e2e_corpus.py` with a fixed seed from the national index, the q3g FR-80 and FR-62
packs. It is in the bench's 11-column format. It adds what the dev corpus (`dev_80_62.tsv`) does not already
cover. The dev corpus has names, typos (`nom_faute`), brands, categories and "around" searches. The holdout
corpus is only read to leave out its targets.

| Family | Rows | What it checks |
|---|---|---|
| `court` | 21 | Final queries of 2-3 letters with one right answer: the unique communes of 2 000+ inhabitants (Pau, Gap, Dax, Eu…), searched from Abbeville |
| `latence` | 40 | The 2- and 3-letter prefixes that start the most inhabitants of 80 and 62 ("sa", "ca", "ami"…). They have no single right answer, so only the time to the first list counts (expected `-`, radius 20,000 km) |
| `national` | 40 | Unique communes of 5 000+ inhabitants outside 80 and 62, drawn by population: the national index alone |
| `frontiere` | 50 | A place of the other department's pack, 5-20 km away, searched from the nearest town of 2 000+ on this side (25 each way) |

## 2. Runs (desktop, volt_search_bench)

Same binary and the same cartes for every run; packs from `/mnt/project-files/places/` (q3g). One core
(`taskset -c 0`) stands in for a mid-range phone. The bench has no CPU throttling: the emulator (§3) does that.

| Run | Packs | Options | Reported |
|---|---|---|---|
| R1 base | 80 + 62 | `--typing --keystroke_ms=150` on dev + e2e | p50/p95/p99 of the first list, the right result in the top 5, the stable list and the end; right first result; `RESOURCES max_rss_mb`; `STALE` |
| R2 rapid typing | 80 + 62 | `--keystroke_ms=80`, then `=300` | same; 80 ms is a fast typist, 300 ms a slow one |
| R3 correction | 80 + 62 | `--keystroke_ms=150 --backspace=3` | time to the list after the last deletion; stale lists shown |
| R4 paste | 80 + 62 | `--keystroke_ms=150 --paste` | one-shot query (history, voice) |
| R5 cold | 80 + 62 | `--typing` without `--warm`, first run after start | first search after opening |
| R6 several regions | 80 + 62 + the 11 of corpus 7 + the 12 of corpus 8 (25 packs) | R1 options | slope from 2 to 25 packs; the targets stay in 80 and 62 |

Every run reports, on the lines the bench already prints: `AFTER_LAST_KEYSTROKE` p50/p95/p99 (first, relevant_top5,
stable, end), `RESOURCES max_rss_mb` (peak memory of the process, maps and packs included: compare R1 and R6 for the
cost of the packs) and, since gm7j0x patch 0003 (`/mnt/project-files/alpha6/packs-atomic/`), `STALE
late_after_cancel N out_of_order N`: batches an older search delivered after its cancellation, or after the next
search delivered its own. Those are lists the app would show for a text already changed; both must be 0, and the
cancellations are counted on the `KEYSTROKES` line.

Corpus 8 packs are used here only as load, never to tune or read results on their departments
(its targets are not drawn yet).

Accept: `STALE` 0 and 0 in every run; peak memory of R6 at most R1 + 150 MB (proposed); no right first result lost between 2 and 25 packs; p95 to the first list ≤ 400 ms at 150 ms per
character on one core (proposed threshold: the Alpha 5 measurements were 285-768 ms p95 depending on the cancellation, see ALPHA5_FINAL/EXPERIENCES_RECHERCHE.md); for `national`, the commune first in 38/40 or
better. A failure is reported with its row id, never by changing the corpus.

## 3. Grouped emulator campaign (Application thread's queue, no extra campaign)

One AVD with 2 cores and 2 GB of RAM (Android 14, x86_64), the Alpha 6 APK, packs 80 + 62 imported through the
normal import, then the 25 packs. On the search screen, 20 rows of the corpus (5 per family) typed by
`adb shell input text` one character at a time at 150 ms, then 80 ms. Measured from the app's log: time from the
last keystroke to the first list displayed (p50/p95/p99 over the 40 typed rows), whether a list from an older
prefix is shown after a newer one (stale, must be 0), and the app's memory (`adb shell dumpsys meminfo` total PSS
before the first search and after the last). Captures of 3 rows. The emulator is not a phone: results are labelled "émulateur 2 cœurs", and the
testers' phones give the real figures through the `search_quality` event (first-result and total delays,
no text).

## Scénarios de la revue indépendante du 22/12

`tools/volt/places/bench/review_scenarios_e2e.tsv` (6 lignes, à part du corpus de 151 lignes, dont l'empreinte ne
change pas) : Lille (hors packs), Abbeville, « Abeville » (faute, correction explicite), une adresse numérotée BAN,
l'Intermarché de Doullens (un doublon périmé à 940 m ne doit pas passer devant) et « carrefour bordeaux » (hors
données installées : aucun lieu, message dédié). Pour chacun : délai jusqu'au premier résultat et rang de la cible
dans les 3 premiers, en mode R1 (150 ms par caractère), dans la campagne commune.

Couche interrompue : couper l'installation entre le cœur et la couche OSM (arrêt forcé de l'app), relancer :
`DataPackTransaction.recover()` doit remettre la paire précédente, « Abbeville » doit rester trouvé et aucune couche
d'une autre version que son cœur ne doit être chargée (règle `PlacesIndex::LoadDirectory`).
