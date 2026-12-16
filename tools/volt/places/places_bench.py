#!/usr/bin/env python3
"""VoltNav Places Engine benchmark: compare OSM, Overture Places, Foursquare OS Places and SIRENE on two départements.

Usage: places_bench.py DATA_DIR OUT_DIR
DATA_DIR layout (produced by the extract_*.py scripts, see README.md):
  osm/osm_80_62.parquet, overture/places_80_62.parquet, fsq/fsq_80_62_2025-02.parquet,
  sirene/sirene_80_62.parquet, sirene/sirene_closed_80_62.parquet, sirene/ul.parquet (first names),
  ref/dep80.json, ref/dep62.json (geo.api.gouv.fr communes with contour and population)
Writes OUT_DIR/bench.duckdb (all tables) and OUT_DIR/metrics.json, and prints the tables used by the report.
"""
import json
import os
import sys

import duckdb

# Commune classes by population (INSEE legal population, geo.api.gouv.fr).
URBAN_MIN, RURAL_MAX = 10000, 2000
MATCH_M = 100  # max distance between two records of the same place (points of interest)
MATCH_SIRENE_M = 150  # SIRENE is geocoded on the address, so allow more
DUP_M = 50

STOP = r"\b(le|la|les|l|de|du|des|d|et|a|au|aux|en|chez|sarl|sas|sasu|eurl|sa|sci|snc|selarl|ets|etablissements|the)\b"


def norm(col):
    """SQL expression normalising a name: lower case, no accents, no punctuation, no stop words."""
    return (f"trim(regexp_replace(regexp_replace(regexp_replace(lower(strip_accents(coalesce({col}, ''))),"
            f" '[^a-z0-9]+', ' ', 'g'), '{STOP}', ' ', 'g'), ' +', ' ', 'g'))")


