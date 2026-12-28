import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mailto, NOTICE, refusal, validate } from '../src/lib/apply.ts';

// The same cases as Applications.test_every_field_is_checked in tools/volt/testers/test_testers.py.
const good = { email: ' Camille@Example.ORG ', phone_model: 'Pixel 8', vehicle: 'Hyundai Kona 64 kWh', powertrain: 'electric', android_auto: 'yes', obd: 'unknown', consent: true };

test('a complete form gives what the server expects', () => {
  const { values, errors } = validate(good);
  assert.deepEqual(errors, {});
  assert.deepEqual(values, { email: 'camille@example.org', phone_model: 'Pixel 8', vehicle: 'Hyundai Kona 64 kWh', powertrain: 'electric', android_auto: 'yes', obd: 'unknown', consent: true, notice: NOTICE });
  assert.ok(validate({ ...good, phone_model: 'x'.repeat(60), vehicle: 'é'.repeat(80) }).values);
});

test('each field is refused for the reasons the server refuses it', () => {
  const cases: [Record<string, unknown>, string][] = [
    [{ email: 'camille' }, 'email'], [{ email: 'a@b' }, 'email'], [{ email: 'a b@example.org' }, 'email'], [{ email: 'x'.repeat(250) + '@example.org' }, 'email'],
    [{ email: null }, 'email'], [{ email: 5 }, 'email'], [{ phone_model: 'x' }, 'phone_model'], [{ phone_model: 'x'.repeat(61) }, 'phone_model'],
    [{ phone_model: ['Pixel'] }, 'phone_model'], [{ vehicle: '' }, 'vehicle'], [{ vehicle: '  \u0007 ' }, 'vehicle'], [{ vehicle: 'x'.repeat(81) }, 'vehicle'],
    [{ powertrain: 'nuclear' }, 'powertrain'], [{ powertrain: '' }, 'powertrain'], [{ android_auto: 'maybe' }, 'android_auto'], [{ obd: true }, 'obd'],
    [{ consent: false }, 'consent'], [{ consent: 'true' }, 'consent'],
  ];
  for (const [change, field] of cases) {
    const { values, errors } = validate({ ...good, ...change });
    assert.equal(values, null, JSON.stringify(change));
    assert.deepEqual(Object.keys(errors), [field], JSON.stringify(change));
  }
  assert.equal(Object.keys(validate({}).errors).length, 7);
});

test('a refusal of the server lands on its field, or closes the form', () => {
  assert.equal(refusal('bad_email').field, 'email');
  assert.equal(refusal('bad_phone_model').field, 'phone_model');
  assert.equal(refusal('consent_required').field, 'consent');
  assert.equal(refusal('closed').closed, true);
  for (const other of ['too_many', 'daily_limit', 'bad_notice', 'bad_request', 'stale', undefined, 500]) {
    const r = refusal(other);
    assert.equal(r.field, undefined, String(other));
    assert.ok(r.message.length > 20);
  }
});

test('the e-mail fallback carries the same questions and what was already typed', () => {
  const empty = decodeURIComponent(mailto());
  assert.ok(empty.startsWith('mailto:contact@hexoria.fr?subject=Candidature testeur VoltNav&body='));
  for (const asked of ['Modèle de téléphone', 'Véhicule', 'Motorisation', 'Android Auto', 'OBD2']) assert.ok(empty.includes(asked), asked);
  const filled = decodeURIComponent(mailto({ ...good, vehicle: 'Kona & co' }));
  assert.ok(filled.includes('Véhicule : Kona & co\r\n'));
  assert.ok(filled.includes(': Électrique'));
  assert.ok(!mailto({ vehicle: 'a&b=c' }).includes('a&b'));
});
