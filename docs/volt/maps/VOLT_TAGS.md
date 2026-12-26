# volt_tags and feature_to_osm map sections (prototype)

Two optional sections a VoltNav map can carry. An app that does not know them never opens them: the routes of an
older engine are identical on a map with and without them (Somme prototype, 3 trips, same distance).

They are written on a finished map, without rebuilding it, from the map's `.osm2ft` and the OpenStreetMap extract it
was built from:

    generator_tool --data_path=<dir> --user_resource_path=data --output=<Region> \
      --volt_tags_o5m=<extract.o5m> --make_volt_osm_ids

## volt_tags

Raw OpenStreetMap values, never interpreted at generation time, so a later app can use a field without a new map.
Reader: `indexer::VoltTags::Load(FilesContainerR)` (`libs/indexer/volt_tags.hpp`).

- Road features (ways with `highway`): every key containing `lanes` (`lanes`, `turn:lanes*`, `destination:lanes`,
  `change:lanes*`, `psv:lanes`, `hov:lanes`, `lanes:psv`, `bicycle:lanes`...), `destination*`, `junction:ref`,
  `placement*`, `change`, `width*`, `lane_markings`, `layer`, vehicle size limits (`maxheight`, `maxweight`,
  `maxwidth`, `maxlength`, `maxaxleload`, `hgv*`), `maxspeed:*`, `source:maxspeed`, `surface`, `smoothness`,
  `tracktype`, `incline`, `lit`, `shoulder*`, `overtaking*`, `motorroad`, `seasonal`, `winter_service`, access
  `*:conditional`. `GetFeatureTag(featureId, key)`.
- Relations `type=connectivity` and `type=destination_sign`: on each feature of the `from` way, key
  `connectivity:r<id>` or `destination_sign:r<id>`, value `to=w<id>;via=n<id>;connectivity=1:1|2:2` (members by
  OpenStreetMap id, then the relation tags).
- Road nodes that are not features, only on car roads of the map: `motorway_junction`, `stop`, `give_way`,
  `traffic_signals`, `crossing`, `mini_roundabout`, level crossings, `traffic_calming`, fords. Position to 1e-7
  degree with `highway`, `ref`, `name`, `exit_to`, `direction`, `stop`, `crossing`, `traffic_signals:direction`,
  `maxheight`, `maxweight`. `GetNodes()`.

Format v1: u8 version; key dictionary (varuint count, strings); features (varuint count, then fid delta, tag count,
key index + string per tag); nodes sorted by latitude (varuint count, then lat/lon deltas as varint 1e-7 degree,
then tags). A value longer than 255 bytes or with a control character is skipped.

## feature_to_osm

`indexer/feature_to_osm.hpp`, the upstream format. OpenStreetMap id of every road, point and named feature, so
traffic, closures, Places or a later map version can refer to an object without depending on feature ids, which
change at every generation. Unnamed areas and lines (buildings, land use) get none. A way split into several
features keeps its id on the first one only (the upstream map is one to one).

## Measured (extract of 20/12, prototype of 26/12)

| | Somme | Pas-de-Calais |
|---|---|---|
| map without the sections | 32 222 053 B | 64 587 832 B |
| volt_tags | 370 591 B (1.2 %), 24 089 features, 22 280 nodes | 1 041 812 B (1.6 %), 79 155 features, 55 342 nodes |
| feature_to_osm | 1 538 760 B (4.8 %), 226 150 features | 3 161 768 B (4.9 %), 484 240 features |
| writing both on the finished map | 7.5 s, 118 MB RAM | 9.2 s, 187 MB RAM |

A mwm_diff from the Somme map without the sections to the map with them is 840 054 bytes (made in 6 s, applied
in 0.2 s, identical result).
