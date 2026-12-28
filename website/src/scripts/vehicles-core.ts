// Vehicle catalogue: search, filters, formats and the HTML of a version. No DOM here, so the same code runs in the
// browser (vehicles-app.ts), at build time (the catalogue and model pages) and under node --test.
// Data comes from tools/vehicles/build-vehicles.mjs; a field that is absent is unknown, never zero.

export type Pt = 'E' | 'R' | 'H' | 'P' | 'D';
export type Conf = 'detailed' | 'partly' | 'checked' | 'catalogue' | 'old' | 'manual';
export type ObdLevel = 'tested' | 'simulated' | 'theoretical';
export type Range = [number, number];
/** First and last year a source lists; null = still sold. */
export type Years = [number, number | null];

/** One line of the catalogue: a make, a model and a powertrain (src/content/data/vehicles.json). */
export interface VehicleModel {
  id: string; mk: string; md: string; al?: string[]; pt: Pt; fu?: string[]; yr?: Years[];
  kwh?: Range; dc?: Range; ac?: Range; wltp?: Range; l100?: Range; ekm?: Range; noDc?: 'all' | 'some';
  nv: number; conf: Conf; obd?: ObdLevel; obdP?: boolean; sim?: string[]; cv?: boolean;
}
export interface ObdHit { p: string; l: ObdLevel; platform?: boolean }
/** One version of a model (src/content/data/vehicles-versions.json, served as /vehicules/marques/<make>.json). */
export interface VehicleVersion {
  n?: string; y?: Years; src: string; conf: Conf; fuel?: string;
  kwh?: number; ac?: number; dc?: number; noDc?: boolean; wltp?: number; l100?: number; nedc?: boolean;
  whkm?: number; at?: number; ewh?: number; ekm?: number; kg?: number; conn?: string[]; curve?: [number, number][];
  van?: boolean; obd?: ObdHit[]; sim?: string; note?: string;
}
export interface VehiclesFile {
  meta: {
    generatedFrom: string; profilesFrom: string; catalogDate: string; entries: number; versions: number;
    entriesByPowertrain: Partial<Record<Pt, number>>; modelsByPowertrain: Partial<Record<Pt, number>>;
    sources: { id: string; name: string; url: string; licence: string; entries: number }[];
    makes: { slug: string; name: string; models: number }[];
  };
  models: VehicleModel[];
}
export type VersionsFile = Record<string, Record<string, VehicleVersion[]>>;

export const PT_LABEL: Record<Pt, string> = { E: 'Électrique', R: 'Hybride rechargeable', H: 'Hybride', P: 'Essence', D: 'Diesel' };
export const PT_PLURAL: Record<Pt, string> = { E: 'électriques', R: 'hybrides rechargeables', H: 'hybrides', P: 'essence', D: 'diesel' };
/** Values of ?energie= : a powertrain, or a fuel some petrol versions burn. */
export const ENERGIES: { id: string; label: string; pt?: Pt; fuel?: string }[] = [
  { id: 'electrique', label: 'Électrique', pt: 'E' },
  { id: 'hybride-rechargeable', label: 'Hybride rechargeable', pt: 'R' },
  { id: 'hybride', label: 'Hybride', pt: 'H' },
  { id: 'essence', label: 'Essence', pt: 'P' },
  { id: 'diesel', label: 'Diesel', pt: 'D' },
  { id: 'e85', label: 'Superéthanol E85', fuel: 'e85' },
  { id: 'gpl', label: 'GPL', fuel: 'gpl' },
];
/** Values of ?batterie= : usable capacity, in kWh. A model is kept when one of its versions falls in the range. */
export const BATTERIES: { id: string; label: string; min: number; max: number }[] = [
  { id: 'moins-40', label: 'Moins de 40 kWh', min: 0, max: 40 },
  { id: '40-60', label: '40 à 60 kWh', min: 40, max: 60 },
  { id: '60-80', label: '60 à 80 kWh', min: 60, max: 80 },
  { id: 'plus-80', label: '80 kWh et plus', min: 80, max: Infinity },
];
/** Where a version's figures come from, best first. */
export const CONF_LABEL: Record<Conf, string> = {
  detailed: 'Profil VoltNav détaillé',
  partly: 'Profil VoltNav en partie estimé',
  checked: 'Fiche vérifiée à la main',
  catalogue: 'Fiche du catalogue ouvert',
  old: 'Ancienne fiche',
  manual: 'Hors catalogue, à saisir vous-même',
};
const CONFS = Object.keys(CONF_LABEL) as Conf[];
export const SOURCE_LABEL: Record<string, string> = {
  voltnav: 'établi par VoltNav',
  openev: 'OpenEV Data',
  openev2020: 'Open EV Data, jeu de 2020',
  ademe: 'ADEME Car Labelling',
  'ademe-old': 'ADEME, fichiers 2012-2015 (cycle NEDC)',
  hyundai: 'fiches Hyundai et ev-database.org',
};
/** Same words as LEVEL_LABEL in src/lib/content.ts (ObdSupportLevel in the app). */
export const OBD_LABEL: Record<ObdLevel | 'none', string> = {
  tested: 'Validé sur une voiture',
  simulated: 'Vérifié sur simulateur',
  theoretical: 'Supposé, jamais essayé',
  none: 'Pas de lecture OBD2',
};
const FUEL_LABEL: Record<string, string> = { s: 'Essence', d: 'Diesel', e85: 'Superéthanol E85', gpl: 'GPL' };
const CONNECTOR_LABEL: Record<string, string> = { CCS: 'CCS Combo', TYPE2: 'Type 2', CHADEMO: 'CHAdeMO' };

