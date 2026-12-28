// Pure helpers of the demonstrator: selection, availability, formatting, projection.
// No computation of energy or time happens here: every number comes from demo.json.
import type { Basemap, BasemapFeature, DemoCategory, DemoData, DemoResult, DemoSeason, DemoStop, DemoVehicle, LonLat, Selection } from './demo-types.ts';

export const ROUTE_LABELS: Record<string, string> = { motorway: 'Autoroutes autorisées', noMotorway: 'Éviter les autoroutes', noToll: 'Éviter les péages' };

export function isDemoData(x: unknown): x is DemoData {
  if (!x || typeof x !== 'object') return false;
  const d = x as Partial<DemoData>;
  return Array.isArray(d.scenarios) && Array.isArray(d.results) && Array.isArray(d.vehicles) && Array.isArray(d.seasons)
    && Array.isArray(d.socLevels) && typeof d.places === 'object' && d.places !== null;
}

/** Categories of trips (Quotidien, Week-end, Vacances); one implicit category when the data has none. */
export function categories(data: DemoData): DemoCategory[] {
  if (data.categories && data.categories.length > 0) return data.categories;
  return [{ id: 'all', label: 'Trajets', scenarios: data.scenarios.map((s) => s.id) }];
}

/** Category of a scenario (the first that lists it). */
export function categoryOf(data: DemoData, scenario: string): DemoCategory | undefined {
  return categories(data).find((c) => c.scenarios.includes(scenario));
}

/** True when the engine used generic class values for this vehicle, not its own physical parameters. */
export function usesClassDefaults(v: DemoVehicle | undefined): boolean {
  return v?.paramsOrigin === 'CLASS_DEFAULT';
}

/**
 * Short wording to show next to a vehicle whose physical parameters are not all published (class defaults, or
 * partly estimated as for the Kona); null when they are. The pipeline writes it (`paramsLabel`).
 */
export function paramsFlag(v: DemoVehicle | undefined): string | null {
  if (!v || v.paramsOrigin === 'PUBLISHED' || v.paramsOrigin == null) return null;
  if (v.paramsLabel) return v.paramsLabel;
  return usesClassDefaults(v) ? 'paramètres génériques' : 'paramètres en partie estimés';
}

export function findResult(data: DemoData, s: Selection): DemoResult | undefined {
  return data.results.find(
    (r) => r.scenario === s.scenario && r.route === s.route && r.vehicle === s.vehicle && r.soc === s.soc && r.season === s.season,
  );
}

export function isOk(r: DemoResult | undefined): r is DemoResult {
  return !!r && r.status === 'ok';
}

type Key = keyof Selection;

/** Values of one control for which a computed ("ok") result exists, the other controls being fixed. */
export function availableValues<K extends Key>(data: DemoData, s: Selection, key: K): Set<Selection[K]> {
  const out = new Set<Selection[K]>();
  for (const r of data.results) {
    if (!isOk(r)) continue;
    const cand: Selection = { scenario: r.scenario, route: r.route, vehicle: r.vehicle, soc: r.soc, season: r.season };
    let match = true;
    for (const k of Object.keys(s) as Key[]) {
      if (k !== key && cand[k] !== s[k]) { match = false; break; }
    }
    if (match) out.add(cand[key]);
  }
  return out;
}

/** Keeps the changed control and moves the others, one at a time, to the nearest value that has a result. */
export function repair(data: DemoData, s: Selection, changed: Key): Selection {
  if (isOk(findResult(data, s))) return s;
  const ok = data.results.filter(isOk).filter((r) => r[changed] === s[changed]);
  if (ok.length === 0) return s;
  const score = (r: DemoResult) =>
    (r.scenario === s.scenario ? 0 : 1000) + (r.route === s.route ? 0 : 100) + (r.vehicle === s.vehicle ? 0 : 50)
    + (r.season === s.season ? 0 : 20) + Math.abs(r.soc - s.soc) / 10;
  const best = ok.reduce((a, b) => (score(b) < score(a) ? b : a));
  return { scenario: best.scenario, route: best.route, vehicle: best.vehicle, soc: best.soc, season: best.season };
}

