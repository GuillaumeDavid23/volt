// The vehicle catalogue in the browser: search, filters mirrored in the URL, progressive list, sheets filled on demand.
// Without this script the page keeps its full list (components/v5/vehicles/Finder.astro).
import {
  activeFilters, bigFacts, bigFactsHtml, CONF_LABEL, esc, NO_FILTERS, OBD_LABEL, parseFilters, rowOf, search, summarize, toParams, unpack, versionsHtml,
  type Filters, type ObdLevel, type Pt, type Row, type SheetContext, type VehicleVersion,
} from './vehicles-core.ts';

interface PageData extends SheetContext {
  fn: Partial<Record<Pt, { items: { text: string; feature: string }[]; state?: string; validation?: string }>>;
  pages: Record<string, string>;
}
const PAGE = 40;

const root = document.querySelector<HTMLElement>('[data-finder]');
const list = root?.querySelector<HTMLElement>('[data-list]');
const form = root?.querySelector<HTMLFormElement>('[data-search]');
if (root && list && form) {
  const data = JSON.parse(document.getElementById('vc-data')?.textContent ?? '{}') as PageData;
  const $ = <T extends HTMLElement>(sel: string) => root.querySelector<T>(sel);
  const input = $<HTMLInputElement>('#q');
  const selects = { marque: $<HTMLSelectElement>('#f-marque'), energie: $<HTMLSelectElement>('#f-energie'), annee: $<HTMLSelectElement>('#f-annee'), batterie: $<HTMLSelectElement>('#f-batterie') };
  const obd = $<HTMLInputElement>('[data-only-obd]');
  const count = $('[data-count]');
  const none = $('[data-none]');
  const more = $<HTMLButtonElement>('[data-more]');
  const toggle = $<HTMLButtonElement>('[data-toggle]');
  const panel = $('[data-filters]');
  const resets = [...root.querySelectorAll<HTMLButtonElement>('[data-reset]')];

  const items = [...list.children] as HTMLElement[];
  const names = items.map((el) => ({ mk: el.firstElementChild?.firstChild?.textContent?.trim() ?? '', md: el.querySelector('b')?.textContent ?? '' }));
  const rows: Row[] = items.map((el, i) => rowOf(el.id.slice(2), names[i]!.mk, `${names[i]!.mk} ${names[i]!.md}`, (el.dataset['a'] ?? '').split('|').filter(Boolean), el.dataset['v'] ?? '', !!el.dataset['obd']));
  const nf = new Intl.NumberFormat('fr-FR');
  const plural = (n: number) => `${nf.format(n)} modèle${n > 1 ? 's' : ''}`;
  let limit = PAGE;

  // ---- Sheets ----
  const makes = new Map<string, Promise<Record<string, VehicleVersion[]>>>();
  const versionsOf = (mk: string) => {
    let p = makes.get(mk);
    if (!p) {
      p = fetch(`/vehicules/marques/${mk}.json`).then((r) => { if (!r.ok) throw new Error(String(r.status)); return r.json() as Promise<Record<string, VehicleVersion[]>>; });
      p.catch(() => makes.delete(mk)); // the next opening tries again
      makes.set(mk, p);
    }
    return p;
  };
  function fillSheet(el: HTMLElement, i: number, details: HTMLDetailsElement) {
    details.querySelector('.vc-sheet[data-failed]')?.remove();
    if (details.querySelector('.vc-sheet')) return;
    const row = rows[i]!;
    const { conf } = unpack(el.dataset['v'] ?? '');
    const level = el.dataset['obd'] as ObdLevel | undefined;
    const all = data.fn?.[row.pt];
    // OBD2 reading is only listed for a car that has a profile.
    const fn = all && { ...all, items: all.items.filter((f) => f.feature !== 'obd2-lecture' || level) };
    const page = data.pages?.[row.id];
    const sheet = document.createElement('div');
    sheet.className = 'vc-sheet';
    const state = `<dl class="sh-state"><div><dt>Données, meilleur cas</dt><dd>${esc(CONF_LABEL[conf])}</dd></div>`
      + `<div><dt>Lecture OBD2, meilleur cas</dt><dd><span class="lvl"${level ? ` data-l="${esc(level)}"` : ''}>${esc(OBD_LABEL[level ?? 'none'])}</span></dd></div></dl>`;
    sheet.innerHTML = `<div><div data-big></div>${state}<h4>Versions</h4><div data-versions aria-live="polite"><p class="vv-n">Chargement des versions…</p></div></div><aside class="sh-side">`
      + (fn?.items.length ? `<div><h4>Avec VoltNav</h4><ul class="sh-fn">${fn.items.map((f) => `<li>${esc(f.text)}</li>`).join('')}</ul>${fn.state ? `<p class="sh-val"><span class="vc-k">${esc(fn.state)}.</span> ${esc(fn.validation ?? '')}</p>` : ''}</div>` : '')
      + (page ? `<p><a class="link5" href="/vehicules/${esc(page)}">Fiche complète du modèle</a></p>` : '') + '</aside>';
    details.append(sheet);
    const box = sheet.querySelector<HTMLElement>('[data-versions]')!;
    versionsOf(row.mk).then((byModel) => {
      const vs = byModel[row.id] ?? [];
      sheet.querySelector<HTMLElement>('[data-big]')!.innerHTML = bigFactsHtml(bigFacts(row.pt, summarize(vs)));
      box.innerHTML = vs.length ? versionsHtml({ md: names[i]!.md, pt: row.pt }, vs, data, true) : '<p class="vv-n">Aucune version détaillée pour ce modèle.</p>';
    }).catch(() => {
      box.innerHTML = '<p class="vv-n">Les versions n\'ont pas pu être chargées. Refermez puis rouvrez la ligne pour réessayer.</p>';
      sheet.dataset['failed'] = '';
    });
  }
  list.addEventListener('click', (e) => {
    const btn = (e.target as Element).closest<HTMLElement>('[data-rest]');
    const rest = btn?.parentElement?.nextElementSibling as HTMLElement | null | undefined;
    if (!btn || !rest) return;
    rest.hidden = false;
    btn.parentElement?.remove();
    // The reader continues where the list was cut.
    const title = rest.querySelector<HTMLElement>('.vv-h');
    title?.setAttribute('tabindex', '-1');
    title?.focus();
  });
  /** Makes a line openable: its content becomes the summary of a <details>. Done when the line is first shown. */
  function upgrade(el: HTMLElement, i: number) {
    if (el.classList.contains('up')) return;
    const details = document.createElement('details');
    const summary = document.createElement('summary');
    summary.append(...el.childNodes);
    details.append(summary);
    details.addEventListener('toggle', () => { if (details.open) fillSheet(el, i, details); });
    el.append(details);
    el.classList.add('up');
  }

  // ---- Filters ----
  const read = (): Filters => ({
    q: input?.value ?? '',
    marque: selects.marque?.value ?? '',
    energie: selects.energie?.value ?? '',
    annee: selects.annee?.value ? Number(selects.annee.value) : null,
    batterie: selects.batterie?.value ?? '',
    obd: !!obd?.checked,
  });
  const write = (f: Filters) => {
    if (input) input.value = f.q;
    if (selects.marque) selects.marque.value = f.marque;
    if (selects.energie) selects.energie.value = f.energie;
    if (selects.annee) selects.annee.value = f.annee === null ? '' : String(f.annee);
    if (selects.batterie) selects.batterie.value = f.batterie;
    if (obd) obd.checked = f.obd;
  };
  function apply(syncUrl = true) {
    const f = read();
    const { hits, level } = search(rows, f);
    const visible = new Set(hits.slice(0, limit));
    items.forEach((el, i) => {
      const on = visible.has(i);
      el.hidden = !on;
      if (on) upgrade(el, i);
    });
    list!.dataset['ready'] = '';
    const filtered = !!f.q.trim() || activeFilters(f) > 0;
    if (count) {
      const shown = hits.length > limit ? `, les ${nf.format(limit)} premiers affichés` : '';
      const why = level === 2 ? ' Aucun nom ne s\'écrit exactement ainsi : voici les plus proches.'
        : level === 1 ? ' Aucune fiche pour cette année précise : voici les versions les plus proches, à 3 ans près.' : '';
      count.innerHTML = hits.length ? `<b>${plural(hits.length)}</b>${filtered ? ` sur ${nf.format(rows.length)}` : ''}${shown}.${why}` : 'Aucun modèle ne correspond.';
    }
    if (none) none.hidden = hits.length > 0;
    if (more) {
      more.hidden = hits.length <= limit;
      more.textContent = `Afficher ${Math.min(PAGE, hits.length - limit)} modèles de plus`;
    }
    resets.forEach((b) => { if (!b.closest('[data-none]')) b.hidden = !filtered; });
    const n = activeFilters(f);
    if (toggle) toggle.textContent = n ? `Filtres (${n})` : 'Filtres';
    if (syncUrl) {
      const qs = toParams(f).toString();
      history.replaceState(null, '', `${location.pathname}${qs ? `?${qs}` : ''}${location.hash}`);
    }
  }
  const changed = () => { limit = PAGE; apply(); };

  form.hidden = false;
  form.addEventListener('submit', (e) => e.preventDefault());
  input?.addEventListener('input', changed);
  Object.values(selects).forEach((s) => s?.addEventListener('change', changed));
  obd?.addEventListener('change', changed);
  more?.addEventListener('click', () => {
    const firstNew = limit;
    limit += PAGE;
    apply(false);
    // Keyboard and screen reader users land on the first new line, not at the bottom of the list.
    items.filter((el) => !el.hidden)[firstNew]?.querySelector('summary')?.focus();
  });
  toggle?.addEventListener('click', () => {
    const open = !panel?.classList.contains('is-open');
    panel?.classList.toggle('is-open', open);
    toggle.setAttribute('aria-expanded', String(open));
  });
  resets.forEach((b) => b.addEventListener('click', () => { write(NO_FILTERS); changed(); input?.focus(); }));

  const initial = parseFilters(new URLSearchParams(location.search));
  write(initial);
  if (activeFilters(initial) > 0) { panel?.classList.add('is-open'); toggle?.setAttribute('aria-expanded', 'true'); }
  apply(false);
}
