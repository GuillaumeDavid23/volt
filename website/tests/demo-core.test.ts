// Logic of the demonstrator, on the SYNTHETIC fixture (tests/fixtures/demo.fixture.json).
// Run: npm run test:unit
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  availableValues, batteryPoints, categories, categoryOf, compareSeasons, contributionDeltas, defaultSelection, findResult, fitFrame, fmtDelta, fmtDuration, fmtEur,
  fmtKm, fmtKwhPer100, fmtPct, fmtPrudentPct, isDemoData, isOk, kwhPer100, paramsFlag, pathD, repair, seasonDeltas, stationChanges, stopCountText, usesClassDefaults,
} from '../src/lib/demo-core.ts';
import { batterySvg, niceStep } from '../src/lib/battery-svg.ts';
import type { DemoData, Selection } from '../src/lib/demo-types.ts';
import { mapSvg } from '../src/lib/map-svg.ts';

const data: DemoData = JSON.parse(readFileSync(new URL('./fixtures/demo.fixture.json', import.meta.url), 'utf8'));
const basemap: unknown = JSON.parse(readFileSync(new URL('./fixtures/basemap-test.json', import.meta.url), 'utf8'));

test('the fixture has the demo.json shape', () => {
  assert.ok(isDemoData(data));
  assert.equal(isDemoData({ schema: 1 }), false);
  assert.equal(isDemoData(null), false);
});

test('the default selection is a computed result, long trip first', () => {
  const s = defaultSelection(data);
  assert.ok(s);
  assert.equal(s.scenario, 'royan');
  assert.ok(isOk(findResult(data, s)));
});

test('an unavailable combination is never shown as a result', () => {
  const s: Selection = { scenario: 'abbeville', route: 'motorway', vehicle: 'veh-a', soc: 20, season: 'winter' };
  const r = findResult(data, s);
  assert.ok(r);
  assert.equal(isOk(r), false);
  assert.equal(availableValues(data, s, 'soc').has(20), false);
  assert.equal(availableValues(data, { ...s, season: 'summer' }, 'soc').has(20), true);
});

test('a route that was not computed disables its option', () => {
  const s: Selection = { scenario: 'abbeville', route: 'motorway', vehicle: 'veh-a', soc: 80, season: 'summer' };
  assert.deepEqual([...availableValues(data, s, 'route')], ['motorway']);
  assert.deepEqual([...availableValues(data, { ...s, scenario: 'royan' }, 'route')].sort(), ['motorway', 'noMotorway']);
});

test('repair keeps the control the visitor changed and moves the others', () => {
  const s: Selection = { scenario: 'abbeville', route: 'noMotorway', vehicle: 'veh-b', soc: 80, season: 'summer' };
  const fixed = repair(data, s, 'scenario');
  assert.equal(fixed.scenario, 'abbeville');
  assert.equal(fixed.route, 'motorway');
  assert.equal(fixed.vehicle, 'veh-b');
  assert.ok(isOk(findResult(data, fixed)));
  const ok: Selection = { scenario: 'royan', route: 'motorway', vehicle: 'veh-a', soc: 80, season: 'summer' };
  assert.deepEqual(repair(data, ok, 'soc'), ok);
});

test('French formatting, and "inconnu" for what is missing', () => {
  assert.equal(fmtKm(15500), '15,5\u202Fkm');
  assert.equal(fmtKm(681000), '681\u202Fkm');
  assert.equal(fmtDuration(20 * 60), '20\u00A0min');
  assert.equal(fmtDuration(3600 * 7 + 51 * 60), '7\u00A0h\u00A051');
  assert.equal(fmtDuration(7200), '2\u00A0h');
  assert.equal(fmtPct(21.6), '22\u202F%');
  assert.equal(fmtPct(null), 'inconnu');
  assert.equal(fmtEur(null), 'inconnu');
  assert.match(fmtEur(14.2), /^14,20\s€$/);
});

test('the projection keeps the frame inside the viewBox and north up', () => {
  const pts = [[2.3075, 49.8906], [-1.029, 45.624]] as const;
  const f = fitFrame(pts, 640, 520, 0.1);
  for (const p of pts) {
    const [x, y] = f.p(p);
    assert.ok(x >= 0 && x <= 640 && y >= 0 && y <= 520, `${x},${y}`);
  }
  assert.ok(f.p(pts[0])[1] < f.p(pts[1])[1], 'Amiens is north of Royan');
  assert.match(pathD(pts, f), /^M[\d.]+ [\d.]+L[\d.]+ [\d.]+$/);
});

