#!/usr/bin/env python3
"""Filter SIRENE (INSEE) into navigation-relevant, public-facing establishments for given départements.

Usage: extract_sirene.py [--closed] STOCK_ETAB.parquet GEOLOC.parquet STOCK_UL.parquet OUT.parquet DEP [DEP ...]

Kept: active (etat A), fully diffusible (statut O), geolocated, NAF in a public-facing whitelist, with a usable
commercial name. With --closed, the same filter on closed establishments (to flag stale entries of other
sources). Excluded: non-diffusible or partially diffusible units, closed establishments, sole traders
without a sign (enseigne) or usual name (their address is usually a private home), addresses inside a flat
(APPT, ETAGE, BAT...), home or mobile services (A DOMICILE, AMBULANT), activities irrelevant to
navigation (construction trades, consulting, holdings, distance selling, markets, etc.).
"""
import sys

import duckdb

# NAF rév. 2 prefixes (activitePrincipaleEtablissement, format "NN.NNX"), public-facing only.
NAF_PREFIXES = (
    "10.71C", "10.71D", "10.13B",  # bakeries, pastry shops, pork butchers (registered as food manufacturing)
    "45.11", "45.20", "45.32", "45.40",  # car dealers, garages, parts, motorbikes
    "47.1", "47.2", "47.4", "47.5", "47.6", "47.7",  # retail in stores
    "47.30",  # fuel stations
    "53.10",  # La Poste
    "55.10", "55.20", "55.30",  # hotels, holiday lodging, campsites
    "56.10", "56.30",  # restaurants, bars
    "59.14",  # cinemas
    "64.19",  # bank branches
    "68.31",  # estate agencies
    "75.00",  # vets
    "77.11", "77.21",  # car and leisure rental
    "79.11", "79.12",  # travel agencies
    "86.10", "86.21", "86.23",  # hospitals, GPs, dentists (sign required, see below)
    "90.04", "91.01", "91.02", "91.03", "91.04",  # venues, libraries, museums, sites, zoos
    "93.11", "93.13", "93.21", "93.29",  # sports facilities, gyms, leisure parks
    "96.01B", "96.02A", "96.02B", "96.04",  # dry cleaning, hairdressers, beauty, wellness
)
# Activities where a person's own name is the norm: require an explicit sign.
SIGN_REQUIRED = ("86.21", "86.23", "96.02", "68.31")


def main():
    args = sys.argv[1:]
    closed = "--closed" in args
    if closed:
        args.remove("--closed")
    etab, geoloc, ul, out, *deps = args
    etat = "F" if closed else "A"
    con = duckdb.connect()
    dep_filter = " OR ".join(f"e.codeCommuneEtablissement LIKE '{d}%'" for d in deps)
    naf = " OR ".join(f"e.activitePrincipaleEtablissement LIKE '{p}%'" for p in NAF_PREFIXES)
    sign_req = " OR ".join(f"e.activitePrincipaleEtablissement LIKE '{p}%'" for p in SIGN_REQUIRED)
    con.execute(f"""
      CREATE TABLE s AS
      SELECT e.siret, e.siren, e.activitePrincipaleEtablissement AS naf, e.codeCommuneEtablissement AS commune,
             e.dateCreationEtablissement AS created, e.dateDebut AS state_since,
             e.dateDernierTraitementEtablissement AS updated, e.trancheEffectifsEtablissement AS staff,
             nullif(trim(e.enseigne1Etablissement), '') AS enseigne,
             nullif(trim(e.denominationUsuelleEtablissement), '') AS denom_usuelle_etab,
             nullif(trim(u.denominationUsuelle1UniteLegale), '') AS denom_usuelle_ul,
             nullif(trim(u.denominationUniteLegale), '') AS denom_ul,
             u.categorieJuridiqueUniteLegale AS cat_juridique,
             concat_ws(' ', e.numeroVoieEtablissement, e.typeVoieEtablissement, e.libelleVoieEtablissement) AS street,
             e.codePostalEtablissement AS postcode, e.libelleCommuneEtablissement AS city,
             g.x_longitude AS lon, g.y_latitude AS lat, g.qualite_xy AS geo_quality
      FROM read_parquet('{etab}') e
      JOIN read_parquet('{geoloc}') g USING (siret)
      JOIN read_parquet('{ul}') u ON u.siren = e.siren
      WHERE ({dep_filter}) AND e.etatAdministratifEtablissement = '{etat}'
        AND e.statutDiffusionEtablissement = 'O' AND u.statutDiffusionUniteLegale = 'O'
        AND ({naf}) AND g.x_longitude IS NOT NULL
    """)
    con.execute(f"""
      COPY (
        SELECT *, coalesce(enseigne, denom_usuelle_etab, denom_usuelle_ul, denom_ul) AS name
        FROM s
        WHERE NOT regexp_matches(coalesce(street, ''), '\\b(APPT|APT|APPARTEMENT|ETAGE|BAT|BATIMENT|CHEZ)\\b')
          AND NOT regexp_matches(coalesce(enseigne, denom_usuelle_etab, denom_usuelle_ul, denom_ul, ''),
                                 '(A|À) DOMICILE|\\bMOBILE\\b|AMBULANT')
          AND (coalesce(enseigne, denom_usuelle_etab, denom_usuelle_ul) IS NOT NULL
           OR (cat_juridique <> '1000' AND denom_ul IS NOT NULL AND NOT ({sign_req.replace('e.activitePrincipaleEtablissement', 'naf')})))
      ) TO '{out}' (FORMAT parquet)""")
    total = con.execute("SELECT count(*) FROM s").fetchone()[0]
    kept = con.execute(f"SELECT count(*) FROM '{out}'").fetchone()[0]
    print(f"{total} {'closed' if closed else 'active'} diffusible public-facing establishments, {kept} kept with a usable name")


if __name__ == "__main__":
    main()
