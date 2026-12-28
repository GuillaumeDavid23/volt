// Builds the site's vehicle catalogue from the app's own file, android/app/src/main/assets/volt/vehicle_catalog.json:
//   src/content/data/vehicles.json           one line per model (make, model, powertrain): what the page renders
//   src/content/data/vehicles-versions.json  every version, by make: served on demand as /vehicules/marques/<make>.json
//
//   npm run vehicles          regenerates both files
//   npm run vehicles:check    regenerates in memory and fails when a committed file differs (CI guard against drift)
//   node tools/vehicles/build-vehicles.mjs [--check] [other/vehicle_catalog.json]
//
// What the JSON does not hold is copied below from Kotlin, with its file: VoltNav's own profiles (VehicleProfile.ALL,
// VehicleChooser.PROFILES, EnergyParamsCatalog) and the OBD2 profiles with the cars they are written for
// (ObdProfiles.ALL, ObdFitment). The script reads those Kotlin files and fails when a profile id differs.
// A missing figure stays missing: nothing here is defaulted, estimated or rounded to zero.
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const args = process.argv.slice(2);
const check = args.includes('--check');
const repo = new URL('../../../', import.meta.url);
const catalogPath = args.find((a) => !a.startsWith('--')) ?? fileURLToPath(new URL('android/app/src/main/assets/volt/vehicle_catalog.json', repo));
const EV_SRC = 'android/libs/ev/src/main/java/fr/hexoria/volt/ev/';
const OUT = {
  index: new URL('../../src/content/data/vehicles.json', import.meta.url),
  versions: new URL('../../src/content/data/vehicles-versions.json', import.meta.url),
};
const fail = (msg) => { console.error(`build-vehicles: ${msg}`); process.exit(1); };

// android/libs/ev/.../garage/VehicleCatalog.kt normalize(), VehicleChooser.modelKey()
const norm = (s) => s.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
const slug = (s) => norm(s).replace(/ /g, '-');
const modelKey = (s) => norm(s).replace(/ /g, '');

