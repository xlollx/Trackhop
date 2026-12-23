// Renders demo-src/index.html frame by frame (1280x720) into a directory.
// Usage: NODE_PATH=$(npm root -g) node render.js OUTDIR [FPS] [SECONDS]
const { chromium } = require('playwright');
const path = require('path');
const fs = require('fs');
(async () => {
  const out = process.argv[2], fps = +(process.argv[3] || 10), secs = +(process.argv[4] || 36);
  fs.mkdirSync(out, { recursive: true });
  const b = await chromium.launch({ executablePath: process.env.CHROME || undefined, args: ['--no-sandbox'] });
  const p = await b.newPage({ viewport: { width: 1280, height: 720 } });
  await p.goto('file://' + path.resolve(__dirname, 'index.html'));
  await p.evaluate(() => document.fonts.ready);
  await p.waitForLoadState('load');
  const n = fps * secs;
  for (let i = 0; i < n; i++) {
    await p.evaluate(t => setT(t), i / fps + 0.45);
    await p.screenshot({ path: path.join(out, `f${String(i).padStart(4, '0')}.png`) });
  }
  await b.close();
})();