test('the map draws the route, one hexagon per stop and escapes names', () => {
  const s = defaultSelection(data)!;
  const r = findResult(data, s)!;
  const sc = data.scenarios.find((x) => x.id === s.scenario)!;
  const svg = mapSvg({
    basemap, route: sc.routes[s.route]!.geometry, stops: [...(r.stops ?? []), { lat: 48, lon: 1, label: '<b>' }],
    from: data.places['amiens'], to: data.places['royan'], width: 640, height: 520, labels: true, animate: true,
  });
  assert.equal((svg.match(/class="m-stop[" ]/g) ?? []).length, (r.stops?.length ?? 0) + 1);
  assert.ok(svg.includes('m-route m-draw'));
  assert.ok(svg.includes('&lt;b&gt;'));
  assert.ok(!svg.includes('<b>'));
});

test('every trip belongs to one category, picked before the destination', () => {
  const cats = categories(data);
  assert.deepEqual(cats.map((c) => c.id), ['quotidien', 'weekend', 'vacances']);
  for (const sc of data.scenarios) assert.equal(categoryOf(data, sc.id)?.id, sc.category);
  assert.equal(categoryOf(data, 'royan')?.label, 'Vacances');
  const { categories: _omit, ...flat } = data;
  assert.deepEqual(categories(flat)[0]?.scenarios, data.scenarios.map((s) => s.id));
});

test('a vehicle on class default parameters is flagged', () => {
  assert.equal(usesClassDefaults(data.vehicles.find((v) => v.id === 'veh-b')), true);
  assert.equal(usesClassDefaults(data.vehicles.find((v) => v.id === 'veh-a')), false);
  assert.equal(usesClassDefaults(undefined), false);
  assert.equal(paramsFlag(data.vehicles.find((v) => v.id === 'veh-b')), 'paramètres génériques');
  assert.equal(paramsFlag(data.vehicles.find((v) => v.id === 'veh-a')), null);
  assert.equal(paramsFlag(undefined), null);
  assert.equal(paramsFlag({ id: 'x', name: 'X', paramsOrigin: 'PARTLY_PUBLISHED' }), 'paramètres en partie estimés');
  assert.equal(paramsFlag({ id: 'x', name: 'X', paramsOrigin: 'PARTLY_PUBLISHED', paramsLabel: 'surface estimée' }), 'surface estimée');
});

test('the published vehicles say where their parameters come from', () => {
  const real: DemoData = JSON.parse(readFileSync(new URL('../src/data/demo/demo.json', import.meta.url), 'utf8'));
  const kona = real.vehicles.find((v) => v.id === 'hyundai-kona-sx2-48');
  assert.equal(kona?.paramsOrigin, 'PARTLY_PUBLISHED');
  assert.equal(paramsFlag(kona), 'paramètres publiés, surface frontale estimée, chauffage supposé résistif');
  for (const id of ['peugeot-e208-2020', 'peugeot-e208-2023']) {
    const v = real.vehicles.find((x) => x.id === id);
    assert.equal(v?.paramsOrigin, 'PUBLISHED');
    assert.equal(paramsFlag(v), null);
  }
  assert.ok(!real.vehicles.some((v) => paramsFlag(v) === 'paramètres génériques'));
});

test('the public data starts from Amiens and never names the internal start point', () => {
  const real: DemoData = JSON.parse(readFileSync(new URL('../src/data/demo/demo.json', import.meta.url), 'utf8'));
  assert.equal(real.origin, 'amiens');
  for (const sc of real.scenarios) assert.equal(sc.from, 'amiens');
  assert.ok(!/départ rural|"rural"/i.test(JSON.stringify(real)));
  assert.ok(new Set(real.categories?.map((c) => c.id)).size >= 3);
});

test('rivers are drawn as strokes, never as filled water areas', () => {
  const svg = mapSvg({
    basemap: { type: 'FeatureCollection', features: [{ type: 'Feature', properties: { kind: 'river', name: 'Somme' }, geometry: { type: 'LineString', coordinates: [[2.3, 49.9], [1.8, 50.1]] } }] },
    route: [[2.3, 49.9], [1.8, 50.1]], width: 640, height: 520,
  });
  assert.ok(svg.includes('class="m-river"'));
  assert.ok(!svg.includes('class="m-water"'));
});

