// Rasterizes one SVG page to a PNG of exactly <width> x <height> CSS px at device scale 1, in the preinstalled Chromium.
// Called by build.py; fonts come from @font-face rules that build.py writes into the page (the app's bundled fonts).
// CommonJS on purpose: require() honours NODE_PATH, where a global Playwright lives; ESM import would not.
// Usage: node scripts/store_assets/render.cjs <page.html> <out.png> <width> <height>
const { chromium } = require('playwright');
const { pathToFileURL } = require('url');

(async () => {
  const [, , page, out, w, h] = process.argv;
  const width = Number(w);
  const height = Number(h);
  const browser = await chromium.launch();
  try {
    const tab = await browser.newPage({ viewport: { width, height }, deviceScaleFactor: 1 });
    await tab.goto(pathToFileURL(page).href);
    await tab.evaluate(() => document.fonts.ready);
    await tab.screenshot({ path: out, clip: { x: 0, y: 0, width, height } });
  } finally {
    await browser.close();
  }
})().catch((e) => {
  console.error(e);
  process.exit(1);
});
