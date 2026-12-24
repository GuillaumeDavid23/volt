// Place links (/l/#lat,lon[,zoom[,name]]): same cases as the app's GeoURL_VoltNavLink test (libs/ge0).
// Run: npm run test:unit
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { fallbackLinks, parsePlaceFragment } from '../src/lib/place-link.ts';

test('full link with an encoded name', () => {
  const p = parsePlaceFragment('#49.894067,2.295753,15,Gare%20d%E2%80%99Amiens');
  assert.deepEqual(p, { lat: 49.894067, lon: 2.295753, zoom: 15, name: 'Gare d\u2019Amiens' });
});

test('missing, empty or bad zoom gives 16, the name is kept', () => {
  assert.equal(parsePlaceFragment('#-33.5,151.25')?.zoom, 16);
  assert.equal(parsePlaceFragment('#-33.5,151.25')?.name, '');
  assert.deepEqual(parsePlaceFragment('48.8,2.3,,Paris'), { lat: 48.8, lon: 2.3, zoom: 16, name: 'Paris' });
  assert.deepEqual(parsePlaceFragment('#48.8,2.3,0,A,B'), { lat: 48.8, lon: 2.3, zoom: 16, name: 'A,B' });
  assert.equal(parsePlaceFragment('#48.8,2.3,25')?.zoom, 20);
});

test('name cut at 200 bytes on a character boundary', () => {
  const p = parsePlaceFragment('#48.8,2.3,12,' + '%C3%A9'.repeat(150));
  assert.equal(new TextEncoder().encode(p!.name).length, 200);
  const q = parsePlaceFragment('#48.8,2.3,12,a' + '%C3%A9'.repeat(150));
  assert.equal(new TextEncoder().encode(q!.name).length, 199);
});

test('rejected links', () => {
  for (const f of ['', '#', '#91,2.3', '#48.8', '#abc,2.3', '#48.8,181', '#0x10,2', '#Infinity,2', '#48.8,,']) {
    assert.equal(parsePlaceFragment(f), null, f);
  }
});

test('markup in the name stays text for the caller (no decoding beyond percent escapes)', () => {
  const p = parsePlaceFragment('#48.8,2.3,12,%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E');
  assert.equal(p?.name, '<img src=x onerror=alert(1)>');
  const bad = parsePlaceFragment('#48.8,2.3,12,100%');
  assert.equal(bad?.name, '100%');
});

test('fallback links stay on the coordinates and escape the label', () => {
  const l = fallbackLinks({ lat: 49.8940671234, lon: 2.295753, zoom: 20, name: 'A)B & C' });
  assert.equal(l.osm, 'https://www.openstreetmap.org/?mlat=49.894067&mlon=2.295753#map=19/49.894067/2.295753');
  assert.equal(l.geo, 'geo:49.894067,2.295753?q=49.894067,2.295753(A%29B%20%26%20C)');
  assert.equal(l.intent, 'intent:49.894067,2.295753?q=49.894067,2.295753(A%29B%20%26%20C)#Intent;scheme=geo;package=fr.hexoria.volt;end');
  assert.ok(!fallbackLinks({ lat: 1, lon: 2, zoom: 3, name: 'a#b;c' }).intent.includes('a#b'));
});
