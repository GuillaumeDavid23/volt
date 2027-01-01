// Writes the two pictures of the Google Play listing: node docs/volt/play/render.cjs (Playwright and Chromium).
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const here = (f) => path.join(__dirname, f);
(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1024, height: 500 } });
  await page.goto('file://' + here('feature.html'));
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: here('feature-1024x500.png') });

  // Google asks for an icon in 32 bits: a screenshot drops the alpha channel of an opaque page, a canvas keeps it.
  const svg = 'data:image/svg+xml;base64,' + fs.readFileSync(here('icon.svg')).toString('base64');
  const png = await page.evaluate(async (src) => {
    const image = new Image();
    image.src = src;
    await image.decode();
    const canvas = Object.assign(document.createElement('canvas'), { width: 512, height: 512 });
    canvas.getContext('2d').drawImage(image, 0, 0);
    return canvas.toDataURL('image/png').split(',')[1];
  }, svg);
  fs.writeFileSync(here('../../../android/app/ic_launcher-playstore.png'), Buffer.from(png, 'base64'));
  await browser.close();
})();
