// Charging arithmetic of the home page demonstration. Run: node --test tests/charge-curve.test.ts
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { CHARGE_PROFILES, carPowerKw, chargeFor, deliveredPoints, minutesTo, powerKw } from '../src/lib/charge-curve.ts';

const e208 = CHARGE_PROFILES.find((p) => p.id === 'peugeot-e208-2020')!;
const kona = CHARGE_PROFILES.find((p) => p.id === 'hyundai-kona-sx2-48')!;
const near = (a: number, b: number, eps: number) => assert.ok(Math.abs(a - b) <= eps, `${a} is not within ${eps} of ${b}`);

test('curves are sorted and cover 0..100 %', () => {
  for (const p of CHARGE_PROFILES) {
    assert.equal(p.curve[0]![0], 0);
    assert.equal(p.curve.at(-1)![0], 100);
    p.curve.forEach(([s], i) => assert.ok(i === 0 || s > p.curve[i - 1]![0]));
  }
});

test('power is interpolated on the curve and capped by the station', () => {
  assert.equal(carPowerKw(e208.curve, 30), 76);
  assert.equal(carPowerKw(e208.curve, 50), 63); // halfway 48 → 52 %, 76 → 50 kW
  assert.equal(carPowerKw(e208.curve, 0), 80);
  assert.equal(carPowerKw(e208.curve, 140), 3);
  assert.equal(powerKw(e208.curve, 30, 50), 50);
  assert.equal(powerKw(e208.curve, 80, 150), 27);
});

test('constant power: energy is power × time', () => {
  // 21..48 % is flat at 76 kW: 5 min = 6.333 kWh = 13.68 % of 46.3 kWh.
  const s = chargeFor(e208, 150, 25, 5);
  near(s.kwh, (76 * 5) / 60, 1e-6);
  near(s.pct, 25 + ((76 * 5) / 60 / 46.3) * 100, 1e-6);
  // A 50 kW station caps it.
  near(chargeFor(e208, 50, 25, 12).kwh, 10, 1e-6);
  near(chargeFor(kona, 150, 10, 15).kwh, 12.5, 1e-6);
});

test('zero minutes adds nothing and the level never passes 100 %', () => {
  assert.deepEqual(chargeFor(e208, 150, 40, 0), { pct: 40, kwh: 0 });
  const full = chargeFor(e208, 150, 95, 600);
  assert.equal(full.pct, 100);
  near(full.kwh, 0.05 * 46.3, 1e-9);
});

test('past the knee, five more minutes bring less', () => {
  const at = (m: number) => chargeFor(e208, 150, 40, m).kwh;
  const first = at(5), second = at(10) - at(5), third = at(15) - at(10);
  assert.ok(first > second && second > third, `${first} > ${second} > ${third}`);
  assert.ok(third < 0.75 * ((76 * 5) / 60));
});

test('the step size barely changes the result', () => {
  near(chargeFor(e208, 150, 10, 15, 10).pct, chargeFor(e208, 150, 10, 15, 1).pct, 0.15);
});

test('minutesTo is the inverse of chargeFor', () => {
  assert.equal(minutesTo(e208, 150, 60, 60), 0);
  assert.equal(minutesTo(e208, 150, 80, 50), 0);
  const m = minutesTo(e208, 150, 20, 80)!;
  assert.ok(m > 20 && m < 45, String(m));
  assert.ok(chargeFor(e208, 150, 20, m).pct >= 80 - 1e-6);
  assert.ok(chargeFor(e208, 150, 20, m - 0.5).pct < 80);
  near(minutesTo(kona, 150, 10, 80)!, (0.7 * 48.4 * 60) / 50, 0.2);
});

test('delivered points add the crossings with the station power', () => {
  const pts = deliveredPoints(e208.curve, 50);
  assert.ok(pts.every(([, p]) => p <= 50));
  assert.deepEqual(pts.find(([s]) => s > 65 && s < 68), undefined);
  const pts100 = deliveredPoints(e208.curve, 100);
  assert.equal(pts100.length, e208.curve.length); // the car never exceeds 100 kW: nothing added
  const pts90 = deliveredPoints(e208.curve, 90);
  assert.ok(pts90.length > e208.curve.length);
  for (const [s, p] of pts90) near(p, powerKw(e208.curve, s, 90), 1e-9);
});

test('the view derives range and cost from the energy only', async () => {
  const { chargeView } = await import('../src/lib/charge-curve.ts');
  const v = chargeView(e208, 150, 25, 20, 0.6);
  assert.deepEqual(v.steps.map((s) => s.min), [0, 5, 10, 15]);
  assert.equal(v.steps[0]!.kwh, 0);
  near(v.steps[1]!.km!, ((76 * 5) / 60 / 20) * 100, 1e-6);
  near(v.steps[1]!.eur!, ((76 * 5) / 60) * 0.6, 1e-6);
  assert.equal(v.knee, true);
  assert.equal(chargeView(kona, 150, 20, null, null).knee, false);
  assert.equal(chargeView(kona, 150, 20, null, null).steps[2]!.km, null);
  assert.ok(v.deliveredPath.startsWith('M0.0 '));
});
