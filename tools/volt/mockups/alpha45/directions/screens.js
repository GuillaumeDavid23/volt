// VoltNav Alpha 4.5 — maquettes haute fidélité A1/A2/A3 (MapLibre + tuiles OpenMapTiles d'OpenFreeMap, itinéraires OSRM).
const Q = new URLSearchParams(location.search);
const D = Q.get('d') || 'A2', T = Q.get('t') || 'day', S = Q.get('s') || 'nav';
const P = PAL[D][T];
document.getElementById('phone').className = D + ' ' + T;
const ui = document.getElementById('ui');

// ---------- icônes ----------
const I = {
  bolt: '<path d="M13.2 2 4.8 13.4h5.6L9.6 22l8.6-11.6h-5.7z"/>',
  flag: '<path d="M5 2.5h2v19H5zM8 3.5h11.5l-2.6 4.2 2.6 4.3H8z"/>',
  car: '<path d="M6.2 10.2 7.6 6.6A2.4 2.4 0 0 1 9.8 5h4.4a2.4 2.4 0 0 1 2.2 1.6l1.4 3.6A2.4 2.4 0 0 1 19.5 12.5V17a1 1 0 0 1-1 1H17a1 1 0 0 1-1-1v-.8H8v.8a1 1 0 0 1-1 1H5.5a1 1 0 0 1-1-1v-4.5a2.4 2.4 0 0 1 1.7-2.3zm2.1-.2h7.4l-1-2.6a.9.9 0 0 0-.8-.6H10a.9.9 0 0 0-.8.6zM7.5 14.4a1.2 1.2 0 1 0 0-2.4 1.2 1.2 0 0 0 0 2.4zm9 0a1.2 1.2 0 1 0 0-2.4 1.2 1.2 0 0 0 0 2.4z"/>',
  search: '<path d="M10.5 3a7.5 7.5 0 0 1 5.9 12.1l4.8 4.8-1.4 1.4-4.8-4.8A7.5 7.5 0 1 1 10.5 3zm0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11z"/>',
  close: '<path d="M6.4 5 12 10.6 17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4L12 13.4 6.4 19 5 17.6 10.6 12 5 6.4z"/>',
  home: '<path d="M12 3.2 21 11h-2.6v9H14v-6h-4v6H5.6v-9H3z"/>',
  work: '<path d="M9 3.5h6a1 1 0 0 1 1 1V6h4a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h4V4.5a1 1 0 0 1 1-1zM10 6h4V5.5h-4z"/>',
  star: '<path d="m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"/>',
  grid: '<path d="M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z"/>',
  layers: '<path d="m12 3 9 5-9 5-9-5zm-7 9.4 7 3.9 7-3.9 2 1.1-9 5-9-5z"/>',
  locate: '<path d="M12 2.5 19.5 20 12 16.2 4.5 20z"/>',
  mute: '<path d="M4 9h3.5L12 5v14l-4.5-4H4zm11.6.2 1.4-1.4L19 9.8l2-2 1.4 1.4-2 2 2 2-1.4 1.4-2-2-2 2-1.4-1.4 2-2z"/>',
  overview: '<path d="M4 6.5 9 4l6 2.5L20 4v13.5L15 20l-6-2.5L4 20zm5-.3v9.9l6 2.5V8.7z"/>',
  swap: '<path d="M7 4 3 8h3v7h2V8h3zm10 16 4-4h-3V9h-2v7h-3z"/>',
  tune: '<path d="M3 6h10v2H3zm14 0h4v2h-4v2h-2V4h2zM3 16h4v2H3zm8 0h10v2H11v2H9v-6h2z"/>',
  edit: '<path d="M4 17.2V20h2.8l8.3-8.3-2.8-2.8zM19.7 7a1 1 0 0 0 0-1.4L18.4 4.3a1 1 0 0 0-1.4 0l-1.3 1.3 2.8 2.8z"/>',
  turnR: '<path d="M7 21V12.5A4.5 4.5 0 0 1 11.5 8H16V4.5l5.5 5.5L16 15.5V12h-4.5a.5.5 0 0 0-.5.5V21z"/>',
  plug: '<path d="M8 2h2v5h4V2h2v5h2v4a6 6 0 0 1-5 5.9V22h-2v-5.1A6 6 0 0 1 6 11V7h2z"/>',
  clock: '<path d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm0 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16zm-1 3h2v4.6l3.6 2.1-1 1.7L11 12.8z"/>',
  battery: '<path d="M9 2.5h6V4h2a1 1 0 0 1 1 1v15.5a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h2z"/>',
  euro: '<path d="M15.5 5.5a6 6 0 0 0-6 4H14v2H9.1a6 6 0 0 0 0 1H14v2H9.5a6 6 0 0 0 6 4c1.2 0 2.3-.3 3.2-.9l1 1.7A8 8 0 0 1 7.4 14.5H5v-2h2a8 8 0 0 1 0-1H5v-2h2.4A8 8 0 0 1 19.7 4.7l-1 1.7a6 6 0 0 0-3.2-.9z"/>',
  wifi: '<path d="M12 18a1.6 1.6 0 1 1 0 3.2 1.6 1.6 0 0 1 0-3.2zM5 11.5a10 10 0 0 1 14 0l-1.5 1.5a8 8 0 0 0-11 0zm3 3a6 6 0 0 1 8 0L14.6 16a4 4 0 0 0-5.2 0z"/>',
  chevron: '<path d="m9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z"/>',
  speed: '<path d="M12 4a9 9 0 0 1 9 9 9 9 0 0 1-1.2 4.5l-1.7-1A7 7 0 1 0 5.9 16.5l-1.7 1A9 9 0 0 1 12 4zm4.2 3.4 1.4 1.4-4.2 4.6a1.5 1.5 0 1 1-1.7-1.6z"/>'
};
const ic = (n, s = 22, c = 'currentColor') => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="${c}">${I[n]}</svg>`;

// ---------- géométrie ----------
const R = window.ROUTES;
const line = (c) => ({ type: 'Feature', geometry: { type: 'LineString', coordinates: c }, properties: {} });
function dist(a, b) { const k = Math.PI / 180, x = (b[0] - a[0]) * k * Math.cos((a[1] + b[1]) / 2 * k), y = (b[1] - a[1]) * k; return Math.hypot(x, y) * 6371; }
function along(c, km) { let acc = 0; for (let i = 1; i < c.length; i++) { const d = dist(c[i - 1], c[i]); if (acc + d >= km) { const f = (km - acc) / d; return { p: [c[i - 1][0] + f * (c[i][0] - c[i - 1][0]), c[i - 1][1] + f * (c[i][1] - c[i - 1][1])], i }; } acc += d; } return { p: c[c.length - 1], i: c.length - 1 }; }
function total(c) { let a = 0; for (let i = 1; i < c.length; i++) a += dist(c[i - 1], c[i]); return a; }
function bearing(a, b) { const k = Math.PI / 180; const y = Math.sin((b[0] - a[0]) * k) * Math.cos(b[1] * k); const x = Math.cos(a[1] * k) * Math.sin(b[1] * k) - Math.sin(a[1] * k) * Math.cos(b[1] * k) * Math.cos((b[0] - a[0]) * k); return (Math.atan2(y, x) / k + 360) % 360; }
function bbox(cs) { let w = 180, s = 90, e = -180, n = -90; for (const c of cs) for (const [x, y] of c) { w = Math.min(w, x); e = Math.max(e, x); s = Math.min(s, y); n = Math.max(n, y); } return [[w, s], [e, n]]; }

// Dégradé énergie (A3) : couleur du tracé selon le niveau prévu, jamais une garantie.
function energyGradient(points) {
  const hi = P.route, lo = T === 'night' ? '#FBBF24' : '#D97706';
  const mix = (a, b, f) => { const h = (s) => [1, 3, 5].map(i => parseInt(s.slice(i, i + 2), 16)); const A = h(a), B = h(b); return '#' + A.map((v, i) => Math.round(v + (B[i] - v) * f).toString(16).padStart(2, '0')).join(''); };
  const col = (soc) => soc >= 22 ? hi : soc <= 18 ? lo : mix(lo, hi, (soc - 18) / 4);
  const g = ['interpolate', ['linear'], ['line-progress']];
  const st = []; for (let i = 0; i < points.length - 1; i++) { const [p0, s0] = points[i], [p1, s1] = points[i + 1]; for (let k = 0; k <= 8; k++) { const f = k / 8; st.push([p0 + (p1 - p0) * f, s0 + (s1 - s0) * f]); } }
  let last = -1; for (const [p, s] of st) { const pp = Math.min(1, Math.max(last + 1e-6, p)); g.push(pp, col(s)); last = pp; }
  return g;
}

// ---------- marqueurs par direction ----------
function chargerEl(label, selected) {
  const el = document.createElement('div');
  if (D === 'A1') el.innerHTML = `<div class="mk" style="width:30px;height:30px;border-radius:15px;background:${T === 'day' ? '#FFFFFF' : '#1E1F22'};box-shadow:0 0 0 2px ${P.route},0 2px 6px rgba(0,0,0,.25);color:${P.route}">${ic('bolt', 17)}</div>`;
  if (D === 'A2') el.innerHTML = `<div style="display:flex;flex-direction:column;align-items:center"><div class="mk" style="width:34px;height:34px;border-radius:17px 17px 17px 4px;transform:rotate(-45deg);background:${P.route};box-shadow:0 0 0 2.5px #fff,0 3px 8px rgba(0,0,0,.3)"><div style="transform:rotate(45deg);color:#fff;display:flex">${ic('bolt', 18)}</div></div></div>`;
  if (D === 'A3') el.innerHTML = `<div style="display:flex;align-items:center;gap:0"><svg width="34" height="36" viewBox="0 0 34 36"><path d="M17 1 32 9.5v17L17 35 2 26.5v-17z" fill="${T === 'day' ? '#0B1220' : '#0B1220'}" stroke="${P.routeHi}" stroke-width="2"/><path transform="translate(7 8) scale(.85)" d="${I.bolt.match(/d="([^"]+)"/)[1]}" fill="${P.routeHi}"/></svg>${label ? `<div style="margin-left:-4px;background:#0B1220;color:#EAF1FA;font:700 12px RF;padding:3px 7px 3px 8px;border-radius:0 8px 8px 0;border:1.5px solid ${P.routeHi};border-left:none">${label}</div>` : ''}</div>`;
  return el;
}
function destEl() {
  const el = document.createElement('div');
  if (D === 'A1') el.innerHTML = `<div class="mk" style="width:30px;height:30px;border-radius:9px;background:${T === 'day' ? '#141414' : '#F2F2F2'};color:${T === 'day' ? '#fff' : '#111'};box-shadow:0 2px 6px rgba(0,0,0,.3)">${ic('flag', 16)}</div>`;
  if (D === 'A2') el.innerHTML = `<div class="mk" style="width:36px;height:36px;border-radius:18px 18px 18px 4px;transform:rotate(-45deg);background:#0E1726;box-shadow:0 0 0 2.5px #fff,0 3px 8px rgba(0,0,0,.3)"><div style="transform:rotate(45deg);color:#fff;display:flex">${ic('flag', 17)}</div></div>`;
  if (D === 'A3') el.innerHTML = `<div class="mk" style="width:32px;height:32px;border-radius:9px;background:${P.routeHi};color:#04101F;box-shadow:0 0 0 2px #0B1220">${ic('flag', 17)}</div>`;
  return el;
}
function startEl() { const el = document.createElement('div'); el.innerHTML = `<div style="width:18px;height:18px;border-radius:9px;background:${T === 'day' ? '#fff' : '#0B1220'};border:4px solid ${P.route}"></div>`; return el; }
function carEl(size) {
  const el = document.createElement('div');
  const s = size || 46;
  if (D === 'A1') el.innerHTML = `<svg width="${s}" height="${s}" viewBox="0 0 48 48"><circle cx="24" cy="24" r="20" fill="${T === 'day' ? '#FFFFFF' : '#1E1F22'}" stroke="${P.route}" stroke-width="2"/><path d="M24 11 33 34 24 29 15 34z" fill="${P.route}"/></svg>`;
  if (D === 'A2') el.innerHTML = `<svg width="${s}" height="${s}" viewBox="0 0 48 48"><path d="M24 4 40 42 24 33 8 42z" fill="#FFFFFF" stroke="${T === 'day' ? '#0A3F8F' : '#04101F'}" stroke-width="3.5" stroke-linejoin="round"/><path d="M24 12 34 37 24 31.5 14 37z" fill="${P.route}"/></svg>`;
  if (D === 'A3') el.innerHTML = `<svg width="${s}" height="${s}" viewBox="0 0 48 48"><circle cx="24" cy="24" r="21" fill="#0B1220" stroke="${P.routeHi}" stroke-width="2.5"/><path d="M24 9 34 35 24 29.5 14 35z" fill="${P.routeHi}"/></svg>`;
  return el;
}
function pillEl(html, style) { const el = document.createElement('div'); el.innerHTML = `<div class="pill" style="${style}">${html}</div>`; return el; }

