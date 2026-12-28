// What the home simulator shows for one selection, as display strings. Shared by the build (first paint, no script)
// and the browser, so both always print the same thing. Every figure is a value of demo.json; nothing is computed
// beyond the totals and ratios demo-core already defines.
import {
  ROUTE_LABELS, findResult, fmtDelta, fmtDuration, fmtEur, fmtKm, fmtKwhPer100, fmtPct, fmtPrudentPct, isOk, kwhPer100, paramsFlag, plural, totalSeconds,
} from './demo-core.ts';
import { mapSvg } from './map-svg.ts';
import type { DemoData, DemoResult, Selection } from './demo-types.ts';

export const SIM_ROUTE_LABELS: Record<string, string> = { ...ROUTE_LABELS, motorway: 'Le plus rapide', noMotorway: 'Sans autoroute', noToll: 'Sans péage', eco: 'Le plus économe' };
export const routeLabel = (id: string) => SIM_ROUTE_LABELS[id] ?? id;

export interface SimStop { name: string; town: string; levels: string; time: string; power: string }
export interface SimView {
  ok: boolean;
  /** Arrival level as a number, for the short count animation; null when there is no result. */
  arrival: number | null;
  text: Record<string, string>;
  stops: SimStop[];
}

export function simView(data: DemoData, s: Selection): SimView {
  const r = findResult(data, s);
  const sc = data.scenarios.find((x) => x.id === s.scenario);
  const title = `${data.places[sc?.from ?? '']?.name ?? ''} → ${data.places[sc?.to ?? '']?.name ?? s.scenario}`;
  const v = data.vehicles.find((x) => x.id === s.vehicle);
  const flag = paramsFlag(v);
  const reason = r?.reason;
  if (!isOk(r)) {
    return { ok: false, arrival: null, stops: [], text: { title, reason: reason ?? 'Pas de résultat précalculé pour ces réglages.', flag: flag ? `${v?.name} : ${flag}.` : '' } };
  }
  const stops = r.stops ?? [];
  const other = data.seasons.find((x) => x.id !== s.season);
  const o: DemoResult | undefined = other ? findResult(data, { ...s, season: other.id }) : undefined;
  const d = isOk(o) && r.arrivalPct != null && o.arrivalPct != null ? o.arrivalPct - r.arrivalPct : null;
  const dn = isOk(o) ? (o.stops ?? []).length - stops.length : 0;
  const cost = r.costEur;
  return {
    ok: true,
    arrival: r.arrivalPct ?? null,
    stops: stops.map((st) => ({
      name: st.name, town: st.town ?? '', levels: `${fmtPct(st.arrivePct)} → ${fmtPct(st.departPct)}`, time: fmtDuration(st.chargeS),
      power: st.powerKw != null ? `${Math.round(st.powerKw)}\u00A0kW` : 'puissance inconnue',
    })),
    text: {
      title,
      arrival: fmtPct(r.arrivalPct),
      prudent: fmtPrudentPct(r.arrivalPrudentPct),
      distance: fmtKm((r.distanceKm ?? NaN) * 1000),
      drive: fmtDuration(r.driveS),
      total: fmtDuration(totalSeconds(r)),
      stops: stops.length ? plural(stops.length, 'recharge', 'recharges') : 'Aucune',
      charge: stops.length ? fmtDuration(r.chargeS) : '0\u00A0min',
      per100: fmtKwhPer100(kwhPer100(r)),
      cost: fmtEur(cost?.energyUsed),
      paid: stops.length && cost?.charging != null ? `${fmtEur(cost.charging)} payés aux bornes` : 'batterie de départ au prix du domicile',
      tolls: cost?.tolls != null ? fmtEur(cost.tolls) : 'Non chiffrés',
      other: other && isOk(o) && d != null
        ? `${other.label}, ${other.outsideC ?? '?'}\u00A0°C : ${fmtPct(o.arrivalPct)} à l’arrivée (${fmtDelta(d, 'pct')})${dn ? `, ${fmtDelta(dn, 'count')}\u00A0${Math.abs(dn) > 1 ? 'recharges' : 'recharge'}` : ''}.`
        : '',
      flag: flag ? `${v?.name} : ${flag}.` : '',
    },
  };
}

/** Inner SVG of the trip map (route of the chosen variant, engine stops). */
export function simMap(data: DemoData, s: Selection, basemap: unknown, width: number, height: number): string {
  const sc = data.scenarios.find((x) => x.id === s.scenario);
  const r = findResult(data, s);
  const route = sc?.routes[s.route]?.geometry;
  if (!sc || !route) return '';
  const stops = isOk(r) ? (r.stops ?? []) : [];
  return mapSvg({
    basemap, route, from: data.places[sc.from], to: data.places[sc.to], width, height, pad: 0.12, animate: true, labels: true,
    stops: stops.map((x, i) => ({ lat: x.lat, lon: x.lon, label: stops.length <= 4 ? String(i + 1) : '' })),
  });
}
