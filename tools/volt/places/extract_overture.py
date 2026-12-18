#!/usr/bin/env python3
"""Extract Overture Maps Places for a bbox into a local parquet (HTTPS range reads, no S3 credentials).

Usage: extract_overture.py RELEASE XMIN YMIN XMAX YMAX OUT.parquet
Example: extract_overture.py 2026-11-18.0 1.35 49.55 3.20 51.10 places_80_62.parquet
"""
import re
import sys
import urllib.request

import duckdb

BUCKET = "https://overturemaps-us-west-2.s3.us-west-2.amazonaws.com"


def list_keys(release: str) -> list[str]:
    prefix = f"release/{release}/theme=places/type=place/"
    xml = urllib.request.urlopen(f"{BUCKET}/?list-type=2&prefix={prefix}").read().decode()
    return [f"{BUCKET}/{k}" for k in re.findall(r"<Key>([^<]+\.parquet)</Key>", xml)]


def main() -> None:
    release, xmin, ymin, xmax, ymax, out = sys.argv[1:7]
    files = list_keys(release)
    con = duckdb.connect()
    con.execute("INSTALL httpfs; LOAD httpfs; INSTALL spatial; LOAD spatial;")
    con.execute(f"""
      COPY (
        SELECT id, names.primary AS name, names, taxonomy.primary AS category,
               taxonomy.hierarchy AS hierarchy, taxonomy.alternates AS alt_categories, basic_category, confidence,
               operating_status, websites, phones, brand, addresses, sources,
               ST_X(geometry) AS lon, ST_Y(geometry) AS lat
        FROM read_parquet({files!r})
        WHERE bbox.xmin BETWEEN {xmin} AND {xmax} AND bbox.ymin BETWEEN {ymin} AND {ymax}
      ) TO '{out}' (FORMAT parquet, COMPRESSION zstd)""")
    print(con.execute(f"SELECT count(*) FROM '{out}'").fetchone()[0], "places")


if __name__ == "__main__":
    main()