// ---------- carte ----------
function makeMap(opts, cam, after) {
  const style = buildStyle(P, opts);
  const map = new maplibregl.Map({ container: 'map', style, attributionControl: false, interactive: false, fadeDuration: 0, ...cam.init });
  window.MAP = map;
  map.on('load', () => {
    if (cam.fit) map.fitBounds(cam.fit, { padding: cam.pad, duration: 0, bearing: cam.bearing || 0, pitch: cam.pitch || 0 });
    if (cam.jump) map.jumpTo(cam.jump);
    after(map);
    map.once('idle', () => { setTimeout(() => { document.title = 'READY'; }, 400); });
  });
}
function addMk(map, el, ll, anchor, opts) { new maplibregl.Marker({ element: el, anchor: anchor || 'center', ...(opts || {}) }).setLngLat(ll).addTo(map); }

// ---------- barres communes ----------
function statusBar(time) { return `<div class="status"><span>${time}</span><span class="sp"></span>${ic('wifi', 15)}&nbsp;${ic('battery', 15)}</div>`; }
const NOTE = `<div class="note">MAQUETTE ${D} · ${T === 'day' ? 'jour' : 'nuit'} · carte OpenStreetMap restylée (tuiles OpenMapTiles), pas un rendu de l’app</div>`;
const attr = (bottom) => `<div class="attr" style="bottom:${bottom}px">© OpenStreetMap · Organic Maps</div>`;

