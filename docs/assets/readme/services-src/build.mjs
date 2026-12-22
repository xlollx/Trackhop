// Rebuilds ../services.webp (and .png) from services.json. Run: node build.mjs
// Marks are the app's own (ServiceMarks.kt, Simple Icons CC0); services without one get the app's lettered circle.
import fs from 'fs'; import path from 'path'; import {fileURLToPath} from 'url';
import {createRequire} from 'module';
const here = path.dirname(fileURLToPath(import.meta.url));
const repo = path.resolve(here, '../../../..');
const ks = fs.readFileSync(path.join(repo, 'android/core/src/main/kotlin/com/xlollx/songport/providers/ServiceMarks.kt'), 'utf8');
const P = {};
for (const m of ks.matchAll(/(?:private )?const val (\w+) = "([^"]+)"/g)) P[m[1]] = m[2];
const map = {spotify:'SPOTIFY',apple:'APPLE_MUSIC',ytm:'YOUTUBE_MUSIC',tidal:'TIDAL',deezer:'DEEZER',soundcloud:'SOUNDCLOUD',netease:'NETEASE',jellyfin:'JELLYFIN',emby:'EMBY',plex:'PLEX',lastfm:'LASTFM',shazam:'SHAZAM'};
const icons = {
 cloud:'M19.35 10.04C18.67 6.59 15.64 4 12 4 9.11 4 6.6 5.64 5.35 8.04 2.34 8.36 0 10.91 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96z',
 dns:'M20 13H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1v-6c0-.55-.45-1-1-1zM7 19c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zM20 3H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1V4c0-.55-.45-1-1-1zM7 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z',
 folder:'M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z',
 chart:'M5 9.2h3V19H5zM10.6 5h2.8v14h-2.8zm5.6 8H19v6h-2.8z',
 radio:'M3.24 6.15C2.51 6.43 2 7.17 2 8v12c0 1.1.89 2 2 2h16c1.11 0 2-.9 2-2V8c0-1.1-.89-2-2-2H8.3l8.26-3.34L15.88 1 3.24 6.15zM7 20c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm13-8h-2v-2h-2v2H4V8h16v4z'};
const data = JSON.parse(fs.readFileSync(path.join(here, 'services.json'), 'utf8'));
const esc = s => s.replace(/&/g,'&amp;').replace(/</g,'&lt;');
const lum = h => { const [r,g,b]=[0,2,4].map(i=>parseInt(h.substr(i,2),16)/255); return .2126*r+.7152*g+.0722*b; };
let total = 0, counts = {};
const tile = ([name,col,mk]) => {
  const fg = lum(col) > .45 ? '#1c1b22' : '#fff';
  let inner; const [k,v] = [mk[0], mk.slice(2)];
  if (k==='g') { if(!P[map[v]]) throw new Error('no mark '+v); inner = `<svg viewBox="0 0 24 24" width="30" height="30"><path fill="${fg}" d="${P[map[v]]}"/></svg>`; }
  else if (k==='i') inner = `<svg viewBox="0 0 24 24" width="30" height="30"><path fill="${fg}" d="${icons[v]}"/></svg>`;
  else inner = `<span style="color:${fg}">${esc(v)}</span>`;
  return `<div class="t"><div class="c" style="background:#${col}">${inner}</div><div class="n">${esc(name)}</div></div>`;
};
const body = data.groups.map(g => { counts[g.title]=g.items.length; total+=g.items.length;
  return `<h2>${esc(g.title)}</h2><div class="g">${g.items.map(tile).join('')}</div>`; }).join('');
const html = `<!doctype html><meta charset=utf-8><style>
body{margin:0;background:transparent;font-family:Inter,"Segoe UI",system-ui,sans-serif}
.card{width:1200px;box-sizing:border-box;background:#fbf8f3;border:1px solid #e6dfd3;border-radius:28px;padding:36px 44px 30px}
h2{font-size:15px;letter-spacing:.12em;text-transform:uppercase;color:#7a6f60;margin:22px 0 14px;font-weight:700}
h2:first-child{margin-top:0}
.g{display:grid;grid-template-columns:repeat(10,1fr);gap:18px 6px}
.t{display:flex;flex-direction:column;align-items:center;text-align:center}
.c{width:64px;height:64px;border-radius:50%;display:flex;align-items:center;justify-content:center;font-weight:700;font-size:28px;box-shadow:0 2px 6px #0002}
.n{margin-top:8px;font-size:13px;line-height:1.2;color:#2a2620;font-weight:600;max-width:110px}
</style><div class="card" id="card">${body}</div>`;
fs.writeFileSync(path.join(here, 'services.html'), html);
const require = createRequire(import.meta.url);
let pw; try { pw = require('playwright'); } catch { pw = createRequire('/usr/local/lib/node_modules/')('playwright'); }
const b = await pw.chromium.launch(); const pg = await b.newPage({viewport:{width:1200,height:800},deviceScaleFactor:2});
await pg.goto('file://' + path.join(here, 'services.html'));
const el = await pg.$('#card');
const out = path.join(here, '..', 'services');
await el.screenshot({path: out + ".png", omitBackground: true});
await b.close();
const {execSync} = await import('child_process');
try { execSync(`cwebp -q 88 "${out}.png" -o "${out}.webp"`); } catch { execSync(`python3 -c "from PIL import Image;Image.open('${out}.png').save('${out}.webp',quality=88)"`); }
fs.unlinkSync(out + ".png");
console.log(JSON.stringify({total, counts}));
