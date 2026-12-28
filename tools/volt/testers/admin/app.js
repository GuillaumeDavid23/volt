import { qr } from './qr.js';

const main = document.getElementById('main'), dialog = document.getElementById('dialog');
let csrf = null;

// Everything shown comes from testers' phones: text only ever goes through textContent.
function h(tag, attrs, ...children) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v === null || v === undefined || v === false) continue;
    if (k.startsWith('on')) e.addEventListener(k.slice(2), v);
    else if (k === 'value') e.value = v;
    else e.setAttribute(k, v === true ? '' : v);
  }
  e.append(...children.flat(3).filter((c) => c !== null && c !== undefined && c !== false && c !== 0));
  return e;
}

const ERRORS = {
  wrong_login: 'Identifiants ou code incorrects.', too_many: 'Trop d\'essais. Réessayez dans un quart d\'heure.',
  telemetry_unreachable: 'La télémétrie ne répond pas : rien n\'a changé, réessayez plus tard.',
  not_shared: 'Cette personne ne partage plus rien : il n\'y a pas de fiche.',
  withdrawn_is_final: 'Une version retirée ne peut pas être rouverte : publiez un correctif avec un numéro plus élevé.',
  fixed_in_required: 'Indiquez le numéro de la version qui corrige le problème.', bad_request: 'Une valeur n\'est pas valable.',
  already_invited: 'Cette candidature a déjà une invitation utilisable : révoquez-la d\'abord dans Testeurs.',
  not_accepted: 'Acceptez d\'abord la candidature.', unknown_application: 'Cette candidature n\'existe plus.',
};

