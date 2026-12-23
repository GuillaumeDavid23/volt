# One stable search list, local then online (audit of 23/12)

Guillaume, 23/12 8:51 Paris: one list without a technical split, first results at once, online enrichment without
flicker or jumps, coherent dedup and order, a list that does not move under the finger, old requests cancelled,
offline as natural as online. Audited on the frozen campaign commit `636e5db0` (no search change up to
gm7j0x `1f242656`). Static reading of the code: nothing below was watched on a phone.

## 1. What is already there

| Need | Where | State |
|---|---|---|
| One list | `SearchFragment.completeOnline` appends online rows to the same adapter, same row layout | done, no header or split |
| First results at once | `Processor` → `Emitter::EmitMergedOnly`: Places packs, addresses and national communes before any map is read | done |
| Old requests ignored | `onResultsUpdate` drops another timestamp or a text that no longer fits (`SearchThrottle.resultsFit`, FB-024); `VoltOnlineSearch.cancel()` on each keystroke, generation counter | done |
| Rows kept while typing on | `SearchAdapter.narrowTo` keeps the rows that still fit until the new results | done |
| Never another place than the row touched | `SearchEngine.selectShownResult(index, result)` selects by identity | done for the row bound at click time |
| Dedup | C++ `MergePlaces`: a place close in name within 100 m of a map result is dropped; `SearchDedup.dropKnown`: online result already in the list (same name within 100 m, same house number within 30 m) | done |
| Offline | online complement off by default (`volt_online_search`), and no VoltNav service exists: Alpha 6 searches offline only | done, by construction |

So in Alpha 6 nothing comes from the Internet unless a tester sets the prototype service. The successive
appearance and reordering seen earlier come from the **local** engine itself: it emits several batches per
query (offline packs first, then each batch of map results, re-merged every time).

## 2. What is missing

1. **Each batch replaces the whole list** (`SearchAdapter.refreshData` → `notifyDataSetChanged`). A map result that
   ranks above a Places row is inserted ahead of it, so rows already read move down; the whole list is rebound
   (flash), and the scroll position is not protected.
2. **Nothing holds the list under the finger.** A batch that arrives between touch-down and touch-up rebinds the
   rows: the click then reaches the row now at that position, which may not be the one the user saw.
3. **Online rows are only appended at the end**, after the local search has ended and only when it answered
   poorly. That is stable, but it is a policy, not a ranking; there is no common score between sources.
4. No measure exists of how often a shown row moves, and no test covers the timing cases.

## 3. Correction for the second Alpha 6 commit

Model in `libs/ev` (pure Kotlin, shared with iOS): `fr.hexoria.volt.ev.search.StableResults`, with its rules:

- a batch of an older search is ignored, local or online;
- the first batch waits at most 120 ms for the next one (the packs answer first, the maps a few tens of ms
  later), then is shown; the last batch is shown at once;
- online rows go after the local ones, without what the list already has (`SearchDedup`), and never move a local
  row;
- until the engine's last batch, nothing shown moves or goes: shown rows keep their order (with their newest data)
  and new rows come below; the last batch applies the engine's order once (an empty or partial batch blanked the
  list on the emulator on 23/12, and rows were reordered three times while typing). No row is pinned against the
  last batch: pinning the first 3 rows after 300 ms put the town « abbeville » 4th on the phone (23/12), behind
  shops from the packs that answered before the maps, while the engine ranks it first;
- rows of the shorter text that the new search does not give go below what it found at its first batch with rows
  (« AB Pêche » for « abbe » stayed first until the end, emulator 23/12);
- before the end, a shown row stays in place when the engine gives the same place under another row: same key, else
  `SearchDedup.same`, else the only row of the same name within 1 km (a Places commune and the map's town lie a few
  hundred metres apart); with two namesakes nearby, none stands for it;
- the skeleton stays until rows are shown, since the first batch may be held (an empty screen of 133 ms appeared
  between them);
- while the finger is on the list, nothing changes; the latest state is applied on release;
- `rowAt(index)` gives the row shown, so a touch selects what the user saw.

JVM tests (`StableResultsTest`): late online answer, answers of a replaced query, duplicates across sources and
batches (same place, same and different house numbers), the row under the finger during an update, the first hold
and the engine's last order, offline and narrowing, empty and partial batches, the town arriving with the maps after
the packs' shops (« abbeville », phone 23/12). The 120 ms first hold is a starting value, not measured yet.

Wiring in the app (`fr.hexoria.volt.app.search.VoltSearchList`, hooks in `SearchFragment.java` and
`SearchAdapter.java`; compiled and style-checked, not yet run on an emulator or a phone):

1. Each engine batch (`refreshSearchResults`) goes to `onLocal(…, last = false)`, the end of the search to
   `onLocal(…, last = true)`, the online callback to `onOnline` with the generation of the search that asked; a
   120 ms main-thread timer calls `tick`. A new search starts a new generation and keeps the rows still shown
   after `narrowTo`. Row key: the Java `SearchResult` carries no feature id, so type, folded name, folded
   suggestion and position rounded to about 10 m.
2. `SearchAdapter.submit` applies `DiffUtil` on that key instead of `notifyDataSetChanged`. The list has no item
   animator: the default one fades removed rows out before the new ones fade in, which showed an empty list for
   about 120 ms when rows were replaced (emulator, 23/12).
3. An `OnItemTouchListener` holds the list from ACTION_DOWN and releases it after the click that UP may start;
   dragging and flinging hold it too. A click takes the row's current position: an online row goes to
   `VoltOnlineSearch.show`, a local one to `selectShownResult` with its index in the engine's latest results,
   found by identity.
4. Not done: counting, per query, the rows that moved after being shown in the search quality meter.

Campaign checks (emulator, then phone): type « abbeville » at 150 ms per letter and record the screen; a tap on
the 2nd row while results arrive opens that row; changing the text while the online prototype is slowed to 2 s
never shows its old answer; airplane mode gives the same list without a waiting state; the e2e corpus and the
review scenarios keep their ranks.
