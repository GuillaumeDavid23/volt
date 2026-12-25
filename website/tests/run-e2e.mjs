// Browser checks on the built site (dist/), served with the same rules as deploy/nginx.conf.
// For every route and viewport of the brief: HTTP 200, no request to another host, no horizontal scroll,
// no console error. Then the demonstrator (if demo data exists) and keyboard basics.
// BROWSER=chromium|firefox|webkit (default chromium); npm run test:e2e runs the three in turn.
// SHOTS_DIR=/tmp/shots node tests/run-e2e.mjs also writes one screenshot per route and viewport.
// BASE_URL=http://127.0.0.1:8080 runs the same checks against a running server (e.g. the Docker image) instead of dist/.
import { createRequire } from 'node:module';
import { serve } from './serve-dist.mjs';

const require = createRequire(import.meta.url);
const pw = require('@playwright/test');
const engine = process.env.BROWSER ?? 'chromium';

const ROUTES = ['/', '/fonctionnalites', '/compatibilite', '/assistance', '/versions', '/confidentialite', '/suppression-donnees', '/cgu', '/mentions-legales', '/testeurs', '/invitation', '/testeurs-confidentialite', '/404'];
const VIEWPORTS = [[320, 640], [360, 800], [390, 844], [412, 915], [768, 1024], [1366, 768], [1440, 900], [1920, 1080], [2560, 1440], [3440, 1440]];
const shots = process.env.SHOTS_DIR;

const srv = process.env.BASE_URL ? null : await serve(new URL('../dist', import.meta.url).pathname);
const base = process.env.BASE_URL?.replace(/\/$/, '') ?? `http://127.0.0.1:${srv.address().port}`;
const browser = engine === 'chromium'
  ? await pw.chromium.launch(process.env.CHROMIUM_PATH === '' ? {} : { executablePath: process.env.CHROMIUM_PATH ?? '/opt/pw-browsers/chromium' })
  : await pw[engine].launch();
console.log('engine', engine, browser.version());
let failures = 0;
let checks = 0;
const fail = (m) => { failures++; console.log('FAIL', engine, m); };

async function openPage(w, h, reducedMotion = 'no-preference') {
  const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1, reducedMotion });
  const page = await ctx.newPage();
  const external = [];
  const errors = [];
  page.on('request', (r) => { const u = new URL(r.url()); if (u.protocol.startsWith('http') && u.host !== new URL(base).host) external.push(r.url()); });
  page.on('console', (m) => { if (m.type() === 'error' && !/404 \(Not Found\)/.test(m.text())) errors.push(m.text()); });
  page.on('pageerror', (e) => errors.push(e.message));
  return { ctx, page, external, errors };
}

for (const [w, h] of VIEWPORTS) {
  for (const route of ROUTES) {
    const { ctx, page, external, errors } = await openPage(w, h);
    // '/404' stands for the error page, reached through an unknown address (the server answers 404 to /404 itself).
    const want = route === '/404' ? 404 : 200;
    const res = await page.goto(base + (route === '/404' ? '/une-page-qui-n-existe-pas' : route), { waitUntil: 'networkidle' });
    checks++;
    if (res?.status() !== want) fail(`${route} @${w}x${h}: HTTP ${res?.status()}`);
    await page.evaluate(async () => {
      for (let y = 0; y < document.body.scrollHeight; y += 500) { window.scrollTo(0, y); await new Promise((r) => setTimeout(r, 30)); }
      window.scrollTo(0, 0);
    });
    await page.waitForLoadState('networkidle');
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    if (overflow > 0) fail(`${route} @${w}x${h}: horizontal overflow ${overflow}px`);
    if (external.length) fail(`${route} @${w}x${h}: third-party requests ${external.join(', ')}`);
    if (errors.length) fail(`${route} @${w}x${h}: console ${errors.join(' | ')}`);
    const h1 = await page.locator('h1').count();
    if (h1 !== 1) fail(`${route} @${w}x${h}: ${h1} h1`);
    if (shots) {
      await page.evaluate(() => document.querySelectorAll('.reveal,[data-draw]').forEach((e) => e.classList.add('is-in')));
      await page.waitForTimeout(300);
      await page.screenshot({ path: `${shots}/${engine}-${route === '/' ? 'accueil' : route.slice(1)}-${w}x${h}.png`, fullPage: true });
    }
    await ctx.close();
  }
}