async function api(path, body, method) {
  const r = await fetch('api/' + path, {
    method: method || (body ? 'POST' : 'GET'), credentials: 'same-origin',
    headers: { ...(body || method ? { 'Content-Type': 'application/json' } : {}), ...(csrf ? { 'X-CSRF': csrf } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const out = await r.json().catch(() => ({}));
  if (r.status === 401 && path !== 'login') { csrf = null; login(); throw new Error('Session terminée.'); }
  if (!r.ok) throw new Error(ERRORS[out.error] || 'Le serveur a refusé (' + (out.error || r.status) + ').');
  return out;
}

const toast = (text) => {
  const t = document.getElementById('toast');
  t.textContent = text;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { t.textContent = ''; }, 4000);
};
const act = (what, done) => async (ev) => {
  const b = ev?.currentTarget;
  if (b) b.disabled = true;
  try { await what(); if (done) toast(done); await show(); } catch (e) { toast(e.message); } finally { if (b) b.disabled = false; }
};

const num = (v, digits = 0) => (v === null || v === undefined ? '–' : v.toLocaleString('fr-FR', { maximumFractionDigits: digits }));
const pct = (v) => (v === null || v === undefined ? '–' : num(v * 100, 1) + ' %');
const ms = (v) => (v === null || v === undefined ? '–' : v < 1000 ? num(v) + ' ms' : num(v / 1000, 1) + ' s');
const day = (v) => (v ? new Date(v).toLocaleDateString('fr-FR', { day: 'numeric', month: 'short', year: 'numeric' }) : '–');
const moment = (v) => new Date(v).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
const size = (v) => num(v / 1e6) + ' Mo';
const tag = (text, kind) => h('span', { class: 'tag ' + (kind || '') }, text);
const empty = (text) => h('p', { class: 'card muted' }, text);
const head = (title, about, ...actions) => h('div', { class: 'top' }, h('div', null, h('h1', null, title), h('p', { class: 'muted' }, about)), h('div', { class: 'row' }, actions));

function table(columns, rows) {
  const cls = (c) => (c.num ? 'num' : null);
  return h('div', { class: 'card scroll' }, h('table', { class: 'cards' },
    h('thead', null, h('tr', null, columns.map((c) => h('th', { class: cls(c), scope: 'col' }, c.name)))),
    h('tbody', null, rows.map((r) => h('tr', null, columns.map((c) => h('td', { class: cls(c), 'data-l': c.name }, c.of(r))))))));
}

function field(name, label, input, value) {
  const el = Array.isArray(input) ? h('select', { name }, input.map(([v, t]) => h('option', { value: v, selected: v === value }, t)))
    : h(input.tag || 'input', { name, value, ...input, tag: null });
  return h('label', null, label, el);
}

/** Dialog with a form. [send] gets the values; what it returns, if anything, replaces the form. */
function ask(title, fields, button, send) {
  const error = h('p', { class: 'error', role: 'alert' });
  const form = h('form', {
    onsubmit: async (ev) => {
      ev.preventDefault();
      error.textContent = '';
      const b = form.querySelector('.main');
      b.disabled = true;
      try {
        const next = await send(Object.fromEntries(new FormData(form)));
        if (next) dialog.replaceChildren(next); else dialog.close();
        await show();
      } catch (e) { error.textContent = e.message; } finally { b.disabled = false; }
    },
  }, h('h2', null, title), fields, error,
  h('div', { class: 'row' }, h('button', { class: 'main' }, button), h('button', { type: 'button', onclick: () => dialog.close() }, 'Annuler')));
  dialog.replaceChildren(form);
  dialog.showModal();
}

const sure = (title, text, button, what, done) => ask(title, [h('p', null, text)], button, async () => { await what(); toast(done); });

const CHANNELS = [['play', 'Google Play (test interne)'], ['dev', 'Développement'], ['alpha', 'Alpha privée'], ['beta', 'Bêta']];
const channel = (c) => (CHANNELS.find(([v]) => v === c) || [c, c === 'stable' ? 'Stable' : c])[1];
const CATEGORY = { route: 'Mauvais itinéraire', exit: 'Mauvaise sortie', blocked_road: 'Route bloquée', destination: 'Adresse introuvable ou fausse', charging: 'Recharge', range: 'Batterie incorrecte', voice: 'Voix et guidage', display: 'Affichage', suggestion: 'Suggestion', other: 'Autre' };
const STATUS = { new: ['Nouveau', 'warn'], confirmed: ['Confirmé', 'warn'], in_progress: ['En cours', ''], fixed: ['Corrigé', 'good'], closed: ['Clos', ''] };
const SOURCE = { form: 'formulaire', marker: 'repère posé en route', trip: 'fin de trajet' };
const STATE = { active: ['Ouverte', 'good'], paused: ['En pause', 'warn'], withdrawn: ['Retirée', 'bad'] };
const METRIC = { crash_free: ['Sessions sans plantage', pct], route_p95_ms: ['Calcul d\'itinéraire (95 %)', ms], search_p95_ms: ['Recherche (95 %)', ms], energy_abs_error_pts: ['Écart batterie à l\'arrivée', (v) => num(v, 1) + ' pt'], recalc_per_trip: ['Recalculs par trajet', (v) => num(v, 1)] };
const VERDICT = { worse: ['▲ Moins bien', 'bad'], better: ['✓ Mieux', 'good'], same: ['Stable', ''], too_few: ['Trop peu de données', ''] };
const EVIDENCE = { measured: ['Mesurée', 'good'], confirmed: ['Confirmée', ''], estimated: ['Estimée', 'warn'], simulated: ['Simulée', 'warn'], unknown: ['Origine inconnue', 'warn'] };
const away = () => empty('La télémétrie ne répond pas. Les chiffres reviendront avec elle ; le reste fonctionne.');

const changes = (list) => list.map((c) => h('div', { class: 'row small' }, tag(...VERDICT[c.verdict]),
  h('span', null, METRIC[c.key][0] + ' : ' + METRIC[c.key][1](c.before) + ' → ' + METRIC[c.key][1](c.now)), h('span', { class: 'muted' }, 'sur ' + num(c.n))));

const tile = (value, label, note) => h('div', { class: 'card tile' }, h('span', { class: 'small muted' }, label), h('strong', null, value), note && h('span', { class: 'small muted' }, note));

const pages = {
  async overview() {
    const o = await api('overview'), last = o.latest, most = Math.max(1, ...o.versions.map((v) => v.devices));
    badge(o.reports_new);
    return [
      head('Vue d\'ensemble', 'Chiffres cumulés de tous ceux qui ont accepté de partager. Aucune position.'),
      h('div', { class: 'tiles' },
        tile(num(o.testers), 'Testeurs', num(o.invitations_open) + ' invitation(s) utilisable(s)'),
        tile(num(o.active_7d) + ' / ' + num(o.devices), 'Téléphones actifs', 'sur 7 jours'),
        o.up_to_date.of > 0 && tile(num(o.up_to_date.count) + ' / ' + num(o.up_to_date.of), 'À jour', 'dernière version de leur canal'),
        tile(num(o.reports_open), 'Signalements ouverts', num(o.reports_new) + ' nouveau(x)'),
        o.shared && tile(num(o.shared.km) + ' km', 'Partagés', num(o.shared.trips) + ' trajets'),
        last && tile(pct(last.crash_free), 'Sessions sans plantage', 'version ' + last.version_code + ', ' + num(last.sessions_tech) + ' sessions')),
      h('h2', null, 'Dernière version comparée à la précédente'),
      o.telemetry ? (o.changes.length ? h('div', { class: 'card stack' }, changes(o.changes)) : empty('Il faut deux versions utilisées pour comparer.')) : away(),
      h('h2', null, 'Versions installées'),
      o.versions.length ? h('div', { class: 'card bars' }, o.versions.map((v) => {
        const bar = h('i');
        bar.style.width = 100 * v.devices / most + '%';
        return [h('span', null, v.version_code ? String(v.version_code) : 'Inconnue'), h('div', { class: 'track' }, bar), h('span', { class: 'num' }, num(v.devices))];
      })) : empty('Aucun téléphone inscrit pour le moment.'),
    ];
  },

  async testers() {
    const { testers, invitations } = await api('testers'), now = Date.now();
    const state = (i) => (i.revoked_ms ? ['Révoquée', 'bad'] : i.expires_ms <= now ? ['Expirée', ''] : i.uses >= i.max_uses ? ['Utilisée', 'good'] : i.uses ? ['En partie utilisée', 'warn'] : ['En attente', 'warn']);
    return [
      head('Testeurs', 'Une invitation par personne ; un accès par téléphone, révocable seul.', h('button', { class: 'main', onclick: () => invite() }, 'Inviter')),
      testers.length ? h('div', { class: 'cols' }, testers.map(testerCard)) : empty('Personne n\'est encore inscrit.'),
      h('h2', null, 'Invitations'),
      invitations.length ? table([
        { name: 'Pour', of: (i) => i.label + (i.kind === 'group' ? ' (groupe)' : '') },
        { name: 'Code', of: (i) => i.hint + '…' },
        { name: 'Groupe, canal', of: (i) => i.grp + ', ' + channel(i.channel) },
        { name: 'Utilisations', num: true, of: (i) => i.uses + ' / ' + i.max_uses },
        { name: 'Expire', of: (i) => day(i.expires_ms) },
        { name: 'État', of: (i) => tag(...state(i)) },
        { name: '', of: (i) => (state(i)[1] === 'warn' ? h('button', { class: 'danger', onclick: act(() => api('invitations/' + i.id + '/revoke', {}), 'Invitation révoquée.') }, 'Révoquer') : []) },
      ], invitations) : empty('Aucune invitation.'),
    ];
  },

  async profiles() {
    const { rows, others, telemetry } = await api('profiles');
    const title = head('Fiches', 'Seulement les testeurs qui ont accepté une fiche à leur nom. Trajets au jour près, sans carte ni position, 30 jours au plus. Chaque ouverture est inscrite au journal.');
    if (!telemetry) return [title, away()];
    const phones = rows.flatMap((p) => p.phones.map((d) => ({ ...d, person: p })));
    const list = h('div', { class: 'stack' });
    const draw = () => {
      const kept = phones.filter((d) => FILTERS.every(([k, , of]) => !filter[k] || of(d).includes(filter[k])));
      const sum = (k) => kept.reduce((n, d) => n + (d[k] || 0), 0);
      const judged = sum('energy_trips'), tech = sum('sessions_tech');
      list.replaceChildren(
        h('div', { class: 'tiles' },
          tile(num(new Set(kept.map((d) => d.person.id)).size), 'Testeurs', num(kept.length) + ' téléphone(s)'),
          tile(num(sum('trips')), 'Trajets', num(sum('km')) + ' km'),
          tile(judged ? num(kept.reduce((n, d) => n + (d.energy_abs_error_pts || 0) * (d.energy_trips || 0), 0) / judged, 1) + ' pt' : '–', 'Écart batterie', 'sur ' + num(judged) + ' trajet(s) jugeables'),
          tile(tech ? pct(kept.reduce((n, d) => n + (d.crash_free || 0) * (d.sessions_tech || 0), 0) / tech) : '–', 'Sessions sans plantage', 'sur ' + num(tech))),
        kept.length ? table([
          { name: 'Testeur', of: (d) => h('button', { onclick: () => sheet(d.person.id) }, d.person.name) },
          { name: 'Téléphone', of: (d) => [PLATFORM[d.platform], d.phone_model].filter(Boolean).join(', ') || '–' },
          { name: 'Version', of: (d) => String(d.installed || d.version_code || '–') },
          { name: 'Véhicules', of: (d) => (d.vehicles || []).join(', ') || '–' },
          { name: 'Partage', of: (d) => d.levels.map((l) => LEVEL[l]).join(', ') },
          { name: 'Trajets', num: true, of: (d) => num(d.trips) },
          { name: 'Écart batterie', num: true, of: (d) => (d.energy_trips ? num(d.energy_abs_error_pts, 1) + ' pt' : '–') },
          { name: 'Sans plantage', num: true, of: (d) => pct(d.crash_free) },
          { name: 'Dernier jour', of: (d) => day(d.last_day) },
        ], kept) : empty(phones.length ? 'Aucun téléphone pour ces filtres.' : 'Personne ne partage encore avec une fiche.'));
    };
    const pick = FILTERS.map(([k, label, of, name]) => {
      const values = [...new Set(phones.flatMap(of))].sort();
      if (!values.includes(filter[k])) filter[k] = '';
      return h('label', null, label, h('select', { onchange: (ev) => { filter[k] = ev.target.value; draw(); } },
        [['', 'Tous'], ...values.map((v) => [v, name?.[v] || v])].map(([v, t]) => h('option', { value: v, selected: v === filter[k] }, t))));
    });
    draw();
    return [title, h('div', { class: 'filters' }, pick), list,
      others > 0 && h('p', { class: 'small muted' }, num(others) + ' testeur(s) sans fiche : rien n\'est partagé, ou l\'accord date d\'avant les fiches.')];
  },

  async reports() {
    const all = await api('reports');
    badge(all.filter((r) => r.status === 'new').length);
    return [
      head('Signalements', 'Le commentaire est celui du testeur ; il ne sort pas d\'ici.'),
      all.length ? h('div', { class: 'cols' }, all.map(reportCard)) : empty('Aucun signalement.'),
    ];
  },

  async releases() {
    const { rows, devices, telemetry, groups } = await api('releases');
    return [
      head('Versions', 'Le serveur peut seulement retenir une version. C\'est la signature du manifeste, faite sur votre PC, qui l\'autorise.'),
      !telemetry && away(),
      rows.length ? h('div', { class: 'stack' }, rows.map((r) => releaseCard(r, groups, devices))) : empty('Aucune version enregistrée.'),
    ];
  },

  async issues() {
    const { topics, crashes } = await api('issues');
    return [
      head('Anomalies', 'Ce qui revient : plantages par signature, signalements par sujet.', h('button', { onclick: () => download() }, 'Exporter sans données personnelles')),
      h('h2', null, 'Signalements par sujet'),
      topics.length ? table([
        { name: 'Sujet', of: (g) => g.topic || CATEGORY[g.category] + ' (sans sujet)' },
        { name: 'Signalements', num: true, of: (g) => num(g.count) },
        { name: 'Ouverts', num: true, of: (g) => num(g.open) },
        { name: 'Testeurs', num: true, of: (g) => num(g.testers) },
        { name: 'Versions', of: (g) => g.versions.join(', ') },
        { name: 'Corrigé dans', of: (g) => (g.fixed_in ? [g.fixed_in + ' ', g.back && tag('▲ Revenu après', 'bad')] : '–') },
        { name: 'Dernier', of: (g) => day(g.last_ms) },
      ], topics) : empty('Aucun signalement.'),
      h('h2', null, 'Plantages'),
      crashes === null ? away() : crashes.length ? table([
        { name: 'Type', of: (c) => c.kind || '–' }, { name: 'Détail', of: (c) => c.detail || c.signature },
        { name: 'Nombre', num: true, of: (c) => num(c.count || c.reports) }, { name: 'Versions', of: (c) => c.versions },
        { name: 'Premier', of: (c) => day(c.first_ms) }, { name: 'Dernier', of: (c) => day(c.last_ms) },
      ], crashes) : empty('Aucun plantage reçu.'),
    ];
  },

  async equipment() {
    const { phones, vehicles } = await api('equipment');
    const list = (rows, name, none) => (rows === null ? away() : rows.length ? table([
      { name, of: (r) => r.name }, { name: 'Sessions', num: true, of: (r) => num(r.sessions) },
      { name: 'Sans plantage', num: true, of: (r) => pct(r.crash_free) }, { name: 'Blocages', num: true, of: (r) => num(r.anr) },
      { name: 'Saccades', num: true, of: (r) => pct(r.janky_share) }, { name: 'Graphisme', num: true, of: (r) => num(r.gfx_errors) },
      { name: 'Itinéraire (95 %)', num: true, of: (r) => ms(r.route_p95_ms) },
      { name: 'OBD2 perdu', num: true, of: (r) => num(r.obd_lost) },
      { name: 'Écart batterie', num: true, of: (r) => (r.energy_abs_error_pts === null ? '–' : num(r.energy_abs_error_pts, 1) + ' pt sur ' + num(r.energy_trips)) },
      { name: 'Signalements', num: true, of: (r) => num(r.reports) },
    ], rows) : empty(none));
    return [
      head('Appareils', 'Un problème touche-t-il tout le monde, un téléphone ou une voiture ? Un tiret : personne ne partage cette mesure.'),
      h('h2', null, 'Par téléphone'), list(phones, 'Modèle', 'Aucun téléphone ne partage le niveau Stabilité.'),
      h('h2', null, 'Par véhicule'), list(vehicles, 'Véhicule', 'Aucun téléphone ne partage le niveau Énergie.'),
    ];
  },

  async energy() {
    const { rows, telemetry, min_trips: least } = await api('energy');
    return [
      head('Énergie', 'Écart entre la batterie prévue et la batterie constatée à l\'arrivée, par véhicule et par version. « Mesurée » : lue dans la voiture au départ et à l\'arrivée. « Confirmée » : au moins un niveau saisi par le conducteur. Un trajet sans niveau réel n\'a pas d\'écart. Les voitures essence, diesel et hybrides ne sont pas comptées ici : leur consommation n\'est pas encore mesurée.'),
      !telemetry ? away() : rows.length ? table([
        { name: 'Véhicule', of: (r) => r.vehicle_profile }, { name: 'Version', of: (r) => r.app_version },
        { name: 'Batterie', of: (r) => tag(...(EVIDENCE[r.evidence] || EVIDENCE.unknown)) },
        { name: 'Trajets', num: true, of: (r) => num(r.trips) },
        { name: 'Écart moyen', num: true, of: (r) => (r.mean_abs_error_energy_pts === null ? '–' : num(r.mean_abs_error_energy_pts, 1) + ' pt') },
        { name: 'Tendance', of: (r) => (r.mean_error_energy_pts === null ? '–' : (r.mean_error_energy_pts > 0 ? '+' : '') + num(r.mean_error_energy_pts, 1) + ' pt') },
        { name: 'Borne prudente tenue', num: true, of: (r) => pct(r.prudent_held_share) },
        { name: '', of: (r) => (r.trips < least ? tag('Trop peu de trajets') : []) },
      ], rows) : empty('Aucun trajet partagé au niveau Énergie.'),
    ];
  },

  async missions() {
    const list = await api('missions');
    const RESULT = { done: 'Réussi', problem: 'Problème rencontré', skipped: 'Passé' };
    return [
      head('Missions', 'Facultatives, proposées à l\'arrêt seulement.', h('button', { class: 'main', onclick: mission }, 'Proposer une mission')),
      list.length ? h('div', { class: 'cols' }, list.map((m) => h('article', { class: 'card stack' },
        h('div', { class: 'row' }, h('h3', null, m.title), m.closed_ms ? tag('Close') : tag('Jusqu\'au ' + day(m.ends_ms), 'good')),
        h('p', null, m.body), h('p', { class: 'small muted' }, m.groups.length ? 'Groupes : ' + m.groups.join(', ') : 'Tous les testeurs'),
        m.answers.map((a) => h('p', { class: 'small' }, (RESULT[a.result] || a.result) + (a.comment ? ' : ' + a.comment : ''))),
        !m.closed_ms && h('div', null, h('button', { onclick: act(() => api('missions/' + m.id + '/close', {}), 'Mission close.') }, 'Clore'))))) : empty('Aucune mission.'),
    ];
  },

  async applications() {
    const all = await api('applications'), kept = all.filter((a) => !applied || a.state === applied);
    const count = (s) => all.filter((a) => a.state === s).length;
    return [
      head('Candidatures', 'Reçues par la page « Devenir testeur » du site. Aucun e-mail ne part d\'ici : vous répondez vous-même. En attente : effacées après 12 mois ; refusées : après 30 jours ; acceptées : avec leur invitation.',
        h('button', { onclick: () => download('applications/export', 'voltnav-candidatures.json') }, 'Exporter')),
      h('div', { class: 'filters' }, h('label', null, 'État', h('select', { onchange: (ev) => { applied = ev.target.value; show(); } },
        [['', 'Toutes (' + all.length + ')'], ...Object.entries(APPLIED).map(([k, v]) => [k, v[0] + ' (' + count(k) + ')'])].map(([v, t]) => h('option', { value: v, selected: v === applied }, t))))),
      kept.length ? h('div', { class: 'cols' }, kept.map(applicationCard)) : empty(all.length ? 'Aucune candidature dans cet état.' : 'Aucune candidature reçue.'),
    ];
  },

  async audit() {
    const rows = await api('audit');
    return [head('Journal', 'Ce qui a été fait dans cet espace, gardé un an.'),
      table([{ name: 'Quand', of: (a) => moment(a.t) }, { name: 'Par', of: (a) => a.actor }, { name: 'Action', of: (a) => a.action },
        { name: 'Sur', of: (a) => a.target || '' }, { name: 'Détail', of: (a) => a.detail || '' }], rows)];
  },
};
const PLATFORM = { android: 'Android', ios: 'iPhone' };
const POWER = { ELECTRIC: 'Électrique', PETROL: 'Essence', DIESEL: 'Diesel', HYBRID: 'Hybride', PLUG_IN_HYBRID: 'Hybride rechargeable' };
const LEVEL = { tech: 'Stabilité', nav: 'Navigation', energy: 'Énergie', trace: 'Traces', corpus: 'Trajets d’essai' };
const PROBLEM = { crash: 'Plantage', app_exit: 'Arrêt anormal', error: 'Erreur', download_error: 'Téléchargement', gfx_error: 'Affichage' };
const ENDED = { arrived: 'Arrivé', cancelled: 'Interrompu' };
const FILTERS = [
  ['power', 'Motorisation', (d) => d.powertrains || [], POWER], ['vehicle', 'Véhicule', (d) => d.vehicles || []],
  ['phone', 'Appareil', (d) => (d.phone_model ? [d.phone_model] : [])], ['platform', 'Plateforme', (d) => (d.platform ? [d.platform] : []), PLATFORM],
  ['version', 'Version', (d) => (d.installed || d.version_code ? [String(d.installed || d.version_code)] : [])]];
const filter = {};

/** One tester's sheet: only the levels chosen now, trips by day, no place. */
async function sheet(id) {
  let p;
  try { p = await api('profiles/' + encodeURIComponent(id)); } catch (e) { toast(e.message); return; }
  const line = (label, value) => h('div', { class: 'row small' }, h('span', { class: 'muted' }, label + ' :'), h('span', null, value));
  // Litres exist only between two known levels without a refuel: "read" by the car at both ends, or typed by the driver.
  const litres = (t) => (t.fuel_used_l === null || !(t.distance_m >= 1000) ? '–' : num(t.fuel_used_l / t.distance_m * 100000, 1) + ' L/100 km'
    + (t.fuel_start_source === 'MEASURED' && t.fuel_end_source === 'MEASURED' ? '' : ' (non mesuré)'));
  const level = (a, b) => num(a) + ' → ' + num(b) + ' %';
  dialog.classList.add('wide');
  dialog.addEventListener('close', () => dialog.classList.remove('wide'), { once: true });
  dialog.replaceChildren(h('div', { class: 'stack' },
    h('div', { class: 'top' }, h('div', null, h('h2', null, p.name), h('p', { class: 'small muted' }, 'Groupe ' + p.group + '. 30 derniers jours au plus.')), h('button', { onclick: () => dialog.close() }, 'Fermer')),
    p.phones.map((d) => h('section', { class: 'stack' },
      h('div', { class: 'row' }, h('h3', null, [PLATFORM[d.platform], d.phone_model].filter(Boolean).join(', ') || 'Téléphone'), tag('version ' + (d.installed || d.version_code || 'inconnue')), d.levels.map((l) => tag(LEVEL[l], 'good'))),
      d.vehicles?.length > 0 && line('Véhicules', d.vehicles.join(', ') + (d.powertrains.length ? ' (' + d.powertrains.map((x) => POWER[x] || x).join(', ') + ')' : '')),
      d.levels.includes('nav') && line('Itinéraires', num(d.routes) + ' calculés, ' + num(d.route_failed) + ' échoués, 95 % en moins de ' + ms(d.route_p95_ms)),
      d.levels.includes('nav') && line('Recherches', num(d.searches) + ', premier choix ' + num(d.search_first_rank) + ' fois, sans résultat ' + num(d.search_empty) + ', abandonnées ' + num(d.search_left)),
      d.levels.includes('tech') && line('Stabilité', pct(d.crash_free) + ' des sessions sans plantage, ' + num(d.anr) + ' blocage(s)'),
      d.levels.includes('energy') && line('Écart batterie', d.energy_trips ? num(d.energy_abs_error_pts, 1) + ' pt en moyenne sur ' + num(d.energy_trips) + ' trajet(s), dont ' + num(d.energy_measured) + ' mesuré(s) dans la voiture' : 'aucun trajet jugeable'),
      d.trip_list.length > 0 && table([
        { name: 'Jour', of: (t) => day(t.day) }, { name: 'Véhicule', of: (t) => t.vehicle_profile || '–' },
        { name: 'Distance', num: true, of: (t) => (t.distance_m === null ? '–' : num(t.distance_m / 1000) + ' km') },
        { name: 'Durée', num: true, of: (t) => (t.duration_ms === null ? '–' : num(t.duration_ms / 60000) + ' min') },
        { name: 'Batterie', num: true, of: (t) => (t.evidence === 'engine' ? '–' : level(t.soc_start_pct, t.soc_end_pct)) },
        { name: 'Consommation', num: true, of: (t) => (t.evidence === 'engine' ? litres(t) : t.wh_per_km === null ? '–' : num(t.wh_per_km / 10, 1) + ' kWh/100 km') },
        { name: 'Écart', num: true, of: (t) => (t.error_energy_pts === null ? '–' : num(t.error_energy_pts, 1) + ' pt') },
        { name: 'Niveau', of: (t) => (EVIDENCE[t.evidence] ? tag(...EVIDENCE[t.evidence]) : '–') },
        { name: 'Fin', of: (t) => ENDED[t.end_reason] || '–' },
      ], d.trip_list),
      d.problems.length > 0 && table([
        { name: 'Problème', of: (x) => PROBLEM[x.type] || x.type }, { name: 'Détail', of: (x) => x.what || '–' },
        { name: 'Nombre', num: true, of: (x) => num(x.count) }, { name: 'Dernier jour', of: (x) => day(x.last_day) }], d.problems))),
    p.reports.length > 0 && h('h3', null, 'Signalements'),
    p.reports.map((x) => h('p', { class: 'small' }, day(x.received_ms) + ' · ' + (CATEGORY[x.category] || x.category) + ' · ' + STATUS[x.status][0] + (x.comment ? ' : ' + x.comment : '')))));
  dialog.showModal();
}

const APPLIED = { pending: ['En attente', 'warn'], accepted: ['Acceptée', 'good'], refused: ['Refusée', ''] };
const POWERTRAIN = { electric: 'Électrique', plug_in_hybrid: 'Hybride rechargeable', hybrid: 'Hybride', petrol: 'Essence', diesel: 'Diesel', other: 'Autre' };
const YES_NO = { yes: 'oui', no: 'non', unknown: 'ne sait pas' };
let applied = 'pending';

function applicationCard(a) {
  const decide = (what, done) => act(() => api('applications/' + a.id + '/' + what, {}), done);
  return h('article', { class: 'card stack' },
    h('div', { class: 'row' }, h('h3', null, a.email), tag(...APPLIED[a.state]), a.invited && tag('Invitation créée', 'good')),
    h('p', null, a.vehicle + ' · ' + (POWERTRAIN[a.powertrain] || a.powertrain)),
    h('p', { class: 'small muted' }, [a.phone_model, 'Android Auto : ' + YES_NO[a.android_auto], 'boîtier OBD2 : ' + YES_NO[a.obd], 'reçue le ' + day(a.created_ms),
      a.decided_ms && 'décidée le ' + day(a.decided_ms), 'texte d\'information v' + a.notice].filter(Boolean).join(' · ')),
    a.state === 'accepted' && h('p', { class: 'small muted' }, 'Test interne Google Play : ajoutez cette adresse à la liste de testeurs dans la Play Console (Tests, Tests internes, Testeurs), puis transmettez le lien d\'invitation. Rien n\'est envoyé à Google ni à la personne depuis cet espace.'),
    h('div', { class: 'row' },
      h('button', { onclick: () => navigator.clipboard.writeText(a.email).then(() => toast('Adresse copiée.'), () => toast('Copie refusée par le navigateur.')) }, 'Copier l\'adresse'),
      a.state !== 'accepted' && h('button', { class: 'main', onclick: decide('accept', 'Candidature acceptée. Vous pouvez créer son invitation.') }, 'Accepter'),
      a.state === 'accepted' && h('button', { class: 'main', onclick: () => invite(null, a) }, a.invited ? 'Nouvelle invitation' : 'Créer l\'invitation'),
      a.state !== 'refused' && h('button', { onclick: decide('refuse', 'Candidature refusée. Elle sera effacée dans 30 jours.') }, 'Refuser'),
      h('button', { class: 'danger', onclick: () => sure('Supprimer cette candidature ?', 'L\'adresse ' + a.email + ' et ses réponses sont effacées tout de suite. Une invitation déjà créée reste valable.', 'Supprimer', () => api('applications/' + a.id, null, 'DELETE'), 'Candidature supprimée.') }, 'Supprimer')));
}

const NAV = { overview: 'Ensemble', applications: 'Candidatures', testers: 'Testeurs', profiles: 'Fiches', reports: 'Signalements', releases: 'Versions', issues: 'Anomalies', equipment: 'Appareils', energy: 'Énergie', missions: 'Missions', audit: 'Journal' };

const REASONS = [['fraud', 'Fraude'], ['api_abuse', 'Abus des API'], ['attack', 'Attaque informatique'], ['terms', 'Violation grave des CGU']];

function suspend(t) {
  ask('Suspendre ' + t.name + ' ?', [
    h('p', null, 'Les versions privées, les signalements et les missions s\'arrêtent. La navigation, les cartes et les droits sur ses données restent. La personne est prévenue dans l\'application et peut contester.'),
    field('reason', 'Motif', REASONS, 'terms'),
    field('message', 'Faits reprochés, tels que la personne les lira', { tag: 'textarea', rows: 4, maxlength: 1000, required: true }),
  ], 'Suspendre', async (v) => { await api('testers/' + t.id + '/suspend', v); toast('Accès suspendu.'); });
}

function answerAppeal(t) {
  ask('Contestation de ' + t.name, [
    h('p', null, 'Suspendu pour : ' + Object.fromEntries(REASONS)[t.suspend_reason] + '. ' + t.suspend_text), h('blockquote', null, t.appeal_text),
    field('message', 'Réponse, lue par la personne', { tag: 'textarea', rows: 4, maxlength: 1000, required: true }, t.appeal_answer || ''),
  ], 'Répondre', async (v) => { await api('testers/' + t.id + '/answer', v); toast('Réponse enregistrée.'); });
}

function testerCard(t) {
  const change = (body, done) => act(() => api('testers/' + t.id, body), done);
  return h('article', { class: 'card stack' },
    h('div', { class: 'row' }, h('h3', null, t.name), t.suspended_ms && tag(t.appeal_ms && !t.appeal_answer ? 'Suspendu, contestation à lire' : 'Suspendu', 'bad'), tag(t.grp), tag(channel(t.channel))),
    t.devices.map((d) => h('div', { class: 'row small' },
      h('span', null, d.revoked_ms ? 'Téléphone révoqué' : 'Version ' + (d.version_code || 'inconnue') + ', vu ' + (d.last_seen_ms ? 'le ' + day(d.last_seen_ms) : 'jamais')),
      !d.revoked_ms && h('button', { class: 'danger', onclick: act(() => api('devices/' + encodeURIComponent(d.id) + '/revoke', {}), 'Téléphone révoqué.') }, 'Révoquer'))),
    h('div', { class: 'row' },
      h('button', { onclick: () => invite(t) }, 'Nouveau téléphone'),
      h('button', { onclick: () => ask('Groupe et canal de ' + t.name, [field('group', 'Groupe', { maxlength: 40, required: true }, t.grp), field('channel', 'Canal', CHANNELS, t.channel)], 'Enregistrer', async (v) => { await api('testers/' + t.id, v); }) }, 'Modifier'),
      t.suspended_ms ? h('button', { onclick: act(() => api('testers/' + t.id + '/lift', {}), 'Suspension levée.') }, 'Lever la suspension') : h('button', { onclick: () => suspend(t) }, 'Suspendre'),
      t.appeal_ms && h('button', { onclick: () => answerAppeal(t) }, t.appeal_answer ? 'Modifier la réponse' : 'Répondre'),
      h('button', { class: 'danger', onclick: () => sure('Supprimer ' + t.name + ' ?', 'Son compte, ses téléphones, ses signalements et toute la télémétrie de ses téléphones seront effacés. C\'est définitif.', 'Tout supprimer', () => api('testers/' + t.id, null, 'DELETE'), 'Testeur supprimé.') }, 'Supprimer')));
}

function invite(tester, application) {
  ask(tester ? 'Nouveau téléphone pour ' + tester.name : application ? 'Invitation pour ' + application.email : 'Inviter un testeur', [
    !tester && field('label', application ? 'Nom de l\'invitation dans votre liste (pas l\'adresse e-mail)' : 'Prénom ou pseudonyme', { required: true, maxlength: 60, autocomplete: 'off' }, application ? 'Candidature du ' + day(application.created_ms) : undefined),
    !tester && h('div', { class: 'pair' }, field('group', 'Groupe', { required: true, maxlength: 40 }, 'proches'), field('channel', 'Installation', CHANNELS, 'play')),
    h('div', { class: 'pair' }, !tester && !application && field('max_uses', 'Places (groupe seulement)', { type: 'number', min: 1, max: 100 }, 1), field('days', 'Valable (jours)', { type: 'number', min: 1, max: 365 }, 30)),
    !tester && !application && field('kind', 'Pour', [['invitation', 'Une seule personne'], ['group', 'Un groupe : chaque téléphone est un testeur différent']], 'invitation'),
    !tester && field('maps', 'Cartes à proposer : numéros de département, 5 au plus. Gardés dans le lien, le serveur ne les reçoit pas', { maxlength: 24, placeholder: '80, 62', autocomplete: 'off' }),
  ], 'Créer l\'invitation', async ({ maps = '', ...v }) => {
    const proposed = maps.toUpperCase().split(/[\s,;.]+/).filter(Boolean);
    if (proposed.length > 5 || proposed.some((d) => !/^(0[1-9]|1\d|2[1-9AB]|[3-8]\d|9[0-5])$/.test(d))) throw new Error('Écrivez au plus cinq numéros de département, comme 80, 62.');
    const r = await api(application ? 'applications/' + application.id + '/invite' : 'invitations', { ...v, max_uses: +(v.max_uses || 1), days: +v.days, ...(tester ? { label: tester.name, group: tester.grp, channel: tester.channel, tester: tester.id } : {}) });
    const code = r.code.match(/.{4}/g).join('-'), link = [r.link, ...proposed].join('.'), cells = qr(link), svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    const path = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    svg.setAttribute('viewBox', '-4 -4 41 41');
    svg.setAttribute('class', 'qr');
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', 'Code QR de l\'invitation');
    path.setAttribute('d', cells.map((row, y) => row.map((on, x) => (on ? 'M' + x + ' ' + y + 'h1v1h-1z' : '')).join('')).join(''));
    path.setAttribute('fill', '#000000');
    svg.append(path);
    const copy = (text) => () => navigator.clipboard.writeText(text).then(() => toast('Copié.'), () => toast('Copie refusée par le navigateur.'));
    return h('div', { class: 'stack' }, h('h2', null, 'Invitation prête'), h('p', { class: 'muted' }, 'Affichée une seule fois : le serveur n\'en garde qu\'une empreinte.'),
      svg, h('p', { class: 'code' }, code), h('p', { class: 'small' }, link),
      h('div', { class: 'row' }, h('button', { class: 'main', onclick: copy(link) }, 'Copier le lien'), h('button', { onclick: copy(code) }, 'Copier le code'), h('button', { onclick: () => dialog.close() }, 'Fermer')));
  });
}

function reportCard(r) {
  const more = Object.keys(r.context).length > 0;
  return h('article', { class: 'card stack' },
    h('div', { class: 'row' }, h('h3', null, CATEGORY[r.category] || r.category), tag(...STATUS[r.status]), r.topic && tag(r.topic)),
    h('p', null, r.comment || h('span', { class: 'muted' }, 'Sans commentaire')),
    h('p', { class: 'small muted' }, [r.name, moment(r.t), 'version ' + (r.version_code || 'inconnue'), SOURCE[r.source]].join(' · ')),
    r.has_screenshot && h('details', null, h('summary', null, 'Capture d\'écran'), h('img', { class: 'shot', loading: 'lazy', alt: 'Capture jointe par le testeur', src: 'api/reports/' + encodeURIComponent(r.device) + '/' + r.id + '/screenshot.jpg' })),
    more && h('details', null, h('summary', null, 'Contexte technique partagé'), h('pre', null, JSON.stringify(r.context, null, 2))),
    h('div', null, h('button', {
      onclick: () => ask('Suivre ce signalement', [
        field('status', 'État', Object.entries(STATUS).map(([k, v]) => [k, v[0]]), r.status),
        field('topic', 'Sujet (le même pour les signalements identiques)', { maxlength: 80 }, r.topic || ''),
        field('fixed_in', 'Corrigé dans la version (numéro)', { inputmode: 'numeric', pattern: '[0-9]*' }, r.fixed_in || ''),
        field('answer', 'Réponse visible par le testeur', { tag: 'textarea', maxlength: 500 }, r.answer || ''),
      ], 'Enregistrer', async (v) => { await api('reports/' + encodeURIComponent(r.device) + '/' + r.id, { ...v, fixed_in: v.fixed_in ? +v.fixed_in : null }); }),
    }, 'Traiter')));
}

function releaseCard({ version_code: vc, release: r, installed, reaches, health: s, changes: c }, groups, devices) {
  const set = (body, done) => act(() => api('releases/' + vc + '/rollout', body), done);
  return h('article', { class: 'card stack' },
    h('div', { class: 'row' }, h('h3', null, (r ? r.name + ' · ' : '') + vc), r ? [tag(...STATE[r.state]), tag(channel(r.channel))] : tag('Installée à la main')),
    r && h('p', { class: 'small muted' }, size(r.size) + (r.channel === 'play' ? ' · distribuée par Google Play' : ' · ' + (r.groups.length ? 'groupes ' + r.groups.join(', ') : 'tous les groupes') + ' · ' + r.percent + ' % · atteint ' + num(reaches) + ' téléphone(s)') + ' · installée sur ' + num(installed)),
    r?.notes && h('details', null, h('summary', null, 'Nouveautés'), h('pre', null, r.notes)),
    s && h('p', { class: 'small' }, num(s.sessions) + ' sessions · ' + num(s.trips) + ' trajets · ' + num(s.km) + ' km · ' + pct(s.crash_free) + ' sans plantage · ' + num(s.anr) + ' blocage(s) · Android Auto : ' + num(s.aa_sessions) + ' sessions dont ' + num(s.aa_crashed) + ' avec plantage'),
    c.length > 0 && changes(c),
    r && r.channel === 'play' && r.state !== 'withdrawn' && h('div', { class: 'row' },
      h('span', { class: 'small muted' }, 'Suspendre l\'envoi : Play Console, Test interne, Suspendre le canal. Puis, ici :'),
      h('button', { class: 'danger', onclick: () => sure('Signaler la version ' + vc + ' ?', 'L\'application dira aux testeurs qui l\'ont de se mettre à jour dans Google Play. Publiez un correctif au numéro plus élevé.', 'Signaler', () => api('releases/' + vc + '/rollout', { state: 'withdrawn' }), 'Version signalée comme défectueuse.') }, 'Signaler comme défectueuse')),
    r && r.channel !== 'play' && r.state !== 'withdrawn' && h('div', { class: 'row' },
      h('button', { class: r.state === 'paused' ? 'main' : null, onclick: () => rollout(vc, r, groups) }, r.state === 'paused' ? 'Ouvrir…' : 'Élargir ou réduire…'),
      r.state === 'active' && h('button', { onclick: set({ state: 'paused' }, 'Version suspendue.') }, 'Suspendre'),
      h('button', { class: 'danger', onclick: () => sure('Retirer la version ' + vc + ' ?', 'Elle ne sera plus jamais proposée. Les téléphones qui l\'ont déjà la gardent jusqu\'à un correctif au numéro plus élevé.', 'Retirer', () => api('releases/' + vc + '/rollout', { state: 'withdrawn' }), 'Version retirée.') }, 'Retirer')));
}

function rollout(vc, r, groups) {
  const checks = groups.map((g) => h('label', { class: 'row' }, h('input', { type: 'checkbox', name: 'g', value: g, checked: r.groups.includes(g), class: 'check' }), g));
  ask('Qui reçoit la version ' + vc + ' ?', [
    h('p', { class: 'small muted' }, 'Aucun groupe coché = tous les testeurs du canal ' + channel(r.channel) + '.'), checks,
    field('percent', 'Part des téléphones', [[5, '5 %'], [10, '10 %'], [25, '25 %'], [50, '50 %'], [100, '100 %']].map(([v, t]) => [String(v), t]), String(r.percent)),
  ], 'Proposer cette version', async (v) => {
    const chosen = [...dialog.querySelectorAll('[name=g]:checked')].map((e) => e.value);
    await api('releases/' + vc + '/rollout', { state: 'active', groups: chosen, percent: +v.percent });
  });
}

function mission() {
  ask('Proposer une mission', [
    field('kind', 'Type', [['search', 'Chercher un lieu'], ['destination', 'Aller à une destination'], ['android_auto', 'Android Auto'], ['battery', 'Estimation de batterie'], ['charge', 'Recharge'], ['toll_free', 'Itinéraire sans péage'], ['other', 'Autre']], 'search'),
    field('title', 'Titre', { required: true, maxlength: 80 }), field('body', 'Ce qu\'il faut essayer, à l\'arrêt', { tag: 'textarea', required: true, maxlength: 500 }),
    h('div', { class: 'pair' }, field('groups', 'Groupes (vide = tous)', { placeholder: 'proches, club' }), field('days', 'Pendant (jours)', { type: 'number', min: 1, max: 90 }, 14)),
  ], 'Proposer', async (v) => { await api('missions', { ...v, days: +v.days, groups: v.groups.split(',').map((g) => g.trim()).filter(Boolean) }); });
}

async function download(path = 'export', name = 'voltnav-export-technique.json') {
  try {
    const url = URL.createObjectURL(new Blob([JSON.stringify(await api(path), null, 2)], { type: 'application/json' }));
    h('a', { href: url, download: name }).click();
    URL.revokeObjectURL(url);
  } catch (e) { toast(e.message); }
}

function badge(n) {
  const a = document.querySelector('nav a[href="#reports"]');
  a?.replaceChildren(NAV.reports, ...(n ? [h('b', { 'aria-label': n + ' nouveaux' }, String(n))] : []));
}

async function show() {
  const name = pages[location.hash.slice(1)] ? location.hash.slice(1) : 'overview';
  document.querySelectorAll('nav a').forEach((a) => (a.hash === '#' + name ? (a.setAttribute('aria-current', 'page'), a.scrollIntoView({ block: 'nearest', inline: 'center' })) : a.removeAttribute('aria-current')));
  try {
    const content = await pages[name]();
    if (csrf) main.replaceChildren(...content.flat().filter(Boolean));
  } catch (e) { if (csrf) main.replaceChildren(h('p', { class: 'card error' }, e.message)); }
}

function start(token) {
  csrf = token;
  document.querySelector('header').hidden = false;
  document.querySelector('nav').replaceChildren(...Object.entries(NAV).map(([k, v]) => h('a', { href: '#' + k }, v)));
  show();
}

function login() {
  document.querySelector('header').hidden = true;
  if (dialog.open) dialog.close();
  const error = h('p', { class: 'error', role: 'alert' });
  main.replaceChildren(h('form', {
    class: 'login card',
    onsubmit: async (ev) => {
      ev.preventDefault();
      try { start((await api('login', Object.fromEntries(new FormData(ev.target)))).csrf); } catch (e) { error.textContent = e.message; }
    },
  }, h('h1', null, 'Testeurs VoltNav'), field('login', 'Identifiant', { required: true, autocomplete: 'username' }),
  field('password', 'Mot de passe', { type: 'password', required: true, autocomplete: 'current-password' }),
  field('otp', 'Code à 6 chiffres', { required: true, inputmode: 'numeric', pattern: '[0-9]{6}', autocomplete: 'one-time-code' }),
  error, h('button', { class: 'main' }, 'Se connecter')));
}

document.getElementById('logout').addEventListener('click', async () => { await api('logout', {}).catch(() => {}); csrf = null; login(); });
window.addEventListener('hashchange', show);
api('session').then((s) => start(s.csrf), () => {});