def setup(con, data):
    con.execute("INSTALL spatial; LOAD spatial;")
    rows = []
    for dep in ("80", "62"):
        for c in json.load(open(os.path.join(data, "ref", f"dep{dep}.json"))):
            rows.append((c["code"], c["nom"], dep, c.get("population") or 0, json.dumps(c["contour"])))
    con.execute("CREATE TABLE communes(code VARCHAR, nom VARCHAR, dep VARCHAR, pop INT, geojson VARCHAR)")
    con.executemany("INSERT INTO communes VALUES (?,?,?,?,?)", rows)
    con.execute("ALTER TABLE communes ADD COLUMN geom GEOMETRY")
    con.execute("UPDATE communes SET geom = ST_GeomFromGeoJSON(geojson)")
    con.execute(f"""ALTER TABLE communes ADD COLUMN zone VARCHAR;
      UPDATE communes SET zone = CASE WHEN pop >= {URBAN_MIN} THEN 'urbain'
                                      WHEN pop < {RURAL_MAX} THEN 'rural' ELSE 'intermédiaire' END""")

    # First names seen in SIRENE (sole traders), to flag Overture records named after a person.
    con.execute(f"""CREATE TABLE firstnames AS
      SELECT lower(strip_accents(prenom1UniteLegale)) AS fn, count(*) n
      FROM read_parquet('{data}/sirene/ul.parquet') WHERE prenom1UniteLegale IS NOT NULL
      GROUP BY 1 HAVING count(*) >= 300 AND length(fn) >= 3""")

    osm_group = """CASE
      WHEN key='amenity' AND value IN ('restaurant','fast_food','cafe','bar','pub','ice_cream','biergarten','food_court') THEN 'restauration'
      WHEN key='shop' AND value IN ('supermarket','convenience','bakery','butcher','greengrocer','deli','cheese','seafood','pastry',
           'confectionery','beverages','wine','alcohol','frozen_food','farm','chocolate','coffee','tea','health_food') THEN 'alimentation'
      WHEN (key='shop' AND value IN ('car','car_repair','car_parts','tyres','motorcycle')) OR (key='amenity' AND value IN ('fuel','car_wash','car_rental')) THEN 'auto'
      WHEN key='tourism' AND value IN ('hotel','motel','guest_house','hostel','camp_site','chalet','apartment','caravan_site') THEN 'hébergement'
      WHEN (key='amenity' AND value IN ('pharmacy','hospital','doctors','dentist','clinic','veterinary')) OR key='healthcare' THEN 'santé'
      WHEN (key='amenity' AND value IN ('bank','post_office')) OR (key='shop' AND value IN ('hairdresser','beauty','laundry','dry_cleaning','travel_agency','optician','estate_agent')) THEN 'services'
      WHEN (key='amenity' AND value IN ('cinema','theatre','library','arts_centre')) OR (key='tourism' AND value IN ('museum','attraction','zoo','theme_park','gallery'))
           OR (key='leisure' AND value IN ('sports_centre','fitness_centre','golf_course','water_park','bowling_alley','amusement_arcade','miniature_golf','escape_game','horse_riding')) THEN 'loisirs'
      WHEN key='shop' THEN 'commerce'
      ELSE 'autre' END"""
    con.execute(f"""CREATE TABLE osm AS SELECT 'osm' src, id, name, {osm_group} grp, key||'='||value cat, lon, lat,
      ts::TIMESTAMP updated, NULL::DOUBLE conf, extra FROM read_parquet('{data}/osm/osm_80_62.parquet')""")

    ov_group = """CASE
      WHEN hierarchy[1]='shopping' AND hierarchy[2]='food_and_beverage_store' THEN 'alimentation'
      WHEN category IN ('bakery','butcher_shop','patisserie_cake_shop') THEN 'alimentation'
      WHEN hierarchy[1]='food_and_drink' THEN 'restauration'
      WHEN (hierarchy[1]='shopping' AND hierarchy[2]='vehicle_dealer') OR (hierarchy[1]='travel_and_transportation' AND hierarchy[2] IN ('vehicle_service','fueling_station')) THEN 'auto'
      WHEN hierarchy[1]='lodging' THEN 'hébergement'
      WHEN hierarchy[1]='health_care' OR category IN ('pharmacy','veterinarian') THEN 'santé'
      WHEN (hierarchy[1]='lifestyle_services' AND hierarchy[2]='personal_or_beauty_service') OR basic_category IN ('bank_or_credit_union','post_office')
           OR (hierarchy[1]='services_and_business' AND hierarchy[2] IN ('laundry_service','real_estate_service')) OR hierarchy[2]='travel_service' THEN 'services'
      WHEN hierarchy[1] IN ('arts_and_entertainment','cultural_and_historic','sports_and_recreation') THEN 'loisirs'
      WHEN hierarchy[1]='shopping' THEN 'commerce'
      ELSE 'autre' END"""
    con.execute(f"""CREATE TABLE overture AS SELECT 'overture' src, id, name, {ov_group} grp, category cat, lon, lat,
      (SELECT max(s.update_time) FROM unnest(sources) t(s) WHERE s.dataset <> 'Overture')::TIMESTAMP updated, confidence conf,
      list_sort(list_distinct(list_filter(list_transform(sources, lambda x: x.dataset), lambda d: d <> 'Overture'))) datasets,
      operating_status, brand.wikidata brand_qid, names, addresses
      FROM read_parquet('{data}/overture/places_80_62.parquet')""")

    fsq_group = """CASE
      WHEN lbl LIKE 'Retail > Food and Beverage Retail%' OR lbl LIKE 'Dining and Drinking > Bakery%' THEN 'alimentation'
      WHEN lbl LIKE 'Dining and Drinking%' THEN 'restauration'
      WHEN lbl LIKE '%Automotive%' OR lbl LIKE '%Fuel Station%' OR lbl LIKE '%Car Dealership%' THEN 'auto'
      WHEN lbl LIKE 'Travel and Transportation > Lodging%' THEN 'hébergement'
      WHEN lbl LIKE 'Health and Medicine%' OR lbl LIKE '%Pharmacy%' OR lbl LIKE '%Veterinarian%' THEN 'santé'
      WHEN lbl LIKE '%Health and Beauty Service%' OR lbl LIKE '%Bank%' OR lbl LIKE '%Post Office%' OR lbl LIKE '%Real Estate%' OR lbl LIKE '%Laundry%' THEN 'services'
      WHEN lbl LIKE 'Arts and Entertainment%' OR lbl LIKE 'Sports and Recreation%' OR lbl LIKE 'Landmarks and Outdoors%' THEN 'loisirs'
      WHEN lbl LIKE 'Retail%' THEN 'commerce'
      ELSE 'autre' END"""
    con.execute(f"""CREATE TABLE fsq AS SELECT 'fsq' src, fsq_place_id id, name, {fsq_group} grp, lbl cat, longitude lon, latitude lat,
      date_refreshed::TIMESTAMP updated, NULL::DOUBLE conf, date_closed
      FROM (SELECT *, coalesce(fsq_category_labels[1], '') lbl FROM read_parquet('{data}/fsq/fsq_80_62_2025-02.parquet'))""")

    naf_group = """CASE
      WHEN naf LIKE '56.%' THEN 'restauration'
      WHEN naf LIKE '47.1%' OR naf LIKE '47.2%' OR naf LIKE '10.%' THEN 'alimentation'
      WHEN naf LIKE '45.%' OR naf LIKE '47.30%' OR naf LIKE '77.11%' THEN 'auto'
      WHEN naf LIKE '55.%' THEN 'hébergement'
      WHEN naf LIKE '47.73%' OR naf LIKE '47.74%' OR naf LIKE '86.%' OR naf LIKE '75.%' THEN 'santé'
      WHEN naf LIKE '53.%' OR naf LIKE '64.%' OR naf LIKE '96.%' OR naf LIKE '79.%' OR naf LIKE '68.%' OR naf LIKE '47.78A%' THEN 'services'
      WHEN naf LIKE '59.%' OR naf LIKE '90.%' OR naf LIKE '91.%' OR naf LIKE '93.%' OR naf LIKE '77.21%' THEN 'loisirs'
      WHEN naf LIKE '47.%' THEN 'commerce'
      ELSE 'autre' END"""
    for t, f in (("sirene", "sirene_80_62"), ("sirene_closed", "sirene_closed_80_62")):
        con.execute(f"""CREATE TABLE {t} AS SELECT '{t}' src, siret id, name, {naf_group} grp, naf cat, lon, lat,
          updated::TIMESTAMP updated, NULL::DOUBLE conf, created, state_since, geo_quality, enseigne, denom_ul, street
          FROM read_parquet('{data}/sirene/{f}.parquet')""")

    # Common columns, commune, zone, normalised name and planar coordinates (metres, local equirectangular).
    for t in ("osm", "overture", "fsq", "sirene", "sirene_closed"):
        con.execute(f"""
          CREATE OR REPLACE TABLE {t} AS
          SELECT t.*, c.code commune, c.nom commune_nom, c.dep, c.zone, {norm('t.name')} nname,
                 t.lon * 111320 * cos(radians(50.2)) x, t.lat * 110574 y
          FROM {t} t JOIN communes c ON ST_Contains(c.geom, ST_Point(t.lon, t.lat))""")
        con.execute(f"ALTER TABLE {t} ADD COLUMN cell_x BIGINT; ALTER TABLE {t} ADD COLUMN cell_y BIGINT;"
                    f"UPDATE {t} SET cell_x = floor(x / 200), cell_y = floor(y / 200)")