// Unknown URL answers 404 with the error page.
{
  const { ctx, page } = await openPage(1366, 768);
  const res = await page.goto(base + '/une-page-qui-n-existe-pas');
  checks++;
  if (res?.status() !== 404) fail(`unknown URL -> ${res?.status()}`);
  await ctx.close();
}

// Keyboard: the skip link is the first focus stop and moves to the main content.
{
  const { ctx, page } = await openPage(1366, 768);
  await page.goto(base + '/');
  await page.keyboard.press('Tab');
  checks++;
  const skip = await page.evaluate(() => document.activeElement?.getAttribute('href'));
  if (skip !== '#contenu') fail(`first Tab stop is ${skip}, expected the skip link`);
  await ctx.close();
}

// Home answer card (mock-up of 20/12): engine figures, season switch, settings dialog, unavailable combinations.
{
  const { ctx, page, errors } = await openPage(390, 844);
  await page.goto(base + '/', { waitUntil: 'networkidle' });
  if (await page.locator('#q-data').count()) {
    checks++;
    const data = JSON.parse(await page.locator('#q-data').textContent());
    const pct = () => page.locator('[data-q="pct"]').innerText();
    const want = (k) => `${Math.round(data.table[k][0])} %`;
    const key = (place, season, soc = '80', vehicle = 'peugeot-e208-2020', route = 'motorway') => [place, vehicle, soc, route, season].join('|');
    if ((await pct()) !== want(key('lille', 'summer'))) fail(`quick: first answer ${await pct()}, expected ${want(key('lille', 'summer'))}`);
    if (!/Simulation/.test(await page.locator('.hero .hint').innerText())) fail('quick: simulation label missing');
    await page.click('[data-s="winter"]');
    if ((await pct()) !== want(key('lille', 'winter'))) fail(`quick: winter answer ${await pct()}`);
    if ((await page.locator('[data-s="winter"]').getAttribute('aria-pressed')) !== 'true') fail('quick: winter not pressed');
    await page.click('[data-q="edit"]');
    if (!(await page.locator('#q-settings').isVisible())) fail('quick: settings dialog not opened');
    await page.selectOption('#q-settings select[name="place"]', 'royan');
    await page.click('#q-settings button[type=submit]');
    if ((await pct()) !== want(key('royan', 'winter')) || (await page.locator('[data-q="city"]').innerText()) !== 'Royan') fail('quick: settings not applied');
    const missing = Object.entries(data.table).find(([, v]) => v === null);
    if (missing) {
      const [place, vehicle, soc, route, season] = missing[0].split('|');
      if (season !== 'winter') await page.click('[data-s="summer"]');
      await page.click('[data-q="edit"]');
      for (const [k, v] of Object.entries({ place, vehicle, soc, route })) await page.selectOption(`#q-settings select[name="${k}"]`, v);
      await page.click('#q-settings button[type=submit]');
      if (!(await page.locator('[data-q="error"]').isVisible()) || (await page.locator('[data-q="ok"]').isVisible())) fail(`quick: ${missing[0]} not shown as unavailable`);
    }
    await page.click('[data-q="more"]');
    if (!/Alpha/.test(await page.locator('#q-info').innerText())) fail('quick: detail dialog without the engine version');
    await page.keyboard.press('Escape');
    for (const img of await page.locator('.shots img').all()) if (!(await img.getAttribute('alt'))) fail('quick: app screen without alt text');
  }
  if (errors.length) fail(`quick: console ${errors.join(' | ')}`);
  await ctx.close();
}

