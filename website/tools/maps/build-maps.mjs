// Writes src/content/data/maps.json from the VoltNav map catalogue (data/volt-france/countries.json).
// Usage, from website/: node tools/maps/build-maps.mjs
import assert from 'node:assert/strict';
import { readFileSync, writeFileSync } from 'node:fs';

const src = new URL('../../../data/volt-france/countries.json', import.meta.url);
const out = new URL('../../src/content/data/maps.json', import.meta.url);

// Catalogue ids are ASCII and partly English: French names as people write them.
const REGIONS = {
  Brittany: 'Bretagne', Burgundy: 'Bourgogne', Corsica: 'Corse', 'Free County_North': 'Franche-Comté, nord',
  'Free County_South': 'Franche-Comté, sud', 'Ile-de-France': 'Île-de-France', 'Lower Normandy': 'Basse-Normandie',
  'Upper Normandy': 'Haute-Normandie', 'Midi-Pyrenees': 'Midi-Pyrénées', Picardy: 'Picardie',
  'Provence-Alpes-Cote dAzur': 'Provence-Alpes-Côte d’Azur', 'Rhone-Alpes': 'Rhône-Alpes',
};
const MAPS = {
  'Pyrenees-Atlantiques': 'Pyrénées-Atlantiques', 'Puy-de-Dome': 'Puy-de-Dôme', 'Cotes-dArmor': 'Côtes-d’Armor', Finistere: 'Finistère',
  'Cote-dOr': 'Côte-d’Or', Nievre: 'Nièvre', 'Saone-et-Loire': 'Saône-et-Loire', 'Val-dOise': 'Val-d’Oise', Herault: 'Hérault',
  Lozere: 'Lozère', 'Pyrenees-Orientales': 'Pyrénées-Orientales', Ariege: 'Ariège', 'Hautes-Pyrenees': 'Hautes-Pyrénées',
  Lille: 'Nord, Lille', 'Loire-Atlantique_Nantes': 'Loire-Atlantique, Nantes',
  'Loire-Atlantique_Saint-Nazaire': 'Loire-Atlantique, Saint-Nazaire', Vendee: 'Vendée', 'Deux-Sevres': 'Deux-Sèvres',
  'Bouches-du-Rhone': 'Bouches-du-Rhône', 'Maritime Alps': 'Alpes-Maritimes', Ardeche: 'Ardèche', Drome: 'Drôme', Isere: 'Isère',
  Rhone: 'Rhône',
};

const catalogue = JSON.parse(readFileSync(src, 'utf8'));
const france = catalogue.g.find((n) => n.id === 'France');
assert(france, 'no France node in the catalogue');

const regions = france.g.map((r) => {
  const key = r.id.replace(/^France_/, '');
  const name = REGIONS[key] ?? key;
  // A region without children is a single map.
  const maps = (r.g ?? [r]).map((m) => {
    const k = m.id === r.id ? null : m.id.slice(r.id.length + 1);
    assert(Number.isInteger(m.s) && m.s > 0, `no size for ${m.id}`);
    return { id: m.id, name: k === null ? name : (MAPS[k] ?? k), bytes: m.s };
  });
  return { id: r.id, name, bytes: maps.reduce((a, m) => a + m.bytes, 0), maps };
}).sort((a, b) => a.name.localeCompare(b.name, 'fr'));

// Self-check: a name the tables miss would still carry an underscore, or an apostrophe/accent lost in the id.
for (const n of regions.flatMap((r) => [r.name, ...r.maps.map((m) => m.name)])) {
  assert(!/_|\bd[A-Z]|Pyrenees|Rhone|Cote/.test(n), `untranslated map name: ${n}`);
}
const bytes = regions.reduce((a, r) => a + r.bytes, 0);
const count = regions.reduce((a, r) => a + r.maps.length, 0);

const text = `${JSON.stringify({
  note: 'Généré par tools/maps/build-maps.mjs à partir de data/volt-france/countries.json. Ne pas modifier à la main. Tailles en octets.',
  version: String(catalogue.v), territory: 'France métropolitaine', regionCount: regions.length, mapCount: count, bytes, regions,
}, null, 1)}\n`;
// --check (CI): the committed file must be what the catalogue gives today.
if (process.argv.includes('--check')) {
  const same = readFileSync(out, 'utf8') === text;
  console.log(same ? `OK: maps.json matches the catalogue (version ${catalogue.v})` : 'maps.json is not what data/volt-france/countries.json gives: run node tools/maps/build-maps.mjs');
  process.exit(same ? 0 : 1);
}
writeFileSync(out, text);
console.log(`maps.json: version ${catalogue.v}, ${regions.length} regions, ${count} maps, ${(bytes / 1e9).toFixed(2)} GB`);