const OPEN = null; // "and after": the car is still sold
// VehicleProfile.ALL (VehicleProfile.kt), years from VehicleChooser.PROFILES, conf from EnergyParamsCatalog.forProfile
// ('detailed' = ParamOrigin.PUBLISHED, 'partly' = PARTLY_PUBLISHED). whkm is the reference consumption at 90 km/h.
const E208_CURVE = [[0, 80], [12, 99], [20, 95], [21, 76], [48, 76], [52, 50], [65, 50], [68, 43], [71, 43], [74, 27], [84, 27], [86, 11], [93, 10], [100, 3]];
const VOLTNAV_PROFILES = [
  {
    id: 'peugeot-e208-2020', make: 'Peugeot', model: 'e-208', y: [2019, 2022], n: 'Profil VoltNav « Peugeot e-208 (2020) »', conf: 'detailed',
    kwh: 46.3, ac: 7.4, kg: 1530, whkm: 160, conn: ['CCS', 'TYPE2'], curve: E208_CURVE, obdOnly: ['peugeot-e208-2020'],
    note: "Courbe de recharge reconstituée d'après un essai publié. Masse, aérodynamique et pompe à chaleur publiées.",
  },
  {
    id: 'peugeot-e208-2023', make: 'Peugeot', model: 'e-208', y: [2023, OPEN], n: 'Profil VoltNav « Peugeot e-208 51 kWh (2023+) »', conf: 'detailed',
    kwh: 48.1, ac: 11, kg: 1530, whkm: 160, conn: ['CCS', 'TYPE2'], curve: E208_CURVE, obdOnly: ['peugeot-e208-2023'],
    note: 'Aucune courbe de recharge publiée : celle de la 50 kWh est reprise par prudence. Masse et aérodynamique publiées.',
  },
  {
    id: 'hyundai-kona-sx2-48', make: 'Hyundai', model: 'Kona Electric', y: [2023, OPEN], n: 'Profil VoltNav « Hyundai Kona Electric 48 kWh (2023+) »', conf: 'partly',
    kwh: 48.4, ac: 11, kg: 1690, whkm: 141, conn: ['CCS', 'TYPE2'], curve: [[0, 50], [80, 50], [81, 20], [90, 20], [91, 7], [100, 3]],
    obdOnly: ['hyundai-kona-ev-gen2-48'],
    note: "Masse et aérodynamique du constructeur, surface frontale estimée (aucune valeur publiée), chauffage supposé sans pompe à chaleur. Aucune courbe publiée : 50 kW jusqu'à 80 %, la moyenne annoncée, puis une baisse prudente.",
  },
];
// The simulator of the home page (src/data/demo/demo.json, vehicles[].id) by VoltNav profile. Checked below and in
// tests/vehicles.test.ts; the pages only show the button for ids the demo file really has.
const SIMULATOR = {
  'peugeot-e208-2020': 'peugeot-e208-2020',
  'peugeot-e208-2023': 'peugeot-e208-2023',
  'hyundai-kona-sx2-48': 'hyundai-kona-sx2-48',
};
// EnergyParamsCatalog.KONA_SX2_48_CATALOG_IDS and KONA_SX2_65_CATALOG_IDS: catalogue entries with the Kona parameters.
const PARTLY_CATALOG_IDS = new Set([2023, 2024, 2025].flatMap((y) => [`openev:hyundai/kona_electric/${y}/kona_electric`, `openev:hyundai/kona_electric/${y}/kona_electric_long_range`]));
const PARTLY_NOTE = 'Fiche corrigée par VoltNav, avec les paramètres du Kona de 2e génération : aérodynamique du constructeur, surface frontale estimée.';
// The catalogue's Kona Electric 2023-2025 is the 2nd generation (corrected at generation, VEHICLE_CATALOG.md): the 1st
// generation OBD2 profile, whose years end in 2023, does not apply to it.
const KONA_GEN2_ONLY = ['hyundai-kona-ev-gen2-48'];
// One car under two names in the sources. The 2020 dataset calls the Kona Electric « Kona », and the DS 3 E-Tense was
// the DS 3 Crossback E-Tense until 2022.
const SAME_MODEL = [
  { make: 'Hyundai', from: 'Kona', powertrain: 'ELECTRIC', to: 'Kona Electric' },
  { make: 'DS', from: '3 Crossback E-Tense', powertrain: 'ELECTRIC', to: 'DS 3 E-Tense', alias: 'DS 3 Crossback E-Tense' },
];

// ObdProfiles.ALL (obd/ObdVehicleProfile.kt) with ObdCompatibility.level(). OPEN_END there is 2100.
const ECMP = (years) => [
  { makes: ['Peugeot'], models: ['e-208'], years },
  { makes: ['Peugeot'], models: ['e-2008'], years, platform: true },
  { makes: ['Opel', 'Vauxhall'], models: ['Corsa-e', 'Corsa Electric'], years, platform: true },
  { makes: ['Opel', 'Vauxhall'], models: ['Mokka-e', 'Mokka Electric'], years, platform: true },
  { makes: ['DS', 'DS Automobiles'], models: ['DS 3 Crossback E-Tense', 'DS 3 E-Tense', '3 Crossback E-Tense'], years, platform: true },
];
const KONA = ['Kona Electric', 'Kona EV', 'Kona Electrique'];
const OBD_PROFILES = [
  { id: 'peugeot-e208-2020', level: 'simulated', fits: ECMP([2019, 2023]) },
  { id: 'peugeot-e208-2023', level: 'theoretical', fits: ECMP([2023, 2100]) },
  { id: 'hyundai-kona-ev-gen2-48', level: 'theoretical', fits: [{ makes: ['Hyundai'], models: KONA, years: [2023, 2100] }] },
  { id: 'hyundai-kona-ev-gen1', level: 'simulated', fits: [{ makes: ['Hyundai'], models: KONA, years: [2018, 2023] }] },
];
const OBD_RANK = { tested: 3, simulated: 2, theoretical: 1 };
// Confidence of a version's figures, best first. 'checked': typed from the maker's sheets (hyundai). 'old': the 2020
// dataset or the 2012-2015 NEDC files. 'manual': known through an OBD2 profile only, the driver types the figures.
const CONF = ['detailed', 'partly', 'checked', 'catalogue', 'old', 'manual'];
const CONF_OF_SOURCE = { openev: 'catalogue', ademe: 'catalogue', hyundai: 'checked', openev2020: 'old', 'ademe-old': 'old' };
const PT = { ELECTRIC: 'E', PLUG_IN_HYBRID: 'R', HYBRID: 'H', PETROL: 'P', DIESEL: 'D' };
const PT_SLUG = { E: '', R: 'hybride-rechargeable', H: 'hybride', P: 'essence', D: 'diesel' };
const FUEL = { SP95_E10: 's', DIESEL: 'd', E85: 'e85', LPG: 'gpl' };

