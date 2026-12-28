// Keeps what the site says about the current version in step with the registry of delivered builds
// (docs/volt/releases/RELEASES.json). Only a build recorded there as the current one of the distribution line can
// become the site's current version: a commit or a successful build is not a release.
//   node tools/release/update-release.mjs            rewrite src/content/data/release.json (build number and commit)
//   node tools/release/update-release.mjs --check    exit 1 when the site and the registry disagree (CI)
//   ... --name "Alpha 6.2" --date 2027-01-05 --validation telephone   editorial fields, set by hand at each release
import { readFileSync, writeFileSync } from 'node:fs';

const REGISTRY = new URL('../../../docs/volt/releases/RELEASES.json', import.meta.url);
const SITE = new URL('../../src/content/data/release.json', import.meta.url);
const args = process.argv.slice(2);
const opt = (k) => { const i = args.indexOf(`--${k}`); return i >= 0 ? args[i + 1] : undefined; };

const site = JSON.parse(readFileSync(SITE, 'utf8'));
const line = site.current.channel; // "play-internal"
const current = JSON.parse(readFileSync(REGISTRY, 'utf8')).apks.filter((a) => a.line === line && a.state === 'current');
if (current.length !== 1) { console.error(`RELEASES.json: ${current.length} current build(s) on line ${line}, expected exactly 1`); process.exit(1); }
const want = { versionCode: current[0].version_code, commit: current[0].commit.slice(0, 8) };

if (args.includes('--check')) {
  const diff = Object.entries(want).filter(([k, v]) => site.current[k] !== v).map(([k, v]) => `${k}: site ${site.current[k]}, registry ${v}`);
  console.log(diff.length ? `release.json is behind the registry:\n- ${diff.join('\n- ')}\nRun tools/release/update-release.mjs (docs/v5/ACTUALISATION.md).` : `OK: the site announces build ${want.versionCode} (${want.commit}), current in the registry`);
  process.exit(diff.length ? 1 : 0);
}

const changed = site.current.versionCode !== want.versionCode;
Object.assign(site.current, want);
for (const k of ['name', 'date', 'validation']) if (opt(k)) site.current[k] = opt(k);
if (opt('validation')) {
  if (!site.validationLevels[opt('validation')]) { console.error(`unknown validation level; one of ${Object.keys(site.validationLevels).join(', ')}`); process.exit(1); }
}
writeFileSync(SITE, `${JSON.stringify(site, null, 2)}\n`);
console.log(`release.json: build ${want.versionCode} (${want.commit})`);
if (changed && !(opt('name') && opt('date'))) console.log('New build: give --name and --date, review validationLabel, add the version to versions.json.');
