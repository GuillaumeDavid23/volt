// VoltNav Alpha 4.5 — palettes cartographiques des trois directions (maquettes).
// Chaque palette correspond à des variables de data/styles/*/colors.mapcss + constantes de route (style.mapcss).
window.PAL = {
  A1: {
    day:   { bg:'#EDECE8', water:'#C8D5DD', park:'#E2E5DB', forest:'#DCE0D4', res:'#E6E4DF', bld:'#DAD7D1',
             minor:'#FFFFFF', minorC:'#D8D5CF', sec:'#FFFFFF', secC:'#C9C5BE', pri:'#FFFFFF', priC:'#BDB8AF', mw:'#FFFFFF', mwC:'#A9A399',
             label:'#4E4B46', labelMinor:'#7A766F', halo:'#EDECE8', place:'#2A2824',
             route:'#2456E0', routeC:'#FFFFFF', routeHi:null, alt:'#8E99AE', altC:'#FFFFFF', boundary:'#B9B4AA' },
    night: { bg:'#0F1012', water:'#18212A', park:'#121619', forest:'#111518', res:'#141518', bld:'#1A1B1E',
             minor:'#24262A', minorC:'#0A0B0C', sec:'#2C2F34', secC:'#0A0B0C', pri:'#34383E', priC:'#0A0B0C', mw:'#41454C', mwC:'#0A0B0C',
             label:'#9A9DA3', labelMinor:'#6E7177', halo:'#0F1012', place:'#C9CBD0',
             route:'#6F9BFF', routeC:'#08090B', routeHi:null, alt:'#5B6272', altC:'#08090B', boundary:'#3A3D43' }
  },
  A2: {
    day:   { bg:'#F1F3F6', water:'#A9D0F2', park:'#D3EAD0', forest:'#C9E3C6', res:'#EAEDF1', bld:'#DFE3E9',
             minor:'#FFFFFF', minorC:'#D5DBE3', sec:'#FFFFFF', secC:'#C6CED9', pri:'#FFF3D6', priC:'#E3C680', mw:'#FFCF66', mwC:'#D29A2A',
             label:'#36404C', labelMinor:'#5F6A78', halo:'#FFFFFF', place:'#1F2630',
             route:'#1677F2', routeC:'#0A3F8F', routeHi:'#7CC0FF', alt:'#8FB4E6', altC:'#4E6F9E', boundary:'#B7A9C9' },
    night: { bg:'#0E1828', water:'#0A2440', park:'#0F2420', forest:'#0E211D', res:'#132034', bld:'#1A2841',
             minor:'#24344F', minorC:'#0A1322', sec:'#2E405F', secC:'#0A1322', pri:'#3B4F73', priC:'#0A1322', mw:'#5D73A3', mwC:'#0A1322',
             label:'#A9B7CC', labelMinor:'#7D8CA3', halo:'#0E1828', place:'#DCE5F2',
             route:'#3FA2FF', routeC:'#04101F', routeHi:'#A6D7FF', alt:'#4A6A99', altC:'#04101F', boundary:'#3E4A66' }
  },
  A3: {
    day:   { bg:'#E9EFF6', water:'#B7D1E8', park:'#DAE7E1', forest:'#D2E1DA', res:'#E3E9F0', bld:'#D6DEE8',
             minor:'#FFFFFF', minorC:'#C9D3DF', sec:'#FFFFFF', secC:'#B5C1D1', pri:'#F7FAFE', priC:'#9CAEC4', mw:'#DCE6F3', mwC:'#6F84A1',
             label:'#1E2A3D', labelMinor:'#4E5D74', halo:'#E9EFF6', place:'#0B1220',
             route:'#0A72E8', routeC:'#0B1220', routeHi:'#00C8FF', alt:'#9AAAC2', altC:'#0B1220', boundary:'#A3B1C7', energy:true },
    night: { bg:'#0B1220', water:'#0A1A2E', park:'#0D1A1E', forest:'#0C181C', res:'#0F182A', bld:'#152036',
             minor:'#1B2740', minorC:'#060B14', sec:'#233150', secC:'#060B14', pri:'#2C3C5E', priC:'#060B14', mw:'#3A4E78', mwC:'#060B14',
             label:'#8FA2BF', labelMinor:'#62748F', halo:'#0B1220', place:'#E4ECF7',
             route:'#00C8FF', routeC:'#04101F', routeHi:'#B8F1FF', alt:'#3B4E70', altC:'#04101F', boundary:'#2B3A57', energy:true }
  }
};

