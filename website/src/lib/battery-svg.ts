// SVG of the battery level along a trip. Only the engine's own values are drawn (start level, arrival and departure
// level at each stop, arrival level), joined by straight lines: no curve is invented between them.
import type { DemoStop } from './demo-types.ts';

export interface BatterySeries {
  id: string;
  label: string;
  points: readonly (readonly [number, number])[];
  stops?: readonly DemoStop[];
  /** The series shown in detail (map and stop list): drawn solid and on top, with its stop markers. */
  main?: boolean;
}

export interface BatteryInput {
  series: readonly BatterySeries[];
  width?: number;
  height?: number;
  /** Reserve kept at the arrival by the planner (percent), drawn as a dotted line when known. */
  reservePct?: number | null;
}

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);

/** A "nice" tick step (1, 2 or 5 × 10^n) giving about [n] intervals over [max]. */
export function niceStep(max: number, n = 5): number {
  if (!(max > 0)) return 1;
  const raw = max / n;
  const p = 10 ** Math.floor(Math.log10(raw));
  const m = raw / p;
  return (m <= 1 ? 1 : m <= 2 ? 2 : m <= 5 ? 5 : 10) * p;
}

export function batterySvg(b: BatteryInput): string {
  const W = b.width ?? 640;
  const H = b.height ?? 230;
  const L = 40, R = 12, T = 12, B = 30;
  const series = b.series.filter((s) => s.points.length >= 2);
  if (!series.length) return '';
  const maxKm = Math.max(...series.map((s) => s.points[s.points.length - 1]![0]), 1);
  const x = (km: number) => L + (km / maxKm) * (W - L - R);
  const y = (pct: number) => T + (1 - Math.max(0, Math.min(100, pct)) / 100) * (H - T - B);
  const out: string[] = [];
  for (const p of [0, 25, 50, 75, 100]) {
    out.push(`<line class="b-grid" x1="${L}" x2="${W - R}" y1="${y(p).toFixed(1)}" y2="${y(p).toFixed(1)}"/>`);
    out.push(`<text class="b-tick" x="${L - 6}" y="${(y(p) + 4).toFixed(1)}" text-anchor="end">${p}\u202F%</text>`);
  }
  const step = niceStep(maxKm, W < 500 ? 4 : 6);
  for (let km = 0; km <= maxKm + 1e-9; km += step) {
    out.push(`<text class="b-tick" x="${x(km).toFixed(1)}" y="${H - 10}" text-anchor="middle">${Math.round(km)}</text>`);
  }
  out.push(`<text class="b-tick" x="${W - R}" y="${H - 10}" text-anchor="end" dy="0">km</text>`);
  if (b.reservePct != null && Number.isFinite(b.reservePct)) {
    const ry = y(b.reservePct).toFixed(1);
    out.push(`<line class="b-reserve" x1="${L}" x2="${W - R}" y1="${ry}" y2="${ry}"/>`);
    out.push(`<text class="b-reserve-t" x="${L + 6}" y="${(y(b.reservePct) + 14).toFixed(1)}">réserve visée ${Math.round(b.reservePct)}\u202F%</text>`);
  }
  const ordered = [...series].sort((a, c) => Number(!!a.main) - Number(!!c.main));
  for (const s of ordered) {
    const d = s.points.map(([km, p], i) => `${i ? 'L' : 'M'}${x(km).toFixed(1)} ${y(p).toFixed(1)}`).join('');
    out.push(`<path class="b-line b-${esc(s.id)}${s.main ? ' b-main' : ''}" d="${d}"/>`);
  }
  for (const s of ordered) {
    if (!s.main) continue;
    (s.stops ?? []).forEach((st, i) => {
      if (st.routeKm == null || st.arrivePct == null || st.departPct == null) return;
      const cx = x(st.routeKm).toFixed(1);
      out.push(`<g class="b-stop" data-stop="${i}"><line x1="${cx}" x2="${cx}" y1="${y(st.arrivePct).toFixed(1)}" y2="${y(st.departPct).toFixed(1)}"/>`
        + `<circle cx="${cx}" cy="${y(st.arrivePct).toFixed(1)}" r="3.5"/><circle cx="${cx}" cy="${y(st.departPct).toFixed(1)}" r="3.5"/></g>`);
    });
  }
  return `<svg class="batt" viewBox="0 0 ${W} ${H}" role="img" aria-hidden="true" preserveAspectRatio="xMidYMid meet">${out.join('')}</svg>`;
}
