// Shape of src/data/demo/demo.json (see src/data/demo/SCHEMA.md). Everything optional is written as such:
// the pipeline leaves unknown values null and the site must say "inconnu".

export type LonLat = readonly [number, number];

export interface DemoPlace {
  name: string;
  detail?: string;
  lat: number;
  lon: number;
}

export interface DemoVehicle {
  id: string;
  name: string;
  usableKwh?: number | null;
  source?: string;
  /**
   * PUBLISHED: physical parameters of this model; PARTLY_PUBLISHED: published with some estimated (to be flagged);
   * CLASS_DEFAULT: generic values of a compact EV (to be flagged).
   */
  paramsOrigin?: 'PUBLISHED' | 'PARTLY_PUBLISHED' | 'CLASS_DEFAULT' | string;
  /** Short wording for the flagged origins (option, result banner). */
  paramsLabel?: string;
  paramsNote?: string;
}

export interface DemoSeason {
  id: string;
  label: string;
  outsideC?: number | null;
  cabin?: string;
  note?: string;
}

export interface DemoRoute {
  available: boolean;
  reason?: string;
  distanceM?: number;
  driveS?: number;
  geometry?: LonLat[];
  elevation?: [number, number][];
  roadMix?: Record<string, number>;
  tollStatus?: 'none' | 'known' | 'unknown' | string;
}

export interface DemoCategory {
  id: string;
  label: string;
  description?: string;
  scenarios: string[];
}

export interface DemoScenario {
  id: string;
  category?: string;
  from: string;
  to: string;
  label?: string;
  routes: Record<string, DemoRoute>;
  basemap?: string;
}

export interface DemoStop {
  name: string;
  operator?: string | null;
  irveId?: string;
  /** Commune whose territory holds the station's IRVE coordinates; absent when unknown (never guessed). */
  town?: string | null;
  lat: number;
  lon: number;
  routeKm?: number | null;
  powerKw?: number | null;
  arrivePct?: number | null;
  departPct?: number | null;
  chargeS?: number | null;
  costEur?: number | null;
  costSource?: string | null;
}

export interface DemoCost {
  energyHome?: number | null;
  /** Energy used on the trip, valued by the engine (start battery at the home price, then each charge at its price). */
  energyUsed?: number | null;
  charging?: number | null;
  tolls?: number | null;
  total?: number | null;
  note?: string | null;
}

export interface DemoResult {
  scenario: string;
  route: string;
  vehicle: string;
  soc: number;
  season: string;
  status: 'ok' | 'unavailable' | string;
  reason?: string;
  distanceKm?: number | null;
  energyStatus?: { kind: string; arrivalPct?: number; reservePct?: number; atCharger?: boolean } | null;
  prediction?: { centralKwh?: number; prudentKwh?: number; uncertaintyPct?: number; paramsOrigin?: string } | null;
  driveS?: number | null;
  chargeS?: number | null;
  energyKwh?: number | null;
  arrivalPct?: number | null;
  arrivalPrudentPct?: number | null;
  stops?: DemoStop[];
  costEur?: DemoCost | null;
  contributionsWh?: Record<string, number> | null;
}

export interface DemoData {
  schema: number;
  generatedAt?: string;
  engine?: {
    release?: string; commit?: string; branch?: string; energyEngineVersion?: string; mapsVersion?: string; irvePackDate?: string; notes?: string[];
    plannerDefaults?: { arrivalMinSocPercent?: number; stationMinSocPercent?: number; maxChargeSocPercent?: number };
  };
  attribution?: string[];
  /** Public start point of every trip. */
  origin?: string;
  places: Record<string, DemoPlace>;
  categories?: DemoCategory[];
  vehicles: DemoVehicle[];
  seasons: DemoSeason[];
  socLevels: number[];
  scenarios: DemoScenario[];
  results: DemoResult[];
}

export interface Selection {
  scenario: string;
  route: string;
  vehicle: string;
  soc: number;
  season: string;
}

// Basemap: a GeoJSON FeatureCollection. The kind of each feature is read from properties.kind (preferred),
// then class / highway / type; unknown kinds are drawn as minor lines.
export interface BasemapFeature {
  type: 'Feature';
  properties?: Record<string, unknown> | null;
  geometry: { type: string; coordinates: unknown } | null;
}
export interface Basemap {
  type?: 'FeatureCollection';
  bbox?: number[];
  features: BasemapFeature[];
}
