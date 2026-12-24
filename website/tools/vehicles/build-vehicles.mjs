// Builds src/content/data/vehicles.json, the searchable list of /compatibilite, from the app's own vehicle catalogue.
// The site never reads the Android tree at build time: this script is run by hand when the app's catalogue or
// profiles change, and its output is committed.
//
//   git -C .. show <ref>:android/app/src/main/assets/volt/vehicle_catalog.json > /tmp/vehicle_catalog.json
//   node tools/vehicles/build-vehicles.mjs /tmp/vehicle_catalog.json <commit>
//
// The catalogue gives the electric entries (OpenEV Data). What lives in Kotlin is copied below with its file:
// VoltNav's own profiles (VehicleProfile.ALL), their physics origin (EnergyParamsCatalog.forProfile) and the OBD2
// profiles with the cars they are written for (ObdProfiles.ALL, ObdFitment). Update them together.
// Combustion and hybrid entries (ADEME) are counted, not listed: VoltNav only uses them for the fuel cost.
import { readFileSync, writeFileSync } from 'node:fs';

const [catalogPath, commit] = process.argv.slice(2);
if (!catalogPath || !commit) {
  console.error('usage: node tools/vehicles/build-vehicles.mjs <vehicle_catalog.json> <commit>');
  process.exit(2);
}
const catalog = JSON.parse(readFileSync(catalogPath, 'utf8'));
const OPEN_END = 2026; // "and after": years offered to the search for open-ended ranges (this year).

// android/libs/ev/.../garage/VehicleCatalog.kt normalize()
const norm = (s) => s.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
const range = (a, b) => Array.from({ length: b - a + 1 }, (_, i) => a + i);

// VehicleProfile.ALL and EnergyParamsCatalog (android/libs/ev/.../VehicleProfile.kt, energy/VehicleEnergyParams.kt).
// energy: 'detailed' = PUBLISHED, 'partly' = PARTLY_PUBLISHED.
const VOLTNAV_PROFILES = [
  {
    make: 'Peugeot', model: 'e-208', years: [2019, 2023], open: false,
    label: 'Profil VoltNav « Peugeot e-208 (2020) »', energy: 'detailed', obdOnly: ['peugeot-e208-2020'],
    facts: { usableKwh: 46.3, dcKw: 99, acKw: 7.4 },
    note: "Courbe de recharge reconstituée d'après un essai publié. Masse, aérodynamique et pompe à chaleur publiées.",
  },
  {
    make: 'Peugeot', model: 'e-208', years: [2023, OPEN_END], open: true,
    label: 'Profil VoltNav « Peugeot e-208 51 kWh (2023+) »', energy: 'detailed', obdOnly: ['peugeot-e208-2023'],
    facts: { usableKwh: 48.1, dcKw: 99, acKw: 11 },
    note: "Aucune courbe de recharge publiée : celle de la 50 kWh est reprise par prudence. Masse et aérodynamique publiées.",
  },
  {
    make: 'Hyundai', model: 'Kona Electric', years: [2023, OPEN_END], open: true,
    label: 'Profil VoltNav « Hyundai Kona Electric 48 kWh (2023+) »', energy: 'partly', obdOnly: ['hyundai-kona-ev-gen2-48'],
    facts: { usableKwh: 48.4, dcKw: 50, acKw: 11 },
    note: "Masse et aérodynamique du constructeur, surface frontale estimée (aucune valeur publiée), chauffage supposé sans pompe à chaleur. Recharge rapide comptée à 50 kW, la moyenne annoncée, par prudence.",
  },
];
// EnergyParamsCatalog.KONA_SX2_48_CATALOG_IDS: catalogue entries that get the Kona physics parameters.
const PARTLY_CATALOG_IDS = new Set(range(2023, 2025).map((y) => `openev:hyundai/kona_electric/${y}/kona_electric`));

// The catalogue's Kona Electric 2023-2025 is the 2nd generation (corrected at generation, VEHICLE_CATALOG.md): the
// 1st generation profile, whose years end in 2023, does not apply to it. Versions with obdOnly keep those profiles.
const KONA_GEN2_ONLY = ['hyundai-kona-ev-gen2-48'];

// Cars the app knows only through an OBD2 profile: not in the catalogue, typed by hand in « Mes véhicules ».
const MANUAL = [
  { make: 'Hyundai', model: 'Kona Electric', years: [2018, 2023], open: false, label: '1re génération, 39 ou 64 kWh', obdOnly: ['hyundai-kona-ev-gen1'] },
  { make: 'Peugeot', model: 'e-2008', years: [2019, 2022], open: false, label: '1re version, 50 kWh' },
  { make: 'Opel', model: 'Corsa-e', aliases: ['Vauxhall', 'Corsa Electric'], years: [2019, OPEN_END], open: true, label: 'Corsa-e puis Corsa Electric' },
  { make: 'Opel', model: 'Mokka-e', aliases: ['Vauxhall', 'Mokka Electric'], years: [2020, OPEN_END], open: true, label: 'Mokka-e puis Mokka Electric' },
  { make: 'DS Automobiles', model: 'DS 3 E-Tense', aliases: ['DS 3 Crossback E-Tense'], years: [2019, 2022], open: false, label: 'DS 3 Crossback E-Tense' },
];