// ---- Kotlin drift check ----
function kotlinIds(file) {
  const path = new URL(EV_SRC + file, repo);
  if (!existsSync(path)) fail(`${EV_SRC}${file} is missing: the profiles copied in this script cannot be checked against the app.`);
  const src = readFileSync(path, 'utf8');
  const all = /val ALL = listOf\(([^)]*)\)/.exec(src);
  if (!all) fail(`no « val ALL = listOf(…) » in ${file}: update kotlinIds() in tools/vehicles/build-vehicles.mjs.`);
  return all[1].split(',').map((s) => s.trim()).filter(Boolean).map((name) => {
    const id = new RegExp(`val ${name} =[\\s\\S]*?\\bid = "([^"]+)"`).exec(src);
    if (!id) fail(`no id found for ${name} in ${file}.`);
    return id[1];
  });
}
function sameIds(what, file, kotlin, mine) {
  const missing = kotlin.filter((id) => !mine.includes(id));
  const extra = mine.filter((id) => !kotlin.includes(id));
  if (missing.length || extra.length) {
    fail(`${what} differ from ${EV_SRC}${file}.`
      + (missing.length ? `\n  in Kotlin, missing in tools/vehicles/build-vehicles.mjs: ${missing.join(', ')}` : '')
      + (extra.length ? `\n  in the script, no longer in Kotlin: ${extra.join(', ')}` : '')
      + '\n  Copy the profile (figures, years, fitments) into the script, then run « npm run vehicles ».');
  }
}
sameIds('VoltNav vehicle profiles (VehicleProfile.ALL)', 'VehicleProfile.kt', kotlinIds('VehicleProfile.kt'), VOLTNAV_PROFILES.map((p) => p.id));
sameIds('OBD2 profiles (ObdProfiles.ALL)', 'obd/ObdVehicleProfile.kt', kotlinIds('obd/ObdVehicleProfile.kt'), OBD_PROFILES.map((p) => p.id));
for (const id of Object.keys(SIMULATOR)) if (!VOLTNAV_PROFILES.some((p) => p.id === id)) fail(`SIMULATOR names « ${id} », which is not a VoltNav profile.`);
{
  const demoPath = new URL('../../src/data/demo/demo.json', import.meta.url);
  if (existsSync(demoPath)) {
    const ids = (JSON.parse(readFileSync(demoPath, 'utf8')).vehicles ?? []).map((v) => v.id);
    const gone = Object.values(SIMULATOR).filter((id) => !ids.includes(id));
    if (gone.length) fail(`SIMULATOR points to vehicles that src/data/demo/demo.json does not have: ${gone.join(', ')} (it has ${ids.join(', ')}).`);
  }
}

