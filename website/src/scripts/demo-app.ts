// Browser side of the demonstrator: reads the controls, picks the precomputed results, draws them.
// Every figure comes from demo.json; the only arithmetic is ratios and differences of engine figures (demo-core).
import {
  availableValues, batteryPoints, categories, categoryOf, compareSeasons, contributionDeltas, CONTRIBUTION_LABELS, findResult, fmtDelta,
  fmtDuration, fmtEur, fmtKm, fmtKwh, fmtKwhPer100, fmtPct, fmtPrudentPct, isDemoData, isOk, kwhPer100, plural, repair, ROUTE_LABELS, seasonDeltas,
  paramsFlag, stationChanges, stopCountText, totalSeconds, usesClassDefaults,
} from '../lib/demo-core';
import type { DemoData, DemoResult, DemoSeason, DemoStop, Selection } from '../lib/demo-types';
import { batterySvg, type BatterySeries } from '../lib/battery-svg';
import { BOLT_PATH, HEX_PATH, mapSvg } from '../lib/map-svg';

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);
const HEX_ICON = `<svg width="22" height="22" viewBox="-12 -12 24 24" aria-hidden="true"><path d="${HEX_PATH}" fill="currentColor"/><path d="${BOLT_PATH}" fill="var(--glyph-ink)"/></svg>`;

type Key = keyof Selection;
const KEYS: Key[] = ['scenario', 'route', 'vehicle', 'soc', 'season'];
/** The engine's reason in the driver's words; the code stays in brackets for reference. */
const plainReason = (reason: string | undefined): string => {
  const code = reason?.match(/\(([A-Z_]+)\)/)?.[1];
  const text: Record<string, string> = {
    NO_FEASIBLE_PLAN: 'aucune suite de bornes ne permet d’arriver depuis ce niveau',
    ROUTE_CHECK_FAILED: 'le moteur n’a pas pu valider l’itinéraire réel passant par les bornes',
    ROUTE_FAILED: 'le calcul de l’itinéraire passant par les bornes a échoué',
  };
  return code && text[code] ? text[code] : reason ?? 'pas de résultat validé par le moteur';
};
/** Results the site shows with a warning while the engine workstream analyses them. */
const UNDER_REVIEW: { scenario: string; route: string; soc: number; season: string; vehicles: string[]; note: string }[] = [
  // Amiens -> Annecy in summer (e-208 2020, Kona): fixed in the engine by 8f9910dc (detours checked on every replan).
];
const reviewNote = (s: { scenario: string; route: string; soc: number; season: string; vehicle: string }) =>
  UNDER_REVIEW.find((x) => x.scenario === s.scenario && x.route === s.route && x.soc === s.soc && x.season === s.season && x.vehicles.includes(s.vehicle))?.note;
const LABEL: Record<Key, string> = { scenario: 'Destination', route: 'Autoroutes', vehicle: 'Véhicule', soc: 'Batterie au départ', season: 'Saison' };
const PRICE_SOURCE: Record<string, string> = { qualicharge: 'tarif publié', declare: 'prix déclaré par la borne', operateur: 'prix habituel de l’opérateur', 'indicatif-dc': 'prix indicatif', 'indicatif-ac': 'prix indicatif' };
const noUnit = (v: string) => v.replace(/\u202FkWh(\/100\u202Fkm)?$/, '');
const seasonClass = (s: DemoSeason) => (s.id === 'summer' || s.id === 'winter' ? s.id : 'other');

const price = (x: DemoStop) => (x.costEur != null ? `${fmtEur(x.costEur)}${x.costSource && PRICE_SOURCE[x.costSource] ? ` (${PRICE_SOURCE[x.costSource]})` : ''}` : 'prix inconnu');
const stopMeta = (x: DemoStop) => [x.routeKm != null ? `km\u00A0${Math.round(x.routeKm)}` : '', x.powerKw != null ? `${Math.round(x.powerKw)}\u00A0kW` : ''].filter(Boolean).join(' · ');