// ---- Text ----

/** VehicleCatalog.normalize() of the app: lower case, no accents, every other run of characters is one space. */
export const norm = (s: string): string => s.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
export const slug = (s: string): string => norm(s).replace(/ /g, '-');

/** Edits (one letter replaced, added, removed, or two neighbours swapped) between a and b, or max + 1 beyond max. */
export function editDistance(a: string, b: string, max: number): number {
  if (Math.abs(a.length - b.length) > max) return max + 1;
  let prev2: number[] = [];
  let prev = Array.from({ length: b.length + 1 }, (_, j) => j);
  for (let i = 1; i <= a.length; i++) {
    const cur = [i];
    let best = i;
    for (let j = 1; j <= b.length; j++) {
      const cost = a[i - 1] === b[j - 1] ? 0 : 1;
      let d = Math.min(prev[j]! + 1, cur[j - 1]! + 1, prev[j - 1]! + cost);
      if (i > 1 && j > 1 && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) d = Math.min(d, prev2[j - 2]! + 1);
      cur.push(d);
      best = Math.min(best, d);
    }
    if (best > max) return max + 1;
    prev2 = prev;
    prev = cur;
  }
  return Math.min(prev[b.length]!, max + 1);
}

const MIN_TYPO_LETTERS = 4;
const LONG_WORD = 8;
/**
 * A typed word that is probably `word` misspelt: one edit, two from 8 letters. Never on short words nor on numbers,
 * as in the app (VehicleCatalog.oneLetterApart): « 208 » is not « 308 ».
 */
export function isTypoOf(typed: string, word: string): boolean {
  if (Math.min(typed.length, word.length) < MIN_TYPO_LETTERS || /\d/.test(typed + word)) return false;
  const max = Math.max(typed.length, word.length) >= LONG_WORD ? 2 : 1;
  return editDistance(typed, word, max) <= max;
}

// ---- Search and filters ----

export interface Row { id: string; mk: string; key: string; tight: string; words: string[]; pt: Pt; fu: string[]; yr: Years[]; kwh?: Range; obd: boolean }
export interface Filters { q: string; marque: string; energie: string; annee: number | null; batterie: string; obd: boolean }
export const NO_FILTERS: Filters = { q: '', marque: '', energie: '', annee: null, batterie: '', obd: false };

