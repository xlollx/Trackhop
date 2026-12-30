// Rebuilds the README's iPhone banner (docs/store/trackhop-for-iphone.webp, the sister of get-trackhop-bridge.png) and the
// picture of the site's one (docs/assets/iphone-alpha.webp) from a real screenshot. Run: node build.mjs [screenshot]
// The screen has a plain edge of ours: no drawing of Apple's phone, no Apple logo, no App Store badge.
import path from 'path'; import fs from 'fs'; import {fileURLToPath} from 'url'; import {createRequire} from 'module'; import {execFileSync} from 'child_process';
const docs = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const shot = path.resolve(process.argv[2] || path.join(docs, 'ios/sync.jpg'));
const src = 'data:image/jpeg;base64,' + fs.readFileSync(shot).toString('base64');
const html = `<!doctype html><meta charset=utf-8><style>
*{box-sizing:border-box;margin:0}body{background:transparent;font-family:Inter,sans-serif}
.b{position:relative;width:1200px;height:240px;border-radius:52px;overflow:hidden;background:linear-gradient(90deg,#4f2ed8,#7434e4 41%,#d62976);color:#fff}
.s{position:absolute;left:44px;top:26px;width:190px;height:240px;border:5px solid #0b0c0e;border-radius:28px 28px 0 0;background:url(${src}) top/100% no-repeat}
h1{position:absolute;left:272px;top:50px;font-size:76px;line-height:1;font-weight:700;letter-spacing:-.02em;white-space:nowrap}
p{position:absolute;left:274px;top:144px;font-size:40px;line-height:1;font-weight:500;color:#ffffffe6}
svg{position:absolute;right:68px;top:90px;width:60px;height:60px;fill:none;stroke:#fff;stroke-width:9;stroke-linecap:round;stroke-linejoin:round}
</style><div class=b><div class=s></div><h1>Trackhop for iPhone</h1><p>Alpha · testers wanted</p><svg viewBox="0 0 60 60"><path d="M6 30h48M32 8l22 22-22 22"/></svg></div>`;
const require = createRequire(import.meta.url);
let pw; try { pw = require('playwright'); } catch { pw = createRequire('/usr/local/lib/node_modules/')('playwright'); }
const b = await pw.chromium.launch(), pg = await b.newPage({viewport: {width: 1200, height: 240}});
await pg.setContent(html);
await pg.evaluate(() => document.fonts.ready);
const banner = await pg.locator('.b').screenshot({omitBackground: true});
await b.close();
execFileSync('python3', ['-c', `import io, sys
from PIL import Image
Image.open(io.BytesIO(sys.stdin.buffer.read())).save(sys.argv[3], quality=90, method=6)
im = Image.open(sys.argv[1]).convert('RGB'); w = im.width
im.crop((0, 0, w, w * 330 // 264)).resize((264, 330), Image.LANCZOS).save(sys.argv[2], quality=82, method=6)`,
  shot, path.join(docs, 'assets/iphone-alpha.webp'), path.join(docs, 'store/trackhop-for-iphone.webp')], {input: banner});