// Old V4 anchors of the home page follow their sections to /fonctionnalites; the answer card's trip opens the full simulator.
{
  const { ctx, page, errors } = await openPage(1366, 900);
  for (const [from, to] of [['energie', 'energie'], ['confidentialite', 'confidentialite'], ['parcours-titre', 'parcours'], ['android-auto', 'android-auto']]) {
    checks++;
    await page.goto(base + '/#' + from, { waitUntil: 'networkidle' });
    const u = new URL(page.url());
    if (u.pathname !== '/fonctionnalites' || u.hash !== '#' + to || !(await page.locator('#' + to).count())) fail(`anchor /#${from} -> ${page.url()}`);
  }
  for (const keep of ['demonstration', 'faq', 'alpha']) {
    await page.goto(base + '/#' + keep, { waitUntil: 'networkidle' });
    if (new URL(page.url()).pathname !== '/') fail(`anchor /#${keep} left the home page`);
  }
  await page.goto(base + '/', { waitUntil: 'networkidle' });
  if (await page.locator('#q-data').count()) {
    checks++;
    await page.click('[data-s="winter"]');
    await page.click('[data-q="edit"]');
    await page.selectOption('#q-settings select[name="place"]', 'annecy');
    await page.selectOption('#q-settings select[name="vehicle"]', 'peugeot-e208-2023');
    await page.selectOption('#q-settings select[name="soc"]', '60');
    await page.click('#q-settings button[type=submit]');
    await page.click('[data-q="more"]');
    await page.click('#q-info a[data-full]');
    await page.waitForURL(/fonctionnalites/);
    await page.waitForSelector('[data-demo][data-ready="true"]', { timeout: 20000 });
    await page.waitForTimeout(300);
    const v = await page.evaluate(() => { const f = document.querySelector('[data-demo] form'); const fd = new FormData(f); return [fd.get('scenario'), fd.get('vehicle'), fd.get('soc'), fd.get('route'), fd.get('season')].join('|'); });
    if (v !== 'annecy|peugeot-e208-2023|60|motorway|winter') fail(`full simulator opened on ${v}`);
  }
  if (errors.length) fail(`anchors/handoff: console ${errors.join(' | ')}`);
  await ctx.close();
}

// Journey: four steps become tabs; arrows move between them and show one real screen at a time.
{
  const { ctx, page, errors } = await openPage(1366, 900);
  await page.goto(base + '/fonctionnalites#parcours', { waitUntil: 'networkidle' });
  const tabs = page.locator('[data-journey] [role=tab]');
  checks++;
  if ((await tabs.count()) !== 4) fail(`journey: ${await tabs.count()} tabs, expected 4`);
  else {
    await tabs.first().focus();
    await page.keyboard.press('ArrowDown');
    const sel = await page.locator('[data-journey] [role=tab][aria-selected=true]').getAttribute('data-step');
    const focused = await page.evaluate(() => document.activeElement?.getAttribute('data-step'));
    const panels = await page.locator('[data-journey] [role=tabpanel]:visible').count();
    if (sel !== 'vehicule' || focused !== 'vehicule' || panels !== 1) fail(`journey: after ArrowDown selected ${sel}, focus ${focused}, ${panels} visible panels`);
    await page.keyboard.press('End');
    if ((await page.locator('[data-journey] [role=tab][aria-selected=true]').getAttribute('data-step')) !== 'demarrer') fail('journey: End does not select the last step');
  }
  if (errors.length) fail(`journey: console ${errors.join(' | ')}`);
  await ctx.close();
}

// Energy flow: summer/winter switch shows one engine breakdown, labelled as a simulation, synced with the demonstrator.
{
  const { ctx, page, errors } = await openPage(1366, 900);
  await page.goto(base + '/fonctionnalites', { waitUntil: 'networkidle' });
  const flow = page.locator('[data-energy-flow]');
  if (await flow.count()) {
    checks++;
    const visible = async () => flow.locator('[data-season]:visible').getAttribute('data-season');
    const first = await visible();
    const other = flow.locator('button[data-s][aria-pressed="false"]').first();
    const target = await other.getAttribute('data-s');
    await other.click();
    if ((await visible()) !== target) fail(`energy flow: season ${first} -> ${await visible()}, expected ${target}`);
    if (!/Simulation/.test(await flow.innerText())) fail('energy flow: simulation label missing');
    const demo = page.locator('[data-demo]');
    if (await demo.locator('form').count()) {
      checks++;
      await demo.scrollIntoViewIfNeeded();
      await page.waitForSelector('[data-demo][data-ready="true"]', { timeout: 20000 });
      await demo.locator(`input[name="season"][value="${first}"]`).check({ force: true });
      await page.waitForTimeout(200);
      if ((await flow.locator(`button[data-s="${first}"]`).getAttribute('aria-pressed')) !== 'true') fail(`season sync demo -> energy flow: not on ${first}`);
    }
  }
  if (errors.length) fail(`energy flow: console ${errors.join(' | ')}`);
  await ctx.close();
}

