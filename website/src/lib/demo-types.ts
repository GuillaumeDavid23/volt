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

export interface DemoScenario {
  id: string;
  from: string;
  to: string;
  label?: string;
  routes: Record<string, DemoRoute>;
  basemap?: string;
}

export interface DemoStop {
  name: string;
  operator?: string | null;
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
  engine?: { commit?: string; branch?: string; energyEngineVersion?: string; mapsVersion?: string; irvePackDate?: string; notes?: string[] };
  attribution?: string[];
  places: Record<string, DemoPlace>;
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