window.buildStyle = function (p, opts) {
  const roadW = (base) => ['interpolate', ['exponential', 1.6], ['zoom'], 6, base * 0.25, 10, base * 0.7, 14, base * 2.2, 17, base * 6, 19, base * 14];
  const cls = (list) => ['match', ['get', 'class'], list, true, false];
  const L = [];
  L.push({ id: 'bg', type: 'background', paint: { 'background-color': p.bg } });
  L.push({ id: 'landuse-res', type: 'fill', source: 'omt', 'source-layer': 'landuse', filter: cls(['residential', 'suburb', 'neighbourhood', 'commercial', 'industrial', 'retail']), paint: { 'fill-color': p.res } });
  L.push({ id: 'park', type: 'fill', source: 'omt', 'source-layer': 'park', paint: { 'fill-color': p.park } });
  L.push({ id: 'forest', type: 'fill', source: 'omt', 'source-layer': 'landcover', filter: cls(['wood', 'forest', 'grass']), paint: { 'fill-color': p.forest, 'fill-opacity': ['interpolate', ['linear'], ['zoom'], 6, 0.5, 12, 0.8] } });
  L.push({ id: 'water', type: 'fill', source: 'omt', 'source-layer': 'water', paint: { 'fill-color': p.water } });
  L.push({ id: 'waterway', type: 'line', source: 'omt', 'source-layer': 'waterway', minzoom: 9, paint: { 'line-color': p.water, 'line-width': ['interpolate', ['linear'], ['zoom'], 9, 0.6, 15, 2.5] } });
  L.push({ id: 'building', type: 'fill', source: 'omt', 'source-layer': 'building', minzoom: 14, paint: { 'fill-color': p.bld, 'fill-opacity': ['interpolate', ['linear'], ['zoom'], 14, 0, 15.5, 1] } });
  L.push({ id: 'boundary', type: 'line', source: 'omt', 'source-layer': 'boundary', filter: ['<=', ['get', 'admin_level'], 6], paint: { 'line-color': p.boundary, 'line-width': 0.8, 'line-dasharray': [3, 2] } });
  // routes : casings puis remplissages, du moins important au plus important
  const tiers = [
    ['minor', ['minor', 'service', 'track'], p.minor, p.minorC, 1.0, 12],
    ['sec', ['secondary', 'tertiary'], p.sec, p.secC, 1.6, 8],
    ['pri', ['primary', 'trunk'], p.pri, p.priC, 2.2, 6],
    ['mw', ['motorway'], p.mw, p.mwC, 2.8, 5]
  ];
  for (const [id, c, fill, cas, w, mz] of tiers)
    L.push({ id: id + '-c', type: 'line', source: 'omt', 'source-layer': 'transportation', minzoom: mz, filter: cls(c), layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': cas, 'line-width': roadW(w + 0.8) } });
  for (const [id, c, fill, cas, w, mz] of tiers)
    L.push({ id: id, type: 'line', source: 'omt', 'source-layer': 'transportation', minzoom: mz, filter: cls(c), layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': fill, 'line-width': roadW(w) } });
  // itinéraires
  L.push({ id: 'alt-c', type: 'line', source: 'alt', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.altC, 'line-width': 9, 'line-opacity': 0.9 } });
  L.push({ id: 'alt', type: 'line', source: 'alt', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.alt, 'line-width': 6 } });
  if (p.energy) L.push({ id: 'route-halo', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.routeHi, 'line-width': opts.nav ? 26 : 16, 'line-opacity': 0.18 } });
  L.push({ id: 'route-c', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.routeC, 'line-width': opts.nav ? 20 : 11 } });
  const routePaint = { 'line-color': p.route, 'line-width': opts.nav ? 15 : 7.5 };
  if (p.energy && opts.gradient) { delete routePaint['line-color']; routePaint['line-gradient'] = opts.gradient; }
  L.push({ id: 'route', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: routePaint });
  if (p.routeHi && !p.energy) L.push({ id: 'route-hi', type: 'line', source: 'route', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': p.routeHi, 'line-width': opts.nav ? 3 : 1.6, 'line-opacity': 0.85 } });
  L.push({ id: 'done', type: 'line', source: 'done', layout: { 'line-cap': 'round' }, paint: { 'line-color': p.labelMinor, 'line-width': opts.nav ? 12 : 6, 'line-opacity': 0.5 } });
  // libellés
  const font = ['Noto Sans Regular'], bold = ['Noto Sans Bold'];
  L.push({ id: 'road-label', type: 'symbol', source: 'omt', 'source-layer': 'transportation_name', minzoom: 12.5, filter: cls(['primary', 'secondary', 'tertiary', 'minor', 'trunk']),
    layout: { 'symbol-placement': 'line', 'text-field': ['get', 'name'], 'text-font': font, 'text-size': ['interpolate', ['linear'], ['zoom'], 13, 11, 17, 15], 'text-letter-spacing': 0.02 },
    paint: { 'text-color': p.labelMinor, 'text-halo-color': p.halo, 'text-halo-width': 1.6 } });
  L.push({ id: 'road-ref', type: 'symbol', source: 'omt', 'source-layer': 'transportation_name', minzoom: 8, filter: ['all', ['has', 'ref'], cls(['motorway', 'trunk', 'primary'])],
    layout: { 'symbol-placement': 'line', 'symbol-spacing': 400, 'text-field': ['get', 'ref'], 'text-font': bold, 'text-size': 11, 'text-rotation-alignment': 'viewport' },
    paint: { 'text-color': p.label, 'text-halo-color': p.halo, 'text-halo-width': 2 } });
  L.push({ id: 'place-minor', type: 'symbol', source: 'omt', 'source-layer': 'place', filter: cls(['village', 'hamlet', 'suburb']), minzoom: 10,
    layout: { 'text-field': ['get', 'name'], 'text-font': font, 'text-size': ['interpolate', ['linear'], ['zoom'], 10, 11, 15, 14] },
    paint: { 'text-color': p.labelMinor, 'text-halo-color': p.halo, 'text-halo-width': 1.6 } });
  L.push({ id: 'place-town', type: 'symbol', source: 'omt', 'source-layer': 'place', filter: cls(['town', 'city']),
    layout: { 'text-field': ['get', 'name'], 'text-font': bold, 'text-size': ['interpolate', ['linear'], ['zoom'], 6, 11, 12, 16] },
    paint: { 'text-color': p.place, 'text-halo-color': p.halo, 'text-halo-width': 2 } });
  return {
    version: 8, glyphs: 'https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf',
    sources: {
      omt: { type: 'vector', url: 'https://tiles.openfreemap.org/planet' },
      route: { type: 'geojson', data: opts.route, lineMetrics: true },
      alt: { type: 'geojson', data: opts.alt || { type: 'FeatureCollection', features: [] } },
      done: { type: 'geojson', data: opts.done || { type: 'FeatureCollection', features: [] } }
    },
    layers: L
  };
};