// ---- Catalogue ----
if (!existsSync(catalogPath)) fail(`catalogue not found: ${catalogPath}`);
const catalog = JSON.parse(readFileSync(catalogPath, 'utf8'));
if (catalog.version !== 1 || !Array.isArray(catalog.entries)) fail(`unexpected catalogue format (version ${catalog.version}) in ${catalogPath}`);

const num = (x, digits = 1) => (typeof x === 'number' && x > 0 ? Math.round(x * 10 ** digits) / 10 ** digits : undefined);
function obdFor(make, models, y) {
  const m = norm(make);
  const names = models.map(modelKey);
  const [from, to] = [y?.[0] ?? null, y ? y[1] ?? 2100 : null];
  const hits = [];
  for (const p of OBD_PROFILES) {
    for (const f of p.fits) {
      if (!f.makes.some((x) => norm(x) === m) || !f.models.some((x) => names.includes(modelKey(x)))) continue;
      if (from !== null && (to < f.years[0] || from > f.years[1])) continue;
      if (!hits.some((h) => h.p === p.id)) hits.push({ p: p.id, l: p.level, ...(f.platform ? { platform: true } : {}) });
    }
  }
  return hits.sort((a, b) => OBD_RANK[b.l] - OBD_RANK[a.l]);
}

const models = new Map();
function modelFor(make, model, powertrain, year = 0) {
  const same = SAME_MODEL.find((s) => s.make === make && s.from === model && s.powertrain === powertrain);
  const name = same?.to ?? model;
  const key = `${norm(make)}|${modelKey(name)}|${powertrain}`;
  if (!models.has(key)) models.set(key, { make, model: name, nameYear: -1, names: new Set(), pt: PT[powertrain], groups: new Map(), extra: [] });
  const m = models.get(key);
  // The spelling of the newest entry wins (« Leaf » rather than « LEAF »), as VehicleChooser.models() does.
  if (!same && year > m.nameYear) { m.model = model; m.nameYear = year; }
  m.names.add(same?.alias ?? model);
  return m;
}

for (const e of catalog.entries) {
  if (!PT[e.powertrain]) fail(`unknown powertrain « ${e.powertrain} » (${e.id})`);
  const conf = PARTLY_CATALOG_IDS.has(e.id) ? 'partly' : CONF_OF_SOURCE[e.source];
  if (!conf) fail(`unknown source « ${e.source} » (${e.id}): add it to CONF_OF_SOURCE and to the page's legend.`);
  const m = modelFor(e.make, e.model, e.powertrain, e.year ?? 0);
  const v = {
    n: e.variant || undefined,
    src: e.source,
    conf,
    fuel: e.fuel ? FUEL[e.fuel] ?? fail(`unknown fuel « ${e.fuel} » (${e.id})`) : undefined,
    kwh: num(e.usableKwh), ac: num(e.maxAcKw), dc: num(e.maxDcKw), noDc: e.noDc === true ? true : undefined,
    wltp: num(e.wltpKm, 0), l100: num(e.liters100km), nedc: e.cycle === 'NEDC' ? true : undefined,
    whkm: num(e.meanWhKm, 0), ewh: num(e.electricWhKm, 0), ekm: num(e.electricRangeKm, 0), kg: num(e.massKg, 0),
    conn: e.connectors?.length ? e.connectors : undefined,
    curve: e.dcCurve?.length ? e.dcCurve : undefined,
    van: e.kind === 'VAN' ? true : undefined,
    obdOnly: /^openev:hyundai\/kona_electric\//.test(e.id) ? KONA_GEN2_ONLY : undefined,
    note: conf === 'partly' ? PARTLY_NOTE : undefined,
  };
  // Entries that only differ by their year are one version with several years.
  const k = JSON.stringify(v);
  if (!m.groups.has(k)) m.groups.set(k, { v, years: [] });
  if (e.year) m.groups.get(k).years.push([e.year, e.yearTo ?? e.year]);
}
for (const p of VOLTNAV_PROFILES) {
  const { id, make, model, curve, ...v } = p;
  modelFor(make, model, 'ELECTRIC').extra.push({ ...v, src: 'voltnav', dc: Math.max(...curve.map(([, kw]) => kw)), at: 90, curve, sim: SIMULATOR[id] });
}
// Cars an OBD2 profile is written for and the catalogue does not have: one line, figures to type in the app.
for (const f of OBD_PROFILES.flatMap((p) => p.fits)) {
  const known = [...models.values()].some((m) => m.pt === 'E' && f.makes.some((x) => norm(x) === norm(m.make)) && f.models.some((x) => [...m.names, m.model].map(modelKey).includes(modelKey(x))));
  if (known) continue;
  const m = modelFor(f.makes[0], f.models[0], 'ELECTRIC');
  f.models.forEach((x) => m.names.add(x));
  const all = OBD_PROFILES.flatMap((p) => p.fits).filter((x) => x.models[0] === f.models[0]);
  const to = Math.max(...all.map((x) => x.years[1]));
  m.extra.push({ n: 'Hors catalogue', src: 'manual', conf: 'manual', y: [Math.min(...all.map((x) => x.years[0])), to >= 2100 ? OPEN : to] });
}

