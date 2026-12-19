// VoltNav place links: https://volt.hexoria.fr/l/#<lat>,<lon>[,<zoom>[,<name>]]
// Same rules as the app (libs/ge0 geo::ParseVoltNavLink). The destination lives in the fragment only:
// browsers never send it to the server, and this module never sends it anywhere either.

export interface PlaceLink {
  lat: number;
  lon: number;
  /** 1..20, 16 when missing or invalid (as in the app). */
  zoom: number;
  /** Decoded name, cut at 200 UTF-8 bytes on a character boundary; '' when absent. */
  name: string;
}

const MAX_NAME_BYTES = 200;
const DEFAULT_ZOOM = 16;
const MAX_ZOOM = 20;
// Plain decimal numbers only (what the app's strings::to_double accepts in practice), no hex, no "Infinity".
const NUMBER = /^[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?$/;

function num(s: string | undefined): number | null {
  if (s == null || !NUMBER.test(s)) return null;
  const v = Number(s);
  return Number.isFinite(v) ? v : null;
}

function cutUtf8(s: string, maxBytes: number): string {
  const bytes = new TextEncoder().encode(s);
  if (bytes.length <= maxBytes) return s;
  let cut = maxBytes;
  while (cut > 0 && (bytes[cut]! & 0xc0) === 0x80) cut--;
  return new TextDecoder().decode(bytes.subarray(0, cut));
}

function decodeName(raw: string): string {
  // The app decodes %XX and '+'; a malformed escape is kept as typed rather than dropping the whole link.
  try {
    return decodeURIComponent(raw.replace(/\+/g, ' '));
  } catch {
    return raw;
  }
}

/** Parses the fragment (with or without its leading '#'). Returns null when the link is not a valid place. */
export function parsePlaceFragment(fragment: string): PlaceLink | null {
  const f = fragment.startsWith('#') ? fragment.slice(1) : fragment;
  // Name = the rest of the fragment, even with an unencoded comma.
  const fields: string[] = [];
  let rest = f;
  for (;;) {
    const comma = fields.length === 3 ? -1 : rest.indexOf(',');
    fields.push(comma < 0 ? rest : rest.slice(0, comma));
    if (comma < 0) break;
    rest = rest.slice(comma + 1);
  }
  if (fields.length < 2) return null;
  const lat = num(fields[0]);
  const lon = num(fields[1]);
  if (lat == null || lon == null || lat < -90 || lat > 90 || lon < -180 || lon > 180) return null;
  let zoom = DEFAULT_ZOOM;
  if (fields.length > 2) {
    const z = num(fields[2]);
    zoom = z != null && z >= 1 ? Math.min(z, MAX_ZOOM) : DEFAULT_ZOOM;
  }
  const name = fields.length > 3 ? cutUtf8(decodeName(fields[3]!), MAX_NAME_BYTES) : '';
  return { lat, lon, zoom, name };
}

/** Coordinates as shown and put in the fallback links (6 decimals ≈ 0.1 m). */
export function fmtCoord(v: number): string {
  return String(Math.round(v * 1e6) / 1e6);
}

/** Fallback links built locally. Opening one is the user's choice; nothing is fetched by the page. */
export function fallbackLinks(p: PlaceLink): { osm: string; geo: string; intent: string } {
  const lat = fmtCoord(p.lat);
  const lon = fmtCoord(p.lon);
  const z = Math.min(19, Math.max(1, Math.round(p.zoom)));
  const osm = `https://www.openstreetmap.org/?mlat=${lat}&mlon=${lon}#map=${z}/${lat}/${lon}`;
  // geo: label in parentheses; the characters that would end the label or the URI are escaped.
  const label = p.name ? `(${encodeURIComponent(p.name).replace(/\(/g, '%28').replace(/\)/g, '%29')})` : '';
  const geo = `geo:${lat},${lon}?q=${lat},${lon}${label}`;
  // Android: same geo: target, handed to VoltNav only (a fragment link to the same page would not leave Chrome).
  const intent = `intent:${geo.slice(4)}#Intent;scheme=geo;package=fr.hexoria.volt;end`;
  return { osm, geo, intent };
}
