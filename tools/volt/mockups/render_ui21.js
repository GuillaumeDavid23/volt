// Renders ui21.html: one PNG per phone and one board per theme. Usage: node render_ui21.js <html> <outdir>
const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const [html, out] = process.argv.slice(2);
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 2200, height: 1000 }, deviceScaleFactor: 2 });
  await page.goto('file://' + path.resolve(html));
  for (const el of await page.$$('.phone, .board')) {
    const id = await el.getAttribute('id');
    await el.screenshot({ path: path.join(out, id + '.png') });
  }
  await browser.close();
})();
