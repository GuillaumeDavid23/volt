# Charger relay (IRVE dynamique)

`chargers_relay.py` reads the national file of charger states every 3 minutes and publishes one small file for the
whole country, read the same way on Android and iOS. Standard library only.

## What the app downloads
- `chargers-FR.json` (index): `format` = `volt-chargers-1`, `file`, `size`, `sha256`, `produced_s`, `newest_s` (newest report
  of the source), `stations`, `attribution`.
- `chargers-FR-<produced_s>.tsv.gz`, immutable, about 300 kB: line 1 `#volt-chargers-1<TAB>produced_s=…`, line 2 the
  column names, then one station per line: `station` (id of the app's pack), number of points `free occupied out
  unknown`, the same for the points of 50 kW or more (`fast_…`), `changed_min` (last change of a point),
  `network_min` (last news of the network) and `fast_changed_min` (last change of a fast point), as ages in minutes
  when the file was made. The app shows both ages: « dernier changement il y a 3 h · réseau actualisé il y a 2 min ».
- The app asks only while a trip with charges is on screen or driven, at most every 5 minutes. It sends no position,
  destination, station or identifier. Without the relay it says « disponibilité inconnue » and offers the national
  file on demand, as before.
- Whatever the network does, the driver has an answer within 45 s: 10 s for the relay, the rest for the national file.
  A file older than the one already read is ignored; a relay file of more than 15 minutes is not enough for a driver who
  asks, and the national file is tried. Without a network nothing is asked; the first look once it is back asks at once
  if the last download had failed.

## What the source says and does not say (measured on 28/12/2026)
- 142,873 rows, 126,458 points, 178 operator prefixes, 10.5 MB (1.9 MB compressed).
- The time of a point is its last **change**, not its last check: a charger free since the morning is normal. Between
  two files 3 minutes apart, 996 points had changed and 1 had changed state without a new time; changes were
  published 1.6 minutes late (median). So an old state can be believed as long as its network still reports, and
  that is what `network_min` carries.
- 35,861 rows give a time without an offset: it is Paris time (points published twice differ by exactly one hour from
  their UTC row), and that source was about 70 minutes late. Read as UTC they would look an hour fresher.
- Of the 11,401 fast stations of the app's pack, 9,553 have a state and 8,143 have a network heard in the last 15
  minutes.

## Rules kept by the relay
- A free or occupied state that has not changed for 48 h becomes unknown, even on an active network; an occupied fast
  plug after 6 h. « Out of service » stays, so that a charger broken for long is not proposed again. On 28/12/2026 the
  48 h limit turned 158 of the 7,071 fast stations with a free plug into stations without one. Networks silent for a
  day are left out. Points that nobody reports on count as unknown, never as absent.
- Two reports of the same point and the same time that disagree make it unknown (31 points of 142,000 on 29/12/2026).
- A download that fails, or that loses half of the stations, publishes nothing: the last file grows old and the app
  stops believing it (age of the network over 15 minutes).
- No archive (3 files, an hour at most) and no access log.

## Run
    python3 chargers_relay_test.py
    python3 -I chargers_relay.py once --out /tmp/chargers/out --state /tmp/chargers/state
    python3 -I chargers_relay.py check --out /tmp/chargers/out      # 0 OK, 1 warning, 2 failure

`check` fails when the file is not renewed for 15 minutes, and also when the source itself is frozen (its newest report
is an hour old; warning after 30 minutes): the relay then goes on making new files of old states. From outside, the
same two ages are `produced_s` and `newest_s` of the index.

Server: `deploy.sh install`, then import `chargers.caddy` in the site block and reload Caddy; check
`https://volt.hexoria.fr/bornes/chargers-FR.json`. Back: `deploy.sh rollback`, and remove the import. The page
« Confidentialité » of the site must say that the relay is asked automatically before a version of the app that does
it is given out.
