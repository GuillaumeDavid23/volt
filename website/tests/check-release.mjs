// Gate before putting the site online: legal pages must be final and say only what is verified.
// Run after `npm run build`: node tests/check-release.mjs
import { readFileSync, existsSync } from 'node:fs';

const DIST = new URL('../dist/', import.meta.url);
const LEGAL = ['confidentialite', 'cgu', 'mentions-legales', 'suppression-donnees', 'testeurs-confidentialite'];
const REQUIRED = [...LEGAL, 'testeurs', 'invitation', 'devenir-testeur'];
const problems = [];

for (const page of REQUIRED) {
  if (!existsSync(new URL(`${page}.html`, DIST)) && !existsSync(new URL(`${page}/index.html`, DIST))) problems.push(`/${page}: missing`);
}
for (const page of LEGAL) {
  const file = [new URL(`${page}.html`, DIST), new URL(`${page}/index.html`, DIST)].find((f) => existsSync(f));
  if (!file) continue;
  const html = readFileSync(file, 'utf8');
  if (/class="draft"/.test(html)) problems.push(`/${page}: still a draft`);
  const marks = (html.match(/<mark data-validate/g) ?? []).length;
  if (marks) problems.push(`/${page}: ${marks} passage(s) still to verify`);
  if (/contact@volt\.hexoria\.fr|arobase\) volt\.hexoria/.test(html)) problems.push(`/${page}: old contact address`);
  if (/\banonymes?\b/i.test(html.replace(/pas anonymes?|jamais anonymes?|non anonymes?/gi, ''))) problems.push(`/${page}: says "anonyme"`);
}
console.log(problems.length ? `NOT READY:\n- ${problems.join('\n- ')}` : 'OK: legal pages final, nothing left to verify');
process.exit(problems.length ? 1 : 0);
