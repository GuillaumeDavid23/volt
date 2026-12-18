// Browser side of the demonstrator: reads the controls, picks the precomputed result, draws it.
import {
  availableValues, findResult, fmtDuration, fmtEur, fmtKm, fmtKwh, fmtPct, isDemoData, isOk, plural, repair, ROUTE_LABELS,
} from '../lib/demo-core';
import type { DemoData, Selection } from '../lib/demo-types';
import { BOLT_PATH, HEX_PATH, mapSvg } from '../lib/map-svg';

const esc = (s: string) => s.replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!);
const HEX_ICON = `<svg width="22" height="22" viewBox="-12 -12 24 24" aria-hidden="true"><path d="${HEX_PATH}" fill="currentColor"/><path d="${BOLT_PATH}" fill="var(--glyph-ink)"/></svg>`;

type Key = keyof Selection;
const KEYS: Key[] = ['scenario', 'route', 'vehicle', 'soc', 'season'];
const LABEL: Record<Key, string> = { scenario: 'Trajet', route: 'Autoroutes', vehicle: 'Véhicule', soc: 'Batterie au départ', season: 'Saison' };

export async function mount(root: HTMLElement): Promise<void> {
  const out = root.querySelector<HTMLElement>('[data-out]');
  const form = root.querySelector<HTMLFormElement>('form');
  const g = root.querySelector<SVGGElement>('[data-map]');
  const svg = root.querySelector<SVGSVGElement>('svg.map');
  const desc = root.querySelector<SVGDescElement>('#demo-map-desc');
  const adjust = root.querySelector<HTMLElement>('[data-adjust]');
  const box = root.querySelector<HTMLElement>('.map-box');
  if (!out || !form || !g || !svg || !desc || !adjust || !box) return;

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
    adjust.hidden = !note;
    adjust.textContent = note;
    updateAvailability(s);
    const theme = String(new FormData(form).get('theme') ?? 'night');
    svg.dataset['theme'] = theme;

    const sc = data.scenarios.find((x) => x.id === s.scenario);
    const route = sc?.routes[s.route];
    const r = findResult(data, s);
    const from = sc ? data.places[sc.from] : undefined;
    const to = sc ? data.places[sc.to] : undefined;
    const veh = data.vehicles.find((v) => v.id === s.vehicle);

    if (!sc || !route?.available || !isOk(r)) {
      g.innerHTML = '';
      desc.textContent = 'Aucun itinéraire calculé pour cette combinaison.';
      out.innerHTML = `<div class="missing"><b>Combinaison non calculée</b><span>${esc(route && !route.available && route.reason ? route.reason : r?.reason ?? 'Le moteur n’a pas de résultat validé pour ces paramètres.')}</span></div>`;
      return;
    }
    const bm = await getBasemap(sc.basemap);
    if (my !== token) return;
    const stops = r.stops ?? [];
    g.innerHTML = mapSvg({
      basemap: bm, route: route.geometry, stops: stops.map((x, i) => ({ ...x, label: stops.length <= 6 ? String(i + 1) : '' })),
      from, to, width: 640, height: 520, pad: 0.1, animate: true, labels: true,
    });
    box.classList.remove('is-in');
    void box.getBoundingClientRect();
    box.classList.add('is-in');
    desc.textContent = `${from?.name ?? ''} vers ${to?.name ?? ''}, ${fmtKm(route.distanceM)}, ${plural(stops.length, 'arrêt de recharge', 'arrêts de recharge')}.`;

    const cost = r.costEur;
    const costMain = cost?.total ?? null;
    const costTxt = costMain != null
      ? fmtEur(costMain)
      : cost?.charging != null ? `<span class="num">${fmtEur(cost.charging)}</span>` : '<span class="unknown">inconnu</span>';
    const costSub = costMain != null ? '' : cost?.charging != null ? 'recharges seulement' : '';
    const costNote = [costSub, cost?.note ?? ''].filter(Boolean).join(' · ');
    const total = (r.driveS ?? 0) + (r.chargeS ?? 0);

    out.innerHTML = `
      <dl class="kpis">
        <div class="kpi"><dt>Distance</dt><dd>${esc(fmtKm(route.distanceM))}<small>${esc(ROUTE_LABELS[s.route] ?? '')}</small></dd></div>
        <div class="kpi"><dt>Temps total</dt><dd>${esc(fmtDuration(total))}<small>dont ${esc(fmtDuration(r.driveS))} de conduite</small></dd></div>
        <div class="kpi"><dt>Recharges</dt><dd>${stops.length}<small>${stops.length ? `${esc(fmtDuration(r.chargeS))} à la borne` : 'aucune nécessaire'}</small></dd></div>
        <div class="kpi arrival"><dt>Batterie à l’arrivée</dt><dd>${esc(fmtPct(r.arrivalPct))}<small>${r.arrivalPrudentPct != null ? `prudent : ${esc(fmtPct(r.arrivalPrudentPct))}` : ''}${veh ? `${r.arrivalPrudentPct != null ? ' · ' : ''}${esc(veh.name)}` : ''}</small></dd></div>
        <div class="kpi"><dt>Coût estimé</dt><dd>${costTxt}<small>${esc(costNote)}</small></dd></div>
        <div class="kpi"><dt>Énergie</dt><dd>${esc(fmtKwh(r.energyKwh))}<small>consommée sur le trajet</small></dd></div>
      </dl>
      ${stops.length ? `<div class="stops"><h3>Arrêts de recharge</h3>${stops.map((x, i) => `
        <div class="stop">${HEX_ICON}<div><b>${i + 1}. ${esc(x.name)}</b><span>${x.routeKm != null ? `km ${Math.round(x.routeKm)}` : ''}${x.powerKw != null ? ` · ${Math.round(x.powerKw)} kW` : ''}${x.operator ? ` · ${esc(x.operator)}` : ''}</span></div>
        <div class="v"><b>${esc(fmtPct(x.arrivePct))} → ${esc(fmtPct(x.departPct))}</b><span>${esc(fmtDuration(x.chargeS))}${x.costEur != null ? ` · ${esc(fmtEur(x.costEur))}` : ' · prix inconnu'}</span></div></div>`).join('')}
        <p class="small muted">Disponibilité non vérifiée : elle se consulte dans l’app au moment du trajet.</p></div>`
        : '<p class="none">Pas de recharge : le trajet tient avec la marge de sécurité.</p>'}`;
  };

  form.addEventListener('change', (e) => {
    const t = e.target;
    const name = t instanceof HTMLInputElement || t instanceof HTMLSelectElement ? t.name : '';
    void render(KEYS.includes(name as Key) ? (name as Key) : undefined);
  });
  root.dataset['ready'] = 'true';
  await render();
}