def match(con, a, b, max_m, out):
    """Best name-compatible candidate of b for each record of a, within max_m metres."""
    con.execute(f"""
      CREATE OR REPLACE TABLE {out} AS
      WITH pairs AS (
        SELECT a.id a_id, b.id b_id, a.nname an, b.nname bn,
               sqrt(power(a.x - b.x, 2) + power(a.y - b.y, 2)) d,
               jaro_winkler_similarity(a.nname, b.nname) jw,
               len(list_intersect(string_split(a.nname, ' '), string_split(b.nname, ' '))) common
        FROM {a} a JOIN {b} b ON b.cell_x BETWEEN a.cell_x - 1 AND a.cell_x + 1
                              AND b.cell_y BETWEEN a.cell_y - 1 AND a.cell_y + 1
        WHERE a.nname <> '' AND b.nname <> ''),
      ok AS (
        SELECT *, CASE WHEN an = bn THEN 1.0 ELSE jw END score FROM pairs
        WHERE d <= {max_m} AND (an = bn OR jw >= 0.9
              OR (length(an) >= 5 AND contains(bn, an)) OR (length(bn) >= 5 AND contains(an, bn))
              OR (common >= 2) OR (common >= 1 AND len(string_split(an, ' ')) = 1 AND length(an) >= 5)
              OR (common >= 1 AND len(string_split(bn, ' ')) = 1 AND length(bn) >= 5)))
      SELECT * FROM ok QUALIFY row_number() OVER (PARTITION BY a_id ORDER BY score DESC, d) = 1""")