/** What a list row carries for the search, in one short attribute: « E|2019-2022,2023-|46-50|e85|0 ». */
export function pack(m: VehicleModel): string {
  const years = (m.yr ?? []).map(([a, b]) => (b === null ? `${a}-` : a === b ? `${a}` : `${a}-${b}`)).join(',');
  return [m.pt, years, m.kwh ? m.kwh.join('-') : '', (m.fu ?? []).join(','), CONFS.indexOf(m.conf)].join('|');
}
export function unpack(packed: string): { pt: Pt; yr: Years[]; kwh?: Range; fu: string[]; conf: Conf } {
  const [pt = 'E', years = '', kwh = '', fu = '', c = '3'] = packed.split('|');
  const yr = years.split(',').filter(Boolean).map((y): Years => {
    const [a = '', b] = y.split('-');
    return [Number(a), b === undefined ? Number(a) : b === '' ? null : Number(b)];
  });
  const k = kwh.split('-').map(Number);
  const conf = CONFS[Number(c)] ?? 'catalogue';
  return { pt: pt as Pt, yr, fu: fu.split(',').filter(Boolean), conf, ...(kwh ? { kwh: [k[0]!, k[1] ?? k[0]!] as Range } : {}) };
}
/** The searchable form of a line. `name` is « make model », `aliases` the other names of the same car. */
export function rowOf(id: string, mk: string, name: string, aliases: string[], packed: string, obd: boolean): Row {
  const { pt, yr, kwh, fu } = unpack(packed);
  // The powertrain is part of the name: « clio diesel », « kona electrique ».
  const key = norm([name, ...aliases, PT_LABEL[pt]].join(' '));
  return { id, mk: slug(mk), key, tight: key.replace(/ /g, ''), words: key.split(' '), pt, fu, yr, obd, ...(kwh ? { kwh } : {}) };
}
export const rowOfModel = (m: VehicleModel): Row => rowOf(m.id, m.mk, `${m.mk} ${m.md}`, m.al ?? [], pack(m), !!m.obd);

/** Years between `year` and those the sources list for a model: 0 when it is one of them. */
export function yearGap(yr: Years[], year: number): number {
  return Math.min(Infinity, ...yr.map(([a, b]) => Math.max(a - year, b === null ? 0 : year - b, 0)));
}
/** As VehicleChooser.NEAR_YEARS in the app: a year no source lists offers the nearest version, up to 3 years away. */
export const NEAR_YEARS = 3;
const YEAR_WORD = /^(19|20)\d\d$/;

/** 0: exact. 1: a year may be up to NEAR_YEARS away. 2: also one misspelt word. */
export type Looseness = 0 | 1 | 2;

export function matches(r: Row, f: Filters, level: Looseness): boolean {
  const near = level > 0 ? NEAR_YEARS : 0;
  if (f.marque && r.mk !== f.marque) return false;
  if (f.obd && !r.obd) return false;
  if (f.energie) {
    const e = ENERGIES.find((x) => x.id === f.energie);
    if (e?.pt && r.pt !== e.pt) return false;
    if (e?.fuel && !r.fu.includes(e.fuel)) return false;
  }
  if (f.batterie) {
    const b = BATTERIES.find((x) => x.id === f.batterie);
    if (b && !(r.kwh && r.kwh[1] >= b.min && r.kwh[0] < b.max)) return false;
  }
  if (f.annee !== null && yearGap(r.yr, f.annee) > near) return false;
  // Each word is in the name (« e208 » reads « e-208 »), or is a year the car was sold, as in the app's search.
  return norm(f.q).split(' ').filter(Boolean).every((w) => r.key.includes(w) || r.tight.includes(w)
    || (YEAR_WORD.test(w) && yearGap(r.yr, Number(w)) <= near)
    || (level === 2 && r.words.some((k) => isTypoOf(w, k))));
}

/** Indexes of the rows to show, with the first looseness that finds something (the exact search first). */
export function search(rows: Row[], f: Filters): { hits: number[]; level: Looseness } {
  for (const level of [0, 1, 2] as const) {
    const hits = rows.flatMap((r, i) => (matches(r, f, level) ? [i] : []));
    if (hits.length) return { hits, level };
  }
  return { hits: [], level: 0 };
}

export function parseFilters(p: URLSearchParams): Filters {
  const pick = (name: string, ok: (v: string) => boolean) => { const v = p.get(name) ?? ''; return ok(v) ? v : ''; };
  const year = Number(p.get('annee'));
  return {
    q: (p.get('q') ?? '').slice(0, 80),
    marque: pick('marque', (v) => /^[a-z0-9-]{1,40}$/.test(v)),
    energie: pick('energie', (v) => ENERGIES.some((e) => e.id === v)),
    annee: Number.isInteger(year) && year >= 1990 && year <= 2100 ? year : null,
    batterie: pick('batterie', (v) => BATTERIES.some((b) => b.id === v)),
    obd: p.get('obd') === '1',
  };
}
export function toParams(f: Filters): URLSearchParams {
  const p = new URLSearchParams();
  if (f.q.trim()) p.set('q', f.q.trim());
  if (f.marque) p.set('marque', f.marque);
  if (f.energie) p.set('energie', f.energie);
  if (f.annee !== null) p.set('annee', String(f.annee));
  if (f.batterie) p.set('batterie', f.batterie);
  if (f.obd) p.set('obd', '1');
  return p;
}
export const activeFilters = (f: Filters): number => [f.marque, f.energie, f.annee, f.batterie, f.obd].filter(Boolean).length;

