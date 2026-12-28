// Consistency of what the site says with its own sources of truth. Runs without a build: node tests/check-data.mjs
// 1. every app picture is in the registry with its version and surface (no anonymous or old capture can be shown);
// 2. the newest entry of the changelog is the version the site announces;
// 3. the map catalogue shown is the one of data/volt-france/countries.json.
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { execFileSync } from 'node:child_process';

const root = new URL('../', import.meta.url);
const json = (p) => JSON.parse(readFileSync(new URL(p, root), 'utf8'));
const problems = [];

const reg = json('src/content/data/screenshots.json');
const listed = new Set(reg.shots.map((s) => s.file));
const walk = (dir) => readdirSync(new URL(dir, root), { withFileTypes: true }).flatMap((e) => (e.isDirectory() ? walk(`${dir}${e.name}/`) : [`${dir}${e.name}`]));
for (const f of walk('src/assets/app/')) {
  const rel = f.replace('src/assets/', '');
  if (!listed.has(rel)) problems.push(`${f}: not in screenshots.json (version, surface and date are required)`);
}
for (const s of reg.shots) {
  if (!existsSync(new URL(`src/assets/${s.file}`, root))) problems.push(`screenshots.json: ${s.file} does not exist`);
  const set = reg.sets[s.set];
  if (!set) problems.push(`screenshots.json: ${s.file} names the unknown set ${s.set}`);
  else for (const k of ['version', 'surface', 'date', 'caption']) if (!set[k]) problems.push(`screenshots.json: set ${s.set} has no ${k}`);
  if (!s.alt) problems.push(`screenshots.json: ${s.file} has no alt text`);
}

const release = json('src/content/data/release.json');
const versions = json('src/content/data/versions.json');
if (versions[0]?.version !== release.current.name) problems.push(`versions.json starts with « ${versions[0]?.version} » but release.json announces « ${release.current.name} »`);
if (!release.validationLevels[release.current.validation]) problems.push(`release.json: unknown validation level ${release.current.validation}`);

const maps = json('src/content/data/maps.json');
if (String(maps.version) !== String(release.maps.version)) problems.push(`maps.json is version ${maps.version}, release.json says ${release.maps.version}`);
try { execFileSync(process.execPath, [new URL('tools/release/update-release.mjs', root).pathname, '--check'], { stdio: 'pipe' }); }
catch (e) { problems.push(String(e.stdout ?? e.message).trim()); }

console.log(problems.length ? `DATA NOT CONSISTENT:\n- ${problems.join('\n- ')}` : 'OK: captures registered, changelog and release agree, map catalogue current');
process.exit(problems.length ? 1 : 0);
