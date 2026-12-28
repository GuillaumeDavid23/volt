// Vehicle catalogue: the search (normalisation, typos, years), the filters, their URL form, and the generated data.
// Run: npm run test:unit
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import {
  BATTERIES, curveSvg, editDistance, ENERGIES, isTypoOf, NO_FILTERS, norm, pack, parseFilters, powerAt, rowFacts, rowOfModel, search, slug, summarize,
  toParams, unpack, versionFacts, versionsHtml, yearGap, yearsText,
  type Filters, type VehiclesFile, type VehicleVersion, type VersionsFile,
} from '../src/scripts/vehicles-core.ts';

const read = (path: string) => JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf8')) as unknown;
const index = read('../src/content/data/vehicles.json') as VehiclesFile;
const versions = read('../src/content/data/vehicles-versions.json') as VersionsFile;
const demo = read('../src/data/demo/demo.json') as { vehicles: { id: string }[] };
const rows = index.models.map(rowOfModel);
const find = (f: Partial<Filters>) => {
  const { hits, level } = search(rows, { ...NO_FILTERS, ...f });
  return { ids: hits.map((i) => rows[i]!.id), level };
};

test('normalisation: case, accents and punctuation, as VehicleCatalog.normalize', () => {
  assert.equal(norm('  Citroën ë-C3 '), 'citroen e c3');
  assert.equal(norm('Škoda ENYAQ iV'), 'skoda enyaq iv');
  assert.equal(norm('e-208'), 'e 208');
  assert.equal(slug('e.GO Mobile'), 'e-go-mobile');
});

test('edit distance is bounded and counts a swap as one edit', () => {
  assert.equal(editDistance('peugeot', 'peugeot', 2), 0);
  assert.equal(editDistance('pegeot', 'peugeot', 2), 1);
  assert.equal(editDistance('peugoet', 'peugeot', 2), 1);
  assert.equal(editDistance('renault', 'tesla', 1), 2, 'beyond the bound: max + 1');
});

test('typos: one edit, two on long words, never on short words or numbers', () => {
  assert.ok(isTypoOf('pegeot', 'peugeot'));
  assert.ok(isTypoOf('renaut', 'renault'));
  assert.ok(isTypoOf('volkswagon', 'volkswagen'));
  assert.ok(isTypoOf('mercedess', 'mercedes'));
  assert.ok(!isTypoOf('208', '308'), 'a number is never a typo of another');
  assert.ok(!isTypoOf('e208', 'e308'));
  assert.ok(!isTypoOf('zoe', 'zoo'), 'too short');
  assert.ok(!isTypoOf('tesla', 'toyota'));
});

test('search without spaces or dashes: « e208 » finds the e-208, not the e-2008', () => {
  const { ids, level } = find({ q: 'e208' });
  assert.equal(level, 0);
  assert.ok(ids.includes('peugeot-e-208'));
  assert.ok(!ids.includes('peugeot-e-2008'));
  assert.ok(find({ q: 'E-208' }).ids.includes('peugeot-e-208'));
  assert.ok(find({ q: 'model3' }).ids.includes('tesla-model-3'));
  assert.ok(find({ q: 'citroen' }).ids.includes('citroen-e-c3'));
  assert.ok(find({ q: 'skoda' }).ids.every((id) => id.startsWith('skoda-')));
});

test('a misspelt word is accepted only when the exact search finds nothing', () => {
  const typo = find({ q: 'pegeot 208' });
  assert.equal(typo.level, 2);
  assert.ok(typo.ids.includes('peugeot-e-208') && typo.ids.includes('peugeot-208-essence'));
  assert.ok(typo.ids.every((id) => id.startsWith('peugeot-')));
  assert.equal(find({ q: 'peugeot 208' }).level, 0);
  assert.deepEqual(find({ q: 'zzqx' }).ids, []);
});

test('years: exact first, then the nearest version up to 3 years away, as the app offers', () => {
  assert.equal(yearGap([[2013, 2013], [2019, 2019]], 2020), 1);
  assert.equal(yearGap([[2023, null]], 2031), 0, 'an open range is still sold');
  assert.equal(yearGap([], 2020), Infinity);
  const exact = find({ q: 'peugeot 208 2020' });
  assert.equal(exact.level, 0);
  assert.ok(exact.ids.includes('peugeot-e-208') && !exact.ids.includes('peugeot-e-3008'));
  const zoe = find({ q: 'zoe 2020' });
  assert.equal(zoe.level, 1, 'no Zoe is listed for 2020: the 2019 one is offered');
  assert.deepEqual(zoe.ids, ['renault-zoe']);
  assert.ok(find({ q: 'kona 2019' }).ids.includes('hyundai-kona-electric'));
  assert.deepEqual(find({ q: 'peugeot 1998' }).ids, []);
  assert.ok(find({ q: 'peugeot 2008' }).ids.includes('peugeot-e-2008'), 'a model named like a year is still a name');
});