/** Sorted, merged [from, to] ranges; an open end swallows what follows. */
function mergeRanges(ranges) {
  const out = [];
  for (const [a, b] of [...ranges].sort((x, y) => x[0] - y[0])) {
    const last = out[out.length - 1];
    if (last && (last[1] === OPEN || a <= last[1] + 1)) { if (last[1] !== OPEN) last[1] = b === OPEN ? OPEN : Math.max(last[1], b); } else out.push([a, b]);
  }
  return out;
}
const span = (xs) => (xs.length ? [Math.min(...xs), Math.max(...xs)] : undefined);
const clean = (o) => Object.fromEntries(Object.entries(o).filter(([, x]) => x !== undefined && !(Array.isArray(x) && x.length === 0)));

const rows = [];
const byMake = {};
for (const m of models.values()) {
  const versions = [...m.extra];
  for (const { v, years } of m.groups.values()) {
    const ranges = mergeRanges(years);
    if (ranges.length === 0) versions.push({ ...v }); else for (const y of ranges) versions.push({ ...v, y });
  }
  const aliases = [...m.names].filter((x) => modelKey(x) !== modelKey(m.model));
  for (const v of versions) {
    v.obd = m.pt === 'E' ? obdFor(m.make, [m.model, ...m.names], v.y).filter((h) => !v.obdOnly || v.obdOnly.includes(h.p)) : [];
    delete v.obdOnly;
  }
  versions.sort((a, b) => CONF.indexOf(a.conf) - CONF.indexOf(b.conf) || (b.y?.[0] ?? 0) - (a.y?.[0] ?? 0) || (a.n ?? '').localeCompare(b.n ?? '', 'fr', { numeric: true }));
  const id = [slug(m.make), slug(m.model), PT_SLUG[m.pt]].filter(Boolean).join('-');
  const hits = versions.flatMap((v) => v.obd).sort((a, b) => OBD_RANK[b.l] - OBD_RANK[a.l] || Number(!!a.platform) - Number(!!b.platform));
  const of = (k) => span(versions.map((v) => v[k]).filter((x) => x !== undefined));
  const fuels = [...new Set(versions.map((v) => v.fuel).filter((f) => f === 'e85' || f === 'gpl'))].sort();
  const withDc = versions.filter((v) => !v.noDc).length;
  rows.push(clean({
    id, mk: m.make, md: m.model, al: aliases, pt: m.pt, fu: fuels,
    yr: mergeRanges(versions.filter((v) => v.y).map((v) => v.y)),
    kwh: of('kwh'), dc: of('dc'), ac: of('ac'), wltp: of('wltp'), l100: of('l100'), ekm: of('ekm'),
    noDc: withDc === versions.length ? undefined : withDc === 0 ? 'all' : 'some',
    nv: versions.length,
    conf: CONF.find((c) => versions.some((v) => v.conf === c)),
    obd: hits[0]?.l, obdP: hits[0]?.platform,
    sim: [...new Set(versions.map((v) => v.sim).filter(Boolean))],
    cv: versions.some((v) => v.curve) ? true : undefined,
  }));
  (byMake[slug(m.make)] ??= {})[id] = versions.map(clean);
}
rows.sort((a, b) => a.mk.localeCompare(b.mk, 'fr') || a.md.localeCompare(b.md, 'fr', { numeric: true }) || 'ERHPD'.indexOf(a.pt) - 'ERHPD'.indexOf(b.pt));
{
  const seen = new Set();
  for (const r of rows) { if (seen.has(r.id)) fail(`two models share the id « ${r.id} »`); seen.add(r.id); }
}