export function defaultSelection(data: DemoData, prefer?: Partial<Selection>): Selection | undefined {
  const ok = data.results.filter(isOk);
  if (ok.length === 0) return undefined;
  const want = { scenario: 'royan', route: 'motorway', soc: 80, season: 'summer', ...prefer };
  const score = (r: DemoResult) =>
    (r.scenario === want.scenario ? 0 : 1000) + (r.route === want.route ? 0 : 100)
    + (want.vehicle && r.vehicle !== want.vehicle ? 50 : 0) + (r.season === want.season ? 0 : 20)
    + Math.abs(r.soc - (want.soc ?? 80)) / 10 + data.vehicles.findIndex((v) => v.id === r.vehicle);
  const best = ok.reduce((a, b) => (score(b) < score(a) ? b : a));
  return { scenario: best.scenario, route: best.route, vehicle: best.vehicle, soc: best.soc, season: best.season };
}

// ---- formatting (French) ----
const nf0 = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 0 });
const nf1 = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 1 });
const eur = new Intl.NumberFormat('fr-FR', { style: 'currency', currency: 'EUR', minimumFractionDigits: 2, maximumFractionDigits: 2 });

export function fmtKm(m: number | null | undefined): string {
  if (m == null || !Number.isFinite(m)) return 'inconnu';
  const km = m / 1000;
  return `${km < 100 ? nf1.format(km) : nf0.format(km)}\u202Fkm`;
}

export function fmtDuration(s: number | null | undefined): string {
  if (s == null || !Number.isFinite(s)) return 'inconnu';
  const total = Math.round(s / 60);
  if (total < 60) return `${total}\u00A0min`;
  const h = Math.floor(total / 60);
  const m = total % 60;
  return m === 0 ? `${h}\u00A0h` : `${h}\u00A0h\u00A0${String(m).padStart(2, '0')}`;
}

export function fmtPct(p: number | null | undefined): string {
  if (p == null || !Number.isFinite(p)) return 'inconnu';
  return `${nf0.format(Math.round(p))}\u202F%`;
}

/**
 * The prudent arrival, shown the same way on every page: a whole percent rounded down, so the prudent figure is never
 * displayed above the engine's value nor above the central one (14.5 reads « 14 % », not « 15 % » nor « 14,5 % »).
 */
export function fmtPrudentPct(p: number | null | undefined): string {
  if (p == null || !Number.isFinite(p)) return 'inconnu';
  return `${nf0.format(Math.floor(p + 1e-9))}\u202F%`;
}

export function fmtEur(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v)) return 'inconnu';
  return eur.format(v);
}

const nf1f = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

/** kWh with one decimal at most, or exactly [fixed] decimals (aligned columns). */
export function fmtKwh(v: number | null | undefined, fixed?: 1): string {
  if (v == null || !Number.isFinite(v)) return 'inconnu';
  return `${(fixed ? nf1f : nf1).format(v)}\u202FkWh`;
}

export function plural(n: number, one: string, many: string): string {
  return `${nf0.format(n)}\u00A0${n > 1 ? many : one}`;
}

// ---- projection ----
const R = 6378137;
export function mercator([lon, lat]: LonLat): [number, number] {
  const clamped = Math.max(-85, Math.min(85, lat));
  const x = (R * lon * Math.PI) / 180;
  const y = R * Math.log(Math.tan(Math.PI / 4 + (clamped * Math.PI) / 360));
  return [x, y];
}

export interface Frame {
  /** Projects lon/lat into the SVG viewBox. */
  p: (c: LonLat) => [number, number];
  width: number;
  height: number;
  scale: number;
}

/** Fits the lon/lat points into width × height with a padding (fraction of the smaller side). */
export function fitFrame(points: readonly LonLat[], width: number, height: number, pad = 0.08): Frame {
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  for (const pt of points) {
    const [x, y] = mercator(pt);
    if (x < minX) minX = x;
    if (x > maxX) maxX = x;
    if (y < minY) minY = y;
    if (y > maxY) maxY = y;
  }
  if (!Number.isFinite(minX)) { minX = minY = 0; maxX = maxY = 1; }
  const padPx = Math.min(width, height) * pad;
  const w = Math.max(maxX - minX, 1);
  const h = Math.max(maxY - minY, 1);
  const scale = Math.min((width - 2 * padPx) / w, (height - 2 * padPx) / h);
  const ox = (width - w * scale) / 2;
  const oy = (height - h * scale) / 2;
  return {
    width,
    height,
    scale,
    p: (c) => {
      const [x, y] = mercator(c);
      return [ox + (x - minX) * scale, oy + (maxY - y) * scale];
    },
  };
}

