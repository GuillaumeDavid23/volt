"""One module per country: URL of its official open price source and a parser to the common station rows.

A country module exposes:
  COUNTRY, CURRENCY, LICENSE, ATTRIBUTION, SOURCE_PAGE, DOWNLOAD_URL, MIN_STATIONS
  parse(raw_bytes) -> list[dict]   rows of the common model (fuel_prices.station_row)
Candidates when Volt covers them, licence to check first: Germany (MTS-K), Italy (MIMIT), Spain (Geoportal
Gasolineras), Austria (E-Control).
"""