const count = (xs, key) => xs.reduce((acc, x) => ({ ...acc, [key(x)]: (acc[key(x)] ?? 0) + 1 }), {});
const makes = [...new Map(rows.map((r) => [slug(r.mk), r.mk]))].map(([s, name]) => ({ slug: s, name, models: rows.filter((r) => slug(r.mk) === s).length }));
const meta = {
  generatedFrom: `android/app/src/main/assets/volt/vehicle_catalog.json (fichier du ${catalog.generated})`,
  profilesFrom: 'VehicleProfile.ALL, VehicleChooser.PROFILES, EnergyParamsCatalog et ObdProfiles.ALL, recopiés dans tools/vehicles/build-vehicles.mjs et comparés au Kotlin à chaque génération',
  catalogDate: catalog.generated,
  entries: catalog.entries.length,
  entriesByPowertrain: count(catalog.entries, (e) => PT[e.powertrain]),
  modelsByPowertrain: count(rows, (r) => r.pt),
  versions: rows.reduce((n, r) => n + r.nv, 0),
  sources: catalog.sources.map((s) => ({ id: s.id, name: s.name, url: s.url, licence: s.licence, entries: catalog.entries.filter((e) => e.source === s.id).length })),
  makes,
};

// One model per line: small, and a catalogue update gives a readable diff.
const lines = (items) => items.map((x) => JSON.stringify(x)).join(',\n');
const files = {
  index: `{"meta":${JSON.stringify(meta, null, 1)},\n"models":[\n${lines(rows)}\n]}\n`,
  versions: '{\n' + Object.keys(byMake).sort().map((mk) => `${JSON.stringify(mk)}:{\n${Object.entries(byMake[mk]).map(([id, vs]) => `${JSON.stringify(id)}:${JSON.stringify(vs)}`).join(',\n')}\n}`).join(',\n') + '\n}\n',
};

if (check) {
  const stale = Object.keys(files).filter((k) => !existsSync(OUT[k]) || readFileSync(OUT[k], 'utf8') !== files[k]);
  if (stale.length) fail(`${stale.map((k) => fileURLToPath(OUT[k]).replace(/^.*\/src\//, 'src/')).join(' and ')} no longer match${stale.length > 1 ? '' : 'es'} the app's catalogue or the profiles of this script.\n  Run « npm run vehicles » and commit the result.`);
  console.log(`vehicles: up to date (${rows.length} models, ${meta.versions} versions, ${meta.entries} catalogue entries)`);
} else {
  for (const k of Object.keys(files)) writeFileSync(OUT[k], files[k]);
  const kb = (s) => `${Math.round(Buffer.byteLength(s) / 1024)} kB`;
  console.log(`${rows.length} models, ${meta.versions} versions from ${meta.entries} entries of ${catalog.generated}; vehicles.json ${kb(files.index)}, vehicles-versions.json ${kb(files.versions)}`);
  console.log('models by powertrain', meta.modelsByPowertrain, 'entries by powertrain', meta.entriesByPowertrain);
}
