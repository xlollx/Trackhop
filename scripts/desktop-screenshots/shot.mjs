// Six Desktop/Docker pages at 1280x800 @2x -> raw-<name>.png in the current directory.
import {createRequire} from 'module';
let pw; try { pw = createRequire(import.meta.url)('playwright'); } catch { pw = createRequire('/usr/local/lib/node_modules/')('playwright'); }
const base = process.argv[2] || 'http://localhost:18777';
const b = await pw.chromium.launch();
const pg = await b.newPage({viewport:{width:1280,height:800},deviceScaleFactor:2});
const pages = {syncs:'/', review:'/syncs/j1/review/r1', radio:'/syncs/j7', stats:'/tools/statistics', services:'/connectors', tools:'/tools'};
for (const [k,u] of Object.entries(pages)) { await pg.goto(base+u); await pg.waitForTimeout(800); await pg.screenshot({path:`raw-${k}.png`}); }
await b.close();