test('the powertrain is searchable: « clio diesel »', () => {
  const { ids } = find({ q: 'clio diesel' });
  assert.ok(ids.length > 0 && ids.every((id) => id.includes('clio') && id.endsWith('-diesel')));
});

test('filters: make, powertrain, fuel, year, battery, OBD2', () => {
  const total = index.models.length;
  for (const e of ENERGIES) {
    const { ids } = find({ energie: e.id });
    assert.ok(ids.length > 0 && ids.length < total, e.id);
    for (const id of ids) {
      const m = index.models.find((x) => x.id === id)!;
      if (e.pt) assert.equal(m.pt, e.pt);
      if (e.fuel) assert.ok(m.fu?.includes(e.fuel));
    }
  }
  assert.equal(find({ energie: 'electrique' }).ids.length, index.meta.modelsByPowertrain.E);
  const tesla = find({ marque: 'tesla' }).ids;
  assert.ok(tesla.length > 2 && tesla.every((id) => id.startsWith('tesla-')));
  for (const b of BATTERIES) {
    const { ids } = find({ batterie: b.id });
    assert.ok(ids.length > 0, b.id);
    for (const id of ids) {
      const kwh = index.models.find((x) => x.id === id)!.kwh!;
      assert.ok(kwh[1] >= b.min && kwh[0] < b.max, `${id} ${kwh} in ${b.id}`);
    }
  }
  const obd = find({ obd: true }).ids;
  assert.ok(obd.includes('peugeot-e-208') && obd.includes('hyundai-kona-electric') && obd.length < 12);
  assert.ok(find({ annee: 2013, marque: 'renault' }).ids.includes('renault-zoe'));
  assert.deepEqual(find({ marque: 'tesla', energie: 'diesel' }).ids, []);
});

test('filters round-trip through the URL, and bad values are dropped', () => {
  const f: Filters = { q: 'kona', marque: 'hyundai', energie: 'electrique', annee: 2024, batterie: '40-60', obd: true };
  assert.equal(toParams(f).toString(), 'q=kona&marque=hyundai&energie=electrique&annee=2024&batterie=40-60&obd=1');
  assert.deepEqual(parseFilters(toParams(f)), f);
  assert.equal(toParams(NO_FILTERS).toString(), '');
  assert.deepEqual(parseFilters(new URLSearchParams('energie=vapeur&annee=abc&batterie=9&marque=<script>&obd=oui')), NO_FILTERS);
});

test('a list row carries its filters in one attribute', () => {
  for (const m of index.models) {
    const u = unpack(pack(m));
    assert.equal(u.pt, m.pt);
    assert.equal(u.conf, m.conf);
    assert.deepEqual(u.yr, m.yr ?? []);
    assert.deepEqual(u.kwh, m.kwh);
    assert.deepEqual(u.fu, m.fu ?? []);
  }
});

test('formats: years, row figures, unknown values', () => {
  assert.equal(yearsText([[2019, null]]), 'depuis 2019');
  assert.equal(yearsText([[2013, 2013], [2019, 2019]]), '2013 à 2019');
  assert.equal(yearsText(undefined), 'année non précisée');
  const zoe = index.models.find((m) => m.id === 'renault-zoe')!;
  assert.deepEqual(rowFacts(zoe), ['22 à 52 kWh', 'recharge rapide 46 kW']);
  const unknown = versionFacts('E', { src: 'openev', conf: 'catalogue' });
  assert.deepEqual(unknown.slice(0, 3).map((f) => f.value), ['inconnue', 'inconnue', 'inconnue']);
  assert.ok(!JSON.stringify(unknown).includes('"0'));
  assert.equal(versionFacts('E', { src: 'x', conf: 'old', noDc: true, kwh: 22 })[1]!.value, 'aucune prise');
});