export function pathD(coords: readonly LonLat[], f: Frame, close = false): string {
  let d = '';
  let prev = '';
  for (let i = 0; i < coords.length; i++) {
    const c = coords[i];
    if (!c) continue;
    const [x, y] = f.p(c);
    const seg = `${x.toFixed(1)} ${y.toFixed(1)}`;
    if (seg === prev) continue;
    d += (d === '' ? 'M' : 'L') + seg;
    prev = seg;
  }
  return close && d ? `${d}Z` : d;
}

export type BasemapKind = 'land' | 'water' | 'coast' | 'boundary' | 'road-major' | 'road-minor' | 'place' | 'other';

export function featureKind(f: BasemapFeature): BasemapKind {
  const p = f.properties ?? {};
  const raw = String(p['kind'] ?? p['class'] ?? p['highway'] ?? p['type'] ?? '').toLowerCase();
  if (/^(land|country|admin-area)$/.test(raw)) return 'land';
  if (/water|sea|river|lake|ocean/.test(raw)) return 'water';
  if (/coast/.test(raw)) return 'coast';
  if (/bound|border|admin/.test(raw)) return 'boundary';
  if (/motorway|trunk|primary|major/.test(raw)) return 'road-major';
  if (/road|secondary|tertiary|minor|street/.test(raw)) return 'road-minor';
  if (/place|city|town|village|label/.test(raw)) return 'place';
  const g = f.geometry?.type ?? '';
  if (g === 'Point') return 'place';
  if (g.includes('Polygon')) return 'land';
  return 'other';
}

function isLonLat(x: unknown): x is LonLat {
  return Array.isArray(x) && typeof x[0] === 'number' && typeof x[1] === 'number';
}

/** Lines (or rings) of a geometry as lists of lon/lat. */
export function geometryLines(g: BasemapFeature['geometry']): LonLat[][] {
  if (!g) return [];
  const c = g.coordinates;
  switch (g.type) {
    case 'LineString': return Array.isArray(c) ? [c.filter(isLonLat)] : [];
    case 'MultiLineString':
    case 'Polygon': return Array.isArray(c) ? c.map((l) => (Array.isArray(l) ? l.filter(isLonLat) : [])) : [];
    case 'MultiPolygon': return Array.isArray(c) ? c.flatMap((poly) => (Array.isArray(poly) ? poly.map((l) => (Array.isArray(l) ? l.filter(isLonLat) : [])) : [])) : [];
    default: return [];
  }
}

export function basemapFeatures(b: unknown): BasemapFeature[] {
  if (!b || typeof b !== 'object') return [];
  const fs = (b as Basemap).features;
  return Array.isArray(fs) ? fs.filter((f) => f && typeof f === 'object' && 'geometry' in f) : [];
}

/** Every lon/lat of the route plus the stops: the frame of a scenario map. */
export function framePoints(route: readonly LonLat[] | undefined, stops: readonly { lat: number; lon: number }[] = []): LonLat[] {
  return [...(route ?? []), ...stops.map((s) => [s.lon, s.lat] as const)];
}

/** Position, along the route geometry, of the vertex nearest to a point (0..1). Used to time the hexagons. */
export function fractionAlong(route: readonly LonLat[], pt: LonLat): number {
  if (route.length < 2) return 0;
  const cum: number[] = [0];
  for (let i = 1; i < route.length; i++) {
    const a = route[i - 1]!, b = route[i]!;
    cum.push(cum[i - 1]! + Math.hypot(b[0] - a[0], (b[1] - a[1]) * 1.5));
  }
  let best = 0, bestD = Infinity;
  for (let i = 0; i < route.length; i++) {
    const c = route[i]!;
    const d = Math.hypot(c[0] - pt[0], (c[1] - pt[1]) * 1.5);
    if (d < bestD) { bestD = d; best = i; }
  }
  const total = cum[cum.length - 1]!;
  return total > 0 ? cum[best]! / total : 0;
}

