const { chromium } = require('playwright');
const http = require('http'), fs = require('fs'), path = require('path');
const root = '/tmp/maprender';
const srv = http.createServer((q, r) => { const p = path.join(root, decodeURIComponent(q.url.split('?')[0])); fs.readFile(p, (e, d) => { if (e) { r.writeHead(404); r.end(); return; } const t = p.endsWith('.js') ? 'text/javascript' : p.endsWith('.css') ? 'text/css' : p.endsWith('.woff2') ? 'font/woff2' : 'text/html'; r.writeHead(200, { 'content-type': t }); r.end(d); }); }).listen(8765);
(async () => {
  const list = process.argv.slice(2);
  const b = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  for (const item of list) {
    const [d, t, s] = item.split(':');
    const p = await b.newPage({ viewport: { width: 412, height: 915 }, deviceScaleFactor: 3 });
    p.on('pageerror', e => console.log('ERR', item, e.message));
    await p.goto(`http://localhost:8765/screen.html?d=${d}&t=${t}&s=${s}`);
    try { await p.waitForFunction(() => document.title === 'READY', null, { timeout: 90000 }); } catch (e) { console.log('TIMEOUT', item); }
    await p.waitForTimeout(800);
    fs.mkdirSync('/tmp/maprender/out', { recursive: true });
    await p.screenshot({ path: `/tmp/maprender/out/${d}-${s}-${t}.png` });
    console.log('ok', item);
    await p.close();
  }
  await b.close(); srv.close();
})();