test('charging curve: interpolation and a drawable, labelled plot', () => {
  const curve: [number, number][] = [[0, 50], [80, 50], [100, 10]];
  assert.equal(powerAt(curve, 90), 30);
  assert.equal(powerAt(curve, 80), 50);
  const svg = curveSvg(curve);
  assert.match(svg, /^<svg class="cv" viewBox="0 0 320 150" role="img" aria-label="[^"]*50 kW au plus, 50 kW à 80 %/);
  assert.ok(!/NaN|undefined|Infinity/.test(svg));
});

test('version HTML escapes what comes from the catalogue', () => {
  const html = versionsHtml({ md: 'X', pt: 'P' }, [{ n: '<b>1.2 "Turbo"</b>', src: 'ademe', conf: 'catalogue', l100: 5.4, fuel: 's' }], { obdNames: {}, sim: [] });
  assert.ok(!html.includes('<b>1.2'));
  assert.match(html, /5,4<\/b> L\/100 km/);
});

test('generated data: every model has its versions, and the two files agree', () => {
  const ids = new Set<string>();
  let n = 0;
  for (const m of index.models) {
    assert.ok(!ids.has(m.id), `duplicate ${m.id}`);
    ids.add(m.id);
    const vs = versions[slug(m.mk)]?.[m.id];
    assert.ok(vs?.length, `no versions for ${m.id}`);
    assert.equal(vs.length, m.nv, m.id);
    const s = summarize(vs);
    for (const k of ['kwh', 'dc', 'ac', 'wltp', 'l100', 'ekm', 'noDc'] as const) assert.deepEqual(m[k], s[k], `${m.id} ${k}`);
    n += vs.length;
  }
  assert.equal(n, index.meta.versions);
  assert.equal(Object.values(versions).reduce((a, byModel) => a + Object.keys(byModel).length, 0), index.models.length);
  assert.equal(Object.values(index.meta.entriesByPowertrain).reduce((a, b) => a + b, 0), index.meta.entries);
  assert.equal(index.meta.sources.reduce((a, s) => a + s.entries, 0), index.meta.entries);
  assert.deepEqual(index.meta.makes.map((m) => m.slug).sort(), Object.keys(versions).sort());
});

test('generated data: no invented zero, no figure of the wrong kind', () => {
  const figures = ['kwh', 'ac', 'dc', 'wltp', 'l100', 'whkm', 'at', 'ewh', 'ekm', 'kg'] as const;
  for (const [mk, byModel] of Object.entries(versions)) {
    for (const [id, vs] of Object.entries(byModel)) {
      const pt = index.models.find((m) => m.id === id)!.pt;
      for (const v of vs as VehicleVersion[]) {
        for (const k of figures) if (k in v) assert.ok(typeof v[k] === 'number' && v[k] > 0 && Number.isFinite(v[k]), `${mk}/${id}: ${k} = ${v[k]}`);
        if (v.y) assert.ok(v.y[0] >= 1990 && (v.y[1] === null || v.y[1] >= v.y[0]), `${id}: years ${v.y}`);
        if (v.noDc) assert.equal(v.dc, undefined, `${id}: no fast charging socket, yet a DC power`);
        for (const [soc, kw] of v.curve ?? []) assert.ok(soc >= 0 && soc <= 100 && kw > 0, `${id}: curve point ${soc}, ${kw}`);
        if (pt === 'E') assert.equal(v.l100, undefined, `${id}: an electric car with litres`); else assert.ok(v.fuel, `${id}: no fuel`);
        if (pt !== 'E') assert.equal(v.obd?.length ?? 0, 0, `${id}: battery OBD2 profile on a car with an engine`);
      }
    }
  }
  for (const m of index.models) for (const k of ['kwh', 'dc', 'ac', 'wltp', 'l100', 'ekm'] as const) if (m[k]) assert.ok(m[k][0] > 0 && m[k][1] >= m[k][0], `${m.id} ${k}`);
});

test('generated data: no OBD2 profile is presented as validated on a car', () => {
  assert.ok(index.models.every((m) => m.obd !== 'tested'));
});

test('every vehicle offered to the simulator exists in demo.json', () => {
  const known = new Set(demo.vehicles.map((v) => v.id));
  const offered = Object.values(versions).flatMap((byModel) => Object.values(byModel).flat()).flatMap((v) => (v.sim ? [v.sim] : []));
  assert.ok(offered.length > 0);
  for (const id of offered) assert.ok(known.has(id), `« ${id} » is not a vehicle of src/data/demo/demo.json`);
  assert.deepEqual([...new Set(index.models.flatMap((m) => m.sim ?? []))].sort(), [...new Set(offered)].sort());
});