// Demonstrator: loads lazily, every control works from the keyboard, unavailable combinations are disabled.
{
  const { ctx, page, errors } = await openPage(1366, 900, 'reduce');
  await page.goto(base + '/fonctionnalites#simulateur');
  const demo = page.locator('[data-demo]');
  if (await demo.count()) {
    await page.waitForTimeout(1500);
    const ready = await demo.getAttribute('data-ready');
    if (ready !== 'true') {
      console.log('SKIP demonstrator: no demo data in this build (contenu en préparation)');
    } else {
      checks++;
      const before = await page.locator('[data-demo] [aria-live]').first().innerText();
      const radio = page.locator('[data-demo] input[type=radio]').first();
      await radio.focus();
      await page.keyboard.press('ArrowRight');
      await page.waitForTimeout(400);
      const after = await page.locator('[data-demo] [aria-live]').first().innerText();
      if (before === after) fail('demonstrator: arrow key on the first radio group changed nothing');
      // Category first, then a destination of that category only.
      checks++;
      const cats = await page.locator('[data-demo] input[name=category]').count();
      if (cats < 3) fail(`demonstrator: ${cats} trip categories, expected 3 (quotidien, week-end, vacances)`);
      await page.locator('[data-demo] input[name=category][value=weekend]').check({ force: true });
      await page.waitForTimeout(400);
      const shown = await page.locator('[data-demo] .seg-scn label:not([hidden])').evaluateAll((ls) => ls.map((l) => l.getAttribute('data-cat')));
      if (!shown.length || shown.some((c) => c !== 'weekend')) fail(`demonstrator: week-end shows destinations ${shown.join(',')}`);
      const picked = await page.locator('[data-demo] input[name=scenario]:checked').evaluate((i) => i.closest('label')?.getAttribute('data-cat'));
      if (picked !== 'weekend') fail(`demonstrator: week-end selected a ${picked} destination`);
      const text = await page.locator('[data-demo] [data-out]').innerText();
      if (/départ rural/i.test(text) || /départ rural/i.test(await page.locator('[data-demo]').innerText())) fail('demonstrator: internal start point shown');
      // A vehicle whose parameters are not all published (the Kona: frontal area estimated) is flagged by its result.
      checks++;
      const kona = await page.locator('[data-demo] select[name=vehicle] option', { hasText: 'surface frontale estimée' }).getAttribute('value');
      if (!kona) fail('demonstrator: no vehicle option flagged as partly estimated parameters');
      else {
        if (await page.locator('[data-demo] select[name=vehicle] option', { hasText: 'paramètres génériques' }).count()) fail('demonstrator: a vehicle is still labelled generic parameters');
        await page.selectOption('[data-demo] select[name=vehicle]', kona);
        await page.waitForTimeout(400);
        const flagged = await page.locator('[data-demo] [data-out] .flag', { hasText: 'surface frontale estimée' }).count();
        if (!flagged) fail('demonstrator: partly estimated vehicle result is not flagged');
      }
      const img = await page.locator('[data-demo] svg[role=img]').count();
      if (!img) fail('demonstrator: map has no role=img');
      if (errors.length) fail(`demonstrator console: ${errors.join(' | ')}`);
    }
  }
  await ctx.close();
}