// ---- Formats ----

const nf = new Intl.NumberFormat('fr-FR', { maximumFractionDigits: 1 });
export const fmt = (x: number): string => nf.format(x);
export const fmtRange = ([a, b]: Range): string => (a === b ? fmt(a) : `${fmt(a)} à ${fmt(b)}`);
export const esc = (s: string): string => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

export function yearsText(yr: Years[] | undefined): string {
  const first = yr?.[0];
  const last = yr?.[yr.length - 1];
  if (!first || !last) return 'année non précisée';
  if (last[1] === null) return `depuis ${first[0]}`;
  return first[0] === last[1] ? `${first[0]}` : `${first[0]} à ${last[1]}`;
}

/** The two or three figures of a list line. */
export function rowFacts(m: VehicleModel): string[] {
  const out: string[] = [];
  if (m.pt === 'E') {
    if (m.kwh) out.push(`${fmtRange(m.kwh)} kWh`);
    if (m.dc) out.push(`recharge rapide ${fmt(m.dc[1])} kW`); else if (m.noDc === 'all') out.push('sans recharge rapide');
  } else {
    if (m.l100) out.push(`${fmtRange(m.l100)} L/100 km`);
    if (m.ekm) out.push(`${fmt(m.ekm[1])} km en électrique`);
  }
  return out;
}

/** Ranges of a model's figures, from its versions. The generator writes the same in vehicles.json. */
export function summarize(vs: VehicleVersion[]): Pick<VehicleModel, 'kwh' | 'dc' | 'ac' | 'wltp' | 'l100' | 'ekm' | 'noDc'> {
  const of = (k: 'kwh' | 'dc' | 'ac' | 'wltp' | 'l100' | 'ekm') => {
    const xs = vs.flatMap((v) => (v[k] === undefined ? [] : [v[k]]));
    return xs.length ? { [k]: [Math.min(...xs), Math.max(...xs)] as Range } : {};
  };
  const withDc = vs.filter((v) => !v.noDc).length;
  return { ...of('kwh'), ...of('dc'), ...of('ac'), ...of('wltp'), ...of('l100'), ...of('ekm'), ...(withDc === vs.length ? {} : { noDc: withDc ? 'some' as const : 'all' as const }) };
}

export interface Fact { label: string; value: string; unit?: string }
/** The large figures at the top of a sheet. Only what a source gives. */
export function bigFacts(pt: Pt, s: ReturnType<typeof summarize>): Fact[] {
  const out: Fact[] = [];
  if (s.kwh) out.push({ label: 'Batterie utile', value: fmtRange(s.kwh), unit: 'kWh' });
  if (pt === 'E') {
    if (s.dc) out.push({ label: s.noDc ? 'Recharge rapide, selon la version' : 'Recharge rapide', value: s.dc[0] === s.dc[1] ? fmt(s.dc[1]) : `jusqu'à ${fmt(s.dc[1])}`, unit: 'kW' });
    else if (s.noDc === 'all') out.push({ label: 'Recharge rapide', value: 'aucune prise' });
    if (s.ac) out.push({ label: 'Recharge en courant alternatif', value: fmtRange(s.ac), unit: 'kW' });
    if (s.wltp) out.push({ label: 'Autonomie annoncée (WLTP)', value: fmtRange(s.wltp), unit: 'km' });
  } else {
    if (s.l100) out.push({ label: 'Consommation', value: fmtRange(s.l100), unit: 'L/100 km' });
    if (s.ekm) out.push({ label: 'Autonomie en électrique', value: fmtRange(s.ekm), unit: 'km' });
  }
  return out;
}

// ---- Charging curve ----

