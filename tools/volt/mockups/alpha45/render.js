const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1400, height: 1000 }, deviceScaleFactor: 2 });
  await p.goto('file:///tmp/mock/index.html');
  await p.waitForTimeout(500);
  const scenes = await p.$$('.scene');
  let i = 1;
  for (const s of scenes) { await s.screenshot({ path: `/tmp/mock/out/s${String(i).padStart(2,'0')}.png` }); i++; }
  await b.close();
})();