// Demonstrator V3: summer/winter comparator, computed wording, stop markers linked to the list, battery chart.
{
  const { ctx, page, errors } = await openPage(1366, 900, 'reduce');
  await page.goto(base + '/fonctionnalites#simulateur');
  const demo = page.locator('[data-demo]');
  if (await demo.count()) {
    await page.waitForTimeout(1500);
    if (await demo.getAttribute('data-ready') === 'true') {
      await page.locator('[data-demo] input[name=category][value=vacances]').check({ force: true });
      await page.locator('[data-demo] input[name=scenario][value=royan]').check({ force: true });
      await page.waitForTimeout(500);
      // Four priority indicators first; the full table stays behind "Détails techniques" until opened.
      checks++;
      const pks = await page.locator('[data-demo] .pks .pk').count();
      const closed = await page.locator('[data-demo] details.tech').evaluate((d) => !d.open).catch(() => false);
      if (pks !== 4 || !closed) fail(`comparator: ${pks} priority indicators, details closed by default: ${closed}`);
      await page.locator('[data-demo] details.tech > summary').click();
      checks++;
      const heads = await page.locator('[data-demo] .cmp thead th').allInnerTexts();
      if (heads.length !== 3 || !/été/i.test(heads[0]) || !/hiver/i.test(heads[1]) || !/écart/i.test(heads[2])) fail(`comparator: headers ${heads.join(' | ')}`);
      checks++;
      const row = async (label) => page.locator('[data-demo] .cmp tbody tr', { has: page.locator('th', { hasText: new RegExp('^' + label) }) }).locator('td').allInnerTexts();
      const stops = await row('Recharges');
      const [a, b] = stops.map((t) => Number(t.trim()));
      const why = await page.locator('[data-demo] [data-why]').innerText();
      const want = a === b ? /Même nombre d’arrêts|Aucun arrêt/ : b > a ? /de plus en hiver/ : /de moins en hiver/;
      if (!want.test(why)) fail(`comparator: stop counts ${a}/${b} but text says: ${why.split('\n').find((l) => /arrêt/.test(l))}`);
      if (a === b && /de plus en hiver qu’en été \(/.test(why)) fail('comparator: "more stops" announced with equal counts');
      checks++;
      const cons = await row('Consommation moyenne');
      if (cons.length !== 3 || !/^\d+,\d$/.test(cons[0].trim())) fail(`comparator: kWh/100 km cells ${cons.join(' | ')}`);
      const costRows = await page.locator('[data-demo] .cmp tbody th').allInnerTexts();
      if (!costRows.some((t) => /Payé aux bornes/.test(t)) || !costRows.some((t) => /Coût énergétique total/.test(t))) fail('comparator: the two costs are not both shown');
      // Stop list -> marker and tooltip; marker -> list row.
      checks++;
      const nStops = await page.locator('[data-demo] .stops-col .stop').count();
      if (nStops) {
        await page.locator('[data-demo] .stops-col .stop').first().focus();
        await page.waitForTimeout(150);
        const hl = await page.locator('[data-demo] .m-stop.is-hl').getAttribute('data-stop');
        const tipShown = await page.locator('[data-demo] [data-tip]').isVisible();
        if (hl !== '0' || !tipShown) fail(`markers: focusing stop 1 highlights marker ${hl}, tooltip ${tipShown}`);
        await page.keyboard.press('Escape');
        await page.locator('[data-demo] .m-stop[data-stop="1"]').hover({ force: true });
        await page.waitForTimeout(150);
        const rowHl = await page.locator('[data-demo] .stops-col .stop.is-hl').getAttribute('data-stop').catch(() => null);
        if (nStops > 1 && rowHl !== '1') fail(`markers: hovering marker 2 highlights row ${rowHl}`);
      } else fail('markers: Royan has no stop in the default selection');
      checks++;
      const cap = await page.locator('[data-demo] [data-batt] figcaption').innerText().catch(() => '');
      if (!/relie en droite/.test(cap)) fail('battery chart: missing or caption does not say how points are joined');
      // Single view still works.
      checks++;
      await page.locator('[data-demo] input[name=compare]').uncheck();
      await page.waitForTimeout(300);
      await page.locator('[data-demo] details.tech > summary').click();
      const single = await page.locator('[data-demo] [data-out]').innerText();
      if (await page.locator('[data-demo] .cmp').count() || !/kWh\/100/.test(single)) fail('single view: comparator still shown or no kWh/100 km');
      if (errors.length) fail(`demonstrator V3 console: ${errors.join(' | ')}`);
    }
  }
  await ctx.close();
}

// Compatibility: the vehicle search filters as you type, without accents, case or dashes; years must match.
{
  const { ctx, page, errors } = await openPage(1366, 900);
  await page.goto(base + '/compatibilite');
  const rows = page.locator('[data-list] > li');
  const visible = () => page.locator('[data-list] > li:not([hidden])').evaluateAll((ls) => ls.map((l) => l.id));
  const total = await rows.count();
  checks++;
  if (total < 100) fail(`compatibilite: ${total} vehicles listed`);
  if (!(await page.locator('#q').isVisible())) fail('compatibilite: search field hidden with JavaScript');
  for (const [q, must, mustNot] of [
    ['e208', 'v-peugeot-e-208', 'v-peugeot-e-2008'],
    ['E-208', 'v-peugeot-e-208', null],
    ['peugeot 208 2020', 'v-peugeot-e-208', 'v-peugeot-e-3008'],
    ['kona 2019', 'v-hyundai-kona-electric', null],
    ['skoda', 'v-skoda-elroq', null],
    ['citroen', 'v-citroen-e-c3', null],
  ]) {
    checks++;
    await page.fill('#q', q);
    const shown = await visible();
    if (!shown.includes(must)) fail(`compatibilite: "${q}" does not show ${must} (${shown.slice(0, 5).join(',')})`);
    if (mustNot && shown.includes(mustNot)) fail(`compatibilite: "${q}" shows ${mustNot}`);
    if (shown.length >= total) fail(`compatibilite: "${q}" filters nothing`);
    if (!(await page.locator('[data-none]').isHidden())) fail(`compatibilite: "${q}" shows the no-result message`);
  }
  checks++;
  await page.fill('#q', 'peugeot 1998');
  if ((await visible()).length !== 0) fail('compatibilite: a year no model has still shows rows');
  await page.fill('#q', 'zzqx');
  if (!(await page.locator('[data-none]').isVisible())) fail('compatibilite: no-result message missing');
  if (!/navigation fonctionne/.test(await page.locator('[data-none]').innerText())) fail('compatibilite: no-result message does not say navigation works');
  checks++;
  await page.fill('#q', '');
  await page.check('[data-only-obd]');
  const obd = await page.locator('[data-list] > li:not([hidden])').evaluateAll((ls) => ls.map((l) => l.getAttribute('data-obd')));
  if (!obd.length || obd.some((l) => l === 'unsupported')) fail(`compatibilite: OBD2 filter shows ${obd.join(',')}`);
  // Details open and close.
  checks++;
  const d = page.locator('#v-peugeot-e-208 details');
  await d.locator('summary').click();
  if (!(await d.evaluate((e) => e.open))) fail('compatibilite: vehicle details do not open');
  if (!/Profil VoltNav/.test(await d.innerText())) fail('compatibilite: e-208 details lack the VoltNav profile');
  await d.locator('summary').click();
  if (await d.evaluate((e) => e.open)) fail('compatibilite: vehicle details do not close');
  if (errors.length) fail(`compatibilite console: ${errors.join(' | ')}`);
  await ctx.close();
}

// Without JavaScript the whole vehicle list is shown and the search field is not.
{
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, javaScriptEnabled: false });
  const page = await ctx.newPage();
  await page.goto(base + '/compatibilite');
  checks++;
  const hidden = await page.locator('[data-list] > li[hidden]').count();
  const all = await page.locator('[data-list] > li').count();
  if (!all || hidden) fail(`compatibilite without JS: ${hidden} of ${all} rows hidden`);
  if (await page.locator('#q').isVisible()) fail('compatibilite without JS: search field visible but inert');
  await ctx.close();
}

