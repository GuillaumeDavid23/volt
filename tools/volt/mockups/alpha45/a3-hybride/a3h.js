// VoltNav Alpha 4.5 — proposition consolidée « A3 hybride » (80 % A3, 20 % A2).
// MAQUETTES : MapLibre + tuiles OpenStreetMap (OpenMapTiles, OpenFreeMap) + itinéraires OSRM.
// Les couleurs de carte reprennent les valeurs appliquées au style natif (data/styles/vehicle) pour la preuve de transposition.
const Q = new URLSearchParams(location.search);
const T = Q.get('t') || 'night', S = Q.get('s') || 'nav_urban';
const FS = parseFloat(Q.get('fs') || '1'), LONG = Q.get('long') === '1';
const W = parseInt(Q.get('w') || '412'), H = parseInt(Q.get('h') || '915');
const phone = document.getElementById('phone');
phone.className = T; phone.style.width = W + 'px'; phone.style.height = H + 'px';
document.documentElement.style.setProperty('--fs', FS);
const ui = document.getElementById('ui');
const px = (n) => Math.round(n * FS) + 'px';

// ---------- palette cartographique (identique aux valeurs MapCSS de l'étude) ----------
const MAP = {
  day: { bg: '#EEF1F6', water: '#A8D0EA', park: '#D4E4D0', forest: '#C6D8C2', res: '#E6EAF0', bld: '#DDE2EA',
    minor: '#FFFFFF', minorC: '#C3CCD9', sec: '#FFFFFF', secC: '#A9B5C6', pri: '#FFFFFF', priC: '#8D9BB0', mw: '#DCE6F3', mwC: '#6F84A1',
    label: '#18243A', labelMinor: '#3A475E', halo: '#FFFFFF', place: '#0B1220', route: '#0A72E8', routeC: '#0B1D3A', alt: '#8C9CB4', altC: '#55657D', boundary: '#A3B1C7', done: '#8C9CB4' },
  night: { bg: '#142033', water: '#16395A', park: '#172A22', forest: '#16291F', res: '#18243A', bld: '#1E2B40',
    minor: '#56667F', minorC: '#0E1726', sec: '#6E809E', secC: '#0E1726', pri: '#8496B3', priC: '#0E1726', mw: '#9DB0CC', mwC: '#0E1726',
    label: '#DCE4EE', labelMinor: '#B9C5D4', halo: '#0E1726', place: '#EEF3F9', route: '#22D3FF', routeC: '#04121F', alt: '#5D6F8C', altC: '#0E1726', boundary: '#4E5D75', done: '#5D6F8C' }
}[T];
const AMBER = T === 'night' ? '#FBBF24' : '#D97706';

function buildStyle(o) {
  const p = MAP, nav = !!o.nav;
  const roadW = (b) => ['interpolate', ['exponential', 1.6], ['zoom'], 6, b * .3, 10, b * .8, 14, b * 2.4, 17, b * 6.5, 19, b * 15];
  const cls = (l) => ['match', ['get', 'class'], l, true, false];
  const L = [{ id: 'bg', type: 'background', paint: { 'background-color': p.bg } },
    { id: 'res', type: 'fill', source: 'omt', 'source-layer': 'landuse', filter: cls(['residential', 'suburb', 'neighbourhood', 'commercial', 'industrial', 'retail']), paint: { 'fill-color': p.res } },
    { id: 'park', type: 'fill', source: 'omt', 'source-layer': 'park', paint: { 'fill-color': p.park } },
    { id: 'forest', type: 'fill', source: 'omt', 'source-layer': 'landcover', filter: cls(['wood', 'forest', 'grass']), paint: { 'fill-color': p.forest, 'fill-opacity': .85 } },
    { id: 'water', type: 'fill', source: 'omt', 'source-layer': 'water', paint: { 'fill-color': p.water } },
    { id: 'waterway', type: 'line', source: 'omt', 'source-layer': 'waterway', minzoom: 9, paint: { 'line-color': p.water, 'line-width': ['interpolate', ['linear'], ['zoom'], 9, .8, 15, 3] } },
    { id: 'bld', type: 'fill', source: 'omt', 'source-layer': 'building', minzoom: 14.5, paint: { 'fill-color': p.bld, 'fill-opacity': ['interpolate', ['linear'], ['zoom'], 14.5, 0, 16, .9] } },
    { id: 'boundary', type: 'line', source: 'omt', 'source-layer': 'boundary', filter: ['<=', ['get', 'admin_level'], 6], paint: { 'line-color': p.boundary, 'line-width': .9, 'line-dasharray': [3, 2] } }];
  // Hiérarchie par largeur ET clarté : secondaires et intersections lisibles la nuit.
  const tiers = [['minor', ['minor', 'service'], p.minor, p.minorC, 1.25, 12.5], ['sec', ['secondary', 'tertiary'], p.sec, p.secC, 1.9, 9],
    ['pri', ['primary', 'trunk'], p.pri, p.priC, 2.4, 6], ['mw', ['motorway'], p.mw, p.mwC, 3.0, 5]];
  for (const [id, c, f, k, w, mz] of tiers) L.push({ id: id + 'c', type: 'line', source: 'omt', 'source-layer': 'transportation', minzoom: mz, filter: cls(c), layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': k, 'line-width': roadW(w + .9) } });
  for (const [id, c, f, k, w, mz] of tiers) L.push({ id, type: 'line', source: 'omt', 'source-layer': 'transportation', minzoom: mz, filter: cls(c), layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': f, 'line-width': roadW(w) } });
  L.push({ id: 'altc', type: 'line', source: 'alt', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.altC, 'line-width': 10 } });
  L.push({ id: 'alt', type: 'line', source: 'alt', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.alt, 'line-width': 6.5 } });
  L.push({ id: 'done', type: 'line', source: 'done', layout: { 'line-cap': 'round' }, paint: { 'line-color': p.done, 'line-width': nav ? 14 : 7, 'line-opacity': .55 } });
  // Tracé : bordure sombre épaisse + cœur, comme le moteur natif (pas de halo : il demanderait un second tracé en C++).
  if (false) L.push({ id: 'rhalo', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.route, 'line-width': nav ? 30 : 17, 'line-opacity': T === 'night' ? .16 : .12 } });
  L.push({ id: 'rc', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.routeC, 'line-width': nav ? 21 : 11.5 } });
  const rp = { 'line-color': p.route, 'line-width': nav ? 15 : 7.5 };
  if (o.gradient) { delete rp['line-color']; rp['line-gradient'] = o.gradient; }
  L.push({ id: 'route', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: rp });
  const font = ['Noto Sans Regular'], bold = ['Noto Sans Bold'];
  L.push({ id: 'rl', type: 'symbol', source: 'omt', 'source-layer': 'transportation_name', minzoom: 12.5, filter: cls(['primary', 'secondary', 'tertiary', 'minor', 'trunk']),
    layout: { 'symbol-placement': 'line', 'text-field': ['get', 'name'], 'text-font': font, 'text-size': ['interpolate', ['linear'], ['zoom'], 13, 12, 17, 16.5], 'text-letter-spacing': .02 },
    paint: { 'text-color': p.labelMinor, 'text-halo-color': p.halo, 'text-halo-width': 2 } });
  L.push({ id: 'ref', type: 'symbol', source: 'omt', 'source-layer': 'transportation_name', minzoom: 8, filter: ['all', ['has', 'ref'], cls(['motorway', 'trunk', 'primary'])],
    layout: { 'symbol-placement': 'line', 'symbol-spacing': 420, 'text-field': ['get', 'ref'], 'text-font': bold, 'text-size': 12, 'text-rotation-alignment': 'viewport' },
    paint: { 'text-color': p.label, 'text-halo-color': p.halo, 'text-halo-width': 2.2 } });
  L.push({ id: 'pmin', type: 'symbol', source: 'omt', 'source-layer': 'place', filter: cls(['village', 'hamlet', 'suburb']), minzoom: 10,
    layout: { 'text-field': ['get', 'name'], 'text-font': font, 'text-size': ['interpolate', ['linear'], ['zoom'], 10, 12, 15, 15] },
    paint: { 'text-color': p.labelMinor, 'text-halo-color': p.halo, 'text-halo-width': 2 } });
  L.push({ id: 'ptown', type: 'symbol', source: 'omt', 'source-layer': 'place', filter: cls(['town', 'city']),
    layout: { 'text-field': ['get', 'name'], 'text-font': bold, 'text-size': ['interpolate', ['linear'], ['zoom'], 6, 12, 12, 17] },
    paint: { 'text-color': p.place, 'text-halo-color': p.halo, 'text-halo-width': 2.2 } });
  const fc = (x) => x || { type: 'FeatureCollection', features: [] };
  return { version: 8, glyphs: 'https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf',
    sources: { omt: { type: 'vector', url: 'https://tiles.openfreemap.org/planet' }, route: { type: 'geojson', data: fc(o.route), lineMetrics: true },
      alt: { type: 'geojson', data: fc(o.alt) }, done: { type: 'geojson', data: fc(o.done) } }, layers: L };
}