// =====================================================================
// SCÈNES
// =====================================================================
const BOUFFLERS = [2.0206519, 50.2615709];

function sceneHome() {
  const carColor = P.route;
  makeMap({ route: { type: 'FeatureCollection', features: [] } }, { init: { center: BOUFFLERS, zoom: 13.3 }, jump: { center: [2.0206519, 50.2555], zoom: 13.3 } }, (map) => addMk(map, carEl(42), BOUFFLERS));
  let sheet;
  if (D === 'A1') sheet = `
    <div class="sheet" style="height:300px">
      <div class="grab"></div>
      <div style="font-size:30px;font-weight:300;letter-spacing:-.4px;margin:2px 0 14px">Où allez-vous ?</div>
      <div class="row" style="height:52px;border-radius:16px;background:var(--surf2);padding:0 16px;gap:12px;color:var(--on2);font-size:16px">${ic('search', 20)}Rechercher une adresse, un lieu</div>
      <div class="row" style="gap:20px;margin:18px 4px 0;font-size:14px;font-weight:500;white-space:nowrap">
        <div class="row" style="gap:8px">${ic('home', 18)}Domicile</div><div class="row" style="gap:8px">${ic('work', 18)}Travail</div><div class="row" style="gap:8px">${ic('star', 18)}Mes lieux</div><span class="sp"></span><span class="sec">${ic('grid', 18)}</span></div>
      <div class="hair" style="margin:18px -20px 0"></div>
      <div class="row" style="height:64px;gap:14px"><div style="font-size:13px" class="sec">Peugeot e-208</div><span class="sp"></span>
        <div style="text-align:right"><span style="font-size:24px;font-weight:300">80</span><span style="font-size:14px"> %</span><div class="sec" style="font-size:12px">estimé · il y a 3 min</div></div></div>
    </div>`;
  if (D === 'A2') sheet = `
    <div class="sheet" style="height:262px">
      <div class="grab"></div>
      <div class="row" style="gap:10px"><div class="row" style="flex:1;height:54px;border-radius:27px;background:var(--surf2);padding:0 18px;gap:12px;font-size:17px;color:var(--on2)">${ic('search', 22)}Où allez-vous ?</div><div class="ib" style="background:var(--surf2);width:54px;height:54px;border-radius:27px;color:var(--on)">${ic('grid', 22)}</div></div>
      <div class="row" style="gap:10px;margin-top:14px">
        ${[['home', 'Domicile', '12 min'], ['work', 'Travail', '34 min'], ['star', 'Mes lieux', '']].map(([i, t, s]) => `<div style="flex:1;height:64px;border-radius:16px;background:var(--surf2);padding:10px 12px"><div class="row" style="gap:6px;color:var(--acc)">${ic(i, 18)}<b style="color:var(--on);font-size:15px;font-weight:600">${t}</b></div><div class="sec" style="font-size:12px;margin-top:4px">${s || 'Favoris'}</div></div>`).join('')}
      </div>
      <div class="row" style="height:56px;gap:12px;margin-top:8px"><div style="width:36px;height:36px;border-radius:18px;background:var(--surf2);display:flex;align-items:center;justify-content:center;color:var(--acc)">${ic('car', 20)}</div><div><div style="font-weight:600;font-size:15px">Peugeot e-208</div><div class="sec" style="font-size:13px">80 % · estimé il y a 3 min</div></div><span class="sp"></span><span style="color:var(--acc);font-weight:600;font-size:15px">Modifier</span></div>
    </div>`;
  if (D === 'A3') sheet = `
    <div class="sheet" style="height:286px;border-top:2px solid var(--cy)">
      <div class="grab"></div>
      <div class="row" style="height:56px;border-radius:14px;background:var(--surf2);padding:0 16px;gap:12px;font-size:17px;color:var(--on2)">${ic('search', 22)}Où allez-vous ?</div>
      <div class="row" style="gap:8px;margin-top:12px">${[['home', 'Domicile'], ['work', 'Travail'], ['star', 'Mes lieux']].map(([i, t]) => `<div class="row" style="height:44px;padding:0 11px;border-radius:12px;border:1px solid var(--line);gap:6px;font-size:14px;font-weight:600;white-space:nowrap"><span style="color:var(--cy);display:flex">${ic(i, 18)}</span>${t}</div>`).join('')}<span class="sp"></span><div class="ib" style="border:1px solid var(--line);border-radius:12px">${ic('grid', 20)}</div></div>
      <div style="margin-top:16px;padding:12px 14px;border-radius:14px;background:var(--surf2)">
        <div class="row"><span style="font-size:11px;letter-spacing:.12em;font-weight:700;color:var(--on2)">PEUGEOT E-208</span><span class="sp"></span><span style="font-size:11px;color:var(--on2)">estimé · il y a 3 min</span></div>
        <div class="row" style="gap:12px;margin-top:6px"><span style="font-size:30px;font-weight:700;font-stretch:115%">80<span style="font-size:16px"> %</span></span>
          <div style="flex:1;height:10px;border-radius:5px;background:var(--line);position:relative;overflow:hidden"><div style="position:absolute;inset:0 20% 0 0;background:linear-gradient(90deg,var(--cy),var(--en))"></div></div></div>
      </div>
    </div>`;
  const h = { A1: 300, A2: 262, A3: 286 }[D];
  ui.innerHTML = statusBar('09:41') + `<div class="fab" style="left:14px;top:44px">${ic('layers', 20)}</div><div class="fab" style="right:14px;bottom:${h + 20}px;color:var(--acc)">${ic('locate', 20)}</div>` + attr(h + 10) + sheet + NOTE;
}