// ---- derived figures and season comparison ----
// Only arithmetic on engine figures (ratios, differences, counts); nothing is estimated here.

/** Average consumption in kWh/100 km: the engine's energy over the distance of the same route (through the chargers). */
export function kwhPer100(r: DemoResult | undefined): number | null {
  if (!r || r.energyKwh == null || r.distanceKm == null || !(r.distanceKm > 0)) return null;
  return (r.energyKwh / r.distanceKm) * 100;
}

export function fmtKwhPer100(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v)) return 'inconnu';
  return `${nf1f.format(v)}\u202FkWh/100\u202Fkm`;
}

/** Total time (drive + charge), or null when either is missing. */
export function totalSeconds(r: DemoResult | undefined): number | null {
  if (!r || r.driveS == null) return null;
  return r.driveS + (r.chargeS ?? 0);
}

const MINUS = '\u2212';
const signOf = (v: number) => (v > 0 ? '+' : v < 0 ? MINUS : '±');

/** Signed difference with its unit; values rounded as displayed so the sign never contradicts the shown figures. */
export function fmtDelta(v: number | null | undefined, kind: 'kwh' | 'per100' | 'eur' | 'min' | 'km' | 'pct' | 'count'): string {
  if (v == null || !Number.isFinite(v)) return 'non calculé';
  switch (kind) {
    case 'kwh': { const r = Math.round(v * 10) / 10; return r === 0 ? 'identique' : `${signOf(r)}${nf1.format(Math.abs(r))}\u202FkWh`; }
    case 'per100': { const r = Math.round(v * 10) / 10; return r === 0 ? 'identique' : `${signOf(r)}${nf1.format(Math.abs(r))}\u202FkWh/100\u202Fkm`; }
    case 'eur': { const r = Math.round(v * 100) / 100; return r === 0 ? 'identique' : `${signOf(r)}${eur.format(Math.abs(r))}`; }
    case 'min': { const m = Math.round(v / 60); return m === 0 ? 'identique' : `${signOf(m)}${fmtDuration(Math.abs(m) * 60)}`; }
    case 'km': { const r = Math.round(v * 10) / 10; return r === 0 ? 'identique' : `${signOf(r)}${fmtKm(Math.abs(r) * 1000)}`; }
    case 'pct': { const r = Math.round(v); return r === 0 ? 'identique' : `${signOf(r)}${nf0.format(Math.abs(r))}\u00A0pt`; }
    case 'count': return v === 0 ? 'identique' : `${signOf(v)}${nf0.format(Math.abs(v))}`;
  }
}

/** Sentence on the number of charging stops of [b] compared with [a], computed from the counts only. */
export function stopCountText(a: number, b: number, aLabel: string, bLabel: string): string {
  const stop = (n: number) => plural(n, 'arrêt', 'arrêts');
  const al = aLabel.toLowerCase();
  const bl = bLabel.toLowerCase();
  if (a === b) return a === 0 ? `Aucun arrêt de recharge, ni en ${al} ni en ${bl}.` : `Même nombre d’arrêts en ${bl} qu’en ${al} : ${stop(a)}.`;
  const d = Math.abs(b - a);
  return `${stop(d)} de ${b > a ? 'plus' : 'moins'} en ${bl} qu’en ${al} (${nf0.format(b)} contre ${nf0.format(a)}).`;
}

/** The two seasons of the data, in their order, for the comparator (undefined when there are not exactly two). */
export function seasonPair(data: DemoData): [DemoSeason, DemoSeason] | undefined {
  return data.seasons.length === 2 ? [data.seasons[0]!, data.seasons[1]!] : undefined;
}

export interface SeasonSide { season: DemoSeason; result: DemoResult | undefined; ok: boolean }

/** Same trip, vehicle, level and route, in each season. */
export function compareSeasons(data: DemoData, s: Selection): [SeasonSide, SeasonSide] | undefined {
  const pair = seasonPair(data);
  if (!pair) return undefined;
  const side = (season: DemoSeason): SeasonSide => {
    const result = findResult(data, { ...s, season: season.id });
    return { season, result, ok: isOk(result) };
  };
  return [side(pair[0]), side(pair[1])];
}