/** Power at a battery level, straight lines between the points of the curve (ChargingCurve in the app). */
export function powerAt(curve: [number, number][], soc: number): number | undefined {
  for (let i = 1; i < curve.length; i++) {
    const [s0, k0] = curve[i - 1]!;
    const [s1, k1] = curve[i]!;
    if (soc >= s0 && soc <= s1) return s1 === s0 ? k1 : k0 + ((k1 - k0) * (soc - s0)) / (s1 - s0);
  }
  return undefined;
}
export function curveLabel(curve: [number, number][]): string {
  const peak = Math.max(...curve.map(([, kw]) => kw));
  const at80 = powerAt(curve, 80);
  return `Puissance de recharge rapide selon le niveau de batterie : ${fmt(peak)} kW au plus${at80 === undefined ? '' : `, ${fmt(Math.round(at80))} kW à 80 %`}.`;
}
/** A small plot of power (kW) against battery level (%). Colours come from the page's CSS (.cv-*). */
export function curveSvg(curve: [number, number][]): string {
  const W = 320, H = 150, L = 34, R = 14, T = 22, B = 26;
  const peak = Math.max(...curve.map(([, kw]) => kw));
  const top = Math.ceil(peak / 25) * 25;
  const x = (soc: number) => +(L + ((W - L - R) * soc) / 100).toFixed(1);
  const y = (kw: number) => +(T + (H - T - B) * (1 - kw / top)).toFixed(1);
  const line = curve.map(([s, k], i) => `${i ? 'L' : 'M'}${x(s)} ${y(k)}`).join('');
  const first = curve[0]!;
  const last = curve[curve.length - 1]!;
  const ticks = [0, 20, 40, 60, 80, 100].map((s) => `<text x="${x(s)}" y="${H - 8}" text-anchor="middle">${s}</text>`).join('');
  const grid = [top / 2, top].map((k) => `<path class="cv-grid" d="M${L} ${y(k)}H${W - R}"/><text x="${L - 6}" y="${y(k) + 4}" text-anchor="end">${fmt(k)}</text>`).join('');
  return `<svg class="cv" viewBox="0 0 ${W} ${H}" role="img" aria-label="${esc(curveLabel(curve))}">`
    + `${grid}<path class="cv-area" d="${line}L${x(last[0])} ${y(0)}L${x(first[0])} ${y(0)}Z"/><path class="cv-axis" d="M${L} ${y(0)}H${W - R}"/>`
    + `<path class="cv-line" d="${line}"/>${ticks}`
    + `<text x="0" y="10">kW</text><text x="${W - R}" y="10" text-anchor="end">selon le niveau de batterie, en %</text></svg>`;
}

// ---- A version, as HTML ----

/** What the page knows besides the catalogue: OBD2 profile names, and the vehicles the simulator really has. */
export interface SheetContext { obdNames: Record<string, string>; sim: string[] }

export function versionYears(v: VehicleVersion): string {
  return v.y ? yearsText([v.y]) : 'année non précisée';
}
export function versionFacts(pt: Pt, v: VehicleVersion): Fact[] {
  const out: Fact[] = [];
  if (pt === 'E') {
    out.push({ label: 'Batterie utile', value: v.kwh === undefined ? 'inconnue' : fmt(v.kwh), ...(v.kwh === undefined ? {} : { unit: 'kWh' }) });
    if (v.conf !== 'manual') {
      out.push(v.noDc ? { label: 'Recharge rapide', value: 'aucune prise' } : { label: 'Recharge rapide', value: v.dc === undefined ? 'inconnue' : fmt(v.dc), ...(v.dc === undefined ? {} : { unit: 'kW' }) });
      out.push({ label: 'Recharge en courant alternatif', value: v.ac === undefined ? 'inconnue' : fmt(v.ac), ...(v.ac === undefined ? {} : { unit: 'kW' }) });
    }
    if (v.wltp !== undefined) out.push({ label: 'Autonomie annoncée (WLTP)', value: fmt(v.wltp), unit: 'km' });
    if (v.whkm !== undefined) out.push({ label: v.at ? `Consommation à ${v.at} km/h` : 'Consommation moyenne publiée', value: fmt(v.whkm), unit: 'Wh/km' });
  } else {
    if (v.fuel) out.push({ label: 'Carburant', value: FUEL_LABEL[v.fuel] ?? v.fuel });
    out.push({ label: v.nedc ? 'Consommation (ancien cycle NEDC)' : 'Consommation mixte (WLTP)', value: v.l100 === undefined ? 'inconnue' : fmt(v.l100), ...(v.l100 === undefined ? {} : { unit: 'L/100 km' }) });
    if (pt === 'R') {
      if (v.ekm !== undefined) out.push({ label: 'Autonomie en électrique', value: fmt(v.ekm), unit: 'km' });
      if (v.ewh !== undefined) out.push({ label: 'Consommation en électrique', value: fmt(v.ewh), unit: 'Wh/km' });
      out.push({ label: 'Capacité de la batterie', value: v.kwh === undefined ? 'non publiée' : fmt(v.kwh), ...(v.kwh === undefined ? {} : { unit: 'kWh' }) });
    }
  }
  if (v.conn?.length) out.push({ label: 'Prises', value: v.conn.map((c) => CONNECTOR_LABEL[c] ?? c).join(', ') });
  if (v.kg !== undefined) out.push({ label: 'Masse', value: fmt(v.kg), unit: 'kg' });
  return out;
}
export function obdText(hits: ObdHit[] | undefined, ctx: SheetContext): string {
  if (!hits?.length) return OBD_LABEL.none;
  return hits.map((h) => `${OBD_LABEL[h.l]} (profil « ${ctx.obdNames[h.p] ?? h.p} »${h.platform ? ', écrit pour la e-208 de même plateforme : à confirmer' : ''})`).join(' ; ou ');
}
export const provenance = (v: VehicleVersion): string => [CONF_LABEL[v.conf], SOURCE_LABEL[v.src]].filter(Boolean).join(' · ');
export const simulatorHref = (id: string): string => `/?vehicule=${encodeURIComponent(id)}#simulateur`;

