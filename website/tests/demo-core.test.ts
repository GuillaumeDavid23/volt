// Logic of the demonstrator, on the SYNTHETIC fixture (tests/fixtures/demo.fixture.json).
// Run: npm run test:unit
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  availableValues, defaultSelection, findResult, fitFrame, fmtDuration, fmtEur, fmtKm, fmtPct, isDemoData, isOk, pathD, repair,
} from '../src/lib/demo-core.ts';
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
  const s: Selection = { scenario: 'hesdin', route: 'motorway', vehicle: 'veh-a', soc: 20, season: 'winter' };
  const r = findResult(data, s);
  assert.ok(r);
  assert.equal(isOk(r), false);
  assert.equal(availableValues(data, s, 'soc').has(20), false);
  assert.equal(availableValues(data, { ...s, season: 'summer' }, 'soc').has(20), true);
});

test('a route that was not computed disables its option', () => {
  const s: Selection = { scenario: 'hesdin', route: 'motorway', vehicle: 'veh-a', soc: 80, season: 'summer' };
  assert.deepEqual([...availableValues(data, s, 'route')], ['motorway']);
  assert.deepEqual([...availableValues(data, { ...s, scenario: 'royan' }, 'route')].sort(), ['motorway', 'noMotorway']);
});

test('repair keeps the control the visitor changed and moves the others', () => {
  const s: Selection = { scenario: 'hesdin', route: 'noMotorway', vehicle: 'veh-b', soc: 80, season: 'summer' };
  const fixed = repair(data, s, 'scenario');
  assert.equal(fixed.scenario, 'hesdin');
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
  const pts = [[2.019, 50.258], [-1.029, 45.624]] as const;
  const f = fitFrame(pts, 640, 520, 0.1);
  for (const p of pts) {
    const [x, y] = f.p(p);
    assert.ok(x >= 0 && x <= 640 && y >= 0 && y <= 520, `${x},${y}`);
  }
  assert.ok(f.p(pts[0])[1] < f.p(pts[1])[1], 'Boufflers is north of Royan');
  assert.match(pathD(pts, f), /^M[\d.]+ [\d.]+L[\d.]+ [\d.]+$/);
});

test('the map draws the route, one hexagon per stop and escapes names', () => {
  const s = defaultSelection(data)!;
  const r = findResult(data, s)!;
  const sc = data.scenarios.find((x) => x.id === s.scenario)!;
  const svg = mapSvg({
    basemap, route: sc.routes[s.route]!.geometry, stops: [...(r.stops ?? []), { lat: 48, lon: 1, label: '<b>' }],
    from: data.places['boufflers'], to: data.places['royan'], width: 640, height: 520, labels: true, animate: true,
  });
  assert.equal((svg.match(/class="m-stop[" ]/g) ?? []).length, (r.stops?.length ?? 0) + 1);
  assert.ok(svg.includes('m-route m-draw'));
  assert.ok(svg.includes('&lt;b&gt;'));
  assert.ok(!svg.includes('<b>'));
});
