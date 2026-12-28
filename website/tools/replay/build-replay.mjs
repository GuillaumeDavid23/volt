// Turns a guidance replay recorded in the app (tools/volt-e2e: one line per GPS fix with the app's own guidance state)
// into the small JSON the home page plays. Nothing is computed: positions and guidance texts are the app's.
//   node tools/replay/build-replay.mjs <drive.tsv> <path.json> <out.json> "<label>" "<build>" [<alternative.path.json>]
// The optional last file is another route the app proposed for the same trip (drawn by the route comparison).
// The first kilometres are dropped so the public trace starts on the road, not at a doorstep.
import { readFileSync, writeFileSync } from 'node:fs';

const [tsv, pathFile, out, label, build, altFile] = process.argv.slice(2);
const SKIP_M = 3000; // start of the public trace, metres after the real start
const FRAMES = 240;
const r5 = (v) => Math.round(v * 1e5) / 1e5;

const rows = readFileSync(tsv, 'utf8').trim().split('\n').map((l) => l.split('\t')).map(([, , lat, lon, js]) => ({ lat: +lat, lon: +lon, s: JSON.parse(js) }))
  .filter((r) => r.s.state === 'navigating' && r.s.turn);
const total = rows[0].s.left_m;
const kept = rows.filter((r) => total - r.s.left_m >= SKIP_M);
// The run includes detours made on purpose (missed exit, restart): keep fixes where the remaining distance goes down.
const mono = [];
for (const r of kept) if (!mono.length || r.s.left_m <= mono[mono.length - 1].s.left_m) mono.push(r);
const step = Math.max(1, Math.floor(mono.length / FRAMES));
const frames = mono.filter((_, i) => i % step === 0 || i === mono.length - 1).map((r) => [
  r5(r.lon), r5(r.lat), Math.round(r.s.left_m / 100) / 10, Math.round(r.s.left_s / 60), r.s.turn, r.s.turn_m,
  (r.s.next || r.s.street || '').trim(), r.s.limit_mps > 0 ? Math.round(r.s.limit_mps * 3.6) : null, r.s.lanes || 0, r.s.junction ? 1 : 0,
]);

// Route line: the engine's path, from the first public fix on, thinned to ~500 original vertices.
const path = JSON.parse(readFileSync(pathFile, 'utf8')).map(([lat, lon]) => [lon, lat]);
const f0 = frames[0];
let start = 0, best = Infinity;
path.forEach(([lon, lat], i) => { const d = Math.hypot(lon - f0[0], (lat - f0[1]) * 1.5); if (d < best) { best = d; start = i; } });
const line = path.slice(start);
const k = Math.max(1, Math.floor(line.length / 500));
const geometry = line.filter((_, i) => i % k === 0 || i === line.length - 1).map(([lon, lat]) => [r5(lon), r5(lat)]);

// Alternative route: same privacy cut (metres along its own line), same thinning.
let alt;
if (altFile) {
  const a = JSON.parse(readFileSync(altFile, 'utf8')).map(([lat, lon]) => [lon, lat]);
  let m = 0, from = 0;
  for (let i = 1; i < a.length && m < SKIP_M; i++) { m += Math.hypot((a[i][0] - a[i - 1][0]) * 71500, (a[i][1] - a[i - 1][1]) * 111200); from = i; }
  const cut = a.slice(from);
  const ka = Math.max(1, Math.floor(cut.length / 500));
  alt = cut.filter((_, i) => i % ka === 0 || i === cut.length - 1).map(([lon, lat]) => [r5(lon), r5(lat)]);
}

writeFileSync(out, JSON.stringify({
  label, build, note: 'Rejeu de guidage enregistré dans l’application sur émulateur : positions simulées, consignes de l’application.',
  fields: ['lon', 'lat', 'leftKm', 'leftMin', 'turn', 'turnM', 'text', 'limitKmh', 'lanes', 'junction'],
  geometry, alt, frames,
}));
console.log(`${frames.length} frames, ${geometry.length} vertices, ${(JSON.stringify({ geometry, frames }).length / 1024).toFixed(1)} kB`);
