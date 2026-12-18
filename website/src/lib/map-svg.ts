// SVG markup of a scenario map, shared by the build (hero, chronology) and the demonstrator (browser).
// Everything drawn comes from demo.json and its basemap; nothing is invented here.
import { basemapFeatures, featureKind, fitFrame, framePoints, fractionAlong, geometryLines, pathD } from './demo-core.ts';
import type { LonLat } from './demo-types.ts';

export interface MapStop { lat: number; lon: number; name?: string; label?: string }
export interface MapInput {
  basemap?: unknown;
  route?: readonly LonLat[] | undefined;
  stops?: readonly MapStop[];
  from?: { lat: number; lon: number; name?: string } | undefined;
  to?: { lat: number; lon: number; name?: string } | undefined;
  width: number;
  height: number;
  pad?: number;
  /** Adds the classes that let CSS draw the route, then pop the hexagons in order. */
  animate?: boolean;
  labels?: boolean;
  /** Adds an invisible hit area around each stop (hover and tap targets of the demonstrator). */
  interactive?: boolean;
  /** Extra lon/lat to keep inside the frame. */
  extent?: readonly LonLat[];
}

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);

export const HEX_PATH = 'M0 -11 9.5 -5.5v11L0 11l-9.5 -5.5v-11Z';
export const BOLT_PATH = 'M1.2 -6.6 -3.6 1h3.4l-1 5.8 5-7.9h-3.4z';

export function mapSvg(m: MapInput): string {
  const stops = m.stops ?? [];
  const pts = framePoints(m.route, stops);
  if (m.from) pts.push([m.from.lon, m.from.lat]);
  if (m.to) pts.push([m.to.lon, m.to.lat]);
  if (m.extent) pts.push(...m.extent);
  const f = fitFrame(pts, m.width, m.height, m.pad ?? 0.1);
  const out: string[] = [];
  const places: { x: number; y: number; name: string; rank: number }[] = [];

  // Basemap, painted in layers so roads never cover water labels etc.
  const layers: Record<string, string[]> = { land: [], water: [], river: [], coast: [], boundary: [], 'road-minor': [], 'road-major': [], other: [], place: [] };
  for (const feat of basemapFeatures(m.basemap)) {
    const kind = featureKind(feat);
    if (kind === 'place') {
      if (!m.labels) continue;
      const c = feat.geometry?.coordinates;
      const name = feat.properties?.['name'];
      if (Array.isArray(c) && typeof c[0] === 'number' && typeof c[1] === 'number' && typeof name === 'string') {
        const [x, y] = f.p([c[0], c[1]]);
        if (x < 8 || y < 8 || x > m.width - 8 || y > m.height - 8) continue;
        places.push({ x, y, name, rank: feat.properties?.['kind'] === 'city' ? 0 : 1 });
      }
      continue;
    }
    const closed = kind === 'land' || (kind === 'water' && (feat.geometry?.type ?? '').includes('Polygon'));
    const d = geometryLines(feat.geometry).map((l) => pathD(l, f, closed)).join('');
    // Open water lines (rivers) are strokes: filling them would paint wedges across the map.
    if (d) layers[kind === 'water' && !closed ? 'river' : kind]!.push(d);
  }
  for (const k of ['land', 'water', 'river', 'coast', 'boundary', 'road-minor', 'road-major', 'other'] as const) {
    const ds = layers[k]!;
    if (ds.length) out.push(`<path class="m-${k}" d="${ds.join('')}"/>`);
  }
  // Greedy label placement: cities first, a label never covers another label, the route or a stop.
  const taken: [number, number, number, number][] = [];
  const hit = (b: [number, number, number, number]) =>
    b[0] < 2 || b[2] > m.width - 2 || taken.some((t) => b[0] < t[2] && b[2] > t[0] && b[1] < t[3] && b[3] > t[1]);
  const guard = (x: number, y: number, r: number) => taken.push([x - r, y - r, x + r, y + r]);
  if (m.route) {
    let last: [number, number] | null = null;
    for (const q of m.route) {
      const [x, y] = f.p(q);
      if (!last || Math.hypot(x - last[0], y - last[1]) > 5) { guard(x, y, 5); last = [x, y]; }
    }
  }
  for (const s of stops) { const [x, y] = f.p([s.lon, s.lat]); guard(x, y, 13); }
  for (const e of [m.from, m.to]) if (e) { const [x, y] = f.p([e.lon, e.lat]); guard(x, y, 12); }
  places.sort((a, b) => a.rank - b.rank);
  for (const pl of places) {
    const w = pl.name.length * 6.2 + 8;
    const right: [number, number, number, number] = [pl.x - 3, pl.y - 8, pl.x + w, pl.y + 7];
    const left: [number, number, number, number] = [pl.x - w, pl.y - 8, pl.x + 3, pl.y + 7];
    let dx: number | null = null;
    if (!hit(right)) { dx = 6; taken.push(right); } else if (!hit(left)) { dx = -6; taken.push(left); }
    if (dx === null) continue;
    layers['place']!.push(`<g class="m-place" transform="translate(${pl.x.toFixed(1)} ${pl.y.toFixed(1)})"><circle r="2"/><text x="${dx}" y="4"${dx < 0 ? ' text-anchor="end"' : ''}>${esc(pl.name)}</text></g>`);
  }
  if (layers['place']!.length) out.push(`<g class="m-places">${layers['place']!.join('')}</g>`);

  if (m.route && m.route.length > 1) {
    const d = pathD(m.route, f);
    out.push(`<path class="m-route-casing" d="${d}"/>`);
    out.push(`<path class="m-route${m.animate ? ' m-draw' : ''}" pathLength="1" d="${d}"/>`);
  }
  if (m.from) {
    const [x, y] = f.p([m.from.lon, m.from.lat]);
    out.push(`<circle class="m-start" cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="6.5"/>`);
  }
  stops.forEach((s, i) => {
    const [x, y] = f.p([s.lon, s.lat]);
    const t = m.route ? fractionAlong(m.route, [s.lon, s.lat]) : (i + 1) / (stops.length + 1);
    out.push(
      `<g class="m-stop${m.animate ? ' m-pop' : ''}" data-stop="${i}" style="--t:${t.toFixed(3)}" transform="translate(${x.toFixed(1)} ${y.toFixed(1)})">`
      + (m.interactive ? '<circle class="m-hit" r="18"/>' : '')
      + `<g class="m-stop-in"><path class="m-hex" d="${HEX_PATH}"/><path class="m-bolt" d="${BOLT_PATH}"/></g>`
      + (s.label ? `<text class="m-stop-label" x="14" y="4">${esc(s.label)}</text>` : '')
      + '</g>',
    );
  });
  if (m.to) {
    const [x, y] = f.p([m.to.lon, m.to.lat]);
    out.push(
      `<g class="m-end${m.animate ? ' m-pop' : ''}" style="--t:1" transform="translate(${x.toFixed(1)} ${y.toFixed(1)})">`
      + '<rect x="-10" y="-10" width="20" height="20" rx="5"/><path d="M-3.5 6V-5.5M-3.5 -5.2h7l-1.6 2.6 1.6 2.6h-7"/></g>',
    );
  }
  return out.join('');
}