// ---------- Préparation Amiens 30 % ----------
function scenePrep() {
  const main = R.amiens30[0], alt = R.amiens[1];
  const stop = [2.0883920, 50.0229432], dest = main[main.length - 1];
  const H = { A1: 404, A2: 410, A3: 418 }[D];
  const tot = total(main);
  const grad = energyGradient([[0, 30], [32 / tot, 20], [32 / tot + 0.001, 29], [1, 16]]);
  makeMap({ route: line(main), alt: line(alt), gradient: grad }, { init: { center: BOUFFLERS, zoom: 9 }, fit: bbox([main, alt]), pad: { top: 90, bottom: H + 30, left: 56, right: 70 } }, (map) => {
    addMk(map, startEl(), main[0]); addMk(map, chargerEl(D === 'A3' ? '20 %' : ''), stop, D === 'A3' ? 'left' : 'center'); addMk(map, destEl(), dest);
    const a = along(main, tot * 0.72).p, b = along(alt, total(alt) * 0.55).p;
    const selSty = `background:${P.route};color:#fff;box-shadow:0 2px 8px rgba(0,0,0,.25)`;
    const offSty = `background:var(--surf);color:var(--on);box-shadow:0 0 0 1px var(--line),0 2px 8px rgba(0,0,0,.18)`;
    addMk(map, pillEl(`1 h 05`, selSty), a, 'left', { offset: [10, 0] });
    addMk(map, pillEl(`1 h 02 <span style="color:var(--warn)">· 13 %</span>`, offSty), b, 'right', { offset: [-10, 0] });
  });
  const head = (big) => `<div class="row" style="height:44px"><div style="font-size:19px;font-weight:${D === 'A1' ? 500 : 650}">Amiens</div><span class="sp"></span><div class="ib">${ic('swap', 20)}</div><div class="ib">${ic('tune', 20)}</div><div class="ib">${ic('close', 20)}</div></div>`;
  let body;
  if (D === 'A1') body = `${head()}
    <div class="row" style="align-items:flex-end;gap:14px;margin-top:2px"><span style="font-size:46px;font-weight:250;letter-spacing:-1px;line-height:48px">1 h 05</span><div style="padding-bottom:6px"><div style="font-size:15px">arrivée 05:44</div><div class="sec" style="font-size:13px">61 km · 1 recharge, 9 min</div></div><span class="sp"></span><div style="text-align:right;padding-bottom:6px"><div style="font-size:22px;font-weight:300">16 %</div><div class="sec" style="font-size:12px">à destination</div></div></div>
    <div class="hair" style="margin:16px -20px 0"></div>
    <div class="row" style="height:64px;gap:14px"><div class="mk" style="width:30px;height:30px;border-radius:15px;box-shadow:0 0 0 2px var(--acc);color:var(--acc)">${ic('bolt', 16)}</div><div style="flex:1"><div style="font-size:15px;font-weight:500">Izivia Fast · Ville-le-Marclet</div><div class="sec" style="font-size:13px">05:12 · 20 % → 29 % · 9 min · ≈ 2,81 €</div></div></div>
    <div class="hair" style="margin:0 -20px"></div>
    <div class="row" style="height:52px;font-size:14px"><span class="sec">Sans recharge : 1 h 02, arrivée 13 %, sous votre réserve de 15 %</span></div>
    <div class="row" style="gap:12px;margin-top:6px"><div style="height:56px;border-radius:28px;border:1px solid var(--line);padding:0 16px;display:flex;align-items:center;gap:8px;font-size:14px">${ic('car', 18)}<div style="line-height:16px"><div>e-208</div><div class="sec" style="font-size:12px">départ 30 %</div></div></div><div class="cta" style="flex:1">Démarrer</div></div>
    <div class="row sec" style="justify-content:center;font-size:12px;margin-top:10px">Énergie ≈ 2,19 € · Péages inconnus · <span style="color:var(--acc);margin-left:4px">Comparer</span></div>`;
  if (D === 'A2') body = `${head()}
    <div class="row" style="align-items:baseline;gap:10px"><span style="font-size:36px;font-weight:700;letter-spacing:-.5px">1 h 05</span><span class="sec" style="font-size:16px">61 km</span><span class="sp"></span><span style="font-size:13px;font-weight:600;color:var(--acc);border:1px solid var(--line);border-radius:16px;padding:6px 12px">Comparer · 2</span></div>
    <div style="font-size:16px;margin-top:2px">Arrivée <b>05:44</b> · <b>16 %</b> à destination</div>
    <div class="sec" style="font-size:13px;margin-top:2px">Énergie ≈ 2,19 € · Péages inconnus</div>
    <div style="margin-top:14px;border-radius:16px;background:var(--surf2);padding:12px 14px">
      <div class="row" style="gap:12px"><div class="mk" style="width:36px;height:36px;border-radius:18px;background:var(--acc);color:#fff">${ic('bolt', 18)}</div><div style="flex:1;min-width:0"><div style="font-size:15px;font-weight:600">Izivia Fast · Ville-le-Marclet</div><div class="sec" style="font-size:13px">Recharge 9 min · arrivée 05:12</div></div><div style="text-align:right"><div style="font-size:17px;font-weight:700">20 → 29 %</div><div class="sec" style="font-size:12px">≈ 2,81 €</div></div></div>
    </div>
    <div class="row" style="gap:8px;margin-top:10px;font-size:13px;color:var(--warn)">${ic('bolt', 14)}<span>Sans recharge : arrivée 13 %, sous votre réserve de 15 %</span></div>
    <div class="row" style="gap:10px;margin-top:14px"><div class="row" style="height:56px;border-radius:28px;background:var(--surf2);padding:0 16px;gap:8px;font-size:14px;font-weight:600">${ic('car', 18)}e-208 · 30 %</div><div class="cta" style="flex:1">Démarrer</div></div>`;
  if (D === 'A3') body = `${head()}
    <div class="row" style="align-items:baseline;gap:10px"><span style="font-size:38px;font-weight:720;font-stretch:118%;letter-spacing:-.5px">1 h 05</span><span class="sec" style="font-size:15px">61 km · arr. 05:44</span></div>
    ${tripStrip([{ k: 'dep', s: '30 %' }, { k: 'chg', s: '20→29 %', n: 'Izivia', t: '9 min' }, { k: 'arr', s: '16 %' }], 0.49)}
    <div class="row" style="gap:10px;margin-top:6px"><div style="flex:1;padding:10px 12px;border-radius:12px;border:1px solid var(--line)"><div style="font-size:11px;letter-spacing:.1em;font-weight:700" class="sec">RECHARGE</div><div style="font-size:14px;font-weight:600;margin-top:2px">Izivia Fast · Ville-le-Marclet</div><div class="sec" style="font-size:12px">05:12 · 9 min · ≈ 2,81 €</div></div>
      <div style="width:112px;padding:10px 12px;border-radius:12px;border:1px solid var(--line)"><div style="font-size:11px;letter-spacing:.1em;font-weight:700" class="sec">ARRIVÉE</div><div style="font-size:22px;font-weight:720;font-stretch:115%">16 %</div><div class="sec" style="font-size:12px">à destination</div></div></div>
    <div class="row" style="gap:8px;margin-top:10px;font-size:13px;color:var(--warn)"><span style="width:8px;height:8px;border-radius:4px;background:var(--warn)"></span>Sans recharge : 13 %, sous la réserve (15 %) · <span style="color:var(--acc)">Comparer</span></div>
    <div class="row" style="gap:10px;margin-top:12px"><div class="row" style="height:56px;border-radius:14px;border:1px solid var(--line);padding:0 14px;gap:8px;font-size:14px;font-weight:600"><span style="color:var(--cy);display:flex">${ic('car', 18)}</span>e-208 · 30 %</div><div class="cta" style="flex:1;border-radius:14px">Démarrer</div></div>`;
  ui.innerHTML = statusBar('04:39') + attr(H + 8) + `<div class="sheet" style="height:${H}px"><div class="grab"></div>${body}</div>` + NOTE;
}