export interface Deltas {
  energyKwh: number | null;
  per100: number | null;
  totalS: number | null;
  chargeS: number | null;
  stops: number | null;
  charging: number | null;
  energyUsed: number | null;
  distanceKm: number | null;
  arrivalPct: number | null;
}

const diff = (a: number | null | undefined, b: number | null | undefined) => (a == null || b == null ? null : b - a);

/** Differences [b] − [a]; every field is null when a side has no computed result. */
export function seasonDeltas(a: DemoResult | undefined, b: DemoResult | undefined): Deltas {
  const ok = isOk(a) && isOk(b);
  const n = (f: (r: DemoResult) => number | null | undefined) => (ok ? diff(f(a), f(b)) : null);
  return {
    energyKwh: n((r) => r.energyKwh),
    per100: n((r) => kwhPer100(r)),
    totalS: n((r) => totalSeconds(r)),
    chargeS: n((r) => r.chargeS ?? 0),
    stops: n((r) => r.stops?.length ?? 0),
    charging: n((r) => r.costEur?.charging),
    energyUsed: n((r) => r.costEur?.energyUsed),
    distanceKm: n((r) => r.distanceKm),
    arrivalPct: n((r) => r.arrivalPct),
  };
}

/** Labels of the engine's energy contributions (EnergyContributions, libs/ev). */
export const CONTRIBUTION_LABELS: Record<string, string> = {
  speed: 'vitesse (roulement et air)', elevation: 'relief', urban: 'arrêts et relances', aux: 'chauffage ou climatisation et auxiliaires',
  temp: 'effet de la température (batterie, pneus, air)', wind: 'vent', weather: 'pluie ou neige', regen: 'énergie récupérée', calibration: 'correction apprise',
};

/** Per-cause differences b − a in kWh, largest first, from the engine's contributionsWh (absent key = 0). */
export function contributionDeltas(a: DemoResult | undefined, b: DemoResult | undefined, minKwh = 0.05): { key: string; kwh: number }[] {
  const ca = a?.contributionsWh;
  const cb = b?.contributionsWh;
  if (!ca || !cb) return [];
  const keys = new Set([...Object.keys(ca), ...Object.keys(cb)]);
  return [...keys]
    .map((key) => ({ key, kwh: ((cb[key] ?? 0) - (ca[key] ?? 0)) / 1000 }))
    .filter((d) => Math.abs(d.kwh) >= minKwh)
    .sort((x, y) => Math.abs(y.kwh) - Math.abs(x.kwh));
}

/** How many stations of [b] are not used in [a] (by IRVE id), and the highest level reached at a charger on each side. */
export function stationChanges(a: DemoResult | undefined, b: DemoResult | undefined): { changed: number; total: number; maxDepartA: number | null; maxDepartB: number | null } {
  const sa = a?.stops ?? [];
  const sb = b?.stops ?? [];
  const ids = new Set(sa.map((x) => x.irveId ?? `${x.lat},${x.lon}`));
  const changed = sb.filter((x) => !ids.has(x.irveId ?? `${x.lat},${x.lon}`)).length;
  const max = (xs: DemoStop[]) => (xs.length ? Math.max(...xs.map((x) => x.departPct ?? -Infinity)) : null);
  const ma = max(sa);
  const mb = max(sb);
  return { changed, total: sb.length, maxDepartA: ma != null && Number.isFinite(ma) ? ma : null, maxDepartB: mb != null && Number.isFinite(mb) ? mb : null };
}

/**
 * Battery level along the trip from the engine's values only: start level, then at each stop the arrival and departure
 * levels at its route km, then the arrival level. [km, %] points; straight lines between them are the caller's choice.
 * Returns [] when a value is missing (no partial curve).
 */
export function batteryPoints(r: DemoResult | undefined, startPct: number): [number, number][] {
  if (!isOk(r) || r.distanceKm == null || r.arrivalPct == null) return [];
  const pts: [number, number][] = [[0, startPct]];
  for (const s of r.stops ?? []) {
    if (s.routeKm == null || s.arrivePct == null || s.departPct == null) return [];
    pts.push([s.routeKm, s.arrivePct], [s.routeKm, s.departPct]);
  }
  pts.push([r.distanceKm, r.arrivalPct]);
  return pts;
}
