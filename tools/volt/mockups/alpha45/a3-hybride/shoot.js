// node shoot.js out_dir "scene:theme[:w:h:fs:extra]" ...
const { chromium } = require('playwright');
const http = require('http'), fs = require('fs'), path = require('path');
const root = __dirname;
const srv = http.createServer((q, r) => { const p = path.join(root, decodeURIComponent(q.url.split('?')[0])); fs.readFile(p, (e, d) => { if (e) { r.writeHead(404); r.end(); return; } const t = p.endsWith('.js') ? 'text/javascript' : p.endsWith('.css') ? 'text/css' : p.endsWith('.woff2') ? 'font/woff2' : p.endsWith('.png') ? 'image/png' : 'text/html'; r.writeHead(200, { 'content-type': t }); r.end(d); }); }).listen(8766);
(async () => {
  const [out, ...list] = process.argv.slice(2);
  fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  for (const item of list) {
    const [s, t, w, h, fsc, extra, name] = item.split(':');
    const W = s === 'aa' ? 800 : parseInt(w || 412), H = s === 'aa' ? 480 : parseInt(h || 915);
    const p = await b.newPage({ viewport: { width: W, height: H }, deviceScaleFactor: s === 'aa' ? 2 : 3 });
    p.on('pageerror', e => console.log('ERR', item, e.message));
    await p.goto(`http://localhost:8766/screen.html?s=${s}&t=${t}&w=${W}&h=${H}&fs=${fsc || 1}${extra ? '&' + extra.replace(/,/g, '&') : ''}`);
    try { await p.waitForFunction(() => document.title === 'READY', null, { timeout: 90000 }); } catch (e) { console.log('TIMEOUT', item); }
    await p.waitForTimeout(600);
    await p.screenshot({ path: path.join(out, name || `${s}-${t === 'day' ? 'jour' : 'nuit'}.png`) });
    console.log('ok', item); await p.close();
  }
  await b.close(); srv.close();
})();