// Frise horizontale A3 (signature) : départ, recharges, arrivée, niveau à chaque point.
function tripStrip(pts, progress) {
  const n = pts.length; const w = 372;
  const xs = pts.map((p, i) => i === 0 ? 8 : i === n - 1 ? w - 8 : 8 + (w - 16) * (p.x !== undefined ? p.x : i / (n - 1)));
  let s = `<div style="position:relative;height:66px;margin:8px 0 4px">`;
  s += `<div style="position:absolute;left:8px;right:8px;top:22px;height:4px;border-radius:2px;background:linear-gradient(90deg,var(--cy),var(--warn) ${Math.round(progress * 100) - 6}%,var(--cy) ${Math.round(progress * 100) + 2}%,var(--warn))"></div>`;
  pts.forEach((p, i) => {
    const x = xs[i];
    const node = p.k === 'dep' ? `<div style="width:14px;height:14px;border-radius:7px;background:var(--surf);border:3px solid var(--cy)"></div>` : p.k === 'arr' ? `<div class="mk" style="width:22px;height:22px;border-radius:6px;background:var(--cy);color:#04101F">${ic('flag', 13)}</div>` : `<svg width="22" height="24" viewBox="0 0 34 36"><path d="M17 1 32 9.5v17L17 35 2 26.5v-17z" fill="#0B1220" stroke="var(--cy)" stroke-width="3"/><path transform="translate(7 8) scale(.85)" d="${I.bolt.match(/d="([^"]+)"/)[1]}" fill="${T === 'day' ? '#00C8FF' : '#00C8FF'}"/></svg>`;
    const al = i === 0 ? 'left:0' : i === n - 1 ? 'right:0;text-align:right' : `left:${x - 40}px;width:80px;text-align:center`;
    s += `<div style="position:absolute;left:${x}px;top:24px;transform:translate(-50%,-50%)">${node}</div>`;
    s += `<div style="position:absolute;top:40px;${al};font-size:13px;font-weight:700;font-stretch:112%">${p.s}<div class="sec" style="font-size:11px;font-weight:500;font-stretch:100%">${p.t !== undefined ? p.t : (p.k === 'dep' ? 'départ' : 'arrivée')}</div></div>`;
  });
  return s + `</div>`;
}

