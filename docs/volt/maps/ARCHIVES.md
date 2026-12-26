# Map archives and stable references

Why: a section added later (volt_tags, a pack, a closure list) needs the OSM data and the feature ids of the
maps it is added to. Feature ids change at every generation; OSM ids do not.

## What is kept, where

| Place | Keeps | Why |
|---|---|---|
| PC (work dir) | the run in progress: `osm/source.o5m`, `staging/<v>/`, `staging/sources-<v>/` | generation |
| VPS | `releases/current` and the previous release (`keep_releases: 2`) | serve and roll back |
| NAS (`archive_target`) | every published version: `<v>/` (maps as published) and `<v>/sources/` | history, later sections |

`<v>/sources/` holds `source.o5m` with its SHA-256, `<Region>.mwm.osm2ft.xz` (feature id to OSM id, 2.5 MB for
the Somme instead of 22.8 MB), `<Region>.poly` and `field_check/<Region>.tsv`. `voltmaps.archive()` copies it
after the publication; a failed copy never blocks the publication. The NAS keeps the history so the VPS does
not have to.

## Restoring and adding a section

1. Copy `<v>/` and `<v>/sources/` from the NAS, check `sha256sum -c source.o5m.sha256`.
2. `xz -d <Region>.mwm.osm2ft.xz`, then put the `.osm2ft` beside the `.mwm`.
3. `osmium extract -s complete_ways -p <Region>.poly source.o5m -o zone.o5m`.
4. `generator_tool --data_path=<dir> --output=<Region> --volt_tags_o5m=zone.o5m --make_volt_osm_ids`.
5. `field_check.py --osm zone.o5m --mwm <Region>.mwm` and `check_release.py`.

Tested on the Somme, 26/12: the decompressed `.osm2ft` is identical, and the sections rebuilt from the archive are
byte-identical (the whole `.mwm` too). The maps change, so the diffs and the manifest are made again.

## OSM ways split, merged or deleted between two generations

Rule (the rebuild tools follow it; the node fallback is not written yet): nothing is carried from one map version
to the next by feature id. Every per-version file (packs, closures, lane data) is rebuilt for each version from
stable references against the new extract and its `.osm2ft`:

- a way: its OSM id, and the ids and coordinates of its end nodes;
- a node: its OSM id and coordinates.

Cases:

- **Split way (OSM)**: the reference names the old way id, now on one of the parts only. The node ids still
  exist: the rebuild must find the part by the nodes and log the change. Never guessed when a node is gone.
- **Road split by the generator** (one way, several features): `feature_to_osm` names one feature only; each part
  carries `osm_way=<id>` in `volt_tags`, so all of them are found (186 roads in the Somme).
- **Merged ways**: the surviving id is used; the nodes find it if the old id is gone.
- **Deleted way or node**: the reference is dropped and reported, never moved to the nearest road.

The rebuild report must list what was found by id, found by nodes, and dropped, so a reviewer sees each change.
