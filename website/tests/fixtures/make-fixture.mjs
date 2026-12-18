// Builds tests/fixtures/demo.fixture.json: SYNTHETIC test data for the demonstrator's logic and for layout work.
// It is never shipped: the site only reads it when DEMO_FIXTURE=1, and then shows a "données de test" banner.
import { writeFileSync } from 'node:fs';

const wp = {
  royan: [[2.019, 50.258], [1.853, 50.105], [1.099, 49.443], [0.092, 48.432], [0.199, 47.996], [0.684, 47.394], [0.34, 46.58], [-0.465, 46.323], [-0.633, 45.746], [-1.029, 45.624]],
  amiens: [[2.019, 50.258], [1.95, 50.16], [1.92, 50.05], [2.12, 49.95], [2.3, 49.894]],
  hesdin: [[2.019, 50.258], [2.0, 50.3], [2.02, 50.34], [2.0275, 50.3715]],
};
const dense = (pts) => pts.flatMap((p, i) => (i === 0 ? [p] : Array.from({ length: 8 }, (_, k) => {
  const a = pts[i - 1], t = (k + 1) / 8; return [a[0] + (p[0] - a[0]) * t + Math.sin(k) * 0.01, a[1] + (p[1] - a[1]) * t];
})));
const route = (id, km, h, avail = true) => avail
  ? { available: true, distanceM: km * 1000, driveS: h * 3600, geometry: dense(wp[id]), elevation: [[0, 120], [km / 2, 80], [km, 20]], tollStatus: id === 'royan' ? 'unknown' : 'none' }
  : { available: false, reason: 'identique à l’itinéraire avec autoroutes' };
const scenarios = [
  { id: 'hesdin', from: 'boufflers', to: 'hesdin', routes: { motorway: route('hesdin', 15.5, 0.33), noMotorway: route('hesdin', 0, 0, false) }, basemap: 'basemap-test.json' },
  { id: 'amiens', from: 'boufflers', to: 'amiens', routes: { motorway: route('amiens', 63, 0.9), noMotorway: route('amiens', 66, 1.05) }, basemap: 'basemap-test.json' },
  { id: 'royan', from: 'boufflers', to: 'royan', routes: { motorway: route('royan', 681, 6.6), noMotorway: route('royan', 640, 8.9) }, basemap: 'basemap-test.json' },
];
const vehicles = [{ id: 'veh-a', name: 'Véhicule de test A', usableKwh: 46 }, { id: 'veh-b', name: 'Véhicule de test B', usableKwh: 75 }];
const seasons = [{ id: 'summer', label: 'Été', outsideC: 25, cabin: 'climatisation' }, { id: 'winter', label: 'Hiver', outsideC: 2, cabin: 'chauffage' }];
const socLevels = [20, 40, 60, 80, 100];
const results = [];
for (const sc of scenarios) for (const [rk, r] of Object.entries(sc.routes)) for (const v of vehicles) for (const soc of socLevels) for (const se of seasons) {
  if (!r.available) continue;
  if (sc.id === 'hesdin' && soc === 20 && se.id === 'winter') { results.push({ scenario: sc.id, route: rk, vehicle: v.id, soc, season: se.id, status: 'unavailable', reason: 'test' }); continue; }
  const per = (se.id === 'winter' ? 0.2 : 0.15) * (v.id === 'veh-a' ? 1 : 1.1);
  const kwh = r.distanceM / 1000 * per;
  const used = kwh / v.usableKwh * 100;
  const geom = r.geometry;
  let stops = [];
  if (soc - used < 15) {
    const n = Math.ceil((used - soc + 15) / 60);
    stops = Array.from({ length: n }, (_, i) => { const g = geom[Math.floor(geom.length * (i + 1) / (n + 1))];
      return { name: `Borne de test ${i + 1}`, operator: null, lon: g[0], lat: g[1], routeKm: Math.round(r.distanceM / 1000 * (i + 1) / (n + 1)), powerKw: 100, arrivePct: 14, departPct: 80, chargeS: 1500, costEur: i % 2 ? null : 14.2, costSource: i % 2 ? 'inconnu' : 'tarif de test' }; });
  }
  results.push({ scenario: sc.id, route: rk, vehicle: v.id, soc, season: se.id, status: 'ok', driveS: r.driveS, chargeS: stops.reduce((a, s) => a + s.chargeS, 0), energyKwh: kwh,
    arrivalPct: stops.length ? 22 : Math.round(soc - used), arrivalPrudentPct: stops.length ? 18 : Math.round(soc - used * 1.1), stops,
    costEur: { energyHome: null, charging: stops.length ? 28.4 : null, tolls: null, total: null, note: 'données de test' },
    contributionsWh: { rolling: kwh * 300, aero: kwh * 350, elevation: kwh * 60, regen: -kwh * 80, aux: kwh * (se.id === 'winter' ? 180 : 70), temperature: kwh * (se.id === 'winter' ? 90 : 10), urban: kwh * 40 } });
}
const data = {
  schema: 1, generatedAt: '2026-01-01T00:00:00Z', engine: { commit: 'TEST', notes: ['Données SYNTHÉTIQUES de test, pas un calcul du moteur.'] },
  attribution: ['Données de test'],
  places: { boufflers: { name: 'Boufflers', detail: 'centre du village', lat: 50.258, lon: 2.019 }, hesdin: { name: 'Hesdin', lat: 50.3715, lon: 2.0275 }, amiens: { name: 'Amiens', lat: 49.894, lon: 2.3 }, royan: { name: 'Royan', lat: 45.624, lon: -1.029 } },
  vehicles, seasons, socLevels, scenarios, results,
};
writeFileSync(new URL('./demo.fixture.json', import.meta.url), JSON.stringify(data));
const basemap = { type: 'FeatureCollection', features: [
  { type: 'Feature', properties: { kind: 'coast' }, geometry: { type: 'LineString', coordinates: [[2.55, 51.08], [1.6, 50.9], [1.58, 50.4], [1.4, 50.1], [0.2, 49.7], [-1.2, 49.6], [-1.9, 48.7], [-4.7, 48.4], [-4.2, 47.8], [-2.2, 47.2], [-1.2, 46.2], [-1.1, 45.5], [-1.25, 44.5]] } },
  { type: 'Feature', properties: { kind: 'road-major' }, geometry: { type: 'LineString', coordinates: [[2.3, 49.9], [2.35, 48.86], [1.9, 47.9], [0.7, 47.4]] } },
  { type: 'Feature', properties: { kind: 'place', name: 'Paris' }, geometry: { type: 'Point', coordinates: [2.35, 48.86] } },
  { type: 'Feature', properties: { kind: 'place', name: 'Rouen' }, geometry: { type: 'Point', coordinates: [1.099, 49.443] } },
  { type: 'Feature', properties: { kind: 'place', name: 'Tours' }, geometry: { type: 'Point', coordinates: [0.684, 47.394] } },
]};
writeFileSync(new URL('./basemap-test.json', import.meta.url), JSON.stringify(basemap));
console.log('ok', results.length);