def q(con, sql):
    return con.execute(sql).fetchall()


def main():
    data, out = sys.argv[1], sys.argv[2]
    os.makedirs(out, exist_ok=True)
    db = os.path.join(out, "bench.duckdb")
    if os.path.exists(db):
        os.remove(db)
    con = duckdb.connect(db)
    setup(con, data)

    # Overture subsets: "raw" = everything; "nav" = proposed pack filter (see report §5).
    con.execute("""
      CREATE OR REPLACE TABLE overture AS
      SELECT o.*, (len(o.datasets) = 1 AND o.datasets[1] = 'BrightQuery') bq_only,
             (EXISTS (SELECT 1 FROM firstnames f WHERE f.fn = split_part(o.nname, ' ', 1)
                                                       OR f.fn = string_split(o.nname, ' ')[-1])
               AND len(string_split(o.nname, ' ')) BETWEEN 2 AND 3
               AND NOT regexp_matches(lower(strip_accents(o.name)), '\\b(le|la|les|l|de|des|du|d|chez|au|aux|by)\\b|[0-9&]')
               AND NOT regexp_matches(o.nname, '(boulang|boucher|pharma|garage|restau|cafe|bar|hotel|coiff|fleur|auto|pizz|kebab|boutique|maison|epicerie|tabac|salon|gite|institut|beaute|esthet|tattoo|sarl|immo|antiq|mosquee|eglise|france|bigmat|fournil|ferme|camping|market|shop|store|studio|atelier|cave|bistro|brasserie)'))
             OR regexp_matches(o.nname, '^(dr|docteur|maitre|me) ') person_like
      FROM overture o""")
    con.execute("""CREATE OR REPLACE VIEW overture_nav AS SELECT * FROM overture
      WHERE grp <> 'autre' AND coalesce(operating_status, 'open') = 'open' AND conf >= 0.5 AND NOT person_like""")

    for a, b, m in (("overture", "osm", MATCH_M), ("osm", "overture", MATCH_M), ("fsq", "osm", MATCH_M),
                    ("osm", "fsq", MATCH_M), ("sirene", "osm", MATCH_SIRENE_M), ("osm", "sirene", MATCH_SIRENE_M),
                    ("overture", "fsq", MATCH_M), ("fsq", "overture", MATCH_M),
                    ("overture", "sirene", MATCH_SIRENE_M), ("sirene", "overture", MATCH_SIRENE_M),
                    ("overture", "sirene_closed", MATCH_SIRENE_M), ("fsq", "sirene", MATCH_SIRENE_M),
                    ("osm", "sirene_closed", MATCH_SIRENE_M)):
        match(con, a, b, m, f"m_{a}_{b}")

    # Proposed pack filter (v2): navigation groups, not closed (Overture or SIRENE), no personal names, and either
    # Overture confidence >= 0.5 or corroborated by an active SIRENE establishment. BrightQuery-only records
    # (business-registry derived, mostly SIRENE-like) are kept only when corroborated. OSM is deliberately NOT used
    # to select pack content (ODbL horizontal-layers guideline, report §4); in_osm is only a measurement column.
    con.execute("""CREATE OR REPLACE TABLE overture_v2 AS SELECT o.*,
        o.id IN (SELECT a_id FROM m_overture_sirene) in_sirene, o.id IN (SELECT a_id FROM m_overture_osm) in_osm,
        o.id IN (SELECT a_id FROM m_overture_sirene_closed) AND o.id NOT IN (SELECT a_id FROM m_overture_sirene) closed_sirene
      FROM overture o
      WHERE grp <> 'autre' AND coalesce(operating_status, 'open') = 'open' AND NOT person_like""")
    con.execute("""CREATE OR REPLACE TABLE overture_v2 AS SELECT * FROM overture_v2
      WHERE NOT closed_sirene AND (in_sirene OR (conf >= 0.5 AND NOT bq_only))""")
    metrics = {}
    G = "('restauration','alimentation','auto','hébergement','santé','services','loisirs','commerce')"

    def put(k, v):
        metrics[k] = v
        print(f"\n## {k}")
        for r in v:
            print("  ", r)

    put("counts_by_source_dep", q(con, f"""
      SELECT src, dep, count(*) total, count(*) FILTER (WHERE grp IN {G}) nav FROM (
        SELECT src, dep, grp FROM osm UNION ALL SELECT src, dep, grp FROM overture
        UNION ALL SELECT 'overture_nav', dep, grp FROM overture_nav
        UNION ALL SELECT src, dep, grp FROM fsq WHERE date_closed IS NULL UNION ALL SELECT src, dep, grp FROM sirene)
      GROUP BY ALL ORDER BY 1, 2"""))
    put("counts_by_group", q(con, """
      SELECT grp, count(*) FILTER (WHERE src='osm') osm, count(*) FILTER (WHERE src='overture') overture,
             count(*) FILTER (WHERE src='overture_nav') overture_nav, count(*) FILTER (WHERE src='fsq') fsq,
             count(*) FILTER (WHERE src='sirene') sirene FROM (
        SELECT src, grp FROM osm UNION ALL SELECT src, grp FROM overture UNION ALL SELECT 'overture_nav', grp FROM overture_nav
        UNION ALL SELECT src, grp FROM fsq WHERE date_closed IS NULL UNION ALL SELECT src, grp FROM sirene)
      GROUP BY 1 ORDER BY 2 DESC"""))
    put("counts_by_zone_per_1000_inhabitants", q(con, f"""
      WITH pop AS (SELECT zone, sum(pop) p, count(*) n FROM communes GROUP BY 1)
      SELECT z.zone, z.n communes, z.p habitants,
        round(1000.0 * (SELECT count(*) FROM osm WHERE zone=z.zone AND grp IN {G}) / z.p, 1) osm,
        round(1000.0 * (SELECT count(*) FROM overture_nav WHERE zone=z.zone) / z.p, 1) overture_nav,
        round(1000.0 * (SELECT count(*) FROM fsq WHERE zone=z.zone AND grp IN {G} AND date_closed IS NULL) / z.p, 1) fsq,
        round(1000.0 * (SELECT count(*) FROM sirene WHERE zone=z.zone AND grp IN {G}) / z.p, 1) sirene
      FROM pop z ORDER BY 3 DESC"""))

    # Coverage of OSM (navigation groups) by the other sources, and what the others add.
    for s in ("overture", "fsq", "sirene"):
        put(f"osm_nav_found_in_{s}_by_zone", q(con, f"""
          SELECT o.zone, count(*) n, count(m.b_id) found, round(100.0 * count(m.b_id) / count(*), 1) pct
          FROM osm o LEFT JOIN m_osm_{s} m ON m.a_id = o.id WHERE o.grp IN {G} GROUP BY 1 ORDER BY 2 DESC"""))
    put("overture_nav_corroboration", q(con, """
      SELECT count(*) n,
        count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_osm)) in_osm,
        count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_sirene)) in_sirene,
        count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_fsq)) in_fsq_2025,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_overture_osm)) not_in_osm,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_overture_osm) AND (id IN (SELECT a_id FROM m_overture_sirene)
                                                                              OR id IN (SELECT a_id FROM m_overture_fsq))) new_corroborated,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_overture_osm) AND id NOT IN (SELECT a_id FROM m_overture_sirene)
                         AND id NOT IN (SELECT a_id FROM m_overture_fsq)) uncorroborated,
        count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_sirene_closed) AND id NOT IN (SELECT a_id FROM m_overture_sirene)) closed_in_sirene
      FROM overture_nav"""))
    put("overture_nav_by_dataset", q(con, """
      SELECT array_to_string(datasets, '+') ds, count(*) n,
        round(100.0 * count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_osm) OR id IN (SELECT a_id FROM m_overture_sirene)) / count(*), 1) pct_corroborated,
        round(100.0 * count(*) FILTER (WHERE id IN (SELECT a_id FROM m_overture_sirene_closed) AND id NOT IN (SELECT a_id FROM m_overture_sirene)) / count(*), 1) pct_closed_in_sirene,
        round(median(conf), 2) median_conf
      FROM overture_nav GROUP BY 1 ORDER BY 2 DESC LIMIT 12"""))
    put("overture_v2", q(con, """
      SELECT count(*) n, count(*) FILTER (WHERE in_osm) in_osm, count(*) FILTER (WHERE NOT in_osm) new_vs_osm,
        count(*) FILTER (WHERE NOT in_osm AND (in_sirene OR id IN (SELECT a_id FROM m_overture_fsq))) new_corroborated,
        count(*) FILTER (WHERE conf < 0.5) rescued_low_conf, count(*) FILTER (WHERE bq_only) bq_corroborated
      FROM overture_v2"""))
    put("overture_v2_by_zone_per_1000", q(con, """
      WITH pop AS (SELECT zone, sum(pop) p FROM communes GROUP BY 1)
      SELECT z.zone, round(1000.0 * count(o.id) / any_value(z.p), 1) FROM pop z JOIN overture_v2 o USING (zone) GROUP BY 1"""))
    put("osm_nav_found_in_overture_v2_or_sirene_by_zone", q(con, f"""
      SELECT o.zone, count(*) n,
        round(100.0 * count(*) FILTER (WHERE m.b_id IN (SELECT id FROM overture_v2)) / count(*), 1) pct_overture_v2,
        round(100.0 * count(*) FILTER (WHERE m.b_id IN (SELECT id FROM overture_v2) OR o.id IN (SELECT a_id FROM m_osm_sirene)) / count(*), 1) pct_v2_or_sirene
      FROM osm o LEFT JOIN m_osm_overture m ON m.a_id = o.id WHERE o.grp IN {G} GROUP BY 1 ORDER BY 2 DESC"""))
    put("overture_raw_filters", q(con, """
      SELECT count(*) total, count(*) FILTER (WHERE grp = 'autre') off_topic,
        count(*) FILTER (WHERE operating_status IN ('permanently_closed', 'temporarily_closed')) closed,
        count(*) FILTER (WHERE conf < 0.5) low_conf, count(*) FILTER (WHERE person_like) person_like,
        count(*) FILTER (WHERE bq_only) brightquery_only FROM overture"""))
    put("sirene_new_vs_osm", q(con, f"""
      SELECT s.grp, count(*) n, count(*) FILTER (WHERE s.id NOT IN (SELECT a_id FROM m_sirene_osm)) not_in_osm,
        count(*) FILTER (WHERE s.id NOT IN (SELECT a_id FROM m_sirene_osm) AND s.id IN (SELECT a_id FROM m_sirene_overture)) not_in_osm_but_overture
      FROM sirene s WHERE s.grp IN {G} GROUP BY 1 ORDER BY 2 DESC"""))
    put("osm_matched_to_closed_sirene_only", q(con, f"""
      SELECT count(*) FROM osm o WHERE o.grp IN {G} AND o.id IN (SELECT a_id FROM m_osm_sirene_closed)
        AND o.id NOT IN (SELECT a_id FROM m_osm_sirene)"""))

    # Overture vs Foursquare overlap (FSQ public release 2025-02-06, last one reachable without an account).
    put("fsq_overture_overlap", q(con, f"""
      SELECT count(*) fsq_open_nav,
        count(*) FILTER (WHERE id IN (SELECT a_id FROM m_fsq_overture)) in_overture,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_fsq_overture) AND id IN (SELECT a_id FROM m_fsq_osm)) only_osm,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_fsq_overture) AND id NOT IN (SELECT a_id FROM m_fsq_osm)
                         AND id IN (SELECT a_id FROM m_fsq_sirene)) new_but_in_sirene,
        count(*) FILTER (WHERE id NOT IN (SELECT a_id FROM m_fsq_overture) AND id NOT IN (SELECT a_id FROM m_fsq_osm)
                         AND id NOT IN (SELECT a_id FROM m_fsq_sirene)) new_uncorroborated,
        count(*) FILTER (WHERE updated < TIMESTAMP '2023-01-01') refreshed_before_2023
      FROM fsq WHERE date_closed IS NULL AND grp IN {G}"""))
    put("overture_with_foursquare_source", q(con, """
      SELECT count(*) FILTER (WHERE list_contains(datasets, 'Foursquare')) in_raw,
             (SELECT count(*) FROM overture_nav WHERE list_contains(datasets, 'Foursquare')) in_nav FROM overture"""))

    # Positional agreement (metres) on matched pairs, OSM as reference.
    for s in ("overture", "fsq", "sirene"):
        put(f"distance_{s}_to_osm", q(con, f"""
          SELECT count(*), round(quantile_cont(d, 0.5)) p50, round(quantile_cont(d, 0.9)) p90
          FROM m_{s}_osm m JOIN {s} t ON t.id = m.a_id WHERE t.grp IN {G}"""))

    # Freshness.
    put("freshness", q(con, f"""
      SELECT src, count(*), min(updated)::DATE, quantile_disc(updated, 0.5)::DATE median, max(updated)::DATE,
             round(100.0 * count(*) FILTER (WHERE updated >= TIMESTAMP '2025-12-16') / count(*), 1) pct_last_12_months
      FROM (SELECT src, updated FROM osm WHERE grp IN {G} UNION ALL SELECT 'overture_nav', updated FROM overture_nav
            UNION ALL SELECT src, updated FROM fsq WHERE grp IN {G} UNION ALL SELECT src, updated FROM sirene)
      GROUP BY 1"""))
    put("sirene_created_since_osm_extract", q(con, """
      SELECT count(*) FILTER (WHERE created >= DATE '2025-12-01') created_last_12m,
             count(*) FILTER (WHERE created >= DATE '2025-12-01' AND id NOT IN (SELECT a_id FROM m_sirene_osm)) of_which_not_in_osm
      FROM sirene"""))

    # Duplicates inside each source (same normalised name, or Jaro-Winkler >= 0.95, within 50 m).
    for t in ("osm", "overture_nav", "fsq", "sirene"):
        base = "(SELECT * FROM fsq WHERE date_closed IS NULL)" if t == "fsq" else t
        put(f"duplicates_{t}", q(con, f"""
          WITH b AS {base if t == 'fsq' else '(SELECT * FROM ' + t + ')'},
          p AS (SELECT a.id FROM b a JOIN b c ON c.cell_x BETWEEN a.cell_x - 1 AND a.cell_x + 1 AND c.cell_y BETWEEN a.cell_y - 1 AND a.cell_y + 1
                WHERE a.id <> c.id AND a.nname <> '' AND sqrt(power(a.x - c.x, 2) + power(a.y - c.y, 2)) <= {DUP_M}
                  AND (a.nname = c.nname OR jaro_winkler_similarity(a.nname, c.nname) >= 0.95))
          SELECT (SELECT count(*) FROM b) n, count(DISTINCT id) in_dup_pairs,
                 round(100.0 * count(DISTINCT id) / (SELECT count(*) FROM b), 2) pct FROM p"""))

    # Crécy-en-Ponthieu case study.
    put("crecy_kebab", q(con, """
      SELECT src, name, cat, round(lon, 5), round(lat, 5), updated::DATE FROM (
        SELECT src, name, cat, lon, lat, updated, commune FROM osm UNION ALL SELECT src, name, cat, lon, lat, updated, commune FROM overture
        UNION ALL SELECT src, name, cat, lon, lat, updated, commune FROM fsq UNION ALL SELECT src, name, cat, lon, lat, updated, commune FROM sirene
        UNION ALL SELECT src, name, cat, lon, lat, updated, commune FROM sirene_closed)
      WHERE commune = '80222' AND (lower(strip_accents(name)) LIKE '%kebab%' OR lower(name) LIKE '%kekbab%')"""))
    put("crecy_counts", q(con, f"""
      SELECT (SELECT count(*) FROM osm WHERE commune='80222' AND grp IN {G}) osm,
             (SELECT count(*) FROM overture WHERE commune='80222') overture_raw,
             (SELECT count(*) FROM overture_nav WHERE commune='80222') overture_nav,
             (SELECT count(*) FROM overture_v2 WHERE commune='80222') overture_v2,
             (SELECT count(*) FROM fsq WHERE commune='80222' AND grp IN {G} AND date_closed IS NULL) fsq,
             (SELECT count(*) FROM sirene WHERE commune='80222') sirene"""))
    json.dump(metrics, open(os.path.join(out, "metrics.json"), "w"), indent=1, default=str, ensure_ascii=False)


if __name__ == "__main__":
    main()