// FAQ: reachable at /assistance#faq, grouped, with its FAQPage data.
{
  const { ctx, page } = await openPage(390, 844);
  await page.goto(base + '/assistance#faq');
  checks++;
  if (!(await page.locator('#faq').count())) fail('assistance: no #faq anchor');
  const groups = await page.locator('#faq section h2').count();
  if (groups < 5) fail(`assistance: ${groups} FAQ groups`);
  const ld = await page.locator('script[type="application/ld+json"]').allTextContents();
  if (!ld.some((t) => t.includes('"FAQPage"'))) fail('assistance: no FAQPage JSON-LD');
  if (await page.locator('form, input:not([type=search])').count()) fail('assistance: a form or input exists');
  await ctx.close();
}

// Place links /l/: reads the fragment locally, renders the name as text, and makes no request carrying it.
{
  const { ctx, page, errors } = await openPage(390, 844);
  const urls = [];
  page.on('request', (r) => urls.push(r.url()));
  let dialogs = 0;
  page.on('dialog', (d) => { dialogs++; d.dismiss(); });
  const frag = '49.894067,2.295753,15,Gare%20d%E2%80%99Amiens%20%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E';
  await page.goto(base + '/l/#' + frag);
  await page.waitForLoadState('networkidle');
  checks++;
  const title = await page.locator('[data-place-title]').textContent();
  if (title !== 'Gare d\u2019Amiens <img src=x onerror=alert(1)>') fail(`l: title ${JSON.stringify(title)}`);
  if (await page.locator('main img').count()) fail('l: markup from the fragment was rendered');
  if (dialogs) fail('l: a dialog opened');
  if (!(await page.locator('[data-place-ok]').isVisible())) fail('l: place block hidden');
  if ((await page.locator('[data-place-coords]').textContent()) !== '49.894067, 2.295753') fail('l: coordinates');
  const osm = await page.locator('[data-place-osm]').getAttribute('href');
  if (osm !== 'https://www.openstreetmap.org/?mlat=49.894067&mlon=2.295753#map=15/49.894067/2.295753') fail(`l: osm ${osm}`);
  if (await page.locator('[data-place-app]').isVisible()) fail('l: app button shown outside Android');
  // The skip link changes the fragment: the place must stay.
  await page.evaluate(() => { location.hash = '#contenu'; });
  await page.waitForTimeout(100);
  if (!(await page.locator('[data-place-ok]').isVisible())) fail('l: place lost after #contenu');
  // Every request stays on the site and none carries the coordinates or the name.
  for (const u of urls) {
    if (!u.startsWith(base + '/')) fail(`l: third-party request ${u}`);
    if (/49\.89|2\.2957|Amiens/.test(decodeURIComponent(u.split('#')[0]))) fail(`l: request carries the place ${u}`);
  }
  if (!(await page.locator('meta[name=robots][content=noindex]').count())) fail('l: not noindex');
  // An invalid link, opened as such, shows the explanation.
  await page.goto(base + '/l/#91,2');
  await page.reload();
  if (await page.locator('[data-place-ok]').isVisible()) fail('l: invalid link shown as a place');
  if (!(await page.locator('[data-place-bad]').isVisible())) fail('l: invalid link without explanation');
  if (errors.length) fail(`l: errors ${errors.join(' | ')}`);
  await ctx.close();
  {
    const c2 = await browser.newContext({ userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S948B) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36' });
    const p2 = await c2.newPage();
    await p2.goto(base + '/l/#48.8,2.3,12,Paris');
    checks++;
    const href = await p2.locator('[data-place-app]').getAttribute('href');
    if (!(await p2.locator('[data-place-app]').isVisible()) || href !== 'intent:48.8,2.3?q=48.8,2.3(Paris)#Intent;scheme=geo;package=fr.hexoria.volt;end') fail(`l: android intent ${href}`);
    await c2.close();
  }
  // Addresses: /l and /l.html lead to /l/, /l/index.html is the same page.
  for (const [path, want] of [['/l', 301], ['/l.html', 301], ['/l/index.html', 200], ['/l/', 200], ['/.well-known/assetlinks.json', 200]]) {
    checks++;
    const r = await fetch(base + path, { redirect: 'manual' });
    if (r.status !== want) fail(`l: ${path} -> ${r.status}`);
    if (want === 301 && r.headers.get('location') !== '/l/') fail(`l: ${path} -> ${r.headers.get('location')}`);
    if (path === '/l/' && !/connect-src 'none'/.test(r.headers.get('content-security-policy') ?? '')) fail('l: CSP without connect-src none');
    if (path.endsWith('.json')) {
      if (!(r.headers.get('content-type') ?? '').startsWith('application/json')) fail('assetlinks: content type');
      const j = await r.json();
      if (j[0]?.target?.package_name !== 'fr.hexoria.volt') fail('assetlinks: package');
    }
  }
}

await browser.close();
srv?.close();
console.log(`${checks} checks, ${failures} failure(s) (${engine})`);
process.exit(failures ? 1 : 0);