const factsHtml = (fs: Fact[], cls: string): string => `<dl class="${cls}">${fs.map((f) => `<div><dt>${esc(f.label)}</dt><dd><b>${esc(f.value)}</b>${f.unit ? ` ${esc(f.unit)}` : ''}</dd></div>`).join('')}</dl>`;
export const bigFactsHtml = (fs: Fact[]): string => (fs.length ? factsHtml(fs, 'vc-big') : '');

export function versionHtml(model: { md: string; pt: Pt }, v: VehicleVersion, ctx: SheetContext, sameCurveAs?: string): string {
  const curve = v.curve
    ? sameCurveAs ? `<p class="vv-n">Même courbe de recharge que « ${esc(sameCurveAs)} ».</p>` : `<figure class="vv-c">${curveSvg(v.curve)}<figcaption>${esc(v.src === 'voltnav' ? 'Courbe utilisée par VoltNav pour planifier les recharges.' : 'Courbe publiée par la source ; VoltNav la reprend comme une estimation.')}</figcaption></figure>`
    : model.pt === 'E' && v.conf !== 'manual' && !v.noDc ? '<p class="vv-n">Courbe de recharge non publiée : VoltNav en déduit une, prudente, de la puissance maximale.</p>' : '';
  const obd = model.pt === 'E' && v.obd?.length ? `<p class="vv-n"><span class="vc-k">Lecture OBD2</span> ${esc(obdText(v.obd, ctx))}.</p>` : '';
  const sim = v.sim && ctx.sim.includes(v.sim) ? `<p><a class="btn btn-primary vv-sim" href="${esc(simulatorHref(v.sim))}">Simuler avec cette voiture</a></p>` : '';
  return `<li class="vv"><p class="vv-h"><b>${esc(v.n ?? model.md)}</b> <span>${esc(versionYears(v))}${v.van ? ' · utilitaire' : ''}</span></p>`
    + factsHtml(versionFacts(model.pt, v), 'vv-f') + curve
    + `<p class="vv-n"><span class="vc-k">Données</span> ${esc(provenance(v))}.${v.note ? ` ${esc(v.note)}` : ''}</p>${obd}${sim}</li>`;
}

const FIRST_VERSIONS = 4;
/**
 * Every version of a model. With `fold` (the catalogue's sheets), a long list shows four versions and a button for the
 * rest: vehicles-app.ts reveals them.
 */
export function versionsHtml(model: { md: string; pt: Pt }, vs: VehicleVersion[], ctx: SheetContext, fold = false): string {
  const seen = new Map<string, string>();
  const li = vs.map((v) => {
    const k = v.curve ? JSON.stringify(v.curve) : '';
    const same = seen.get(k);
    if (k && !same) seen.set(k, `${v.n ?? model.md}, ${versionYears(v)}`);
    return versionHtml(model, v, ctx, same);
  });
  const first = fold && li.length > FIRST_VERSIONS + 1 ? FIRST_VERSIONS : li.length;
  const rest = li.slice(first);
  return `<ul class="vv-list" role="list">${li.slice(0, first).join('')}</ul>`
    + (rest.length ? `<p><button type="button" class="vc-more-btn" data-rest>Afficher les ${rest.length} autres versions</button></p><ul class="vv-list" role="list" hidden>${rest.join('')}</ul>` : '');
}
