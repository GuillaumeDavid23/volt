// Crawls the built site (dist/) through tests/serve-dist.mjs: every route answers 200, the 404 page answers 404,
// every internal link and anchor resolves, and no page references a third-party host for a resource.
import { serve } from './serve-dist.mjs';

const ROUTES = ['/', '/fonctionnalites', '/compatibilite', '/assistance', '/versions', '/confidentialite', '/suppression-donnees', '/cgu', '/mentions-legales',
  '/gps-voiture-electrique', '/planificateur-recharge', '/android-auto', '/gps-hors-ligne', '/gps-hybride', '/compatibilite-obd2'];
const ALLOWED_LINK_HOSTS = /^(volt\.hexoria\.fr|hexoria\.fr|www\.openstreetmap\.org|openstreetmap\.org|.*\.?cnil\.fr|.*\.gouv\.fr|.*\.europa\.eu|github\.com|organicmaps\.app|www\.ionos\.fr|.*)$/;
// BASE_URL=http://127.0.0.1:8080 checks a running server (e.g. the Docker image) instead of dist/.
const srv = process.env.BASE_URL ? null : await serve(new URL('../dist', import.meta.url).pathname);
const base = process.env.BASE_URL?.replace(/\/$/, '') ?? `http://127.0.0.1:${srv.address().port}`;
let failures = 0;
const fail = (m) => { failures++; console.log('FAIL', m); };
const pages = new Map();

for (const r of ROUTES) {
  const res = await fetch(base + r, { redirect: 'manual' });
  if (res.status !== 200) fail(`${r} -> ${res.status}`);
  pages.set(r, await res.text());
}
const nf = await fetch(base + '/une-page-qui-n-existe-pas');
if (nf.status !== 404) fail(`404 page -> ${nf.status}`);
const slash = await fetch(base + '/fonctionnalites/', { redirect: 'manual' });
if (slash.status !== 301) fail(`trailing slash -> ${slash.status}`);
for (const [u, want] of [['/cgu.html', 301], ['/index.html', 301], ['/404', 404], ['/500', 404], ['/%5Cevil.example/', 404]]) {
  const res = await fetch(base + u, { redirect: 'manual' });
  if (res.status !== want) fail(`${u} -> ${res.status}, expected ${want}`);
}
for (const f of ['/robots.txt', '/sitemap-index.xml', '/favicon.svg', '/og/voltnav-1200x630.png', '/site.webmanifest', '/demo/demo.json']) {
  const res = await fetch(base + f);
  if (res.status !== 200) fail(`${f} -> ${res.status}`);
}

const checked = new Set();
for (const [route, html] of pages) {
  // Resources (src/href of link/script/img) must be local.
  for (const m of html.matchAll(/<(?:script|img|link|source|iframe)\b[^>]*?(?:src|href)="([^"]+)"/g)) {
    const u = m[1];
    if (/^https?:\/\//.test(u) && !u.startsWith('https://volt.hexoria.fr/')) fail(`${route}: third-party resource ${u}`);
  }
  for (const m of html.matchAll(/<a\b[^>]*?href="([^"]+)"/g)) {
    const href = m[1].replace(/&amp;/g, '&');
    if (href.startsWith('mailto:')) continue;
    if (/^https?:\/\//.test(href)) {
      if (!ALLOWED_LINK_HOSTS.test(new URL(href).hostname)) fail(`${route}: link to ${href}`);
      continue;
    }
    const u = new URL(href, base + route);
    const key = u.pathname + u.hash;
    if (checked.has(key)) continue;
    checked.add(key);
    const res = await fetch(base + u.pathname, { redirect: 'manual' });
    if (res.status !== 200) { fail(`${route}: ${href} -> ${res.status}`); continue; }
    if (u.hash) {
      const target = await res.text();
      const id = decodeURIComponent(u.hash.slice(1));
      if (!target.includes(`id="${id}"`)) fail(`${route}: anchor ${href} not found`);
    }
  }
}
srv?.close();
console.log(failures ? `${failures} problem(s)` : `OK: ${ROUTES.length} routes, ${checked.size} internal links, no third-party resource`);
process.exit(failures ? 1 : 0);