// ---------- Chronologie Royan ----------
const ROYAN = [
  { k: 'dep', n: 'Départ · Boufflers', a: null, d: '05:01', s0: null, s1: 95, sub: 'Niveau estimé ±5 points' },
  { k: 'chg', n: 'Lidl', net: null, km: 161, a: '06:46', d: '07:42', s0: 15, s1: 90, m: 56, e: '17,46', leg: '2 h 45 · 161 km' },
  { k: 'chg', n: 'Relais la Dentelle', net: 'Alençon', km: 286, a: '08:53', d: '09:08', s0: 14, s1: 42, m: 15, e: '8,36', leg: '1 h 11 · 125 km' },
  { k: 'chg', n: 'Tesla Supercharger', net: 'Le Mans', km: 336, a: '09:43', d: '10:03', s0: 10, s1: 79, m: null, e: null, leg: '≈ 35 min · 50 km' },
  { k: 'chg', n: 'Vivy — Ronde', net: 'e-Vadea', km: 446, a: '11:13', d: '11:38', s0: 13, s1: 62, m: 25, e: '14,63', leg: '≈ 1 h 10 · 110 km' },
  { k: 'chg', n: 'Portes d’Angers Sud', net: 'Ionity', km: 575, a: '13:27', d: '13:56', s0: 11, s1: 68, m: 29, e: '17,05', leg: '1 h 49 · 129 km' },
  { k: 'arr', n: 'Royan', a: '15:15', s0: 16, leg: '1 h 19 · 122 km' }
];
function sceneTimeline() {
  const main = R.royan[0]; const tot = total(main);
  const kms = [0, 161, 286, 336, 446, 575, tot];
  const socs = [[0, 95], [161, 15], [161.5, 90], [286, 14], [286.5, 42], [336, 10], [336.5, 79], [446, 13], [446.5, 62], [575, 11], [575.5, 68], [tot, 16]].map(([k, s]) => [Math.min(1, k / tot), s]);
  const top = 300;
  makeMap({ route: line(main), gradient: energyGradient(socs) }, { init: { center: [0.5, 48], zoom: 5.5 }, fit: bbox([main]), pad: { top: 40, bottom: 915 - top + 24, left: 40, right: 40 } }, (map) => {
    addMk(map, startEl(), main[0]);
    kms.slice(1, -1).forEach((k) => addMk(map, chargerEl(''), along(main, k).p));
    addMk(map, destEl(), main[main.length - 1]);
  });
  const rows = ROYAN.map((r, i) => tlRow(r, i)).join('');
  const header = `<div class="row" style="height:44px"><div style="font-size:19px;font-weight:${D === 'A1' ? 500 : 650}">Royan</div><span class="sp"></span><div class="ib" style="color:var(--acc)">${ic('edit', 20)}</div><div class="ib">${ic('close', 20)}</div></div>
    <div class="row" style="gap:10px;align-items:baseline;margin-bottom:6px"><span style="font-size:${D === 'A1' ? 30 : 28}px;font-weight:${D === 'A1' ? 300 : 700};${D === 'A3' ? 'font-stretch:115%' : ''}">10 h 14</span></div><div class="sec" style="font-size:13px;margin:-4px 0 6px">697 km · arrivée 15:15 · 5 recharges (2 h 42)</div>`;
  ui.innerHTML = statusBar('04:55') + `<div class="sheet" style="top:${top}px;padding-bottom:0">${'<div class="grab"></div>' + header}<div class="tl ${D}">${rows}</div>
    <div class="row" style="gap:10px;position:absolute;left:20px;right:20px;bottom:22px;padding-top:10px;background:var(--surf)"><div class="row" style="height:56px;border-radius:28px;border:1px solid var(--line);padding:0 14px;gap:8px;font-size:14px;font-weight:600">${ic('car', 18)}e-208 · 95 %</div><div class="cta" style="flex:1">Démarrer</div></div></div>` + NOTE;
}
function capsule(s0, s1) {
  const bg = 'var(--line)';
  if (D === 'A1') return `<div style="height:6px;border-radius:3px;background:${bg};position:relative;margin-top:7px"><div style="position:absolute;left:0;width:${s0}%;top:0;bottom:0;border-radius:3px;background:var(--on2);opacity:.45"></div><div style="position:absolute;left:${s0}%;width:${s1 - s0}%;top:0;bottom:0;border-radius:3px;background:var(--acc)"></div></div>`;
  if (D === 'A2') return `<div style="height:22px;border-radius:7px;background:${bg};position:relative;margin-top:8px;overflow:hidden"><div style="position:absolute;left:0;width:${s0}%;top:0;bottom:0;background:var(--warn);opacity:.5"></div><div style="position:absolute;left:${s0}%;width:${s1 - s0}%;top:0;bottom:0;background:linear-gradient(90deg,var(--acc),var(--en))"></div><div style="position:absolute;left:8px;top:0;bottom:0;display:flex;align-items:center;font-size:11px;font-weight:700;color:#fff">${s0} %</div><div style="position:absolute;left:calc(${s1}% - 40px);width:36px;text-align:right;top:0;bottom:0;display:flex;align-items:center;justify-content:flex-end;font-size:11px;font-weight:700;color:#fff">${s1} %</div></div>`;
  return `<div style="display:flex;gap:2px;margin-top:8px">${Array.from({ length: 20 }, (_, k) => { const v = k * 5 + 2.5; const c = v < s0 ? 'var(--warn)' : v < s1 ? 'var(--cy)' : 'var(--line)'; return `<div style="flex:1;height:10px;border-radius:2px;background:${c};opacity:${v < s0 ? .55 : 1}"></div>`; }).join('')}</div>`;
}
function tlRow(r, i) {
  const last = r.k === 'arr', first = r.k === 'dep';
  const rail = D === 'A1' ? 'var(--line)' : D === 'A2' ? 'var(--acc)' : 'var(--cy)';
  const nodeSz = D === 'A2' ? 32 : 28;
  const node = first ? `<div style="width:16px;height:16px;border-radius:8px;border:3.5px solid ${rail === 'var(--line)' ? 'var(--acc)' : rail};background:var(--surf)"></div>`
    : last ? (D === 'A3' ? `<div class="mk" style="width:26px;height:26px;border-radius:7px;background:var(--cy);color:#04101F">${ic('flag', 15)}</div>` : `<div class="mk" style="width:${nodeSz}px;height:${nodeSz}px;border-radius:${D === 'A1' ? 9 : 16}px;background:var(--on);color:var(--surf)">${ic('flag', 15)}</div>`)
    : D === 'A3' ? `<svg width="26" height="28" viewBox="0 0 34 36"><path d="M17 1 32 9.5v17L17 35 2 26.5v-17z" fill="#0B1220" stroke="#00C8FF" stroke-width="3"/><path transform="translate(7 8) scale(.85)" d="${I.bolt.match(/d="([^"]+)"/)[1]}" fill="#00C8FF"/></svg>`
    : `<div class="mk" style="width:${nodeSz}px;height:${nodeSz}px;border-radius:${nodeSz / 2}px;${D === 'A1' ? 'box-shadow:0 0 0 1.5px var(--acc);color:var(--acc);background:var(--surf)' : 'background:var(--acc);color:#fff'}">${ic('bolt', 16)}</div>`;
  const leg = r.leg && !first ? `<div style="position:relative;height:${D === 'A2' ? 30 : 26}px;margin-left:44px;font-size:12px;display:flex;align-items:center" class="sec">${r.leg}</div>` : '';
  const railLeg = r.leg && !first ? `<div style="position:absolute;left:13px;top:0;height:${D === 'A2' ? 30 : 26}px;width:${D === 'A1' ? 1.5 : 3}px;background:${rail};${D === 'A3' && r.s0 !== undefined && r.s0 <= 15 ? 'background:linear-gradient(var(--cy),var(--warn))' : ''};border-radius:2px"></div>` : '';
  const times = r.a && r.d ? `${r.a} → ${r.d}` : (r.a || r.d);
  const big = first ? `${r.s1} %` : last ? `${r.s0} %` : `${r.s0} → ${r.s1} %`;
  const meta = first ? r.sub : last ? `arrivée ${r.a} · à destination` : `${r.net ? r.net + ' · ' : ''}${times}${r.m ? ' · ' + r.m + ' min' : ''}${r.e ? ' · ≈ ' + r.e + '\u00a0€' : ''}`;
  const timeCol = D === 'A1' ? `<div style="width:44px;font-size:12px;padding-top:4px" class="sec">${r.a ? r.a.replace('*', '') : r.d}</div>` : '';
  return `<div style="position:relative">${railLeg}${leg}</div>
    <div class="row" style="align-items:flex-start;gap:12px;padding:4px 0">
      <div style="width:28px;display:flex;justify-content:center;padding-top:2px">${node}</div>
      <div style="flex:1;min-width:0"><div class="row"><span style="font-size:15px;font-weight:${D === 'A1' ? 500 : 650};white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${r.n}</span><span class="sp"></span><span style="font-size:15px;font-weight:${D === 'A1' ? 400 : 700};${D === 'A3' ? 'font-stretch:112%' : ''};white-space:nowrap;margin-left:8px">${big}</span></div>
        <div class="sec" style="font-size:12px;line-height:16px">${meta}</div>${!first && !last ? capsule(r.s0, r.s1) : ''}</div>
    </div>`;
}