export async function mount(root: HTMLElement): Promise<void> {
  const out = root.querySelector<HTMLElement>('[data-out]');
  const form = root.querySelector<HTMLFormElement>('form');
  const g = root.querySelector<SVGGElement>('[data-map]');
  const svg = root.querySelector<SVGSVGElement>('svg.map');
  const desc = root.querySelector<SVGDescElement>('#demo-map-desc');
  const adjust = root.querySelector<HTMLElement>('[data-adjust]');
  const box = root.querySelector<HTMLElement>('.map-box');
  const tip = root.querySelector<HTMLElement>('[data-tip]');
  const stopsBox = root.querySelector<HTMLElement>('[data-stops]');
  const batt = root.querySelector<HTMLElement>('[data-batt]');
  const why = root.querySelector<HTMLElement>('[data-why]');
  const mapTitle = root.querySelector<HTMLElement>('[data-map-title]');
  const seasonLegend = root.querySelector<HTMLElement>('[data-season-legend]');
  const socNote = root.querySelector<HTMLElement>('[data-soc-note]');
  if (!out || !form || !g || !svg || !desc || !adjust || !box || !tip || !stopsBox || !batt || !why || !mapTitle || !seasonLegend) return;

  let data: DemoData;
  try {
    const res = await fetch('/demo/demo.json');
    const json: unknown = await res.json();
    if (!isDemoData(json)) throw new Error('format');
    data = json;
  } catch {
    out.innerHTML = '<p class="muted">La simulation n’a pas pu être chargée.</p>';
    return;
  }
  const basemaps = new Map<string, unknown>();
  const getBasemap = async (name: string | undefined): Promise<unknown> => {
    if (!name) return undefined;
    if (!basemaps.has(name)) {
      try { basemaps.set(name, await (await fetch(`/demo/${name.replace(/\.json$/, '')}.json`)).json()); } catch { basemaps.set(name, undefined); }
    }
    return basemaps.get(name);
  };

  const read = (): Selection => {
    const fd = new FormData(form);
    return {
      scenario: String(fd.get('scenario') ?? ''),
      route: String(fd.get('route') ?? ''),
      vehicle: String(fd.get('vehicle') ?? ''),
      soc: Number(fd.get('soc') ?? 0),
      season: String(fd.get('season') ?? ''),
    };
  };
  const write = (s: Selection) => {
    for (const k of KEYS) {
      const el = form.elements.namedItem(k);
      if (el instanceof RadioNodeList) el.value = String(s[k]);
      else if (el instanceof HTMLSelectElement) el.value = String(s[k]);
    }
  };
  const showCategory = (scenario: string) => {
    const cat = categoryOf(data, scenario)?.id;
    form.querySelectorAll<HTMLLabelElement>('.seg-scn label[data-cat]').forEach((l) => { l.hidden = l.dataset['cat'] !== cat; });
    const el = form.elements.namedItem('category');
    if (el instanceof RadioNodeList && cat) el.value = cat;
  };
  const firstOf = (cat: string, s: Selection): Selection | undefined => {
    const ids = categories(data).find((c) => c.id === cat)?.scenarios ?? [];
    for (const id of ids) {
      const fixed = repair(data, { ...s, scenario: id }, 'scenario');
      if (fixed.scenario === id && isOk(findResult(data, fixed))) return fixed;
    }
    return undefined;
  };
  const updateAvailability = (s: Selection) => {
    for (const k of KEYS) {
      const ok = availableValues(data, s, k) as Set<string | number>;
      form.querySelectorAll<HTMLInputElement | HTMLOptionElement>(`[name="${k}"], select[name="${k}"] option`).forEach((el) => {
        if (el instanceof HTMLSelectElement) return;
        const v = k === 'soc' ? Number(el.value) : el.value;
        const off = !ok.has(v);
        el.disabled = off;
        if (el instanceof HTMLInputElement) el.closest('label')?.setAttribute('title', off ? 'Combinaison non calculée' : '');
      });
    }
    // Why some starting levels are crossed out, from the engine's own reasons.
    const off = data.socLevels.filter((v) => !isOk(findResult(data, { ...s, soc: v })));
    if (socNote) {
      socNote.hidden = !off.length;
      const groups = new Map<string, number[]>();
      for (const v of off) {
        const why = plainReason(findResult(data, { ...s, soc: v })?.reason);
        groups.set(why, [...(groups.get(why) ?? []), v]);
      }
      socNote.textContent = off.length
        ? `Niveaux barrés : pas de résultat du moteur pour ce trajet. ${[...groups].map(([why, vs]) => `${vs.map((v) => `${v} %`).join(', ')} : ${why}.`).join(' ')}`
        : '';
    }
  };

  // ---- stop highlight: list rows <-> map markers <-> battery chart ----
  let shownStops: DemoStop[] = [];
  let pinned: number | null = null;
  const hideTip = () => { tip.hidden = true; };
  const highlight = (i: number | null, from: 'list' | 'map' | null = null) => {
    root.querySelectorAll<Element>('[data-stop]').forEach((el) => {
      const on = i !== null && el.getAttribute('data-stop') === String(i);
      el.classList.toggle('is-hl', on);
      if (el.classList.contains('m-stop')) el.classList.toggle('is-dim', i !== null && !on);
    });
    if (i === null) { hideTip(); return; }
    const x = shownStops[i];
    const marker = g.querySelector<SVGGElement>(`.m-stop[data-stop="${i}"]`);
    if (!x || !marker) { hideTip(); return; }
    tip.innerHTML = `<b>${i + 1}. ${esc(x.name)}</b>${x.town ? `<span>${esc(x.town)}</span>` : ''}`
      + `<span class="t-v">${x.routeKm != null ? `km\u00A0${Math.round(x.routeKm)} · ` : ''}${esc(fmtPct(x.arrivePct))} → ${esc(fmtPct(x.departPct))} · ${esc(fmtDuration(x.chargeS))}</span>`
      + `<span>${esc(price(x))}</span><span>Disponibilité non vérifiée</span>`;
    tip.hidden = false;
    const b = box.getBoundingClientRect();
    const m = marker.getBoundingClientRect();
    const cx = m.left + m.width / 2 - b.left;
    const cy = m.top + m.height / 2 - b.top;
    const tw = tip.offsetWidth;
    const th = tip.offsetHeight;
    const left = Math.max(6, Math.min(b.width - tw - 6, cx + 18 + tw > b.width ? cx - tw - 18 : cx + 18));
    const top = Math.max(6, Math.min(b.height - th - 6, cy - th / 2));
    tip.style.left = `${left}px`;
    tip.style.top = `${top}px`;
    if (from === 'map') stopsBox.querySelector<HTMLElement>(`.stop[data-stop="${i}"]`)?.scrollIntoView({ block: 'nearest' });
  };
  stopsBox.addEventListener('pointerover', (e) => {
    const b = (e.target as Element).closest<HTMLElement>('.stop[data-stop]');
    if (b && pinned === null) highlight(Number(b.dataset['stop']), 'list');
  });
  stopsBox.addEventListener('pointerleave', () => { if (pinned === null) highlight(null); });
  stopsBox.addEventListener('focusin', (e) => {
    const b = (e.target as Element).closest<HTMLElement>('.stop[data-stop]');
    if (b) { pinned = null; highlight(Number(b.dataset['stop']), 'list'); }
  });
  stopsBox.addEventListener('focusout', (e) => {
    if (!stopsBox.contains(e.relatedTarget as Node | null)) { pinned = null; highlight(null); }
  });
  stopsBox.addEventListener('click', (e) => {
    const b = (e.target as Element).closest<HTMLElement>('.stop[data-stop]');
    if (!b) return;
    const i = Number(b.dataset['stop']);
    pinned = pinned === i ? null : i;
    highlight(pinned ?? i, 'list');
    // On narrow screens the map sits above the list: bring the highlighted marker into view.
    const r = box.getBoundingClientRect();
    if (r.bottom < 60 || r.top > window.innerHeight) {
      const smooth = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      box.scrollIntoView({ block: 'center', behavior: smooth ? 'smooth' : 'auto' });
    }
  });
  stopsBox.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') { pinned = null; highlight(null); }
  });
  g.addEventListener('pointerover', (e) => {
    const m = (e.target as Element).closest<SVGGElement>('.m-stop[data-stop]');
    if (m && pinned === null) highlight(Number(m.dataset['stop']), 'map');
  });
  g.addEventListener('pointerout', (e) => {
    const m = (e.target as Element).closest('.m-stop');
    if (m && !m.contains(e.relatedTarget as Node | null) && pinned === null) highlight(null);
  });
  g.addEventListener('click', (e) => {
    const m = (e.target as Element).closest<SVGGElement>('.m-stop[data-stop]');
    const i = m ? Number(m.dataset['stop']) : null;
    pinned = i === null || pinned === i ? null : i;
    highlight(pinned, 'map');
  });

  // ---- result blocks ----
  const flagsOf = (r: DemoResult, s: Selection) => {
    const veh = data.vehicles.find((v) => v.id === s.vehicle);
    const below = r.energyStatus?.kind === 'belowReserve' ? r.energyStatus : undefined;
    const label = paramsFlag(veh);
    const spread = r.prediction?.uncertaintyPct != null ? ` (${esc(fmtPct(r.prediction.uncertaintyPct))})` : '';
    return [
      usesClassDefaults(veh)
        ? `<p class="flag">${esc(veh?.name ?? '')} : paramètres physiques génériques (valeurs par défaut de classe), pas ceux du modèle. Résultat moins précis, incertitude élargie${spread}.</p>`
        : label
          ? `<p class="flag">${esc(veh?.name ?? '')} : ${esc(label)}. Incertitude un peu plus large qu’avec des paramètres entièrement publiés${spread}.</p>`
          : '',
      below ? `<p class="flag">Marge réduite : arrivée prévue à ${esc(fmtPct(below.arrivalPct))}${below.atCharger ? ' à une borne' : ''}, sous la réserve de ${esc(fmtPct(below.reservePct))} visée par le moteur.</p>` : '',
    ].join('');
  };
  const costNotes = `<div class="notes">
      <p><b>Payé aux bornes</b> : somme des recharges en route, au tarif publié pour la borne (QualiCharge) quand il existe, sinon au prix indicatif VoltNav.</p>
      <p><b>Coût énergétique total</b> : toute l’énergie consommée sur le trajet, la batterie de départ comptée au tarif domicile indicatif (EDF Tarif Bleu base), puis l’énergie rechargée à son prix.</p>
      <p>Péages non chiffrés. Consommation moyenne = énergie consommée ÷ distance de l’itinéraire par les bornes.</p>
    </div>`;

  const single = (r: DemoResult, s: Selection, season: DemoSeason | undefined) => {
    const stops = r.stops ?? [];
    const veh = data.vehicles.find((v) => v.id === s.vehicle);
    const cost = r.costEur;
    return `${flagsOf(r, s)}
      <dl class="kpis kpis-main">
        <div class="kpi arrival"><dt>Batterie à l’arrivée</dt><dd>${esc(fmtPct(r.arrivalPct))}<small>${r.arrivalPrudentPct != null ? `hypothèse prudente : ${esc(fmtPrudentPct(r.arrivalPrudentPct))}` : ''}</small></dd></div>
        <div class="kpi"><dt>Temps total</dt><dd>${esc(fmtDuration(totalSeconds(r)))}<small>dont ${esc(fmtDuration(r.driveS))} de conduite</small></dd></div>
        <div class="kpi"><dt>Recharges</dt><dd>${stops.length}<small>${stops.length ? `${esc(fmtDuration(r.chargeS))} à la borne` : 'aucune nécessaire'}</small></dd></div>
        <div class="kpi"><dt>Payé aux bornes</dt><dd>${cost?.charging != null ? esc(fmtEur(cost.charging)) : '<span class="unknown">inconnu</span>'}<small>${stops.length ? plural(stops.length, 'recharge', 'recharges') : 'aucune recharge en route'}</small></dd></div>
      </dl>
      <details class="tech"><summary>Détails techniques : distance, énergie, consommation, coût total</summary>
      <dl class="kpis kpis-tech">
        <div class="kpi"><dt>Distance</dt><dd>${esc(fmtKm(r.distanceKm != null ? r.distanceKm * 1000 : null))}<small>${esc(ROUTE_LABELS[s.route] ?? '')}, par les bornes</small></dd></div>
        <div class="kpi"><dt>Énergie consommée</dt><dd>${esc(fmtKwh(r.energyKwh))}<small>${season ? `${esc(season.label)}, ${season.outsideC ?? ''} °C` : ''}${veh ? ` · ${esc(veh.name)}` : ''}</small></dd></div>
        <div class="kpi"><dt>Consommation moyenne</dt><dd>${kwhPer100(r) != null ? `${esc(fmtKwhPer100(kwhPer100(r)).replace(/\u202FkWh\/100\u202Fkm$/, ''))}<small>kWh/100 km</small>` : '<span class="unknown">inconnu</span>'}</dd></div>
        <div class="kpi"><dt>Coût énergétique total</dt><dd>${cost?.energyUsed != null ? esc(fmtEur(cost.energyUsed)) : '<span class="unknown">inconnu</span>'}<small>toute l’énergie du trajet</small></dd></div>
      </dl>${costNotes}</details>`;
  };

  const comparison = (s: Selection) => {
    const sides = compareSeasons(data, s);
    if (!sides) return '';
    const [A, B] = sides;
    const a = A.ok ? A.result : undefined;
    const b = B.ok ? B.result : undefined;
    const d = seasonDeltas(a, b);
    const both = !!a && !!b;
    const cell = (side: typeof A, v: string) => `<td role="cell" class="col-${seasonClass(side.season)}${side.season.id === s.season ? ' is-detail' : ''}${side.ok ? '' : ' na'}">${side.ok ? v : 'non calculé'}</td>`;
    const delta = (v: string) => `<td role="cell" class="delta${v === 'identique' ? ' same' : ''}${both ? '' : ' na'}">${both ? esc(v) : '—'}</td>`;
    const row = (label: string, sub: string, fa: (r: DemoResult) => string, dv: string, sep = false) =>
      `<tr role="row"${sep ? ' class="sep"' : ''}><th role="rowheader" scope="row">${label}${sub ? `<small>${sub}</small>` : ''}</th>${cell(A, a ? esc(fa(a)) : '')}${cell(B, b ? esc(fa(b)) : '')}${delta(dv)}</tr>`;
    const head = (x: typeof A) => `<th role="columnheader" scope="col" class="col-${seasonClass(x.season)}${x.season.id === s.season ? ' is-detail' : ''}">${esc(x.season.label)}${x.season.outsideC != null ? `<small>${x.season.outsideC} °C</small>` : ''}</th>`;
    const missing = [A, B].filter((x) => !x.ok).map((x) => `<p class="flag">${esc(x.season.label)} : combinaison non calculée${x.result?.reason ? ` : ${esc(plainReason(x.result.reason))}` : ''}. Pas d’écart affiché.</p>`).join('');
    const ref = a ?? b;
    const card = (label: string, f: (r: DemoResult) => string, dv: string, sub?: (r: DemoResult) => string, arrival = false) => `
      <div class="pk${arrival ? ' arrival' : ''}"><dt>${label}</dt><dd>
        ${[A, B].map((x) => `<span class="pk-row ${seasonClass(x.season)}"><span class="pk-s">${esc(x.season.label)}</span><span class="pk-v">${x.ok && x.result ? esc(f(x.result)) : '<span class="unknown">non calculé</span>'}</span>${sub && x.ok && x.result ? `<small>${esc(sub(x.result))}</small>` : ''}</span>`).join('')}
        <span class="pk-d${dv === 'identique' ? ' same' : ''}">${both ? `Écart : ${esc(dv)}` : 'Écart non calculé'}</span></dd></div>`;
    const prio = `<dl class="pks">
        ${card('Batterie à l’arrivée', (r) => fmtPct(r.arrivalPct), fmtDelta(d.arrivalPct, 'pct'), (r) => (r.arrivalPrudentPct != null ? `prudent : ${fmtPrudentPct(r.arrivalPrudentPct)}` : ''), true)}
        ${card('Temps total', (r) => fmtDuration(totalSeconds(r)), fmtDelta(d.totalS, 'min'), (r) => `dont ${fmtDuration(r.chargeS ?? 0)} à la borne`)}
        ${card('Recharges', (r) => String(r.stops?.length ?? 0), fmtDelta(d.stops, 'count'))}
        ${card('Payé aux bornes', (r) => fmtEur(r.costEur?.charging), fmtDelta(d.charging, 'eur'))}
      </dl>`;
    return `${ref ? flagsOf(ref, s) : ''}${missing}${prio}
      <details class="tech"><summary>Détails techniques : énergie, consommation, coûts, distance</summary>
      <div class="cmp-wrap"><table class="cmp" role="table">
        <caption class="visually-hidden">Même trajet, même voiture, même batterie au départ : ${esc(A.season.label)} et ${esc(B.season.label)}, et l’écart ${esc(B.season.label.toLowerCase())} moins ${esc(A.season.label.toLowerCase())}.</caption>
        <thead><tr role="row"><td role="cell" class="corner"></td>${head(A)}${head(B)}<th role="columnheader" scope="col" class="col-delta">Écart<small>${esc(B.season.label.toLowerCase())} − ${esc(A.season.label.toLowerCase())}</small></th></tr></thead>
        <tbody>
          ${row('Temps total', 'conduite et recharges', (r) => fmtDuration(totalSeconds(r)), fmtDelta(d.totalS, 'min'))}
          ${row('Recharges', 'nombre d’arrêts', (r) => String(r.stops?.length ?? 0), fmtDelta(d.stops, 'count'))}
          ${row('Temps à la borne', '', (r) => fmtDuration(r.chargeS ?? 0), fmtDelta(d.chargeS, 'min'))}
          ${row('Énergie consommée', 'kWh', (r) => fmtKwh(r.energyKwh, 1).replace(/\u202FkWh$/, ''), noUnit(fmtDelta(d.energyKwh, 'kwh')), true)}
          ${row('Consommation moyenne', 'kWh/100 km', (r) => fmtKwhPer100(kwhPer100(r)).replace(/\u202FkWh\/100\u202Fkm$/, ''), noUnit(fmtDelta(d.per100, 'per100')))}
          ${row('Batterie à l’arrivée', '', (r) => fmtPct(r.arrivalPct), fmtDelta(d.arrivalPct, 'pct'))}
          ${row('Payé aux bornes', '', (r) => fmtEur(r.costEur?.charging), fmtDelta(d.charging, 'eur'), true)}
          ${row('Coût énergétique total', 'toute l’énergie du trajet', (r) => fmtEur(r.costEur?.energyUsed), fmtDelta(d.energyUsed, 'eur'))}
          ${row('Distance', 'par les bornes', (r) => fmtKm(r.distanceKm != null ? r.distanceKm * 1000 : null), fmtDelta(d.distanceKm, 'km'), true)}
        </tbody>
      </table></div>${costNotes}</details>`;
  };

  /** Why the trip changes between the two seasons: only what the two engine results show. */
  const explanation = (s: Selection) => {
    const sides = compareSeasons(data, s);
    if (!sides || !sides[0].ok || !sides[1].ok) return '';
    const [A, B] = sides;
    const a = A.result!, b = B.result!;
    const al = A.season.label.toLowerCase(), bl = B.season.label.toLowerCase();
    const d = seasonDeltas(a, b);
    const items: string[] = [];
    if (d.energyKwh != null && a.energyKwh) {
      const pct = Math.round((d.energyKwh / a.energyKwh) * 100);
      const contrib = contributionDeltas(a, b).slice(0, 3)
        .map((c) => `${esc(CONTRIBUTION_LABELS[c.key] ?? c.key)} <span class="num">${esc(fmtDelta(c.kwh, 'kwh'))}</span>`);
      const temps = A.season.outsideC != null && B.season.outsideC != null ? ` (${B.season.outsideC} °C contre ${A.season.outsideC} °C)` : '';
      const head = Math.round(d.energyKwh * 10) === 0
        ? `Énergie : pratiquement la même en ${bl} qu’en ${al}${temps}.`
        : `Énergie : <span class="num">${esc(fmtDelta(d.energyKwh, 'kwh'))}</span> en ${bl}${pct ? ` (${pct > 0 ? '+' : '\u2212'}${Math.abs(pct)} %)` : ''}${temps}.`;
      items.push(contrib.length ? `${head} Plus gros écarts par poste, selon le moteur : ${contrib.join(' ; ')}.` : head);
    }
    const na = a.stops?.length ?? 0, nb = b.stops?.length ?? 0;
    let stopsTxt = stopCountText(na, nb, A.season.label, B.season.label);
    if (d.chargeS != null && (na || nb)) {
      const m = Math.round(d.chargeS / 60);
      stopsTxt += m === 0 ? ' Même temps passé à la borne.' : ` Temps à la borne : <span class="num">${esc(fmtDelta(d.chargeS, 'min'))}</span>.`;
    }
    items.push(stopsTxt);
    if (na && nb) {
      const ch = stationChanges(a, b);
      if (ch.maxDepartA != null && ch.maxDepartB != null && ch.maxDepartA !== ch.maxDepartB) {
        items.push(`Les recharges montent jusqu’à <span class="num">${esc(fmtPct(ch.maxDepartB))}</span> en ${bl}, contre <span class="num">${esc(fmtPct(ch.maxDepartA))}</span> en ${al}.`);
      }
      items.push(ch.changed === 0
        ? 'Les mêmes bornes sont choisies dans les deux saisons.'
        : `${plural(ch.changed, 'borne', 'bornes')} sur ${ch.total} ${ch.changed > 1 ? 'sont différentes' : 'est différente'} en ${bl} : le planificateur ne s’arrête pas aux mêmes endroits.`);
    }
    if (d.distanceKm != null && Math.round(d.distanceKm * 10) !== 0) {
      items.push(`En passant par ces bornes, l’itinéraire recalculé fait <span class="num">${esc(fmtDelta(d.distanceKm, 'km'))}</span> en ${bl}.`);
    }
    return `<h3>Pourquoi le trajet change en ${esc(bl)}</h3><ul>${items.map((x) => `<li>${x}</li>`).join('')}</ul>
      <p>Températures fixes, vent nul, sans pluie : hypothèses de simulation, pas des prévisions. Les écarts par poste sont ceux de la décomposition de l’énergie calculée par le moteur pour chaque itinéraire.</p>`;
  };

  const stopList = (r: DemoResult) => {
    const stops = r.stops ?? [];
    if (!stops.length) return '<p class="none">Pas de recharge : le trajet tient avec la marge de sécurité.</p>';
    return `<ol aria-label="Arrêts de recharge">${stops.map((x, i) => `<li><button type="button" class="stop" data-stop="${i}" aria-controls="demo-map">${HEX_ICON}
        <span class="who"><b>${i + 1}. ${esc(x.name)}</b>${x.town || stopMeta(x) ? `<span>${x.town ? `<span class="town">${esc(x.town)}</span>${stopMeta(x) ? ' · ' : ''}` : ''}${esc(stopMeta(x))}</span>` : ''}${x.operator ? `<span>${esc(x.operator)}</span>` : ''}</span>
        <span class="v"><b>${esc(fmtPct(x.arrivePct))} → ${esc(fmtPct(x.departPct))}</b><span>${esc(fmtDuration(x.chargeS))}</span><span>${esc(price(x))}</span></span></button></li>`).join('')}</ol>
      <p class="avail">Disponibilité des bornes non vérifiée : elle se consulte dans l’app au moment du trajet. Le nom est celui déclaré par l’opérateur dans la base nationale ; la commune est déduite de la position de la borne.</p>`;
  };

  const battery = (s: Selection, compare: boolean) => {
    const series: BatterySeries[] = [];
    const sides = compare ? compareSeasons(data, s) : undefined;
    const list = sides ? sides.map((x) => ({ season: x.season, r: x.ok ? x.result : undefined }))
      : [{ season: data.seasons.find((x) => x.id === s.season)!, r: findResult(data, s) }];
    for (const { season, r } of list) {
      if (!season) continue;
      const pts = batteryPoints(r, s.soc);
      if (pts.length) series.push({ id: seasonClass(season), label: season.label, points: pts, stops: r?.stops ?? [], main: season.id === s.season });
    }
    if (!series.length) return '';
    // Draw at about the displayed size so the axis labels stay readable on phones.
    const chartW = Math.round(Math.max(320, Math.min(900, root.querySelector<HTMLElement>('.map-col')?.clientWidth ?? 640)));
    const legend = series.length > 1
      ? `<ul class="legend">${series.map((x) => `<li class="l-${x.id}${x.main ? '' : ' dashed'}"><i></i>${esc(x.label)}${x.main ? ' (carte et arrêts)' : ''}</li>`).join('')}</ul>` : '';
    const summary = series.map((x) => `${x.label} : départ ${fmtPct(x.points[0]![1])}, ${x.stops?.length ? `${x.stops.map((st) => `${fmtPct(st.arrivePct)} puis ${fmtPct(st.departPct)} au km ${Math.round(st.routeKm ?? 0)}`).join(', ')}, ` : ''}arrivée ${fmtPct(x.points[x.points.length - 1]![1])}`).join('. ');
    return `<p class="panel-title" id="demo-batt-title">Batterie le long du trajet</p>${legend}
      <div role="img" aria-labelledby="demo-batt-title" aria-describedby="demo-batt-desc">${batterySvg({ series, width: chartW, height: chartW < 500 ? 220 : 230, reservePct: data.engine?.plannerDefaults?.arrivalMinSocPercent ?? null })}</div>
      <p id="demo-batt-desc" class="visually-hidden">${esc(summary)}.</p>
      <figcaption>Points calculés par le moteur : batterie au départ, à l’arrivée à chaque borne, à la sortie de chaque borne et à l’arrivée. Entre deux points, la ligne les relie en droite : ce n’est pas un relevé continu de la batterie.</figcaption>`;
  };

  let token = 0;
  const render = async (changed?: Key) => {
    const my = ++token;
    let s = read();
    let note = '';
    if (changed && !isOk(findResult(data, s))) {
      const fixed = repair(data, s, changed);
      const moved = KEYS.filter((k) => k !== changed && fixed[k] !== s[k]);
      if (moved.length && isOk(findResult(data, fixed))) {
        note = `Cette combinaison n’a pas été calculée : ${moved.map((k) => LABEL[k].toLowerCase()).join(', ')} ajusté${moved.length > 1 ? 's' : ''} pour afficher un résultat.`;
        s = fixed;
        write(s);
      }
    }
    const root0 = document.documentElement;
    if (root0.dataset['voltSeason'] && root0.dataset['voltSeason'] !== s.season) {
      root0.dataset['voltSeason'] = s.season;
      document.dispatchEvent(new CustomEvent('volt:season', { detail: { season: s.season, from: 'demo' } }));
    }
    adjust.hidden = !note;
    adjust.textContent = note;
    showCategory(s.scenario);
    updateAvailability(s);
    const fd = new FormData(form);
    svg.dataset['theme'] = String(fd.get('theme') ?? 'night');
    const compare = fd.get('compare') === '1' && compareSeasons(data, s) !== undefined;
    seasonLegend.textContent = compare ? 'Saison (carte)' : 'Saison';
    pinned = null;
    hideTip();

    const sc = data.scenarios.find((x) => x.id === s.scenario);
    const route = sc?.routes[s.route];
    const r = findResult(data, s);
    const from = sc ? data.places[sc.from] : undefined;
    const to = sc ? data.places[sc.to] : undefined;
    const veh = data.vehicles.find((v) => v.id === s.vehicle);
    const season = data.seasons.find((x) => x.id === s.season);

    if (!sc || !route?.available || !isOk(r)) {
      g.innerHTML = '';
      shownStops = [];
      desc.textContent = 'Aucun itinéraire calculé pour cette combinaison.';
      stopsBox.innerHTML = '';
      batt.hidden = true;
      why.innerHTML = '';
      mapTitle.textContent = '';
      out.innerHTML = `<div class="missing"><b>Combinaison non calculée</b><span>${esc(plainReason(route && !route.available && route.reason ? route.reason : r?.reason))}.</span></div>`;
      return;
    }
    const head = `<div class="res-head"><p class="res-title">${esc(from?.name ?? '')} → ${esc(to?.name ?? '')}</p>
      <p class="res-sub">${esc(veh?.name ?? '')} · départ ${esc(fmtPct(s.soc))} · ${esc((ROUTE_LABELS[s.route] ?? '').toLowerCase())} · <span class="sim-tag">simulation</span></p></div>`;
    const review = compare ? [reviewNote({ ...s, season: 'summer' }), reviewNote({ ...s, season: 'winter' })].find(Boolean) : reviewNote(s);
    out.innerHTML = head + (review ? `<p class="flag review">${esc(review)}</p>` : '') + (compare ? comparison(s) : single(r, s, season));
    why.innerHTML = compare ? explanation(s) : '';
    const stops = r.stops ?? [];
    shownStops = stops;
    stopsBox.innerHTML = `<p class="panel-title">Arrêts de recharge · ${esc(season?.label ?? '')}</p>${stopList(r)}`;
    const bhtml = battery(s, compare);
    batt.hidden = !bhtml;
    batt.innerHTML = bhtml;
    mapTitle.textContent = `Itinéraire · ${season?.label ?? ''}${season?.outsideC != null ? ` (${season.outsideC} °C)` : ''}`;

    const bm = await getBasemap(sc.basemap);
    if (my !== token) return;
    g.innerHTML = mapSvg({
      basemap: bm, route: route.geometry, stops: stops.map((x, i) => ({ ...x, label: stops.length <= 6 ? String(i + 1) : '' })),
      from, to, width: 640, height: 520, pad: 0.1, animate: true, labels: true, interactive: true,
    });
    box.classList.remove('is-in');
    void box.getBoundingClientRect();
    box.classList.add('is-in');
    const distM = r.distanceKm != null ? r.distanceKm * 1000 : route.distanceM;
    desc.textContent = `${from?.name ?? ''} vers ${to?.name ?? ''}, ${fmtKm(distM)}, ${plural(stops.length, 'arrêt de recharge', 'arrêts de recharge')}${stops.length ? ` : ${stops.map((x, i) => `${i + 1}. ${x.name}${x.town ? ` (${x.town})` : ''}`).join(', ')}` : ''}.`;
  };

  form.addEventListener('change', (e) => {
    const t = e.target;
    const name = t instanceof HTMLInputElement || t instanceof HTMLSelectElement ? t.name : '';
    if (name === 'season') {
      document.documentElement.dataset['voltSeason'] = String(read().season);
      document.dispatchEvent(new CustomEvent('volt:season', { detail: { season: read().season, from: 'demo' } }));
    }
    if (name === 'category' && t instanceof HTMLInputElement) {
      const next = firstOf(t.value, read());
      if (next) write(next);
      void render('scenario');
      return;
    }
    void render(KEYS.includes(name as Key) ? (name as Key) : undefined);
  });
  window.addEventListener('resize', () => { if (pinned !== null) highlight(pinned); else hideTip(); });
  // Trip chosen on the home page's answer card (/fonctionnalites?trajet=…#simulateur): kept if the engine has it.
  const params = new URLSearchParams(location.search);
  if (params.has('trajet')) {
    const cur = read();
    const want: Selection = {
      scenario: params.get('trajet') ?? cur.scenario,
      vehicle: params.get('vehicule') ?? cur.vehicle,
      soc: Number(params.get('batterie') ?? cur.soc),
      route: params.get('itineraire') ?? cur.route,
      season: params.get('saison') ?? cur.season,
    };
    if (isOk(findResult(data, want))) {
      write(want);
      showCategory(want.scenario);
      document.documentElement.dataset['voltSeason'] = want.season;
    }
  }
  // Season chosen in the first screen's answer card, before or after this demonstrator loaded.
  const applySeason = (id: string | undefined) => {
    const el = form.elements.namedItem('season');
    if (!id || !(el instanceof RadioNodeList) || el.value === id || !data.seasons.some((x) => x.id === id)) return false;
    el.value = id;
    return true;
  };
  applySeason(document.documentElement.dataset['voltSeason']);
  document.addEventListener('volt:season', (e) => {
    const d = (e as CustomEvent<{ season: string; from: string }>).detail;
    if (d.from !== 'demo' && applySeason(d.season)) void render('season');
  });
  root.dataset['ready'] = 'true';
  await render();
}
