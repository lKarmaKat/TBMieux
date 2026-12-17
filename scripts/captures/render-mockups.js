// Rend les maquettes HTML de specs/ en PNG (Chromium sans écran, clair et sombre) : specs/captures/maquettes/<maquette>-<n>-<theme>.png
// Usage : node scripts/captures/render-mockups.js   (Playwright et Chromium doivent être installés : voir specs/06 §Captures)
const { chromium } = require('playwright');
const path = require('path');
const fs = require('fs');

const root = path.resolve(__dirname, '../..');
const out = path.join(root, 'specs/captures/maquettes');
const MOCKUPS = [
  'specs/carte/maquette-volet-carte.html',
  'specs/trajets/maquette-parcours.html',
  'specs/lignes/maquette-grille-lignes.html',
];

(async () => {
  fs.mkdirSync(out, { recursive: true });
  const browser = await chromium.launch(process.env.CHROMIUM ? { executablePath: process.env.CHROMIUM } : {});
  for (const file of MOCKUPS) {
    const name = path.basename(file, '.html');
    for (const theme of ['light', 'dark']) {
      const ctx = await browser.newContext({ viewport: { width: 500, height: 1000 }, deviceScaleFactor: 3, colorScheme: theme });
      const page = await ctx.newPage();
      await page.goto('file://' + path.join(root, file));
      await page.evaluate((t) => { document.documentElement.dataset.theme = t; }, theme);
      // Une capture par « téléphone » (les pages de la maquette des trajets sont des .phone masqués les uns après les autres).
      const count = await page.locator('.phone').count();
      for (let i = 0; i < count; i++) {
        await page.evaluate((k) => {
          document.querySelectorAll('.phone').forEach((p, j) => { p.hidden = j !== k; });
        }, i);
        await page.locator('.phone').nth(i).screenshot({ path: path.join(out, `${name}-${i + 1}-${theme}.png`) });
      }
      await ctx.close();
    }
  }
  await browser.close();
})();