// ---- V3: season comparator, derived figures, battery profile ----

test('average consumption is the engine energy over the distance through the chargers', () => {
  const r = { scenario: 'x', route: 'm', vehicle: 'v', soc: 80, season: 'summer', status: 'ok', energyKwh: 130.9, distanceKm: 666.9 };
  assert.ok(Math.abs(kwhPer100(r)! - 19.628) < 0.001);
  assert.equal(fmtKwhPer100(kwhPer100(r)), '19,6\u202FkWh/100\u202Fkm');
  assert.equal(kwhPer100({ ...r, distanceKm: 0 }), null);
  assert.equal(kwhPer100({ ...r, energyKwh: null }), null);
  assert.equal(kwhPer100(undefined), null);
  assert.equal(fmtKwhPer100(null), 'inconnu');
});

test('signed deltas carry a sign and a unit, and say when nothing changes', () => {
  assert.equal(fmtDelta(20.9, 'kwh'), '+20,9\u202FkWh');
  assert.equal(fmtDelta(-3.44, 'per100'), '\u22123,4\u202FkWh/100\u202Fkm');
  assert.equal(fmtDelta(16.27, 'eur').replace(/\s/g, ' '), '+16,27 €');
  assert.equal(fmtDelta(2253, 'min'), '+38\u00A0min');
  assert.equal(fmtDelta(-3720, 'min'), '\u22121\u00A0h\u00A002');
  assert.equal(fmtDelta(1, 'count'), '+1');
  assert.equal(fmtDelta(-8.3, 'km'), '\u22128,3\u202Fkm');
  assert.equal(fmtDelta(0.04, 'kwh'), 'identique');
  assert.equal(fmtDelta(0, 'count'), 'identique');
  assert.equal(fmtDelta(20, 'min'), 'identique');
  assert.equal(fmtDelta(null, 'kwh'), 'non calculé');
});

test('the stop-count sentence follows the actual counts (more, same, fewer, none)', () => {
  assert.equal(stopCountText(4, 4, 'Été', 'Hiver'), 'Même nombre d’arrêts en hiver qu’en été : 4\u00A0arrêts.');
  assert.equal(stopCountText(4, 5, 'Été', 'Hiver'), '1\u00A0arrêt de plus en hiver qu’en été (5 contre 4).');
  assert.equal(stopCountText(3, 1, 'Été', 'Hiver'), '2\u00A0arrêts de moins en hiver qu’en été (1 contre 3).');
  assert.equal(stopCountText(0, 0, 'Été', 'Hiver'), 'Aucun arrêt de recharge, ni en été ni en hiver.');
  assert.ok(!/plus/.test(stopCountText(2, 2, 'Été', 'Hiver')));
});

test('the comparator pairs the same trip, vehicle, level and route in both seasons', () => {
  const s: Selection = { scenario: 'royan', route: 'motorway', vehicle: 'veh-a', soc: 80, season: 'summer' };
  const sides = compareSeasons(data, s)!;
  assert.deepEqual(sides.map((x) => x.season.id), ['summer', 'winter']);
  assert.ok(sides.every((x) => x.ok));
  for (const x of sides) {
    assert.equal(x.result!.soc, 80);
    assert.equal(x.result!.vehicle, 'veh-a');
  }
  const [a, b] = sides.map((x) => x.result!);
  const d = seasonDeltas(a, b);
  assert.equal(d.stops, (b!.stops?.length ?? 0) - (a!.stops?.length ?? 0));
  assert.ok(Math.abs(d.energyKwh! - (b!.energyKwh! - a!.energyKwh!)) < 1e-9);
  assert.ok(Math.abs(d.per100! - (kwhPer100(b)! - kwhPer100(a)!)) < 1e-9);
});

test('no delta when one season has no computed result', () => {
  const s: Selection = { scenario: 'abbeville', route: 'motorway', vehicle: 'veh-a', soc: 20, season: 'summer' };
  const [a, b] = compareSeasons(data, s)!;
  assert.equal(a.ok, true);
  assert.equal(b.ok, false);
  const d = seasonDeltas(a.result, b.ok ? b.result : undefined);
  assert.ok(Object.values(d).every((v) => v === null));
  assert.ok(Object.values(seasonDeltas(a.result, b.result)).every((v) => v === null));
});