// ---------- icônes ----------
const I = {
  bolt: 'M13.2 2 4.8 13.4h5.6L9.6 22l8.6-11.6h-5.7z', flag: 'M5 2.5h2v19H5zM8 3.5h11.5l-2.6 4.2 2.6 4.3H8z',
  car: 'M6.2 10.2 7.6 6.6A2.4 2.4 0 0 1 9.8 5h4.4a2.4 2.4 0 0 1 2.2 1.6l1.4 3.6A2.4 2.4 0 0 1 19.5 12.5V17a1 1 0 0 1-1 1H17a1 1 0 0 1-1-1v-.8H8v.8a1 1 0 0 1-1 1H5.5a1 1 0 0 1-1-1v-4.5a2.4 2.4 0 0 1 1.7-2.3zm2.1-.2h7.4l-1-2.6a.9.9 0 0 0-.8-.6H10a.9.9 0 0 0-.8.6zM7.5 14.4a1.2 1.2 0 1 0 0-2.4 1.2 1.2 0 0 0 0 2.4zm9 0a1.2 1.2 0 1 0 0-2.4 1.2 1.2 0 0 0 0 2.4z',
  search: 'M10.5 3a7.5 7.5 0 0 1 5.9 12.1l4.8 4.8-1.4 1.4-4.8-4.8A7.5 7.5 0 1 1 10.5 3zm0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11z',
  close: 'M6.4 5 12 10.6 17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4L12 13.4 6.4 19 5 17.6 10.6 12 5 6.4z',
  home: 'M12 3.2 21 11h-2.6v9H14v-6h-4v6H5.6v-9H3z', work: 'M9 3.5h6a1 1 0 0 1 1 1V6h4a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h4V4.5a1 1 0 0 1 1-1zM10 6h4V5.5h-4z',
  star: 'm12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z', grid: 'M4 4h7v7H4zm9 0h7v7h-7zM4 13h7v7H4zm9 0h7v7h-7z',
  layers: 'm12 3 9 5-9 5-9-5zm-7 9.4 7 3.9 7-3.9 2 1.1-9 5-9-5z', locate: 'M12 2.5 19.5 20 12 16.2 4.5 20z',
  mute: 'M4 9h3.5L12 5v14l-4.5-4H4zm11.6.2 1.4-1.4L19 9.8l2-2 1.4 1.4-2 2 2 2-1.4 1.4-2-2-2 2-1.4-1.4 2-2z', vol: 'M4 9h3.5L12 5v14l-4.5-4H4zm11 -1a6 6 0 0 1 0 8l-1.4-1.4a4 4 0 0 0 0-5.2zm2.8-2.8a10 10 0 0 1 0 13.6l-1.4-1.4a8 8 0 0 0 0-10.8z',
  overview: 'M4 6.5 9 4l6 2.5L20 4v13.5L15 20l-6-2.5L4 20zm5-.3v9.9l6 2.5V8.7z', swap: 'M7 4 3 8h3v7h2V8h3zm10 16 4-4h-3V9h-2v7h-3z',
  tune: 'M3 6h10v2H3zm14 0h4v2h-4v2h-2V4h2zM3 16h4v2H3zm8 0h10v2H11v2H9v-6h2z', turnR: 'M7 21V12.5A4.5 4.5 0 0 1 11.5 8H16V4.5l5.5 5.5L16 15.5V12h-4.5a.5.5 0 0 0-.5.5V21z',
  turnL: 'M17 21V12.5A4.5 4.5 0 0 0 12.5 8H8V4.5L2.5 10 8 15.5V12h4.5a.5.5 0 0 1 .5.5V21z', straight: 'M11 21V7.5H7.5L12 2l4.5 5.5H13V21z',
  exitR: 'M9 21V11.5c0-2 1-3.6 2.6-4.6L15.4 4.6 13.6 2.5H21v7.4l-2-1.9-3.9 2.4c-1 .6-1.6 1.6-1.6 2.8V21z',
  plug: 'M8 2h2v5h4V2h2v5h2v4a6 6 0 0 1-5 5.9V22h-2v-5.1A6 6 0 0 1 6 11V7h2z', clock: 'M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20zm0 2a8 8 0 1 0 0 16 8 8 0 0 0 0-16zm-1 3h2v4.6l3.6 2.1-1 1.7L11 12.8z',
  euro: 'M15.5 5.5a6 6 0 0 0-6 4H14v2H9.1a6 6 0 0 0 0 1H14v2H9.5a6 6 0 0 0 6 4c1.2 0 2.3-.3 3.2-.9l1 1.7A8 8 0 0 1 7.4 14.5H5v-2h2a8 8 0 0 1 0-1H5v-2h2.4A8 8 0 0 1 19.7 4.7l-1 1.7a6 6 0 0 0-3.2-.9z',
  chev: 'm9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z', down: 'm6 9 6 6 6-6-1.4-1.4-4.6 4.6-4.6-4.6z', back: 'M20 11v2H7.8l5.6 5.6L12 20l-8-8 8-8 1.4 1.4L7.8 11z',
  gear: 'M12 8.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7zM10.3 2h3.4l.5 2.6 1.7.9 2.4-1.1 2.4 2.4-1.1 2.4.9 1.7 2.6.5v3.4l-2.6.5-.9 1.7 1.1 2.4-2.4 2.4-2.4-1.1-1.7.9-.5 2.6h-3.4l-.5-2.6-1.7-.9-2.4 1.1-2.4-2.4 1.1-2.4-.9-1.7L1.5 13.7v-3.4l2.6-.5.9-1.7-1.1-2.4 2.4-2.4 2.4 1.1 1.7-.9z',
  dl: 'M11 3h2v9.2l3.3-3.3 1.4 1.4L12 16 6.3 10.3l1.4-1.4 3.3 3.3zM4 19h16v2H4z', check: 'm9.5 16.2-4.2-4.2-1.4 1.4 5.6 5.6 11-11-1.4-1.4z',
  hist: 'M13 3a9 9 0 1 1-8.5 12h2.1A7 7 0 1 0 6.3 9H9l-3.5 3.5L2 9h2.3A9 9 0 0 1 13 3zm-1 4h2v5.2l3.5 2.1-1 1.7L12 13.3z',
  pin: 'M12 2a7 7 0 0 1 7 7c0 5-7 13-7 13S5 14 5 9a7 7 0 0 1 7-7zm0 4.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z', obd: 'M4 7h16v10H4zm2 2v6h12V9zm1 1h2v2H7zm4 0h2v2h-2zm4 0h2v2h-2z',
  wifi: 'M12 18a1.6 1.6 0 1 1 0 3.2 1.6 1.6 0 0 1 0-3.2zM5 11.5a10 10 0 0 1 14 0l-1.5 1.5a8 8 0 0 0-11 0zm3 3a6 6 0 0 1 8 0L14.6 16a4 4 0 0 0-5.2 0z',
  bat: 'M9 2.5h6V4h2a1 1 0 0 1 1 1v15.5a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h2z', mic: 'M12 2a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V5a3 3 0 0 1 3-3zM5 11h2a5 5 0 0 0 10 0h2a7 7 0 0 1-6 6.9V21h-2v-3.1A7 7 0 0 1 5 11z',
  restaurant: 'M7 2h2v7a2 2 0 0 1-1 1.7V22H6V10.7A2 2 0 0 1 5 9V2h1v6h1zm8 0c2 0 3 2.5 3 6v4h-2v10h-2V2z', eye: 'M12 5c5 0 9 4.5 10 7-1 2.5-5 7-10 7S3 14.5 2 12c1-2.5 5-7 10-7zm0 3a4 4 0 1 0 0 8 4 4 0 0 0 0-8z',
  palette: 'M12 2a10 10 0 0 0 0 20c1.1 0 2-.9 2-2 0-.5-.2-1-.5-1.3-.3-.4-.5-.8-.5-1.3 0-1.1.9-2 2-2h2.4A4.6 4.6 0 0 0 22 10.8C22 5.9 17.5 2 12 2zM6.5 13a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3-4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm5 0a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3zm3 4a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3z'
};
const ic = (n, s = 22, c = 'currentColor') => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="${c}" style="flex:none"><path d="${I[n]}"/></svg>`;
// Pictogrammes de la signature : départ = rond, recharge = hexagone, arrivée = carré drapeau, batterie actuelle = pile.
const HEX = (s, fill, stroke, inner) => `<svg class="hex" width="${s}" height="${s * 1.06}" viewBox="0 0 34 36"><path d="M17 1.5 31.5 9.8v16.4L17 34.5 2.5 26.2V9.8z" fill="${fill}" stroke="${stroke}" stroke-width="2.4"/>${inner === false ? '' : `<path transform="translate(7.3 8) scale(.81)" d="${I.bolt}" fill="${inner || stroke}"/>`}</svg>`;
const hexC = (s) => HEX(s, T === 'night' ? '#0B1220' : '#0B1220', '#22D3FF');
const FLAG = (s) => `<span style="width:${s}px;height:${s}px;border-radius:${s * .28}px;background:${T === 'night' ? '#22D3FF' : '#0B1220'};color:${T === 'night' ? '#04101F' : '#22D3FF'};display:inline-flex;align-items:center;justify-content:center;flex:none">${ic('flag', s * .6)}</span>`;
const DOT = (s) => `<span style="width:${s}px;height:${s}px;border-radius:50%;border:${Math.max(3, s * .22)}px solid var(--cy);background:var(--surf);display:inline-block;flex:none"></span>`;
const BATT = (pct, s = 22) => `<svg width="${s * .62}" height="${s}" viewBox="0 0 14 22" style="flex:none"><rect x="4.5" y="0" width="5" height="2" rx="1" fill="var(--on2)"/><rect x="1" y="2" width="12" height="19" rx="2.6" fill="none" stroke="var(--on2)" stroke-width="1.6"/><rect x="3" y="${4 + 15 * (1 - pct / 100)}" width="8" height="${15 * pct / 100}" rx="1.2" fill="var(--en)"/></svg>`;

// ---------- géométrie ----------
const R = window.ROUTES;
const line = (c) => ({ type: 'Feature', geometry: { type: 'LineString', coordinates: c }, properties: {} });
function dist(a, b) { const k = Math.PI / 180, x = (b[0] - a[0]) * k * Math.cos((a[1] + b[1]) / 2 * k), y = (b[1] - a[1]) * k; return Math.hypot(x, y) * 6371; }
function along(c, km) { let acc = 0; for (let i = 1; i < c.length; i++) { const d = dist(c[i - 1], c[i]); if (acc + d >= km) { const f = (km - acc) / d; return { p: [c[i - 1][0] + f * (c[i][0] - c[i - 1][0]), c[i - 1][1] + f * (c[i][1] - c[i - 1][1])], i }; } acc += d; } return { p: c[c.length - 1], i: c.length - 1 }; }
function total(c) { let a = 0; for (let i = 1; i < c.length; i++) a += dist(c[i - 1], c[i]); return a; }
function bearing(a, b) { const k = Math.PI / 180; const y = Math.sin((b[0] - a[0]) * k) * Math.cos(b[1] * k); const x = Math.cos(a[1] * k) * Math.sin(b[1] * k) - Math.sin(a[1] * k) * Math.cos(b[1] * k) * Math.cos((b[0] - a[0]) * k); return (Math.atan2(y, x) / k + 360) % 360; }
function bbox(cs) { let w = 180, s = 90, e = -180, n = -90; for (const c of cs) for (const [x, y] of c) { w = Math.min(w, x); e = Math.max(e, x); s = Math.min(s, y); n = Math.max(n, y); } return [[w, s], [e, n]]; }

// Coloration énergétique : NON au seuil fixe. Ambre seulement où la borne basse de l'incertitude
// du moteur (niveau prévu − incertitude) passe sous la réserve configurée pour ce point (borne ou destination).
function energyGradient(stops, unc) {
  const hi = MAP.route; const g = ['interpolate', ['linear'], ['line-progress']]; let last = -1;
  const push = (p, c) => { const pp = Math.min(1, Math.max(last + 1e-6, p)); g.push(pp, c); last = pp; };
  for (let i = 0; i < stops.length - 1; i++) {
    const [p0, s0] = stops[i], [p1, s1, reserve] = stops[i + 1];
    // point où le niveau bas croise la réserve
    const lo0 = s0 - unc, lo1 = s1 - unc;
    push(p0 + 1e-5, hi);
    if (lo1 < reserve) { const f = Math.max(0, Math.min(1, (lo0 - reserve) / (lo0 - lo1))); const pc = p0 + (p1 - p0) * f; push(pc - .004, hi); push(pc + .004, AMBER); push(p1 - 1e-5, AMBER); }
    else push(p1 - 1e-5, hi);
  }
  return g;
}

// ---------- briques communes ----------
function statusBar(time, dark) { return `<div class="status ${dark ? 'ondark' : ''}"><span>${time}</span><span class="sp"></span>${ic('wifi', 15)}&nbsp;${ic('bat', 15)}&nbsp;<span style="font-size:12px">78 %</span></div>`; }
const NAVBAR = '<div class="navbar"><i></i></div>';
const SC = { home: 'Accueil', search: 'Recherche', results: 'Résultats', prep_direct: 'Préparation sans recharge', prep_multi: 'Préparation avec recharges', compare: 'Comparaison', timeline: 'Chronologie', station: 'Fiche borne', nav_urban: 'Navigation urbaine', nav_highway: 'Navigation autoroute', charging: 'Recharge en cours', garage: 'Garage', settings: 'Réglages', maps: 'Cartes', aa: 'Android Auto' };
const NOTE = `<div class="note">MAQUETTE A3 hybride · ${SC[S] || S} · ${T === 'day' ? 'jour' : 'nuit'} · carte OSM restylée, pas un rendu de l’app</div>`;
const attr = (b) => `<div class="attr" style="bottom:${b}px">© OpenStreetMap · Organic Maps</div>`;
function mkEl(html) { const el = document.createElement('div'); el.innerHTML = html; return el; }
function addMk(map, html, ll, anchor, off) { new maplibregl.Marker({ element: mkEl(html), anchor: anchor || 'center', offset: off || [0, 0] }).setLngLat(ll).addTo(map); }
function makeMap(opts, cam, after) {
  const map = new maplibregl.Map({ container: 'map', style: buildStyle(opts), attributionControl: false, interactive: false, fadeDuration: 0, pixelRatio: 3, ...cam });
  map.on('load', () => { if (after) after(map); map.once('idle', () => setTimeout(() => document.title = 'READY', 1200)); });
  return map;
}
function noMap() { document.getElementById('map').style.background = 'var(--bgapp)'; setTimeout(() => document.title = 'READY', 500); }
function carMarker(s) { return `<svg width="${s}" height="${s}" viewBox="0 0 48 48"><circle cx="24" cy="24" r="21" fill="#0B1220" stroke="#22D3FF" stroke-width="2.6"/><path d="M24 9 34.5 35.5 24 30 13.5 35.5z" fill="#22D3FF"/></svg>`; }
function chargerMk(lbl, sel) { return `<div style="display:flex;align-items:center">${HEX(sel ? 38 : 32, '#0B1220', '#22D3FF')}${lbl ? `<div style="margin-left:-5px;background:#0B1220;color:#EEF3F9;font:700 13px RF;padding:4px 8px 4px 9px;border-radius:0 9px 9px 0;border:2px solid #22D3FF;border-left:none">${lbl}</div>` : ''}</div>`; }
function destMk() { return `<div style="width:34px;height:34px;border-radius:10px;background:#22D3FF;color:#04101F;display:flex;align-items:center;justify-content:center;box-shadow:0 0 0 2.5px #0B1220">${ic('flag', 18)}</div>`; }
function startMk() { return `<div style="width:20px;height:20px;border-radius:10px;background:#fff;border:5px solid #0B1220;box-shadow:0 0 0 2px #22D3FF"></div>`; }
function routeLabel(txt, sel, sub) {
  // Étiquette d'itinéraire sur la carte = sélection au toucher (bulles RouteAltMark existantes, redessinées)
  return sel ? `<div class="pill" style="background:#0B1220;color:#fff;box-shadow:0 0 0 2px #22D3FF,0 4px 10px rgba(0,0,0,.3);font-size:14px">${ic('check', 15, '#22D3FF')}${txt}</div>`
    : `<div class="pill" style="background:${T === 'night' ? '#1E2D47' : '#FFFFFF'};color:var(--on);box-shadow:0 0 0 1px var(--line),0 4px 10px rgba(0,0,0,.2);font-size:14px">${txt}${sub ? `<span style="color:${AMBER};font-weight:700">${sub}</span>` : ''}</div>`;
}
function vehicleChip(pct, small) { return `<div class="ctl" style="${small ? 'height:48px;' : ''}gap:10px">${BATT(pct, 22)}<div style="line-height:1.15"><div style="font-size:${px(15)};font-weight:700">${pct} %</div><div style="font-size:${px(12)};color:var(--on2);font-weight:600">e-208</div></div>${ic('down', 18)}</div>`; }
function startBar(pct, label) { return `<div class="row" style="gap:10px;margin-top:16px">${vehicleChip(pct)}<div class="cta">${ic('locate', 20)}${label || 'Démarrer'}</div></div>`; }

// Bande énergétique (signature A3) : départ, recharges, arrivée. Lisible : valeurs sous chaque nœud, libellé explicite.
function strip(nodes, opts) {
  opts = opts || {}; const wpx = opts.w || (W - 40);
  const pos = (p) => Math.round(14 + p * (wpx - 28));
  let segs = '', marks = '', labs = '';
  for (let i = 0; i < nodes.length - 1; i++) {
    const a = pos(nodes[i].p), b = pos(nodes[i + 1].p);
    const done = opts.progress !== undefined && nodes[i + 1].p <= opts.progress;
    segs += `<div style="position:absolute;left:${a}px;width:${b - a}px;top:13px;height:6px;border-radius:3px;background:${done ? 'var(--on3)' : 'var(--cyfill)'};opacity:${done ? .45 : 1}"></div>`;
  }
  if (opts.progress !== undefined) { const x = pos(opts.progress); segs += `<div style="position:absolute;left:${pos(0)}px;width:${x - pos(0)}px;top:13px;height:6px;border-radius:3px;background:var(--on3);opacity:.45"></div>`; marks += `<div style="position:absolute;left:${x - 9}px;top:7px;width:18px;height:18px;border-radius:9px;background:var(--surf);border:3px solid var(--on)"></div>`; }
  nodes.forEach((n, i) => {
    const x = pos(n.p); const k = n.k;
    const el = k === 'start' ? DOT(18) : k === 'end' ? FLAG(26) : HEX(26, '#0B1220', '#22D3FF');
    marks += `<div style="position:absolute;left:${x - 13}px;top:${k === 'start' ? 7 : 2}px;width:26px;display:flex;justify-content:center">${el}</div>`;
    if (n.v !== undefined && !opts.noLabels) {
      const al = i === 0 ? 'left' : i === nodes.length - 1 ? 'right' : 'center';
      const lx = al === 'left' ? x - 13 : al === 'right' ? x - 87 : x - 50;
      labs += `<div style="position:absolute;left:${lx}px;width:${al === 'center' ? 100 : 100}px;top:34px;text-align:${al}"><div style="font-size:${px(15)};font-weight:750">${n.v}</div><div style="font-size:${px(12)};color:var(--on2);font-weight:600" class="ellip">${n.l || ''}</div></div>`;
    }
  });
  return `<div style="position:relative;height:${opts.noLabels ? 34 : 74}px;width:${wpx}px">${segs}${marks}${labs}</div>`;
}

// ---------- données ----------
const BOUFFLERS = [2.0206519, 50.2615709], AMIENS = [2.2956951, 49.8941708], VLM = [2.0883920, 50.0229432];
const ROYAN = [
  { k: 'start', t: '05:01', n: 'Boufflers', sub: 'Départ', soc: '95 %', note: '±5 points, niveau non mesuré' },
  { k: 'charge', t: '06:46', t2: '07:42', n: 'Lidl', sub: '161 km · Abbeville', a: 15, b: 90, d: '56 min', c: '17,46 €' },
  { k: 'charge', t: '08:53', t2: '09:08', n: 'Relais la Dentelle', sub: '286 km · Alençon', a: 14, b: 42, d: '15 min', c: '8,36 €' },
  { k: 'charge', t: '09:43', t2: '10:03', n: 'Tesla Supercharger', sub: '336 km · Le Mans', a: 10, b: 79, d: '20 min', c: 'tarif inconnu', interp: true },
  { k: 'charge', t: '11:13', t2: '11:38', n: 'Vivy — Ronde', sub: '446 km · e-Vadea', a: 13, b: 62, d: '25 min', c: '14,63 €' },
  { k: 'charge', t: '13:27', t2: '13:56', n: 'Ionity Portes d’Angers Sud', sub: '575 km · Ionity', a: 11, b: 68, d: '29 min', c: '17,05 €' },
  { k: 'end', t: '15:15', n: LONG ? 'Royan — Résidence les Terrasses de Pontaillac, 12 boulevard Frédéric Garnier' : 'Royan', sub: '697 km', soc: '16 %' }
];
const RNODES = [{ p: 0, k: 'start', v: '95 %', l: 'départ' }, { p: 161 / 697, k: 'c' }, { p: 286 / 697, k: 'c' }, { p: 336 / 697, k: 'c' }, { p: 446 / 697, k: 'c' }, { p: 575 / 697, k: 'c' }, { p: 1, k: 'end', v: '16 %', l: 'arrivée' }];

// =================== SCÈNES ===================
const scenes = {};

scenes.home = () => {
  makeMap({}, { center: [2.035, 50.255], zoom: 13.6 }, (m) => addMk(m, carMarker(46), BOUFFLERS));
  ui.innerHTML = statusBar('08:12') + `
  <div class="fab" style="right:16px;top:${H - 452}px">${ic('layers')}</div>
  <div class="fab" style="right:16px;top:${H - 392}px;color:var(--cy)">${ic('locate')}</div>
  ${attr(372)}
  <div class="sheet" style="min-height:350px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="card" style="padding:14px 14px 12px;display:flex;gap:12px;align-items:center">
      <div style="width:44px;height:44px;border-radius:14px;background:#0B1220;color:#22D3FF;display:flex;align-items:center;justify-content:center">${ic('car', 26)}</div>
      <div style="flex:1;min-width:0">
        <div class="row" style="gap:8px"><span style="font-size:${px(17)};font-weight:750">Peugeot e-208</span><span class="chip" style="height:24px;font-size:${px(12)};padding:0 8px;background:transparent;border:1px solid var(--line);color:var(--on2)">actif</span></div>
        <div class="row" style="gap:8px;margin-top:6px"><div style="flex:1;height:8px;border-radius:4px;background:var(--surf3);overflow:hidden"><div style="width:82%;height:100%;background:var(--cyfill);border-radius:4px"></div></div><span style="font-size:${px(15)};font-weight:750">82 %</span></div>
        <div style="font-size:${px(13)};color:var(--on2);margin-top:4px">≈ 190 km estimés · niveau saisi à 07:58</div>
      </div>
    </div>
    <div class="row" style="gap:8px;margin-top:10px"><div class="btn2" style="flex:1;height:40px;white-space:nowrap;font-size:${px(14)};padding:0 8px">${ic('swap', 18)}Changer de véhicule</div><div class="btn2" style="flex:1;height:40px;white-space:nowrap;font-size:${px(14)};padding:0 8px">${ic('obd', 18)}Mettre à jour</div></div>
    <div style="margin-top:14px;height:52px;border-radius:16px;background:var(--surf2);display:flex;align-items:center;gap:10px;padding:0 16px;color:var(--on2);font-size:${px(16)}">${ic('search', 22)}<span>Où allez-vous ?</span><span class="sp"></span>${ic('mic', 20)}</div>
    <div class="row" style="gap:8px;margin-top:12px">
      <div class="card" style="flex:1;padding:10px 12px"><div class="row" style="gap:8px">${ic('home', 20, 'var(--cy)')}<b style="font-size:${px(15)}">Domicile</b></div><div style="font-size:${px(13)};color:var(--on2);margin-top:3px">12 min · 9 km</div></div>
      <div class="card" style="flex:1;padding:10px 12px"><div class="row" style="gap:8px">${ic('work', 20, 'var(--cy)')}<b style="font-size:${px(15)}">Travail</b></div><div style="font-size:${px(13)};color:var(--on2);margin-top:3px">Définir l’adresse</div></div>
      <div class="card" style="width:62px;padding:10px 0;display:flex;flex-direction:column;align-items:center;justify-content:center">${ic('star', 20, 'var(--cy)')}<div style="font-size:${px(12)};color:var(--on2);margin-top:3px">Lieux</div></div>
    </div>
  </div>` + NAVBAR;
};

scenes.search = () => {
  noMap();
  const keys = ['azertyuiop', 'qsdfghjklm', 'wxcvbn'];
  ui.innerHTML = statusBar('08:12') + `
  <div style="position:absolute;top:40px;left:16px;right:16px;height:56px;border-radius:16px;background:var(--surf);box-shadow:0 0 0 2px var(--cy);display:flex;align-items:center;gap:10px;padding:0 12px">${ic('back', 22)}<span style="font-size:${px(17)}">Ami<span style="display:inline-block;width:2px;height:20px;background:var(--cy);vertical-align:middle;margin-left:1px"></span></span><span class="sp"></span>${ic('close', 20, 'var(--on2)')}</div>
  <div style="position:absolute;top:110px;left:16px;right:16px">
    <div class="row" style="gap:8px;overflow:hidden">${['Bornes rapides', 'Restaurants', 'Supermarchés', 'Parkings'].map((c, i) => `<span class="chip">${ic(i === 0 ? 'bolt' : i === 1 ? 'restaurant' : 'pin', 16, 'var(--cy)')}${c}</span>`).join('')}</div>
    <div class="label" style="margin:22px 0 8px">Suggestions</div>
    ${[['Amiens', 'Ville · Somme', '61 km'], ['Amiens — Gare du Nord', 'Gare · Amiens', '58 km'], ['Amiens Sud Glisy (Ionity)', 'Borne rapide · 6 points · 350 kW', '67 km'], ['Amiens Nord, Rue de Poulainville', 'Rue · Amiens', '55 km']].map(([n, s, d], i) => `
    <div class="row" style="gap:14px;padding:11px 0;border-bottom:1px solid var(--line)"><div style="width:40px;height:40px;border-radius:12px;background:var(--surf2);display:flex;align-items:center;justify-content:center;color:var(--cy)">${i === 2 ? HEX(24, '#0B1220', '#22D3FF') : ic('pin', 22)}</div><div style="flex:1;min-width:0"><div style="font-size:${px(16)};font-weight:650" class="ellip"><b>Ami</b>${n.slice(3)}</div><div style="font-size:${px(13)};color:var(--on2)" class="ellip">${s}</div></div><div style="font-size:${px(13)};color:var(--on2)">${d}</div></div>`).join('')}
    <div class="label" style="margin:18px 0 8px">Récents</div>
    <div class="row" style="gap:14px;padding:8px 0">${ic('hist', 22, 'var(--on2)')}<div style="font-size:${px(15)}">Royan</div></div>
  </div>
  <div style="position:absolute;left:0;right:0;bottom:0;height:290px;background:${T === 'night' ? '#0A111D' : '#DCE1E8'};padding:10px 4px 28px">
    ${keys.map((r) => `<div style="display:flex;justify-content:center;gap:6px;margin:8px 0">${[...r].map(k => `<div style="width:34px;height:46px;border-radius:8px;background:${T === 'night' ? '#1C2638' : '#FFFFFF'};display:flex;align-items:center;justify-content:center;font-size:20px;color:var(--on)">${k}</div>`).join('')}</div>`).join('')}
    <div style="display:flex;justify-content:center;gap:6px;margin:8px 0"><div style="width:250px;height:46px;border-radius:8px;background:${T === 'night' ? '#1C2638' : '#FFFFFF'}"></div><div style="width:80px;height:46px;border-radius:8px;background:var(--cta);color:var(--oncta);display:flex;align-items:center;justify-content:center">${ic('search', 22)}</div></div>
  </div>` + NAVBAR;
};

scenes.results = () => {
  makeMap({}, { center: [2.305, 49.885], zoom: 11.6 }, (m) => {
    [[2.2957, 49.8942, 'A'], [2.3536, 49.8735, 'B'], [2.2622, 49.9050, 'C'], [2.3360, 49.8600, 'D']].forEach(([x, y, l], i) =>
      addMk(m, i === 1 ? chargerMk('350 kW', false) : `<div style="width:30px;height:30px;border-radius:15px 15px 15px 4px;transform:rotate(-45deg);background:${i === 0 ? '#22D3FF' : '#0B1220'};box-shadow:0 0 0 2px ${i === 0 ? '#0B1220' : '#22D3FF'};display:flex;align-items:center;justify-content:center"><b style="transform:rotate(45deg);color:${i === 0 ? '#04101F' : '#fff'};font:700 13px RF">${l}</b></div>`, [x, y], 'bottom'));
  });
  ui.innerHTML = statusBar('08:12') + `
  <div style="position:absolute;top:40px;left:16px;right:16px;height:52px;border-radius:16px;background:var(--surf);box-shadow:0 0 0 1px var(--line),0 6px 16px rgba(0,0,0,.18);display:flex;align-items:center;gap:10px;padding:0 12px">${ic('back', 22)}<span style="font-size:${px(16)};font-weight:650">Amiens</span><span class="sp"></span>${ic('close', 20, 'var(--on2)')}</div>
  ${attr(452)}
  <div class="sheet" style="min-height:430px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row"><span style="font-size:${px(17)};font-weight:750">4 résultats</span><span class="sp"></span><span class="chip" style="height:32px">${ic('tune', 16)}Trier : distance</span></div>
    ${[['A', 'Amiens', 'Ville · Somme', '61 km', 'arrivée ≈ 64 %'], ['B', 'Amiens Sud Glisy (Ionity)', 'Borne rapide · 350 kW', '67 km', 'dispo. inconnue (9 h)'], ['C', 'Amiens — Gare du Nord', 'Gare', '58 km', ''], ['D', 'Amiens Sud, Rue de la Vallée', 'Rue', '63 km', '']].map(([l, n, s, d, e], i) => `
    <div class="row" style="gap:12px;padding:12px 0;border-bottom:1px solid var(--line)">
      <div style="width:34px;height:34px;border-radius:10px;background:${i === 0 ? '#22D3FF' : 'var(--surf2)'};color:${i === 0 ? '#04101F' : 'var(--on)'};display:flex;align-items:center;justify-content:center;font-weight:750">${i === 1 ? HEX(24, '#0B1220', '#22D3FF') : l}</div>
      <div style="flex:1;min-width:0"><div style="font-size:${px(16)};font-weight:700" class="ellip">${n}</div><div style="font-size:${px(13)};color:var(--on2)" class="ellip">${s}${e ? ' · ' + e : ''}</div></div>
      <div style="text-align:right"><div style="font-size:${px(15)};font-weight:700">${d}</div></div>
    </div>`).join('')}
    <div style="font-size:${px(12)};color:var(--on3);margin-top:10px">« arrivée ≈ » : estimation du planificateur, affichée seulement quand elle est déjà calculée.</div>
  </div>` + NAVBAR;
};

scenes.prep_direct = () => {
  const c = R.hesdin;
  makeMap({ route: line(c) }, { bounds: bbox([c]), fitBoundsOptions: { padding: { top: 110, bottom: 380, left: 60, right: 60 } } }, (m) => {
    addMk(m, startMk(), c[0]); addMk(m, destMk(), c[c.length - 1]); addMk(m, routeLabel('19 min', true), c[Math.floor(c.length * .55)]);
  });
  const dest = LONG ? 'Hesdin — Place d’Armes, devant la mairie et l’office de tourisme' : 'Hesdin';
  ui.innerHTML = statusBar('08:12') + `
  <div style="position:absolute;top:40px;left:16px;right:16px;height:52px;border-radius:16px;background:var(--surf);box-shadow:0 0 0 1px var(--line),0 6px 16px rgba(0,0,0,.18);display:flex;align-items:center;gap:10px;padding:0 14px">${DOT(14)}<span style="font-size:${px(14)};color:var(--on2)">Position</span>${ic('chev', 16, 'var(--on3)')}${FLAG(18)}<span style="font-size:${px(15)};font-weight:700;flex:1;min-width:0" class="ellip">${dest}</span>${ic('tune', 20, 'var(--on2)')}</div>
  ${attr(312)}
  <div class="sheet" style="min-height:290px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row" style="align-items:flex-end;gap:10px"><span class="big" style="font-size:${px(40)}">19 min</span><span style="font-size:${px(15)};color:var(--on2);padding-bottom:7px">16 km · arrivée 08:31</span></div>
    <div class="row" style="gap:12px;margin-top:14px;padding:12px 14px;border-radius:16px;background:var(--surf2)">
      ${BATT(82, 26)}<div style="flex:1"><div style="font-size:${px(16)};font-weight:700">82 % → 78 % à l’arrivée</div><div style="font-size:${px(13)};color:var(--on2);margin-top:2px">Aucune recharge nécessaire · ±3 points</div></div>
    </div>
    <div style="font-size:${px(13)};color:var(--on2);margin-top:10px">Trajet direct : pas de chronologie ni de bande de recharge.</div>
    ${startBar(82)}
  </div>` + NAVBAR;
};

scenes.prep_multi = () => {
  const c = R.royan[0]; const L = total(c);
  const stops = [[0, 95], [161 / 697, 15, 10], [161 / 697, 90], [286 / 697, 14, 10], [286 / 697, 42], [336 / 697, 10, 10], [336 / 697, 79], [446 / 697, 13, 10], [446 / 697, 62], [575 / 697, 11, 10], [575 / 697, 68], [1, 16, 15]];
  const st = []; for (let i = 0; i < stops.length - 1; i++) if (stops[i + 1][0] > stops[i][0]) st.push([stops[i][0], stops[i][1]], [stops[i + 1][0], stops[i + 1][1], stops[i + 1][2]]);
  const segs = []; for (let i = 0; i < st.length; i += 2) segs.push(st[i], st[i + 1]);
  const grad = ['interpolate', ['linear'], ['line-progress']]; let last = -1;
  for (let i = 0; i < segs.length; i += 2) { const g = energyGradient([segs[i], segs[i + 1]], 5); for (let k = 3; k < g.length; k += 2) { const pp = Math.max(last + 1e-6, g[k]); grad.push(pp, g[k + 1]); last = pp; } }
  makeMap({ route: line(c), gradient: Q.get('energy') === '0' ? null : grad }, { bounds: bbox([c]), fitBoundsOptions: { padding: { top: 100, bottom: 470, left: 50, right: 50 } } }, (m) => {
    addMk(m, startMk(), c[0]); addMk(m, destMk(), c[c.length - 1]);
    [161, 286, 336, 446, 575].forEach((k, i) => addMk(m, chargerMk(null, false), along(c, k / 697 * L).p));
  });
  ui.innerHTML = statusBar('04:58') + `
  <div style="position:absolute;top:40px;left:16px;right:16px;height:52px;border-radius:16px;background:var(--surf);box-shadow:0 0 0 1px var(--line),0 6px 16px rgba(0,0,0,.18);display:flex;align-items:center;gap:10px;padding:0 14px">${DOT(14)}<span style="font-size:${px(14)};color:var(--on2)">Position</span>${ic('chev', 16, 'var(--on3)')}${FLAG(18)}<span style="font-size:${px(15)};font-weight:700;flex:1;min-width:0" class="ellip">${ROYAN[6].n}</span>${ic('tune', 20, 'var(--on2)')}</div>
  <div style="position:absolute;top:104px;right:16px" class="chip">${ic('bolt', 14, AMBER)}<span style="font-size:${px(12)}">Ambre = marge incertaine sous la réserve</span></div>
  ${attr(452)}
  <div class="sheet" style="min-height:430px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row" style="align-items:flex-end;gap:4px 10px;flex-wrap:wrap"><span class="big" style="font-size:${px(34)};white-space:nowrap">10 h 14</span><span style="font-size:${px(14)};color:var(--on2);padding-bottom:6px;white-space:nowrap">697 km · arr. 15:15</span><span class="sp"></span><div class="btn2 acc" style="height:40px;padding:0 12px;white-space:nowrap;flex:none">Comparer · 3</div></div>
    <div style="font-size:${px(14)};color:var(--on2);margin:4px 0 14px">5 recharges · 2 h 42 de charge · ≈ 70 € · péages inconnus</div>
    ${strip(RNODES)}
    <div class="row" style="gap:10px;margin-top:10px;padding:12px 14px;border-radius:16px;background:var(--surf2)">
      ${HEX(28, '#0B1220', '#22D3FF')}<div style="flex:1;min-width:0"><div style="font-size:${px(13)};color:var(--on2);font-weight:600">Première recharge · 06:46</div><div style="font-size:${px(16)};font-weight:700" class="ellip">Lidl · Abbeville</div></div><div style="text-align:right"><div style="font-size:${px(16)};font-weight:750">15 → 90 %</div><div style="font-size:${px(13)};color:var(--on2)">56 min</div></div>
    </div>
    <div class="row" style="justify-content:center;gap:6px;margin-top:8px;color:var(--cy);font-size:${px(14)};font-weight:650">Voir la chronologie complète ${ic('chev', 16)}</div>
    ${startBar(95)}
  </div>` + NAVBAR;
};

scenes.compare = () => {
  const [a, b] = R.amiens, v = R.amiens30[0];
  makeMap({ route: line(v), alt: { type: 'FeatureCollection', features: [line(b)] } }, { bounds: bbox([a, b, v]), fitBoundsOptions: { padding: { top: 90, bottom: 520, left: 60, right: 60 } } }, (m) => {
    addMk(m, startMk(), v[0]); addMk(m, destMk(), v[v.length - 1]); addMk(m, chargerMk('20 %', true), VLM);
    addMk(m, routeLabel('A · 1 h 05', true), v[Math.floor(v.length * .3)], 'right', [-14, 0]);
    addMk(m, routeLabel('B · 1 h 02 ', false, '13 %'), b[Math.floor(b.length * .4)], 'left', [14, 0]);
  });
  const rows = [
    ['A', 'Avec recharge', '1 h 05', '05:44', '1 · 9 min', '16 %', '≈ 2,81 €', true, ''],
    ['B', 'Plus court', '1 h 02', '05:41', 'aucune', '13 %', '≈ 2,19 €', false, 'sous ta réserve de 15 %'],
    ['C', 'Sans autoroute', '1 h 14', '05:53', 'aucune', '19 %', '≈ 2,10 €', false, '']];
  ui.innerHTML = statusBar('04:39') + `${attr(542)}
  <div class="sheet" style="min-height:520px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row"><span style="font-size:${px(20)};font-weight:750">Comparer les itinéraires</span><span class="sp"></span><div class="ib">${ic('close', 22)}</div></div>
    <div style="font-size:${px(13)};color:var(--on2);margin:-4px 0 10px">Départ 04:39 · e-208 à 30 % · réserve 15 %</div>
    ${rows.map(([l, n, d, arr, ch, soc, c, sel, w]) => `
    <div style="border-radius:16px;padding:12px 14px;margin-bottom:10px;background:${sel ? 'var(--surf2)' : 'transparent'};box-shadow:0 0 0 ${sel ? 2 : 1}px ${sel ? 'var(--cy)' : 'var(--line)'}">
      <div class="row" style="gap:10px"><span style="width:26px;height:26px;border-radius:8px;background:${sel ? '#22D3FF' : 'var(--surf3)'};color:${sel ? '#04101F' : 'var(--on)'};font-weight:750;display:flex;align-items:center;justify-content:center">${l}</span><b style="font-size:${px(16)}">${n}</b><span class="sp"></span><span class="big" style="font-size:${px(22)}">${d}</span></div>
      <div class="row" style="gap:0;margin-top:10px;font-size:${px(13)};color:var(--on2)">
        ${[['Arrivée', arr], ['Recharges', ch], ['À l’arrivée', soc], ['Énergie', c]].map(([k, val], i) => `<div style="flex:1"><div>${k}</div><div style="font-size:${px(15)};font-weight:700;color:${i === 2 && w ? AMBER : 'var(--on)'}">${val}</div></div>`).join('')}
      </div>
      ${w ? `<div style="font-size:${px(13)};color:${AMBER};margin-top:6px;font-weight:600">${w}</div>` : ''}
    </div>`).join('')}
    ${startBar(30, 'Démarrer A')}
  </div>` + NAVBAR;
};

scenes.timeline = () => {
  noMap();
  const row = (r, i) => {
    const last = i === ROYAN.length - 1, first = i === 0;
    const icon = r.k === 'start' ? DOT(20) : r.k === 'end' ? FLAG(28) : HEX(30, '#0B1220', '#22D3FF');
    const rail = last ? '' : `<div style="position:absolute;left:21px;top:${r.k === 'charge' ? 36 : 30}px;bottom:-6px;width:4px;border-radius:2px;background:var(--cyfill);opacity:.85"></div>`;
    let body;
    if (r.k === 'charge') body = `<div class="row" style="gap:8px"><b style="font-size:${px(16)};flex:1;min-width:0" class="ellip">${r.n}</b><span style="font-size:${px(14)};font-weight:700">${r.t}</span></div>
      <div style="font-size:${px(13)};color:var(--on2)">${r.sub}</div>
      <div style="margin-top:8px;padding:10px 12px;border-radius:14px;background:var(--surf2);display:flex;align-items:center;gap:10px">
        <div style="flex:1"><div style="position:relative;height:10px;border-radius:5px;background:var(--surf3)"><div style="position:absolute;left:${r.a}%;width:${r.b - r.a}%;top:0;bottom:0;border-radius:5px;background:var(--cyfill)"></div><div style="position:absolute;left:0;width:${r.a}%;top:0;bottom:0;border-radius:5px 0 0 5px;background:var(--on3);opacity:.5"></div></div>
        <div class="row" style="font-size:${px(14)};margin-top:5px"><b>${r.a} %</b>${ic('chev', 14, 'var(--on3)')}<b style="color:var(--cy)">${r.b} %</b><span class="sp"></span><span style="color:var(--on2)">${r.d} · ${r.c}</span></div></div></div>
      <div style="font-size:${px(13)};color:var(--on2);margin-top:6px">Reprise de la route à ${r.t2}${r.interp ? ' · horaires interpolés' : ''}</div>`;
    else body = `<div class="row" style="gap:8px"><b style="font-size:${px(16)};flex:1;min-width:0;${LONG ? 'white-space:normal' : ''}" class="${LONG ? '' : 'ellip'}">${r.n}</b><span style="font-size:${px(14)};font-weight:700">${r.t}</span></div><div style="font-size:${px(13)};color:var(--on2)">${r.sub} · <b style="color:var(--on)">${r.soc}</b>${r.note ? ' · ' + r.note : ''}</div>`;
    const drive = !last ? `<div style="font-size:${px(12)};color:var(--on3);margin:8px 0 0 0">${['1 h 45 · 161 km', '1 h 11 · 125 km', '35 min · 50 km', '1 h 10 · 110 km', '1 h 49 · 129 km', '1 h 19 · 122 km'][i]} de route</div>` : '';
    return `<div style="position:relative;display:flex;gap:14px;padding-bottom:${last ? 0 : 14}px">${rail}<div style="width:46px;display:flex;justify-content:center;flex:none;padding-top:2px">${icon}</div><div style="flex:1;min-width:0">${body}${drive}</div></div>`;
  };
  // Le bas de liste est dégagé : marge = hauteur de la barre Démarrer + navigation système, plus un fondu.
  ui.innerHTML = statusBar('04:58') + `
  <div style="position:absolute;top:32px;left:0;right:0;height:64px;display:flex;align-items:center;gap:6px;padding:0 8px">
    <div class="ib" style="color:var(--on)">${ic('back', 24)}</div><div style="flex:1;min-width:0"><div style="font-size:${px(18)};font-weight:750" class="ellip">Boufflers → ${LONG ? ROYAN[6].n : 'Royan'}</div><div style="font-size:${px(13)};color:var(--on2)">10 h 14 · 697 km · 5 recharges · ≈ 70 €</div></div>
  </div>
  <div style="position:absolute;top:96px;left:20px;right:20px">${strip(RNODES, { noLabels: true })}</div>
  <div id="tl" style="position:absolute;top:140px;left:12px;right:20px;bottom:0;overflow:hidden">
    <div style="transform:translateY(${Q.get('end') === '1' ? -760 * FS : 0}px);padding-bottom:140px">${ROYAN.map(row).join('')}</div>
  </div>
  <div style="position:absolute;left:0;right:0;bottom:0;height:136px;background:linear-gradient(to bottom, transparent, var(--bgapp) 26%);padding:24px 20px 0">${`<div class="row" style="gap:10px">${vehicleChip(95)}<div class="cta">${ic('locate', 20)}Démarrer</div></div>`}</div>` + NAVBAR;
};

scenes.station = () => {
  const c = R.royan[0]; const L = total(c); const p = along(c, 446 / 697 * L).p;
  makeMap({ route: line(c) }, { center: [p[0], p[1] - .004], zoom: 14.4 }, (m) => addMk(m, chargerMk(null, true), p));
  ui.innerHTML = statusBar('04:58') + `${attr(632)}
  <div class="sheet" style="min-height:610px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row" style="gap:12px">${HEX(40, '#0B1220', '#22D3FF')}<div style="flex:1;min-width:0"><div style="font-size:${px(20)};font-weight:750" class="ellip">Vivy — Ronde</div><div style="font-size:${px(14)};color:var(--on2)">e-Vadea · 4 points · 446 km du départ</div></div><div class="ib">${ic('close', 22)}</div></div>
    <div class="row" style="gap:10px;margin-top:14px">
      <div class="card" style="flex:1.1"><div class="label">Puissance utile</div><div class="big" style="font-size:${px(30)};margin-top:2px">99 kW</div><div style="font-size:${px(13)};color:var(--on2)">max e-208 · borne 125 kW</div></div>
      <div class="card" style="flex:1"><div class="label">Durée</div><div class="big" style="font-size:${px(30)};margin-top:2px">25 min</div><div style="font-size:${px(13)};color:var(--on2)">11:13 → 11:38</div></div>
    </div>
    <div class="card" style="margin-top:10px"><div class="row"><div class="label">Batterie</div><span class="sp"></span><span style="font-size:${px(16)};font-weight:750">13 % ${ic('chev', 14, 'var(--on3)')} <span style="color:var(--cy)">62 %</span></span></div>
      <div style="position:relative;height:12px;border-radius:6px;background:var(--surf3);margin-top:10px"><div style="position:absolute;left:0;width:13%;top:0;bottom:0;background:var(--on3);opacity:.5;border-radius:6px 0 0 6px"></div><div style="position:absolute;left:13%;width:49%;top:0;bottom:0;background:var(--cyfill);border-radius:6px"></div><div style="position:absolute;left:80%;top:-4px;bottom:-4px;width:2px;background:var(--on2)"></div></div>
      <div class="row" style="font-size:${px(12)};color:var(--on2);margin-top:6px"><span>arrivée</span><span class="sp"></span><span>ralentissement au-delà de 80 %</span></div></div>
    <div class="row" style="gap:10px;margin-top:10px">
      <div class="card" style="flex:1"><div class="label">Coût estimé</div><div style="font-size:${px(20)};font-weight:750;margin-top:2px">14,63 €</div><div style="font-size:${px(13)};color:var(--on2)">tarif public</div></div>
      <div class="card" style="flex:1"><div class="label">Disponibilité</div><div class="row" style="gap:6px;margin-top:4px"><span style="width:10px;height:10px;border-radius:5px;border:2px solid var(--on2)"></span><b style="font-size:${px(16)}">Inconnue</b></div><div style="font-size:${px(13)};color:var(--on2)">dernier relevé il y a 9 h</div></div>
    </div>
    <div class="row" style="padding:12px 2px;margin-top:6px;border-bottom:1px solid var(--line);font-size:${px(15)}">${ic('plug', 20, 'var(--on2)')}&nbsp;&nbsp;Connecteurs, accès, horaires<span class="sp"></span>${ic('down', 20, 'var(--on2)')}</div>
    <div class="row" style="gap:10px;margin-top:14px"><div class="btn2" style="height:56px;border-radius:16px;flex:1">${ic('swap', 18)}Remplacer</div><div class="cta" style="flex:1.4">${ic('locate', 20)}Démarrer</div></div>
  </div>` + NAVBAR;
};

// Navigation : bandeau sombre A3 + hiérarchie A2 (« Puis ») + vitesse horizontale A2 + trio énergétique lisible.
function navBanner(dist, unit, road, street, icon, thenIcon, thenTxt) {
  return `<div style="position:absolute;top:36px;left:12px;right:12px;border-radius:20px;overflow:hidden;background:#0B1220;box-shadow:0 0 0 1px rgba(34,211,255,.25),0 10px 24px rgba(0,0,0,.4);color:#fff">
    <div class="row" style="gap:14px;padding:16px 18px 14px">${ic(icon, 54, '#22D3FF')}<div style="flex:1;min-width:0"><div class="row" style="gap:6px;align-items:baseline"><span class="big" style="font-size:${px(40)}">${dist}</span><span style="font-size:${px(20)};font-weight:650;color:#B9C7DA">${unit}</span></div>
      <div class="row" style="gap:8px;margin-top:2px">${road ? `<span style="background:#FBBF24;color:#1A1300;font:800 ${px(13)} RF;padding:2px 7px;border-radius:6px;flex:none">${road}</span>` : ''}<span style="font-size:${px(19)};font-weight:650" class="ellip">${street}</span></div></div></div>
    ${thenTxt ? `<div class="row" style="gap:10px;padding:9px 18px;background:#16233A;font-size:${px(15)};font-weight:650;color:#D7E1EE">Puis ${ic(thenIcon, 22, '#22D3FF')} ${thenTxt}</div>` : ''}
  </div>`;
}
function speedBox(v, lim, bottom) {
  return `<div style="position:absolute;left:14px;bottom:${bottom}px;display:flex;align-items:center;gap:8px;padding:6px 8px 6px 14px;border-radius:18px;background:var(--surf);box-shadow:0 0 0 1px var(--line),0 6px 16px rgba(0,0,0,.25)">
    <div style="text-align:center;line-height:1"><div class="big" style="font-size:${px(30)}">${v}</div><div style="font-size:${px(11)};color:var(--on2);font-weight:700;margin-top:2px">km/h</div></div>
    <div style="width:52px;height:52px;border-radius:26px;background:#fff;border:6px solid #E11D2E;display:flex;align-items:center;justify-content:center;color:#111;font:800 ${px(20)} RF">${lim}</div></div>`;
}
function energyTrio(items) {
  // Trois valeurs immédiatement distinguables : pictogramme distinct + libellé en clair + chiffre.
  return `<div class="row" style="gap:8px;margin-top:12px">${items.map(([kind, v, l]) => `<div style="flex:1;min-width:0;padding:10px 10px;border-radius:14px;background:var(--surf2);${kind === 'next' ? 'box-shadow:0 0 0 1.5px var(--cy)' : ''}">
    <div class="row" style="gap:6px;white-space:nowrap">${kind === 'now' ? BATT(parseInt(v), 18) : kind === 'next' ? HEX(18, '#0B1220', '#22D3FF') : FLAG(18)}<span class="big" style="font-size:${px(21)}">${v}</span></div>
    <div style="font-size:${px(12.5)};color:var(--on2);font-weight:650;margin-top:3px;line-height:1.25;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden">${l}</div></div>`).join('')}</div>`;
}
function navMap(coords, km, zoom, pitch, extra) {
  const L = total(coords); const a = along(coords, km); const ahead = along(coords, km + .25).p;
  const rest = [a.p, ...coords.slice(a.i)], done = [...coords.slice(0, a.i), a.p];
  makeMap({ nav: true, route: line(rest), done: line(done) }, { center: a.p, zoom, pitch, bearing: bearing(a.p, ahead), padding: { top: 440, bottom: 120, left: 0, right: 0 } }, (m) => { addMk(m, carMarker(60), a.p); if (extra) extra(m); });
}

scenes.nav_urban = () => {
  navMap(R.urb, 1.15, 16.9, 58);
  ui.innerHTML = statusBar('08:24', true) + navBanner('250', 'm', null, LONG ? 'Boulevard du Maréchal Alexandre Millerand de Lattre' : 'Rue Jules Barni', 'turnR', 'turnL', 'Rue Gresset, 120 m') + `
  <div class="fab" style="right:14px;top:${H - 336}px">${ic('vol', 22)}</div>
  ${speedBox(38, 50, 252)}
  <div class="sheet" style="min-height:232px;max-height:calc(100% - 110px)">
    <div class="grab" style="margin-bottom:8px"></div>
    <div class="row" style="align-items:baseline;gap:10px"><span class="big" style="font-size:${px(34)};color:var(--en)">08:30</span><span style="font-size:${px(15)};color:var(--on2)">6 min · 2,4 km</span><span class="sp"></span><div class="ib" style="background:var(--surf2)">${ic('overview', 22)}</div></div>
    <div class="row" style="gap:12px;margin-top:10px;padding:12px 14px;border-radius:16px;background:var(--surf2)">${BATT(81, 26)}<div style="flex:1"><div style="font-size:${px(16)};font-weight:700">81 % maintenant · 80 % à l’arrivée</div><div style="font-size:${px(13)};color:var(--on2)">Trajet direct, aucune recharge</div></div></div>
  </div>` + NAVBAR;
};

scenes.nav_highway = () => {
  navMap(R.hw, 9.5, 15.6, 62);
  ui.innerHTML = statusBar('00:45', true) + navBanner('2,4', 'km', 'A 16', LONG ? 'Sortie 21 — Abbeville-Nord, Saint-Riquier, Centre hospitalier' : 'Sortie 21 · Abbeville-Nord', 'exitR', 'turnR', 'D 925, 600 m') + `
  <div class="fab" style="right:14px;top:${H - 410}px">${ic('vol', 22)}</div>
  ${speedBox(118, 130, 322)}
  <div class="sheet" style="min-height:302px;max-height:calc(100% - 110px)">
    <div class="grab" style="margin-bottom:8px"></div>
    <div class="row" style="align-items:baseline;gap:10px"><span class="big" style="font-size:${px(34)};color:var(--en)">15:15</span><span style="font-size:${px(15)};color:var(--on2);white-space:nowrap">10 h 30 · 691 km</span><span class="sp"></span><div class="ib" style="background:var(--surf2)">${ic('overview', 22)}</div></div>
    <div style="margin-top:8px">${strip(RNODES, { noLabels: true, progress: 6 / 697 })}</div>
    ${energyTrio([['now', '92 %', 'Batterie maintenant'], ['next', '15 %', 'à la recharge Lidl · 155 km'], ['end', '16 %', 'à Royan · arrivée']])}
  </div>` + NAVBAR;
};

scenes.charging = () => {
  const c = R.royan[0]; const L = total(c); const p = along(c, 575 / 697 * L).p;
  makeMap({ route: line(c) }, { center: [p[0], p[1] - .003], zoom: 14.6 }, (m) => addMk(m, chargerMk(null, true), p));
  ui.innerHTML = statusBar('13:41') + `${attr(560)}
  <div class="sheet" style="min-height:540px;max-height:calc(100% - 110px)">
    <div class="grab"></div>
    <div class="row" style="gap:12px">${HEX(36, '#0B1220', '#22D3FF')}<div style="flex:1;min-width:0"><div class="label" style="color:var(--cy)">Recharge en cours</div><div style="font-size:${px(18)};font-weight:750" class="ellip">Ionity Portes d’Angers Sud</div></div></div>
    <div style="display:flex;align-items:center;gap:20px;margin-top:16px">
      <div style="position:relative;width:150px;height:150px;flex:none">
        <svg width="150" height="150" viewBox="0 0 150 150"><circle cx="75" cy="75" r="64" fill="none" stroke="var(--surf3)" stroke-width="14"/><circle cx="75" cy="75" r="64" fill="none" stroke="var(--cyfill)" stroke-width="14" stroke-linecap="round" stroke-dasharray="${402 * .38} 402" transform="rotate(-90 75 75)"/><circle cx="75" cy="75" r="64" fill="none" stroke="var(--on)" stroke-width="3" stroke-dasharray="2 400" stroke-dashoffset="${-402 * .68}" transform="rotate(-90 75 75)"/></svg>
        <div style="position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center"><span class="big" style="font-size:${px(40)}">38 %</span><span style="font-size:${px(13)};color:var(--on2)">estimé</span></div>
      </div>
      <div style="flex:1;min-width:0">
        <div class="label">Objectif</div><div style="font-size:${px(24)};font-weight:750">68 %</div>
        <div class="label" style="margin-top:10px">Départ prévu</div><div style="font-size:${px(24)};font-weight:750">13:56</div><div style="font-size:${px(13)};color:var(--on2)">encore ≈ 15 min</div>
      </div>
    </div>
    <div class="row" style="gap:10px;margin-top:14px;padding:12px 14px;border-radius:16px;background:var(--warnBg)">${ic('obd', 22, 'var(--warn)')}<div style="flex:1;font-size:${px(13)};line-height:1.35"><b>Niveau estimé, pas mesuré.</b> Connecte l’adaptateur OBD2 pour suivre le niveau réel de la batterie.</div></div>
    <div class="row" style="gap:10px;margin-top:10px">
      <div class="card" style="flex:1"><div class="label">Puis</div><div style="font-size:${px(16)};font-weight:700">Royan · 16 %</div><div style="font-size:${px(13)};color:var(--on2)">arrivée 15:15</div></div>
      <div class="card" style="flex:1"><div class="label">Coût prévu</div><div style="font-size:${px(16)};font-weight:700">17,05 €</div><div style="font-size:${px(13)};color:var(--on2)">tarif public</div></div>
    </div>
    <div class="row" style="gap:10px;margin-top:14px"><div class="btn2" style="height:56px;border-radius:16px;flex:1">Terminer ici</div><div class="cta" style="flex:1.4">${ic('locate', 20)}Reprendre la route</div></div>
  </div>` + NAVBAR;
};

function topBar(title, sub) { return `<div style="position:absolute;top:32px;left:0;right:0;height:64px;display:flex;align-items:center;gap:6px;padding:0 8px"><div class="ib" style="color:var(--on)">${ic('back', 24)}</div><div><div style="font-size:${px(20)};font-weight:750">${title}</div>${sub ? `<div style="font-size:${px(13)};color:var(--on2)">${sub}</div>` : ''}</div></div>`; }
function listRow(icon, t, s, right) { return `<div class="row" style="gap:14px;padding:13px 0;border-bottom:1px solid var(--line)"><div style="width:40px;height:40px;border-radius:12px;background:var(--surf2);display:flex;align-items:center;justify-content:center;color:var(--cy);flex:none">${icon}</div><div style="flex:1;min-width:0"><div style="font-size:${px(16)};font-weight:650" class="ellip">${t}</div>${s ? `<div style="font-size:${px(13)};color:var(--on2)" class="ellip">${s}</div>` : ''}</div>${right || ic('chev', 20, 'var(--on3)')}</div>`; }
const toggle = (on) => `<div style="width:48px;height:28px;border-radius:14px;background:${on ? 'var(--cyfill)' : 'var(--surf3)'};position:relative;flex:none"><div style="position:absolute;top:3px;left:${on ? 23 : 3}px;width:22px;height:22px;border-radius:11px;background:${on ? '#04101F' : 'var(--on2)'}"></div></div>`;

scenes.garage = () => {
  noMap();
  const cols = ['#E5E7EB', '#111827', '#C81E1E', '#0A72E8', '#F59E0B', '#22D3FF'];
  ui.innerHTML = statusBar('08:12') + topBar('Garage', '2 véhicules') + `
  <div style="position:absolute;top:104px;left:20px;right:20px">
    <div style="border-radius:20px;padding:16px;background:var(--surf2);box-shadow:0 0 0 2px var(--cy)">
      <div class="row" style="gap:12px"><div style="width:52px;height:52px;border-radius:16px;background:#0B1220;color:#22D3FF;display:flex;align-items:center;justify-content:center">${ic('car', 30)}</div><div style="flex:1"><div class="row" style="gap:8px"><b style="font-size:${px(18)}">Peugeot e-208</b><span class="chip" style="height:24px;font-size:12px;padding:0 8px;background:#22D3FF;color:#04101F">actif</span></div><div style="font-size:${px(13)};color:var(--on2)">2020 · 50 kWh (46 utiles) · CCS 100 kW</div></div></div>
      <div class="row" style="gap:8px;margin-top:12px"><div style="flex:1;height:8px;border-radius:4px;background:var(--surf3)"><div style="width:82%;height:100%;border-radius:4px;background:var(--cyfill)"></div></div><b style="font-size:${px(15)}">82 %</b></div>
      <div style="font-size:${px(13)};color:var(--on2);margin-top:4px">Niveau saisi à 07:58 · OBD2 : Vgate iCar Pro, non connecté</div>
    </div>
    <div style="border-radius:20px;padding:14px 16px;margin-top:10px;box-shadow:0 0 0 1px var(--line)" class="row"><div style="width:44px;height:44px;border-radius:14px;background:var(--surf2);color:var(--on2);display:flex;align-items:center;justify-content:center">${ic('car', 26)}</div><div style="flex:1;margin-left:12px"><b style="font-size:${px(16)}">Hyundai Kona</b><div style="font-size:${px(13)};color:var(--on2)">48 kWh · niveau inconnu</div></div><div class="btn2" style="height:40px">Activer</div></div>
    <div class="label" style="margin:22px 0 10px">Véhicule sur la carte</div>
    <div class="row" style="gap:10px">
      <div style="flex:1;border-radius:16px;padding:12px;box-shadow:0 0 0 2px var(--cy);text-align:center;background:var(--surf2)"><svg width="64" height="64" viewBox="0 0 64 64"><ellipse cx="32" cy="50" rx="18" ry="5" fill="rgba(0,0,0,.25)"/><rect x="18" y="10" width="28" height="42" rx="11" fill="${cols[3]}"/><rect x="21" y="17" width="22" height="9" rx="3" fill="#0B1220" opacity=".75"/><rect x="21" y="38" width="22" height="7" rx="3" fill="#0B1220" opacity=".6"/></svg><div style="font-size:${px(14)};font-weight:700">Voiture miniature</div></div>
      <div style="flex:1;border-radius:16px;padding:12px;box-shadow:0 0 0 1px var(--line);text-align:center">${carMarker(64)}<div style="font-size:${px(14)};font-weight:700">Chevron classique</div></div>
    </div>
    <div class="label" style="margin:18px 0 10px">Couleur</div>
    <div class="row" style="gap:12px">${cols.map((c, i) => `<div style="width:40px;height:40px;border-radius:20px;background:${c};box-shadow:0 0 0 ${i === 3 ? 3 : 1}px ${i === 3 ? 'var(--cy)' : 'var(--line)'}, inset 0 0 0 ${i === 3 ? 3 : 0}px var(--bgapp)"></div>`).join('')}</div>
    <div class="btn2" style="width:100%;margin-top:22px;height:52px">+ Ajouter un véhicule</div>
  </div>` + NAVBAR;
};

scenes.settings = () => {
  noMap();
  const grp = (t, rows) => `<div class="label" style="margin:18px 0 4px">${t}</div>${rows.join('')}`;
  ui.innerHTML = statusBar('08:12') + topBar('Réglages') + `
  <div style="position:absolute;top:96px;left:20px;right:20px">
    ${grp('Conduite', [listRow(ic('car', 22), 'Véhicules et garage', 'e-208 actif · OBD2'), listRow(ic('bolt', 22), 'Réserves de batterie', 'Bornes 10 % · destination 15 %'), listRow(ic('vol', 22), 'Guidage vocal', 'Voix système · français')])}
    ${grp('Carte', [listRow(ic('palette', 22), 'Thème', 'Automatique (jour / nuit)'),
      listRow(ic('bolt', 22), 'Couleur d’énergie sur le tracé', 'Expérimental · suit tes réserves et l’incertitude', toggle(true)),
      listRow(ic('eye', 22), 'Perspective en navigation', 'Inclinaison et zoom selon la vitesse', toggle(true)),
      listRow(ic('dl', 22), 'Cartes hors ligne', '3 régions · 412 Mo')])}
    ${grp('Confidentialité', [listRow(ic('obd', 22), 'Données de test', 'Désactivé')])}
    <div style="font-size:${px(13)};color:var(--on2);margin-top:16px;line-height:1.4">Données cartographiques © OpenStreetMap et Organic Maps</div>
  </div>` + NAVBAR;
};

scenes.maps = () => {
  noMap();
  const reg = (n, s, st) => listRow(ic('pin', 22), n, s, st === 'ok' ? `<span style="color:var(--en)">${ic('check', 22)}</span>` : st === 'dl' ? `<div style="width:36px;height:36px;border-radius:18px;background:conic-gradient(var(--cyfill) 0 62%, var(--surf3) 62% 100%);display:flex;align-items:center;justify-content:center"><div style="width:28px;height:28px;border-radius:14px;background:var(--bgapp);display:flex;align-items:center;justify-content:center;font-size:10px;font-weight:700">62%</div></div>` : `<div class="ib" style="background:var(--surf2);color:var(--cy)">${ic('dl', 22)}</div>`);
  ui.innerHTML = statusBar('08:12') + topBar('Cartes hors ligne', '412 Mo utilisés · 38 Go libres') + `
  <div style="position:absolute;top:104px;left:20px;right:20px">
    <div style="border-radius:20px;padding:16px;background:#0B1220;color:#EEF3F9;box-shadow:0 0 0 1px rgba(34,211,255,.3)">
      <div class="row" style="gap:10px">${HEX(28, '#0B1220', '#22D3FF')}<b style="font-size:${px(17)}">Pour ton trajet vers Royan</b></div>
      <div style="font-size:${px(14)};color:#B9C7DA;margin-top:6px;line-height:1.4">7 régions traversées · 486 Mo · conseillé avant de partir (zones sans réseau).</div>
      <div class="row" style="gap:10px;margin-top:12px"><div class="cta" style="height:48px;background:#22D3FF;color:#04101F">${ic('dl', 20, '#04101F')}Tout télécharger</div></div>
    </div>
    <div class="label" style="margin:20px 0 4px">Téléchargées</div>
    ${reg('Somme', '42 Mo · à jour', 'ok')}${reg('Pas-de-Calais', '83 Mo · à jour', 'ok')}
    <div class="label" style="margin:18px 0 4px">En cours</div>
    ${reg('Haute-Normandie', '99 Mo · 62 %', 'dl')}
    <div class="label" style="margin:18px 0 4px">Autour de toi</div>
    ${reg('Nord', '53 Mo', 'no')}${reg('Oise', '56 Mo', 'no')}
  </div>` + NAVBAR;
};

// Android Auto : la carte est notre surface (SurfaceCallback), le reste = modèle NavigationTemplate (couleurs et mise en page imposées).
scenes.aa = () => {
  const c = R.hw; const a = along(c, 9.5); const ahead = along(c, 9.75).p;
  const rest = [a.p, ...c.slice(a.i)];
  makeMap({ nav: true, route: line(rest) }, { center: a.p, zoom: 15.2, pitch: 50, bearing: bearing(a.p, ahead), padding: { top: 140, bottom: 0, left: 360, right: 0 } }, (m) => addMk(m, carMarker(52), a.p));
  const tpl = T === 'night' ? { card: '#1F1F1F', on: '#FFFFFF', on2: '#BDBDBD' } : { card: '#FFFFFF', on: '#000000', on2: '#5F6368' };
  ui.innerHTML = `
  <div style="position:absolute;left:0;top:0;bottom:0;width:72px;background:#000;display:flex;flex-direction:column;align-items:center;justify-content:space-between;padding:16px 0;color:#fff;font-size:14px"><span>00:45</span><div style="width:40px;height:40px;border-radius:20px;background:#333"></div><div style="width:40px;height:40px;border-radius:20px;background:#333"></div><div style="width:40px;height:40px;border-radius:20px;background:#333"></div></div>
  <div style="position:absolute;left:88px;top:16px;width:300px;border-radius:16px;overflow:hidden;background:${tpl.card};color:${tpl.on};box-shadow:0 6px 18px rgba(0,0,0,.35)">
    <div class="row" style="gap:12px;padding:14px 16px">${ic('exitR', 48, tpl.on)}<div style="min-width:0"><div style="font-size:30px;font-weight:700">2,4 km</div><div style="font-size:18px" class="ellip">Sortie 21 · Abbeville-Nord</div></div></div>
    <div class="row" style="gap:8px;padding:8px 16px;border-top:1px solid rgba(128,128,128,.25);font-size:15px;color:${tpl.on2}">Puis ${ic('turnR', 20, tpl.on2)} D 925</div>
  </div>
  <div style="position:absolute;left:88px;bottom:16px;width:300px;border-radius:16px;background:${tpl.card};color:${tpl.on};padding:12px 16px;box-shadow:0 6px 18px rgba(0,0,0,.35)"><div class="row" style="gap:14px;font-size:20px;font-weight:700"><span>15:15</span><span style="color:${tpl.on2};font-weight:500;font-size:17px">10 h 30 · 691 km</span></div><div style="font-size:15px;color:${tpl.on2};margin-top:2px">Prochaine recharge : Lidl, 155 km · 15 %</div></div>
  <div style="position:absolute;right:16px;top:16px;display:flex;flex-direction:column;gap:10px">${['vol', 'overview', 'bolt'].map(n => `<div style="width:56px;height:56px;border-radius:28px;background:${tpl.card};color:${tpl.on};display:flex;align-items:center;justify-content:center;box-shadow:0 4px 12px rgba(0,0,0,.3)">${ic(n, 26, tpl.on)}</div>`).join('')}</div>
  <div class="note" style="bottom:2px">MAQUETTE Android Auto · ${T === 'day' ? 'jour' : 'nuit'} · cartes et boutons = modèles de l’hôte (NavigationTemplate) ; seule la carte est dessinée par VoltNav</div>`;
};

(scenes[S] || scenes.nav_urban)();
if (S !== 'aa') ui.insertAdjacentHTML('beforeend', NOTE);