// ObdProfiles.ALL (android/libs/ev/.../obd/ObdVehicleProfile.kt) and ObdCompatibility.level().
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
const OBD_RANK = { tested: 3, simulated: 2, theoretical: 1, unsupported: 0 };
const ENERGY_RANK = { detailed: 3, partly: 2, catalogue: 1, manual: 0 };

function obdFor(make, models, years) {
  const m = norm(make);
  const names = models.map((x) => norm(x).replace(/ /g, ''));
  const hits = [];
  for (const p of OBD_PROFILES) {
    for (const f of p.fits) {
      if (!f.makes.some((x) => norm(x) === m)) continue;
      if (!f.models.some((x) => names.includes(norm(x).replace(/ /g, '')))) continue;
      if (!years.some((y) => y >= f.years[0] && y <= f.years[1])) continue;
      if (!hits.some((h) => h.profile === p.id)) hits.push({ profile: p.id, level: p.level, platform: !!f.platform });
    }
  }
  return hits.sort((a, b) => OBD_RANK[b.level] - OBD_RANK[a.level]);
}

const rows = new Map();
const rowFor = (make, model, aliases = []) => {
  const key = norm(`${make} ${model}`);
  if (!rows.has(key)) rows.set(key, { make, model, aliases: [], versions: [] });
  const r = rows.get(key);
  for (const a of aliases) if (!r.aliases.includes(a)) r.aliases.push(a);
  return r;
};

const electric = catalog.entries.filter((e) => e.powertrain === 'ELECTRIC');
const groups = new Map();
for (const e of electric) {
  const energy = PARTLY_CATALOG_IDS.has(e.id) ? 'partly' : 'catalogue';
  const k = [e.make, e.model, e.variant ?? '', e.usableKwh, e.maxDcKw ?? '', e.maxAcKw ?? '', e.wltpKm ?? '', energy].join('|');
  if (!groups.has(k)) groups.set(k, { e, energy, years: [] });
  groups.get(k).years.push(e.year);
}
for (const { e, energy, years } of groups.values()) {
  rowFor(e.make, e.model).versions.push({
    label: e.variant ?? '',
    years: [...new Set(years)].sort((a, b) => a - b),
    open: false,
    source: 'catalogue',
    energy,
    obdOnly: /^openev:hyundai\/kona_electric\//.test(e.id) ? KONA_GEN2_ONLY : undefined,
    facts: { usableKwh: e.usableKwh, dcKw: e.maxDcKw ?? null, acKw: e.maxAcKw ?? null, wltpKm: e.wltpKm ?? null },
  });
}
for (const p of VOLTNAV_PROFILES) {
  rowFor(p.make, p.model).versions.push({
    label: p.label, years: range(p.years[0], p.years[1]), open: p.open, obdOnly: p.obdOnly, source: 'voltnav', energy: p.energy, facts: p.facts, note: p.note,
  });
}
for (const x of MANUAL) {
  rowFor(x.make, x.model, x.aliases).versions.push({
    label: x.label, years: range(x.years[0], x.years[1]), open: x.open, obdOnly: x.obdOnly, source: 'manual', energy: 'manual', facts: null,
  });
}

const out = [...rows.values()].map((r) => {
  const models = [r.model, ...r.aliases.filter((a) => a !== 'Vauxhall')];
  for (const v of r.versions) {
    v.obd = obdFor(r.make, models, v.years).filter((h) => !v.obdOnly || v.obdOnly.includes(h.profile));
    delete v.obdOnly;
  }
  r.versions.sort((a, b) => ENERGY_RANK[b.energy] - ENERGY_RANK[a.energy] || a.years[0] - b.years[0] || a.label.localeCompare(b.label, 'fr'));
  const years = [...new Set(r.versions.flatMap((v) => v.years))].sort((a, b) => a - b);
  const energy = r.versions.map((v) => v.energy).sort((a, b) => ENERGY_RANK[b] - ENERGY_RANK[a])[0];
  const best = r.versions.flatMap((v) => v.obd).sort((a, b) => OBD_RANK[b.level] - OBD_RANK[a.level] || Number(a.platform) - Number(b.platform))[0];
  return {
    id: norm(`${r.make} ${r.model}`).replace(/ /g, '-'),
    make: r.make,
    model: r.model,
    aliases: r.aliases,
    years,
    open: r.versions.some((v) => v.open),
    energy,
    obd: best ? best.level : 'unsupported',
    obdPlatform: best ? best.platform : false,
    versions: r.versions,
  };
}).sort((a, b) => a.make.localeCompare(b.make, 'fr') || a.model.localeCompare(b.model, 'fr', { numeric: true }));

const nonElectric = catalog.entries.length - electric.length;
const data = {
  meta: {
    generatedFrom: `android/app/src/main/assets/volt/vehicle_catalog.json au commit ${commit} (fichier du ${catalog.generated})`,
    profilesFrom: 'VehicleProfile.ALL, EnergyParamsCatalog.forProfile et ObdProfiles.ALL, recopiés dans tools/vehicles/build-vehicles.mjs',
    catalogEntries: catalog.entries.length,
    electricEntries: electric.length,
    nonElectricEntries: nonElectric,
    sources: catalog.sources.map((s) => ({ name: s.name, licence: s.licence })),
  },
  rows: out,
};
writeFileSync(new URL('../../src/content/data/vehicles.json', import.meta.url), JSON.stringify(data, null, 1) + '\n');
console.log(`${out.length} models, ${electric.length} electric entries, ${nonElectric} combustion/hybrid entries (not listed)`);