test('energy contribution deltas come from the engine split, largest first, small ones dropped', () => {
  const base = { scenario: 'x', route: 'm', vehicle: 'v', soc: 80, season: 'summer', status: 'ok' };
  const a = { ...base, contributionsWh: { speed: 90000, aux: 5000, temp: -200, regen: -2000 } };
  const b = { ...base, season: 'winter', contributionsWh: { speed: 90020, aux: 9000, temp: 12000, regen: -2100 } };
  assert.deepEqual(contributionDeltas(a, b), [{ key: 'temp', kwh: 12.2 }, { key: 'aux', kwh: 4 }, { key: 'regen', kwh: -0.1 }]);
  assert.deepEqual(contributionDeltas(a, { ...b, contributionsWh: null }), []);
});

test('station changes compare IRVE ids and the highest level reached at a charger', () => {
  const base = { scenario: 'x', route: 'm', vehicle: 'v', soc: 80, season: 'summer', status: 'ok' };
  const st = (irveId: string, departPct: number) => ({ name: irveId, irveId, lat: 0, lon: 0, departPct });
  const a = { ...base, stops: [st('A', 60), st('B', 73)] };
  const b = { ...base, stops: [st('A', 70), st('C', 83)] };
  assert.deepEqual(stationChanges(a, b), { changed: 1, total: 2, maxDepartA: 73, maxDepartB: 83 });
  assert.deepEqual(stationChanges(a, a), { changed: 0, total: 2, maxDepartA: 73, maxDepartB: 73 });
});

test('the battery profile only joins the engine values: start, each stop in and out, arrival', () => {
  const r = { scenario: 'x', route: 'm', vehicle: 'v', soc: 80, season: 'summer', status: 'ok', distanceKm: 300, arrivalPct: 16,
    stops: [{ name: 'a', lat: 0, lon: 0, routeKm: 120, arrivePct: 12, departPct: 70 }] };
  assert.deepEqual(batteryPoints(r, 80), [[0, 80], [120, 12], [120, 70], [300, 16]]);
  assert.deepEqual(batteryPoints({ ...r, stops: [{ name: 'a', lat: 0, lon: 0, routeKm: 120, arrivePct: null, departPct: 70 }] }, 80), []);
  assert.deepEqual(batteryPoints({ ...r, status: 'unavailable' }, 80), []);
  const svg = batterySvg({ series: [{ id: 'summer', label: 'Été', points: batteryPoints(r, 80), stops: r.stops, main: true }], reservePct: 15 });
  assert.equal((svg.match(/class="b-line/g) ?? []).length, 1);
  assert.equal((svg.match(/data-stop="0"/g) ?? []).length, 1);
  assert.ok(svg.includes('réserve visée 15'));
  // Straight segments only: no curve command.
  assert.ok(!/[CQSA]\d/.test(svg.match(/d="([^"]+)"/)![1]!));
  assert.equal(niceStep(666, 6), 200);
  assert.equal(niceStep(52, 6), 10);
});

test('map stop markers carry their index for the list and the tooltip', () => {
  const svg = mapSvg({ route: [[2.3, 49.9], [1.8, 50.1]], stops: [{ lat: 50, lon: 2 }, { lat: 50.05, lon: 1.9 }], width: 640, height: 520, interactive: true });
  assert.ok(svg.includes('data-stop="0"') && svg.includes('data-stop="1"'));
  assert.equal((svg.match(/class="m-hit"/g) ?? []).length, 2);
});

test('the real data: commune never invented, contributions for every result', () => {
  const real: DemoData = JSON.parse(readFileSync(new URL('../src/data/demo/demo.json', import.meta.url), 'utf8'));
  const ok = real.results.filter(isOk);
  for (const r of ok) {
    assert.ok(r.contributionsWh, `${r.scenario} ${r.season} ${r.soc}: contributions`);
    for (const st of r.stops ?? []) if ('town' in st) assert.ok(typeof st.town === 'string' && st.town.length > 0);
  }
});

test('the prudent arrival reads the same on every page: whole percent, rounded down', () => {
  // Amiens → Lille, e-208 2020, 80 %, winter: 15 % central, 14.5 % prudent. The home page said 14,5 %, the detail 15 %.
  assert.equal(fmtPrudentPct(14.5), '14\u202F%');
  assert.equal(fmtPrudentPct(15), '15\u202F%');
  assert.equal(fmtPrudentPct(9.96), '9\u202F%');
  assert.equal(fmtPrudentPct(null), 'inconnu');
});