// ---------- Fiche borne (Vivy) ----------
function sceneStation() {
  const main = R.royan[0]; const vivy = along(main, 446).p;
  const H = 612;
  makeMap({ route: line(main) }, { init: { center: vivy, zoom: 11 }, jump: { center: [vivy[0], vivy[1] - 0.055], zoom: 11.2 } }, (map) => { addMk(map, chargerEl(D === 'A3' ? '13 %' : ''), vivy, D === 'A3' ? 'left' : 'center'); });
  const metric = (label, val, sub, accent) => `<div style="flex:1;min-width:0;${D === 'A2' ? 'background:var(--surf2);border-radius:14px;padding:10px 12px' : D === 'A3' ? 'border:1px solid var(--line);border-radius:12px;padding:10px 12px' : 'padding:4px 0'}">
      <div class="sec" style="font-size:${D === 'A3' ? 10.5 : 12}px;${D === 'A3' ? 'letter-spacing:.1em;font-weight:700;text-transform:uppercase' : ''}">${label}</div>
      <div style="font-size:${D === 'A1' ? 24 : 22}px;font-weight:${D === 'A1' ? 300 : 700};${D === 'A3' ? 'font-stretch:115%' : ''};${accent ? 'color:' + accent : ''}">${val}</div><div class="sec" style="font-size:12px">${sub}</div></div>`;
  const netBadge = D === 'A1' ? `<span class="sec" style="font-size:13px">e-Vadea</span>` : `<span style="font-size:12px;font-weight:700;padding:4px 8px;border-radius:8px;background:var(--chip);color:var(--on)">e-Vadea</span>`;
  const body = `<div class="grab"></div>
    <div class="row" style="gap:12px">${D === 'A3' ? `<svg width="40" height="42" viewBox="0 0 34 36"><path d="M17 1 32 9.5v17L17 35 2 26.5v-17z" fill="#0B1220" stroke="#00C8FF" stroke-width="2.5"/><path transform="translate(7 8) scale(.85)" d="${I.bolt.match(/d="([^"]+)"/)[1]}" fill="#00C8FF"/></svg>` : `<div class="mk" style="width:44px;height:44px;border-radius:${D === 'A1' ? 22 : 14}px;${D === 'A1' ? 'box-shadow:0 0 0 1.5px var(--acc);color:var(--acc)' : 'background:var(--acc);color:#fff'}">${ic('bolt', 22)}</div>`}
      <div style="flex:1;min-width:0"><div class="row" style="gap:8px">${netBadge}<span class="sec" style="font-size:12px">Arrêt 4 sur 5 · proposé par VoltNav</span></div><div style="font-size:${D === 'A1' ? 24 : 22}px;font-weight:${D === 'A1' ? 400 : 700};margin-top:2px">Vivy — Ronde</div></div><div class="ib">${ic('close', 20)}</div></div>
    <div class="row" style="gap:${D === 'A1' ? 20 : 8}px;margin-top:16px">
      ${metric('Puissance utile', '99 kW', 'borne 125 kW')}
      ${metric('Recharge', '25 min', 'arr. 11:13 → 11:38')}
    </div>
    <div class="row" style="gap:${D === 'A1' ? 20 : 8}px;margin-top:8px">
      ${metric('Batterie', '13 → 62 %', 'à l’arrivée → au départ', null)}
      ${metric('Coût estimé', '≈ 14,63 €', 'tarif non mesuré')}
    </div>
    <div style="margin-top:10px">${capsule(13, 62)}</div>
    <div class="hair" style="margin:16px -20px 0"></div>
    ${[['Disponibilité', 'Inconnue', 'dernier signalement il y a 9 h (QualiCharge), trop ancien'], ['Connecteurs', 'CCS Combo 2', 'à confirmer sur place'], ['Accès', 'Non renseigné', 'horaires et paiement : source IRVE'], ['Itinéraire', '446 km du départ', 'détour 0 km']].map(([a, b, c]) => `<div class="row" style="min-height:50px;gap:10px;border-bottom:1px solid var(--line)"><div style="width:112px;font-size:13px" class="sec">${a}</div><div style="flex:1"><div style="font-size:14px;font-weight:600">${b}</div><div class="sec" style="font-size:12px">${c}</div></div><span class="sec">${ic('chevron', 18)}</span></div>`).join('')}
    <div class="row" style="gap:10px;margin-top:14px"><div class="ghost" style="flex:1">Remplacer</div><div class="ghost" style="flex:1;color:var(--on2)">Éviter cette borne</div></div>`;
  ui.innerHTML = statusBar('04:56') + `<div class="sheet" style="height:${H}px">${body}</div>` + NOTE;
}

// ---------- Navigation active ----------
function sceneNav() {
  const main = R.royan[0];
  const kmCar = parseFloat(Q.get('km') || '0.35'); const car = along(main, kmCar); const ahead = along(main, kmCar + 0.25).p;
  const brg = bearing(car.p, ahead);
  const done = main.slice(0, car.i).concat([car.p]); const rest = [car.p].concat(main.slice(car.i));
  const pitch = D === 'A1' ? 45 : D === 'A2' ? 62 : 55;
  const zoom = D === 'A2' ? 16.9 : 16.5;
  const tot = total(rest);
  const socs = [[0, 50], [52 / tot, 26], [Math.min(1, 52.5 / tot), 80], [1, 16]];
  makeMap({ route: line(rest), done: line(done), nav: true, gradient: energyGradient(socs) }, { init: { center: car.p, zoom }, jump: { center: car.p, zoom, bearing: brg, pitch, padding: { top: 470, bottom: 120, left: 0, right: 0 } } }, (map) => {
    addMk(map, carEl(D === 'A2' ? 66 : 56), car.p, 'center', { rotationAlignment: 'map', pitchAlignment: 'map', rotation: 0 });
  });
  let top, bottom, side;
  if (D === 'A1') {
    top = `<div style="position:absolute;left:12px;right:12px;top:36px;border-radius:24px;background:var(--surf);box-shadow:0 0 0 1px var(--line),0 6px 20px rgba(0,0,0,.14);padding:16px 18px;display:flex;gap:16px;align-items:center">
      <div style="color:var(--on)">${ic('turnR', 52)}</div><div><div style="font-size:44px;font-weight:250;letter-spacing:-1px;line-height:46px">2,4<span style="font-size:22px;font-weight:400"> km</span></div><div style="font-size:18px;font-weight:500;margin-top:2px">Place de l’Église</div></div></div>`;
    side = `<div style="position:absolute;left:14px;bottom:196px;width:64px;height:64px;border-radius:32px;background:var(--surf);box-shadow:0 0 0 1px var(--line);display:flex;flex-direction:column;align-items:center;justify-content:center"><div style="font-size:24px;font-weight:300;line-height:24px">47</div><div class="sec" style="font-size:10px">km/h</div></div>
      <div style="position:absolute;left:84px;bottom:206px;width:42px;height:42px;border-radius:21px;background:#fff;border:4px solid #D7261E;display:flex;align-items:center;justify-content:center;font:700 16px RF;color:#111">50</div>
      <div class="fab" style="right:14px;bottom:254px">${ic('mute', 20)}</div><div class="fab" style="right:14px;bottom:198px">${ic('overview', 20)}</div>`;
    bottom = `<div class="sheet" style="height:178px;border-radius:28px 28px 0 0">
      <div class="grab"></div>
      <div class="row" style="align-items:flex-end"><div><div style="font-size:34px;font-weight:300;line-height:36px">11:17</div><div class="sec" style="font-size:12px">arrivée · recharges comprises</div></div><span class="sp"></span><div style="text-align:right"><div style="font-size:17px">10 h 33 · 697 km</div><div class="sec" style="font-size:12px">Royan · <b style="color:var(--on);font-weight:500">16 %</b> à destination</div></div></div>
      <div class="hair" style="margin:12px -20px 0"></div>
      <div class="row" style="height:54px;gap:12px"><div class="mk" style="width:28px;height:28px;border-radius:14px;box-shadow:0 0 0 1.5px var(--acc);color:var(--acc)">${ic('bolt', 15)}</div><div style="flex:1;min-width:0"><div style="font-size:14px;font-weight:500">Izivia Fast · Blangy-sur-Bresle</div><div class="sec" style="font-size:12px">prochaine recharge · dans 52 km · 24 min</div></div><div style="text-align:right"><div style="font-size:18px;font-weight:300">26 %</div><div class="sec" style="font-size:11px">à la borne</div></div></div></div>`;
  }
  if (D === 'A2') {
    top = `<div style="position:absolute;left:10px;right:10px;top:34px;border-radius:22px;overflow:hidden;box-shadow:0 8px 24px rgba(0,0,0,.25)">
      <div style="background:var(--man);color:#fff;padding:14px 16px;display:flex;gap:14px;align-items:center">${ic('turnR', 56, '#fff')}<div style="min-width:0"><div style="font-size:40px;font-weight:750;line-height:42px">2,4 km</div><div class="row" style="gap:8px;margin-top:4px;font-size:19px;font-weight:600"><span style="background:#FFC72C;color:#111;font-size:14px;font-weight:800;border-radius:5px;padding:1px 6px">D 224 A</span>Place de l’Église</div></div></div>
      <div style="background:var(--man2);color:#DCE8FF;padding:7px 18px;font-size:14px;font-weight:600;display:flex;gap:8px;align-items:center">Puis ${ic('turnR', 16, '#DCE8FF')} à 300 m</div></div>`;
    side = `<div style="position:absolute;left:12px;bottom:226px;border-radius:16px;background:var(--surf);box-shadow:0 4px 14px rgba(0,0,0,.2);display:flex;overflow:hidden"><div style="padding:8px 12px;text-align:center"><div style="font-size:26px;font-weight:750;line-height:26px">47</div><div class="sec" style="font-size:10px">km/h</div></div><div style="width:54px;display:flex;align-items:center;justify-content:center;background:#fff"><div style="width:40px;height:40px;border-radius:20px;border:4px solid #D7261E;display:flex;align-items:center;justify-content:center;font:800 16px RF;color:#111">50</div></div></div>
      <div class="fab" style="right:12px;bottom:290px">${ic('mute', 20)}</div><div class="fab" style="right:12px;bottom:234px">${ic('overview', 20)}</div>
      <div style="position:absolute;left:12px;right:12px;bottom:150px;height:62px;border-radius:18px;background:var(--surf);box-shadow:0 4px 14px rgba(0,0,0,.18);display:flex;align-items:center;gap:12px;padding:0 14px">
        <div class="mk" style="width:36px;height:36px;border-radius:18px;background:var(--acc);color:#fff">${ic('bolt', 18)}</div><div style="flex:1;min-width:0"><div style="font-size:15px;font-weight:650">Izivia Fast · Blangy-sur-Bresle</div><div class="sec" style="font-size:12px">Prochaine recharge · 52 km · 24 min</div></div><div style="text-align:right"><div style="font-size:20px;font-weight:750">26 %</div><div class="sec" style="font-size:11px">à la borne</div></div></div>`;
    bottom = `<div class="sheet" style="height:132px">
      <div class="grab"></div>
      <div class="row" style="justify-content:space-between;text-align:center;padding:0 4px">
        <div><div style="font-size:28px;font-weight:750;color:var(--en)">11:17</div><div class="sec" style="font-size:12px">arrivée</div></div>
        <div><div style="font-size:28px;font-weight:700">10 h 33</div><div class="sec" style="font-size:12px">recharges comprises</div></div>
        <div><div style="font-size:28px;font-weight:700">697</div><div class="sec" style="font-size:12px">km</div></div>
        <div><div style="font-size:28px;font-weight:700">16 %</div><div class="sec" style="font-size:12px">à Royan</div></div></div></div>`;
  }
  if (D === 'A3') {
    top = `<div style="position:absolute;left:10px;right:10px;top:34px;border-radius:20px;background:var(--nav);color:#EAF1FA;padding:14px 16px 12px;box-shadow:0 0 0 1px rgba(0,200,255,.25),0 8px 24px rgba(0,0,0,.35)">
      <div class="row" style="gap:14px"><div style="color:#00C8FF">${ic('turnR', 56, '#00C8FF')}</div><div style="min-width:0"><div style="font-size:42px;font-weight:760;font-stretch:120%;line-height:44px">2,4<span style="font-size:20px;font-weight:600"> km</span></div><div class="row" style="gap:8px;margin-top:4px;font-size:19px;font-weight:600"><span style="background:#FFC72C;color:#111;font-size:14px;font-weight:800;border-radius:5px;padding:1px 6px">D 224 A</span>Place de l’Église</div></div></div></div>`;
    side = `<div style="position:absolute;left:12px;bottom:262px;width:66px;border-radius:14px;background:var(--nav);color:#EAF1FA;text-align:center;padding:8px 0;box-shadow:0 0 0 1px rgba(0,200,255,.25)"><div style="font-size:26px;font-weight:760;font-stretch:115%;line-height:26px">47</div><div style="font-size:10px;color:#93A4BE">km/h</div><div style="margin:6px auto 0;width:38px;height:38px;border-radius:19px;background:#fff;border:4px solid #D7261E;display:flex;align-items:center;justify-content:center;font:800 15px RF;color:#111">50</div></div>
      <div class="fab" style="right:12px;bottom:318px">${ic('mute', 20)}</div><div class="fab" style="right:12px;bottom:262px">${ic('overview', 20)}</div>`;
    bottom = `<div class="sheet" style="height:244px;border-top:2px solid var(--cy)">
      <div class="grab"></div>
      <div class="row" style="align-items:baseline;gap:12px"><span style="font-size:32px;font-weight:760;font-stretch:118%">11:17</span><div style="line-height:16px"><div style="font-size:15px;font-weight:600">10 h 33 · 697 km</div><div class="sec" style="font-size:10px;letter-spacing:.1em;font-weight:700">RECHARGES COMPRISES</div></div></div>
      ${tripStrip([{ k: 'dep', s: '50 %', t: 'actuel' }, { k: 'chg', s: '26 %', t: 'Blangy', x: 0.24 }, { k: 'chg', s: '', t: '', x: 0.4 }, { k: 'chg', s: '', t: '', x: 0.58 }, { k: 'chg', s: '', t: '', x: 0.75 }, { k: 'arr', s: '16 %', t: 'Royan' }], 0.16)}
      <div class="row" style="gap:10px;margin-top:6px;padding:10px 12px;border-radius:12px;background:var(--surf2)"><span style="color:var(--cy);display:flex">${ic('bolt', 18)}</span><div style="flex:1;font-size:14px"><b>Izivia Fast · Blangy-sur-Bresle</b><div class="sec" style="font-size:12px">prochaine recharge · arrivée 01:18 · 24 min</div></div></div></div>`;
  }
  ui.innerHTML = statusBar('00:45') + top + side + bottom + NOTE;
}

({ home: sceneHome, prep: scenePrep, timeline: sceneTimeline, station: sceneStation, nav: sceneNav })[S]();
