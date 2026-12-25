// Hopback's story on a page: the cards of hopback-cards.js one at a time (tap, arrow keys, swipe), a progress
// line with a small record hopping along it, "See all" side by side, and each card saved or shared as a PNG.
// The label (the last card) is drawn here on a canvas, 9:16 and 1:1, light or dark in a colour chosen under it:
// what is seen is what is saved. The 9:16 label is also made as a short looping video of its record turning
// (MediaRecorder: MP4 where the browser records it, else WebM), where the browser can record a canvas.
// Shared by the site's /hopback and the page of Trackhop Desktop and Docker (a copy, the same bytes, in
// server/src/main/resources/hopback/). It makes no request but for the cover pictures already on the page.
//
// mount(box, model, options) takes the Hopback as a model:
//   year, span ("All time": printed where the year would be), listening (plays, not a library), what ("The last 12 months of your plays on Last.fm"), from (the
//   eyebrow), periodLine ("Last.fm · last 12 months"), source {name, mark, color}, plays, minutes, songs,
//   artists, hours, days, share (of the No. 1), age, bornIn, topArtists [{name, count, unit, cover, song}],
//   topSongs [{title, artist, plays, cover}], decades [{decade, percent}], discoveries [names], newest and
//   oldest {title, artist, year}, covers [urls].
// options: strings (in place of EN's), lang, num (writes a number), sample (read the covers' colours: only
// for pictures of the page's own address), onMode (told "story" or "all").
import { cards, EN, say, heading, labelLines, rpm, dominant, look, inkColour, INKS, trackLines, tidy, VIDEO, videoFrames, videoAngle, videoAt, recordable, videoName,
  TAPES, offersTape, tapeChoice, shownTape, tapeSongs, tapeText, reelAngles, handwritten, fitSong, fitText, SITE, SITE_SHORT } from './hopback-cards.js';
import { WORDMARK, WM_BOX } from './hopback-wordmark.js';

const ICONS = {
  prev: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M15 5l-7 7 7 7"/></svg>',
  next: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 5l7 7-7 7"/></svg>',
  save: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 4v11M7 11l5 5 5-5M5 20h14"/></svg>',
  share: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 15V4M8 8l4-4 4 4"/><path d="M5 12v7a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-7"/></svg>',
  grid: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/></svg>',
  story: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="7" y="3" width="10" height="18" rx="2"/></svg>',
  sun: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/></svg>',
  moon: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"/></svg>',
  video: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="6" width="13" height="12" rx="2"/><path d="M16 10.5l5-3v9l-5-3"/></svg>',
  close: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>',
  record: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="3"/><path d="M12 6.2a5.8 5.8 0 0 1 5.3 3.4"/></svg>',
  tape: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2.5" y="5" width="19" height="14" rx="2"/><circle cx="8.5" cy="11" r="2"/><circle cx="15.5" cy="11" r="2"/><path d="M10.5 11h3"/><path d="M7 19l1.5-3h7l1.5 3"/></svg>',
};
const DISP = '"Hopback Outfit", Outfit, system-ui, sans-serif';
const escAttr = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

// Safari before 16 has no roundRect, and the cassette is drawn with it: the same shape from arcs (one radius, as used here).
for (const C of [globalThis.CanvasRenderingContext2D, globalThis.Path2D]) {
  if (C && !C.prototype.roundRect) C.prototype.roundRect = function (x, y, w, h, r) {
    const k = Math.min(r || 0, w / 2, h / 2);
    this.moveTo(x + k, y);
    this.arcTo(x + w, y, x + w, y + h, k); this.arcTo(x + w, y + h, x, y + h, k);
    this.arcTo(x, y + h, x, y, k); this.arcTo(x, y, x + w, y, k);
    this.closePath();
  };
}

// ---------------------------------------------------------------- the label, on a canvas

function wordmarkOn(c, kind, x, y, height, color) {
  const p = WORDMARK[kind], k = height / WM_BOX.h;
  c.save();
  c.translate(x, y); c.scale(k, k);
  c.fillStyle = color;
  for (const d of [p.h, p.o, p.p, p.back]) c.fill(new Path2D(d), 'evenodd');
  c.restore();
  return WM_BOX.w * k;
}
function font(c, weight, size) { c.font = weight + ' ' + size + 'px ' + DISP; }
/** [t] cut with an ellipsis to [width]. */
function fit(c, t, width) {
  if (c.measureText(t).width <= width) return t;
  let lo = 0, hi = t.length;
  while (lo < hi) { const mid = (lo + hi + 1) >> 1; if (c.measureText(t.slice(0, mid).trimEnd() + '…').width <= width) lo = mid; else hi = mid - 1; }
  return t.slice(0, lo).trimEnd() + '…';
}
function spaced(c, t, x, y, spacing) {
  if ('letterSpacing' in c) { c.letterSpacing = spacing + 'px'; c.fillText(t, x, y); c.letterSpacing = '0px'; return; }
  c.fillText(t.split('').join(' '), x, y);
}
/** [head] and the site in capitals for a record's rim: trackhop.org/hopback where it fits in [room], else trackhop.org (the font set). */
function rimPrint(c, head, spacing, room) {
  const long = head + SITE.toUpperCase();
  const w = [...long].reduce((a, ch) => a + c.measureText(ch).width + spacing, 0);
  return w <= room ? long : head + SITE_SHORT.toUpperCase();
}
/** Text along a circle of radius [r] round (cx, cy): over the top ([top]) or under the bottom. */
function arcText(c, t, cx, cy, r, top, spacing) {
  const widths = [...t].map((ch) => c.measureText(ch).width + spacing);
  const total = widths.reduce((a, b) => a + b, 0) - spacing;
  let a = (top ? -Math.PI / 2 : Math.PI / 2) + (top ? -1 : 1) * total / 2 / r;
  c.save(); c.textAlign = 'center'; c.textBaseline = 'alphabetic';
  [...t].forEach((ch, i) => {
    const w = widths[i] - spacing, mid = a + (top ? 1 : -1) * w / 2 / r;
    c.save();
    c.translate(cx + r * Math.cos(mid), cy + r * Math.sin(mid));
    c.rotate(mid + (top ? Math.PI / 2 : -Math.PI / 2));
    c.fillText(ch, 0, top ? 0 : c.measureText('M').width * 0.72);
    c.restore();
    a += (top ? 1 : -1) * widths[i] / r;
  });
  c.restore();
}
function record(c, cx, cy, r, light) {
  c.save();
  c.shadowColor = light ? 'rgba(60,40,20,.22)' : 'rgba(0,0,0,.55)'; c.shadowBlur = r * 0.12; c.shadowOffsetY = r * 0.05;
  c.beginPath(); c.arc(cx, cy, r, 0, 2 * Math.PI); c.fillStyle = light ? '#F3F3F1' : '#17171a'; c.fill();
  c.restore();
  const step = r / 59.2;
  c.lineWidth = step * 0.47; c.strokeStyle = light ? '#E3E2DD' : '#0b0b0d';
  for (let k = r - step; k > r * 0.3; k -= step) { c.beginPath(); c.arc(cx, cy, k, 0, 2 * Math.PI); c.stroke(); }
  c.lineWidth = Math.max(1, r / 300); c.strokeStyle = light ? 'rgba(20,20,22,.08)' : 'rgba(255,255,255,.07)';
  c.beginPath(); c.arc(cx, cy, r, 0, 2 * Math.PI); c.stroke();
  if (c.createConicGradient) {
    const g = c.createConicGradient(-Math.PI / 2 + 25 * Math.PI / 180, cx, cy);
    const hi = light ? 'rgba(255,255,255,.85)' : 'rgba(255,255,255,.13)', hi2 = light ? 'rgba(255,255,255,.7)' : 'rgba(255,255,255,.09)', z = 'rgba(255,255,255,0)';
    [[0, z], [28 / 360, hi], [62 / 360, z], [180 / 360, z], [208 / 360, hi2], [242 / 360, z], [1, z]].forEach(([o, col]) => g.addColorStop(o, col));
    c.beginPath(); c.arc(cx, cy, r, 0, 2 * Math.PI); c.fillStyle = g; c.fill();
  }
}

let iconImage = null;
function appIcon() {
  if (iconImage) return iconImage;
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256"><defs><linearGradient id="ib" gradientUnits="userSpaceOnUse" x1="128" y1="256" x2="128" y2="0" gradientTransform="rotate(12 128 128)"><stop offset=".42" stop-color="#000"/><stop offset=".74" stop-color="#400000"/><stop offset=".765" stop-color="#421aff"/><stop offset=".82" stop-color="#59ffff"/><stop offset="1" stop-color="#fff"/></linearGradient><clipPath id="ic"><rect width="256" height="256" rx="61"/></clipPath></defs><g clip-path="url(#ic)"><rect x="-40" y="-40" width="336" height="336" fill="url(#ib)"/><circle cx="112" cy="136" r="80" fill="rgba(255,255,255,.14)" stroke="rgba(255,255,255,.55)" stroke-width="2.5"/><circle cx="112" cy="136" r="31" fill="rgba(255,255,255,.20)"/><path d="M 112.00 86.00 A 50 50 0 1 1 63.94 122.22" fill="none" stroke="#fff" stroke-width="10" stroke-linecap="round"/><path d="M 51.85 120.83 L 68.62 105.88 L 74.92 127.45 Z" fill="#fff"/><circle cx="204" cy="44" r="17" fill="rgba(255,255,255,.18)" stroke="#fff" stroke-width="4"/><path d="M 204 44 L 204 113.6 L 153.0 164.7" fill="none" stroke="#fff" stroke-width="12" stroke-linecap="round" stroke-linejoin="round"/><rect x="141.0" y="156.7" width="24" height="16" rx="4" transform="rotate(-45 153.0 164.7)" fill="#fff"/><ellipse cx="108" cy="147" rx="13.5" ry="11" transform="rotate(-20 108 147)" fill="#fff"/><rect x="116.0" y="114" width="6.4" height="33" rx="3.2" fill="#fff"/><path d="M 116.0 115 C 127.2 117 136.2 126 132.2 140 C 130.2 133 124.2 129 116.0 128 Z" fill="#fff"/></g></svg>';
  iconImage = new Promise((resolve) => {
    const img = new Image();
    img.onload = () => resolve(img); img.onerror = () => resolve(null);
    img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
  });
  return iconImage;
}

/** [hex] darkened by [k] (0..1) towards black. */
function shade(hex, k) {
  const v = parseInt(hex.slice(1), 16), f = (x) => Math.round(x * (1 - k)).toString(16).padStart(2, '0');
  return '#' + f(v >> 16) + f((v >> 8) & 255) + f(v & 255);
}
/** The ground of a cut: the paper (light) or the night (dark), with its soft light at (gx, gy). */
function ground(c, W, H, dark, gx, gy, gr) {
  if (dark) {
    const bg = c.createLinearGradient(0, 0, 0, H); bg.addColorStop(0, '#151517'); bg.addColorStop(1, '#09090A');
    c.fillStyle = bg; c.fillRect(0, 0, W, H);
  } else { c.fillStyle = '#F3EFE7'; c.fillRect(0, 0, W, H); }
  const g = c.createRadialGradient(gx, gy, 0, gx, gy, gr);
  g.addColorStop(0, dark ? '#1d1b1c' : '#FBF8F2'); g.addColorStop(0.7, dark ? 'rgba(29,27,28,0)' : 'rgba(251,248,242,0)');
  c.fillStyle = g; c.fillRect(0, 0, W, H);
}

/**
 * The label: the year printed as a record label, the top five as its tracklist. 1080 × 1920 (with the story apps'
 * own bars kept free at the top and the bottom) or 1080 × 1080; on a light ground (white vinyl) or a dark one (black
 * vinyl), the label in one of INKS ([lk], as look() makes it): the same picture is shown and saved.
 */
export async function drawLabel(canvas, m, S = EN, num = (n) => n.toLocaleString('en'), square = false, lk = look()) {
  const icon = await appIcon();
  paintLabel(canvas, m, S, num, square, lk, icon);
}

/**
 * The label drawn now ([icon] loaded). [part]: 'all'; 'ground', the 9:16 cut with its record bare (no label); 'label',
 * the 9:16 label alone, turned by [rotation] degrees, drawn over what the canvas holds (a video's frame on its ground).
 */
function paintLabel(canvas, m, S, num, square, lk, icon, part = 'all', rotation = 0) {
  const W = 1080, H = square ? 1080 : 1920;
  if (part !== 'label') { canvas.width = W; canvas.height = H; }
  const c = canvas.getContext('2d');
  const dark = !!lk.dark, label = inkColour(lk.ink);
  const ink = dark ? '#F5F2EC' : '#17161A', muted = dark ? 'rgba(245,242,236,.78)' : '#55524C';
  const year = m.year != null ? String(m.year) : '', span = m.span || year || 'hopback';
  const speed = rpm(m.age);
  const names = (m.topArtists || []).slice(0, 5).map((a) => a.name);
  const lines = labelLines(m, S, num);
  const head = heading(m, S);
  const hole = (cx, cy) => {
    c.beginPath(); c.arc(cx, cy, 10.5, 0, 2 * Math.PI); c.fillStyle = dark ? '#0a0a0b' : '#F3EFE7'; c.fill();
    c.lineWidth = 4.5; c.strokeStyle = dark ? 'rgba(255,255,255,.35)' : shade(label, 0.25); c.stroke();
  };
  // The year (or the span) in the middle of the label, smaller where it is wider than [room].
  const spanLine = (size, room, x, y) => {
    const f = fitText(span, room, size, size / 2, (t, s) => { font(c, 700, s); return c.measureText(t).width; });
    font(c, 700, f.size); c.fillText(f.text, x, y);
  };
  c.textBaseline = 'alphabetic';
  if (!square) {
    const cx = 540, cy = 846, r = 444;
    if (part !== 'label') {
      ground(c, W, H, dark, W / 2, 0, H * 0.6 / 0.7);
      wordmarkOn(c, dark ? 'd' : 'l', 72, 270, 78, ink);
      font(c, 600, 45); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(head, W - 72, 328); c.textAlign = 'left';
      record(c, cx, cy, r, !dark);
    }
    if (part !== 'ground') storyLabel(cx, cy, r);
    if (part === 'label') return;
    c.textAlign = 'center';
    let y = 1376;
    if (lines[0]) { font(c, 600, 46.5); c.fillStyle = ink; c.fillText(fit(c, lines[0], W - 144), W / 2, y); y += 54; }
    if (lines[1]) { c.font = '400 40.5px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif'; c.fillStyle = muted; c.fillText(fit(c, lines[1], W - 144), W / 2, y); y += 50; }
    font(c, 600, 39); c.fillStyle = ink;
    const site = SITE, sw = c.measureText(site).width, iw = 66, total = iw + 24 + sw;
    if (icon) c.drawImage(icon, W / 2 - total / 2, y - 18, iw, iw);
    c.textAlign = 'left'; c.fillText(site, W / 2 - total / 2 + iw + 24, y + 28);
    return;
  }
  /** The 9:16 label on the record ([r] round [cx], [cy]), turned by [rotation], and the spindle hole. */
  function storyLabel(cx, cy, r) {
    c.save();
    if (rotation) { c.translate(cx, cy); c.rotate(rotation * Math.PI / 180); c.translate(-cx, -cy); }
    c.textBaseline = 'alphabetic';
    const lr = r * 0.72, k = (2 * lr) / 220;
    c.beginPath(); c.arc(cx, cy, lr, 0, 2 * Math.PI); c.fillStyle = label; c.fill();
    c.save(); c.translate(cx - 110 * k, cy - 110 * k); c.scale(k, k);
    c.fillStyle = '#f6e3e7'; c.strokeStyle = 'rgba(246,227,231,.5)'; c.lineWidth = 0.8;
    c.beginPath(); c.arc(110, 110, 104, 0, 2 * Math.PI); c.stroke();
    font(c, 700, 10.5); arcText(c, S.label_records, 110, 110, 88, true, 2.6);
    font(c, 500, 7.4); arcText(c, rimPrint(c, '℗ ' + (year || new Date().getFullYear()) + ' · ', 1.3, Math.PI * 97 * 0.62), 110, 110, 97, false, 1.3);
    c.textAlign = 'center';
    font(c, 500, 9); spaced(c, 'HOPBACK', 110, 56, 2);
    spanLine(23, 130, 110, 80);
    font(c, 700, 7.5); spaced(c, S.label_side, 40, 106, 1.2); font(c, 700, 16); c.fillText('A', 40, 123);
    if (speed) { font(c, 700, 7.5); spaced(c, speed, 180, 106, 1.2); font(c, 500, 7.5); spaced(c, S.label_rpm, 180, 118, 1.2); }
    // The tracklist inside the label's safe circle, clear of the rim's print and the hole (trackLines).
    c.textAlign = 'left';
    const width = (text, size) => {
      const sp = text.indexOf(' ');
      font(c, 700, size); const a = c.measureText(text.slice(0, sp)).width;
      font(c, 500, size); return a + c.measureText(text.slice(sp)).width;
    };
    for (const t of trackLines(names, 110, width)) {
      const sp = t.text.indexOf(' '), x = 110 - width(t.text, t.size) / 2, y = 110 + t.y;
      font(c, 700, t.size); c.fillText(t.text.slice(0, sp), x, y);
      const nw = c.measureText(t.text.slice(0, sp)).width;
      font(c, 500, t.size); c.fillText(t.text.slice(sp), x + nw, y);
    }
    c.restore();
    c.restore();
    hole(cx, cy);
  }
  // 1:1: the record on the left, the top five beside it.
  ground(c, W, H, dark, 216, 324, 760 / 0.7);
  wordmarkOn(c, dark ? 'd' : 'l', 66, 60, 60, ink);
  font(c, 600, 39); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(head, W - 66, 108); c.textAlign = 'left';
  const cx = 342, cy = 504, r = 294;
  record(c, cx, cy, r, !dark);
  const lr = r * 0.52, k = (2 * lr) / 100;
  c.beginPath(); c.arc(cx, cy, lr, 0, 2 * Math.PI); c.fillStyle = label; c.fill();
  c.save(); c.translate(cx - 50 * k, cy - 50 * k); c.scale(k, k); c.fillStyle = '#f6e3e7';
  font(c, 700, 8.6); arcText(c, S.label_records, 50, 50, 37, true, 1.4);
  c.textAlign = 'center'; spanLine(15, 59, 50, 72);
  font(c, 600, 7.2); spaced(c, S.label_side + ' A' + (speed ? ' · ' + speed : ''), 50, 84, 1.2);
  c.restore();
  hole(cx, cy);
  c.textAlign = 'left';
  names.forEach((name, i) => {
    const y = 252 + i * 72, x = 678, w = W - 54 - x;
    font(c, 600, 40.5); c.fillStyle = dark ? '#E9C27A' : label; c.fillText(String(i + 1), x, y + 48);
    font(c, 500, 40.5); c.fillStyle = ink; c.fillText(fit(c, name, w - 44), x + 44, y + 48);
    if (i < names.length - 1) { c.fillStyle = dark ? 'rgba(245,242,236,.1)' : 'rgba(23,22,26,.1)'; c.fillRect(x, y + 71, w, 3); }
  });
  font(c, 600, 40.5); c.fillStyle = ink;
  if (lines[0]) c.fillText(fit(c, lines[0], W - 132 - 120), 66, H - 120);
  c.font = '400 36px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif'; c.fillStyle = muted;
  const second = [lines[1], m.source && m.source.name].filter(Boolean).join(' · ');
  if (second) c.fillText(fit(c, second, W - 132 - 120), 66, H - 66);
  if (icon) c.drawImage(icon, W - 66 - 90, H - 60 - 90, 90, 90);
  font(c, 600, 30); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(SITE, W - 66, H - 60 - 90 - 24); c.textAlign = 'left';
}

// ---------------------------------------------------------------- the cassette, on a canvas

const HAND = '"Hopback Caveat", ' + DISP;
const CREAM = '#F6E3E7';
/** A text in sheet units: [size] and [weight], [em] of letter spacing, in Outfit or ([hand]) Caveat. */
function say2(c, t, x, y, size, weight, color, align = 'left', em = 0, hand = false, alpha = 1) {
  c.font = (hand ? 600 : weight) + ' ' + size + 'px ' + (hand ? HAND : DISP);
  c.fillStyle = color; c.textAlign = align; c.globalAlpha = alpha;
  if (em && 'letterSpacing' in c) { c.letterSpacing = (em * size).toFixed(2) + 'px'; c.fillText(t, x, y); c.letterSpacing = '0px'; }
  else c.fillText(t, x, y);
  c.globalAlpha = 1;
}
function measure(c, t, size, weight, em = 0, hand = false) {
  c.font = (hand ? 600 : weight) + ' ' + size + 'px ' + (hand ? HAND : DISP);
  return c.measureText(t).width + (em ? em * size * Array.from(t).length : 0);
}
/** A soft shadow under a rounded box, drawn as rings of ink: the same on every browser (and as the app draws it). */
function shadowBox(c, x, y, w, h, r, blur, dy, color, alpha) {
  c.save(); c.fillStyle = color;
  for (let i = 6; i >= 1; i--) {
    const g = (blur * i) / 6;
    c.globalAlpha = alpha / 6;
    c.beginPath(); c.roundRect(x - g / 2, y + dy - g / 2, w + g, h + g, r + g / 2); c.fill();
  }
  c.restore();
}

const TAPE_HUBS = [289, 715], TAPE_RMIN = 80, TAPE_RMAX = 199.5;
/** The tape's two packs for [p] (0: all on the left reel, 1: all on the right), the tape's area kept. */
function packRadii(p) {
  const total = TAPE_RMAX * TAPE_RMAX + TAPE_RMIN * TAPE_RMIN;
  const r = Math.sqrt(TAPE_RMIN * TAPE_RMIN + p * (TAPE_RMAX * TAPE_RMAX - TAPE_RMIN * TAPE_RMIN));
  return [Math.sqrt(total - r * r), r];
}
/** A reel's hub, turned by [ang]: a cream ring and six spokes, nothing else that shows the turn (reelAngles). */
function hub(c, cx, cy, ang) {
  c.beginPath(); c.arc(cx, cy, 70, 0, 2 * Math.PI); c.fillStyle = '#ECE7DD'; c.fill();
  c.lineWidth = 2; c.strokeStyle = 'rgba(0,0,0,.25)'; c.stroke();
  c.beginPath(); c.arc(cx, cy, 47, 0, 2 * Math.PI); c.fillStyle = '#19191C'; c.fill();
  c.fillStyle = '#ECE7DD';
  for (let k = 0; k < 6; k++) {
    c.save(); c.translate(cx, cy); c.rotate(((ang + k * 60) * Math.PI) / 180);
    c.beginPath(); c.roundRect(-7, -47, 14, 19, 2); c.fill(); c.restore();
  }
}
function pack(c, cx, cy, r) {
  c.beginPath(); c.arc(cx, cy, r, 0, 2 * Math.PI); c.fillStyle = '#5A3E30'; c.fill();
  c.strokeStyle = 'rgba(255,226,190,.07)'; c.lineWidth = 2;
  for (let q = 78; q < r - 4; q += 14) { c.beginPath(); c.arc(cx, cy, q, 0, 2 * Math.PI); c.stroke(); }
  c.strokeStyle = 'rgba(255,226,190,.22)'; c.lineWidth = 3; c.beginPath(); c.arc(cx, cy, r, 0, 2 * Math.PI); c.stroke();
}
/**
 * A cassette 1004 × [o.H] units, [w] wide at ([x], [y]): its shell ('smoke', clear; 'black'), the label in [o.fill] with
 * the hub holes and the window cut out, [o.inner] drawn on it (in the cassette's units), the reels turned by [o.angles].
 */
function cassette(c, x, y, w, o) {
  const H = o.H, hubY = H - 243, lb = hubY + 100, clear = o.shell === 'smoke', light = !!o.light;
  const [rL, rR] = packRadii(o.p == null ? 0.5 : o.p), [aL, aR] = o.angles || [0, 0];
  const shellFill = clear ? (light ? 'rgba(23,22,26,.07)' : 'rgba(255,255,255,.07)') : '#1C1B1F';
  const shellStroke = clear ? (light ? 'rgba(23,22,26,.32)' : 'rgba(255,255,255,.32)') : '#000';
  const holes = () => {
    const p = new Path2D();
    p.arc(TAPE_HUBS[0], hubY, 78, 0, 2 * Math.PI); p.closePath();
    p.roundRect(380, hubY - 52, 244, 104, 10);
    p.moveTo(TAPE_HUBS[1] + 78, hubY); p.arc(TAPE_HUBS[1], hubY, 78, 0, 2 * Math.PI); p.closePath();
    return p;
  };
  const sheen = () => {
    const g = c.createLinearGradient(0, 0, 1004, H);
    g.addColorStop(0, 'rgba(255,255,255,.16)'); g.addColorStop(0.45, 'rgba(255,255,255,.02)'); g.addColorStop(1, 'rgba(255,255,255,.08)');
    return g;
  };
  c.save(); c.translate(x, y); c.scale(w / 1004, w / 1004);
  c.beginPath(); c.roundRect(0, 0, 1004, H, 36); c.fillStyle = shellFill; c.fill(); c.lineWidth = 4; c.strokeStyle = shellStroke; c.stroke();
  if (!clear) { c.beginPath(); c.roundRect(14, 14, 976, H - 28, 26); c.lineWidth = 3; c.strokeStyle = 'rgba(255,255,255,.06)'; c.stroke(); }
  // Inside: the packs, the tape round the guides, the hubs (seen through the clear shell, or through the holes).
  c.save();
  if (clear) { c.beginPath(); c.roundRect(6, 6, 992, H - 12, 30); c.clip(); } else { c.clip(holes()); c.fillStyle = '#0E0E10'; c.fillRect(0, 0, 1004, H); }
  pack(c, TAPE_HUBS[0], hubY, rL); pack(c, TAPE_HUBS[1], hubY, rR);
  c.beginPath(); c.moveTo(TAPE_HUBS[0] - rL * 0.8, hubY + rL * 0.6); c.lineTo(118, H - 66); c.lineTo(886, H - 66); c.lineTo(TAPE_HUBS[1] + rR * 0.8, hubY + rR * 0.6);
  c.strokeStyle = '#3B2A22'; c.lineWidth = 5; c.stroke();
  c.fillStyle = '#D8D2C6';
  for (const gx of [118, 886]) { c.beginPath(); c.arc(gx, H - 66, 16, 0, 2 * Math.PI); c.fill(); }
  hub(c, TAPE_HUBS[0], hubY, aL); hub(c, TAPE_HUBS[1], hubY, aR);
  c.restore();
  if (clear) { c.beginPath(); c.roundRect(0, 0, 1004, H, 36); c.fillStyle = sheen(); c.fill(); }
  // The label, the holes cut out.
  const label = new Path2D();
  label.moveTo(76, 26); label.lineTo(928, 26); label.arcTo(954, 26, 954, 52, 26); label.lineTo(954, lb - 20); label.arcTo(954, lb, 934, lb, 20);
  label.lineTo(70, lb); label.arcTo(50, lb, 50, lb - 20, 20); label.lineTo(50, 52); label.arcTo(50, 26, 76, 26, 26); label.closePath();
  label.addPath(holes());
  c.fillStyle = o.fill; c.fill(label, 'evenodd');
  if (o.inner) { c.save(); o.inner(c, H, hubY); c.restore(); }
  c.lineWidth = 4; c.strokeStyle = 'rgba(0,0,0,.35)'; c.stroke(holes());
  c.save(); c.globalAlpha = 0.7; c.fillStyle = sheen(); c.beginPath(); c.roundRect(380, hubY - 52, 244, 104, 10); c.fill(); c.restore();
  // The bottom: the head's opening, its holes, the screws.
  const top = H - 150;
  c.beginPath(); c.moveTo(206, H - 2); c.lineTo(258, top); c.lineTo(746, top); c.lineTo(798, H - 2);
  c.fillStyle = clear ? (light ? 'rgba(23,22,26,.06)' : 'rgba(255,255,255,.08)') : '#232227'; c.fill(); c.lineWidth = 3; c.strokeStyle = shellStroke; c.stroke();
  const dark = clear ? 'rgba(0,0,0,.35)' : '#0C0C0E';
  c.fillStyle = dark;
  for (const [hx, hw] of [[300, 46], [420, 56], [528, 56], [658, 46]]) { c.beginPath(); c.roundRect(hx, H - 30, hw, 26, 4); c.fill(); }
  for (const hx of [348, 656]) { c.beginPath(); c.arc(hx, H - 88, 15, 0, 2 * Math.PI); c.fill(); }
  for (const [sx, sy] of [[36, H - 36], [968, H - 36], [502, H - 120]]) {
    c.beginPath(); c.arc(sx, sy, 13, 0, 2 * Math.PI); c.fillStyle = '#3A3940'; c.fill(); c.lineWidth = 2; c.strokeStyle = 'rgba(0,0,0,.4)'; c.stroke();
    c.beginPath(); c.moveTo(sx - 7, sy); c.lineTo(sx + 7, sy); c.moveTo(sx, sy - 7); c.lineTo(sx, sy + 7); c.lineWidth = 2.5; c.strokeStyle = 'rgba(0,0,0,.55)'; c.stroke();
  }
  c.restore();
}

/**
 * A song's line: its number, title and artist from [x], no wider than [room] (fitSong), each in its own weight. [s]:
 * sizes {n, t, a} at full size, {gap}, colours {n, t, a}, [hand] for Caveat (a line Caveat cannot write is in Outfit),
 * [dash] put before the artist. Returns the line's size factor.
 */
function songLine(c, i, song, x, y, room, s) {
  const hand = s.hand && handwritten((i + 1) + ' ' + song.title + ' ' + song.artist);
  const k0 = hand ? 1 : (s.outfit || 1);
  const num = String(i + 1) + (s.dot || '');
  const w = (t, a, k) => measure(c, num, s.n * k, 700, 0, hand) + s.gap * k + measure(c, t, s.t * k, 600, 0, hand) +
    (a ? s.gap * k + measure(c, (s.dash || '') + a, s.a * k, s.aw || 400, 0, hand) : 0);
  const f = fitSong(song.title, song.artist, room, k0, k0 * (s.min || 0.82), w, 0.02);
  let at = x;
  say2(c, num, at, y, s.n * f.size, 700, s.cn, 'left', 0, hand); at += measure(c, num, s.n * f.size, 700, 0, hand) + s.gap * f.size;
  say2(c, f.title, at, y, s.t * f.size, 600, s.ct, 'left', 0, hand); at += measure(c, f.title, s.t * f.size, 600, 0, hand) + s.gap * f.size;
  if (f.artist) say2(c, (s.dash || '') + f.artist, at, y, s.a * f.size, s.aw || 400, s.ca, 'left', 0, hand, s.aa || 1);
  return f.size;
}
/** A single line set at [size] down to [min] then cut to [room]; Caveat where it writes all of it ([hand]). */
function fitLine(c, t, x, y, room, size, min, weight, color, align = 'left', em = 0, hand = false, alpha = 1, outfit = 1) {
  const h = hand && handwritten(t), s0 = h ? size : size * outfit;
  const f = fitText(t, room, s0, h ? min : min * outfit, (x2, sz) => measure(c, x2, sz, weight, em, h), 0.25);
  say2(c, f.text, x, y, f.size, weight, color, align, em, h, alpha);
}

/** What the cassettes print, from the model and the words. */
function tapeWords(m, S) {
  const year = m.year != null ? String(m.year) : '', span = m.span || year;
  return {
    songs: tapeSongs(m), year, span, head: heading(m, S), hop: 'hopback' + (m.span ? ' · ' + m.span : year ? ' ' + year : ''),
    side: String(S.label_side).toLocaleUpperCase(), sideA: S.side_a, type: 'C60 · ' + S.tape_type, sub: S.songs_t,
  };
}

/** A: the clear cassette's label, printed in cream on the ink: the brand, side A, HOPBACK and the year, the songs. */
function printedLabel(t) {
  return (c, H, hubY) => {
    say2(c, 'TRACKHOP TAPES', 92, 78, 25, 600, CREAM, 'left', 0.24);
    fitLine(c, t.type, 912, 78, 330, 25, 18, 600, CREAM, 'right', 0.16);
    c.fillStyle = CREAM; c.globalAlpha = 0.55; c.fillRect(92, 94, 820, 3); c.globalAlpha = 1;
    c.beginPath(); c.roundRect(92, 114, 82, 82, 14); c.lineWidth = 4; c.strokeStyle = CREAM; c.stroke();
    fitLine(c, t.side, 133, 136, 70, 16, 9, 600, CREAM, 'center', 0.12);
    say2(c, 'A', 133, 184, 46, 700, CREAM, 'center');
    say2(c, 'HOPBACK', 198, 140, 24, 600, CREAM, 'left', 0.29);
    say2(c, t.span || 'hopback', 196, 192, 56, 700, CREAM);
    const top = 252, step = 45;
    t.songs.forEach((s, i) => {
      songLine(c, i, s, 92, top + i * step, 820, { n: 34, t: 34, a: 34, gap: 14, cn: CREAM, ct: CREAM, ca: CREAM, aa: 0.72, min: 0.82 });
      if (i < t.songs.length - 1) { c.fillStyle = CREAM; c.globalAlpha = 0.18; c.fillRect(92, top + i * step + 13, 820, 1.5); c.globalAlpha = 1; }
    });
    const print = '© ' + (t.year || new Date().getFullYear()) + ' · ';
    say2(c, print + (measure(c, print + SITE.toUpperCase(), 18, 600, 0.22) <= 560 ? SITE : SITE_SHORT).toUpperCase(), 502, hubY + 86, 18, 600, CREAM, 'center', 0.22, false, 0.8);
  };
}
/** B: the black cassette's paper label, written by hand under an ink band. */
function handLabel(t, ink) {
  return (c, H, hubY) => {
    c.beginPath(); c.moveTo(76, 26); c.lineTo(928, 26); c.arcTo(954, 26, 954, 52, 26); c.lineTo(954, 96); c.lineTo(50, 96); c.lineTo(50, 52); c.arcTo(50, 26, 76, 26, 26); c.closePath();
    c.fillStyle = ink; c.fill();
    say2(c, 'TRACKHOP TAPES', 92, 74, 26, 600, CREAM, 'left', 0.23);
    say2(c, 'C60', 912, 74, 26, 600, CREAM, 'right', 0.15);
    c.fillStyle = ink; c.globalAlpha = 0.22;
    for (let y = 176; y < hubY - 70; y += 62) c.fillRect(92, y, 820, 2);
    c.globalAlpha = 1;
    fitLine(c, t.hop, 100, 166, 690, 82, 48, 600, '#1F2A4A', 'left', 0, true, 1, 0.72);
    fitLine(c, t.sub, 100, 230, 800, 50, 34, 500, '#1F2A4A', 'left', 0, true, 0.8, 0.66);
    say2(c, 'A', 842, 170, 88, 700, ink, 'center', 0, true);
    c.beginPath(); c.moveTo(806, 120); c.bezierCurveTo(790, 150, 800, 196, 846, 198); c.bezierCurveTo(892, 200, 900, 150, 876, 126); c.bezierCurveTo(860, 110, 826, 108, 812, 122);
    c.lineWidth = 5; c.lineCap = 'round'; c.strokeStyle = ink; c.stroke(); c.lineCap = 'butt';
  };
}
/** C: the cassette in the player: a short label, the list is under the player. */
function playerLabel(t, ink) {
  return (c) => {
    c.beginPath(); c.moveTo(76, 26); c.lineTo(928, 26); c.arcTo(954, 26, 954, 52, 26); c.lineTo(954, 104); c.lineTo(50, 104); c.lineTo(50, 52); c.arcTo(50, 26, 76, 26, 26); c.closePath();
    c.fillStyle = ink; c.fill();
    say2(c, 'TRACKHOP TAPES', 92, 78, 27, 600, CREAM, 'left', 0.22);
    say2(c, 'C60', 912, 78, 27, 600, CREAM, 'right', 0.15);
    fitLine(c, t.hop, 92, 192, 590, 64, 40, 700, '#17161A');
    say2(c, 'A', 912, 192, 64, 700, ink, 'right');
    fitLine(c, t.side, 852, 192, 150, 22, 14, 600, ink, 'right', 0.18);
    fitLine(c, t.sub, 92, 250, 820, 30, 22, 500, '#55524C');
  };
}

/** B's J-card, 300 × 180 units: "Side A" and the songs written by hand on its lines, its spine in the ink. */
function jcard(c, t, ink) {
  const W = 300, H = 180;
  c.fillStyle = '#FBF8F1'; c.beginPath(); c.roundRect(0, 0, W, H, 3); c.fill();
  c.fillStyle = ink; c.fillRect(0, H - 22, W, 22);
  say2(c, 'HOPBACK' + (t.span ? ' · ' + t.span : ''), 14, H - 7, 9.5, 600, CREAM, 'left', 0.21);
  c.fillStyle = 'rgba(0,0,0,.18)'; c.fillRect(0, H - 24, W, 1);
  fitLine(c, t.sideA, 16, 32, 150, 27, 18, 700, ink, 'left', 0, true, 1, 0.72);
  say2(c, 'TRACKHOP TAPES', W - 16, 31, 9, 600, ink, 'right', 0.27);
  c.fillStyle = ink; c.globalAlpha = 0.7; c.fillRect(16, 40, W - 32, 1.4); c.globalAlpha = 1;
  const top = 62, step = 23;
  t.songs.forEach((s, i) => {
    const y = top + i * step;
    c.fillStyle = ink; c.globalAlpha = 0.22; c.fillRect(16, y + 5, W - 32, 0.8); c.globalAlpha = 1;
    songLine(c, i, s, 16, y, W - 32, { hand: true, outfit: 0.68, n: 20, t: 20, a: 20, aw: 500, gap: 5, dot: '.', dash: '– ', cn: ink, ct: '#1C2440', ca: '#5A6078', min: 0.75 });
  });
}

/** C's player, 300 × 200 units (its keys above, from -20): the body in the ink, the cassette through its door. */
function player(c, t, ink, angles, dark) {
  const key = (x, icon) => {
    c.save(); c.translate(x, 0);
    c.beginPath(); c.roundRect(0, -18, 38, 24, 4); c.fillStyle = '#E2DDD3'; c.fill(); c.lineWidth = 1; c.strokeStyle = 'rgba(0,0,0,.25)'; c.stroke();
    c.translate(11.5, -14); c.lineWidth = 1.5; c.strokeStyle = '#55524C'; c.lineJoin = 'round'; c.lineCap = 'round';
    c.beginPath(); icon(); c.stroke(); c.restore();
  };
  key(40, () => { c.moveTo(8, 1); c.lineTo(2, 5); c.lineTo(8, 9); c.closePath(); c.moveTo(15, 1); c.lineTo(9, 5); c.lineTo(15, 9); c.closePath(); });
  key(84, () => { c.moveTo(4, 0.5); c.lineTo(13, 5); c.lineTo(4, 9.5); c.closePath(); });
  key(128, () => { c.moveTo(1, 1); c.lineTo(7, 5); c.lineTo(1, 9); c.closePath(); c.moveTo(8, 1); c.lineTo(14, 5); c.lineTo(8, 9); c.closePath(); });
  key(172, () => { c.roundRect(3, 1, 9, 9, 1); });
  c.beginPath(); c.roundRect(0, 0, 300, 200, 16); c.fillStyle = ink; c.fill();
  c.beginPath(); c.roundRect(0.5, 0.5, 299, 199, 15.5); c.lineWidth = 1; c.strokeStyle = 'rgba(255,255,255,.22)'; c.stroke();
  c.beginPath(); c.roundRect(2, 2, 296, 40, 14); c.fillStyle = 'rgba(255,255,255,.07)'; c.fill();
  // The volume wheel on its right side.
  c.beginPath(); c.roundRect(299, 58, 8, 64, 3); c.fillStyle = '#2A2A2E'; c.fill();
  c.fillStyle = '#55545A';
  for (let y = 62; y < 120; y += 5) c.fillRect(300, y, 7, 1.6);
  say2(c, 'VOL', 304, 136, 6.5, 600, dark ? CREAM : '#55524C', 'center', 0, false, 0.7);
  // The door, the cassette behind its glass.
  c.beginPath(); c.roundRect(14, 30, 272, 148, 10); c.fillStyle = 'rgba(0,0,0,.28)'; c.fill(); c.strokeStyle = 'rgba(0,0,0,.35)'; c.stroke();
  c.beginPath(); c.roundRect(22, 38, 256, 132, 7); c.fillStyle = '#0C0C0E'; c.fill();
  c.save(); c.beginPath(); c.roundRect(22, 38, 256, 132, 7); c.clip();
  cassette(c, 10, 26, 280, { H: 638, shell: 'black', fill: '#F1EADB', inner: playerLabel(t, ink), angles, p: 0.45 });
  const g = c.createLinearGradient(22, 38, 278, 170);
  g.addColorStop(0, 'rgba(255,255,255,.18)'); g.addColorStop(0.35, 'rgba(255,255,255,.03)'); g.addColorStop(0.36, 'rgba(255,255,255,0)'); g.addColorStop(1, 'rgba(255,255,255,.06)');
  c.fillStyle = g; c.fillRect(22, 38, 256, 132);
  c.restore();
  c.beginPath(); c.roundRect(22, 38, 256, 132, 7); c.strokeStyle = 'rgba(255,255,255,.18)'; c.stroke();
  say2(c, 'TRACKHOP', 18, 22, 8, 600, CREAM, 'left', 0.3);
  say2(c, 'STEREO', 282, 22, 7, 600, CREAM, 'right', 0.23, false, 0.8);
  fitLine(c, t.side + ' A', 18, 192, 110, 7, 5, 600, CREAM, 'left', 0.26, false, 0.8);
  c.beginPath(); c.arc(276, 189, 6, 0, 2 * Math.PI); c.fillStyle = 'rgba(255,178,94,.25)'; c.fill();
  c.beginPath(); c.arc(276, 189, 3, 0, 2 * Math.PI); c.fillStyle = '#FFB25E'; c.fill();
  say2(c, 'PLAY', 266, 192, 7, 600, CREAM, 'right', 0.23, false, 0.8);
}
/** C's list under the player: the number, the title, the artist lighter, a line between. */
function playerList(c, t, x, top, width, row, k, dark, ink) {
  const text = dark ? '#F5F2EC' : '#17161A', muted = dark ? 'rgba(245,242,236,.62)' : '#6A665F';
  t.songs.forEach((s, i) => {
    const y = top + i * row;
    songLine(c, i, s, x, y + row * 0.72, width, { n: 13 * k, t: 13.5 * k, a: 12 * k, gap: 9 * k, cn: dark ? '#E9C27A' : ink, ct: text, ca: muted, min: 0.86 });
    if (i < t.songs.length - 1) { c.fillStyle = dark ? 'rgba(245,242,236,.1)' : 'rgba(23,22,26,.1)'; c.fillRect(x, y + row - 0.5, width, 1); }
  });
}

/**
 * The cassette's picture ([style]: TAPES), as the label's (paintLabel): 1080 × 1920 or 1080 × 1080, light or dark, the
 * label in the ink of [lk]; [angles]: the reels' turn (the video's frames). Drawn whole each time.
 */
function paintTape(canvas, m, S, num, square, lk, style, icon, angles = [0, 0]) {
  const W = 1080, H = square ? 1080 : 1920;
  // Its size set only when it changes (setting it clears the canvas: a video's frames are drawn whole on the same one).
  if (canvas.width !== W || canvas.height !== H) { canvas.width = W; canvas.height = H; }
  const c = canvas.getContext('2d');
  c.setTransform(1, 0, 0, 1, 0, 0);
  const dark = !!lk.dark, ink = inkColour(lk.ink);
  const text = dark ? '#F5F2EC' : '#17161A', muted = dark ? 'rgba(245,242,236,.78)' : '#55524C';
  const t = tapeWords(m, S);
  const lines = labelLines(m, S, num);
  frame(c, W, H, square, dark, text, muted, t.head, lines, m, icon);
  c.save(); c.scale(3, 3);
  const shadow = dark ? '#000' : '#3C2814', sa = dark ? 0.5 : 0.2;
  if (style === 'cassette') {
    const w = square ? 280 : 340, x = (360 - w) / 2, y = square ? 64 : 150, h = (w * 770) / 1004;
    shadowBox(c, x, y, w, h, 12, 22, 12, shadow, sa);
    cassette(c, x, y, w, { H: 770, shell: 'smoke', light: !dark, fill: ink, inner: printedLabel(t), angles, p: 0.5 });
  } else if (style === 'case') {
    // The open case: a clear box, the J-card in it, the cassette laid in front.
    const s = square ? 0.95 : 1, bx = square ? 12 : 20, by = square ? 48 : 120;
    c.save(); c.translate(bx, by); c.scale(s, s);
    shadowBox(c, 0, 0, 320, 186, 8, 20, 10, shadow, sa * 0.8);
    const g = c.createLinearGradient(0, 0, 320, 186);
    g.addColorStop(0, dark ? 'rgba(255,255,255,.22)' : 'rgba(255,255,255,.78)'); g.addColorStop(0.4, dark ? 'rgba(255,255,255,.06)' : 'rgba(255,255,255,.28)'); g.addColorStop(1, dark ? 'rgba(255,255,255,.12)' : 'rgba(255,255,255,.48)');
    c.beginPath(); c.roundRect(0, 0, 320, 186, 8); c.fillStyle = g; c.fill(); c.lineWidth = 1; c.strokeStyle = dark ? 'rgba(255,255,255,.18)' : 'rgba(0,0,0,.12)'; c.stroke();
    c.save(); c.translate(160, 93); c.rotate((-1.2 * Math.PI) / 180); c.translate(-150, -90 + 1);
    shadowBox(c, 0, 0, 300, 180, 3, 6, 2, '#000', 0.14);
    jcard(c, t, ink);
    c.restore(); c.restore();
    const cw = square ? 130 : 200, ch = (cw * 638) / 1004, cx = square ? 290 - cw / 2 + 4 : 184, cy = square ? 200 + ch / 2 : 300 + ch / 2;
    c.save(); c.translate(cx, cy); c.rotate((-4 * Math.PI) / 180); c.translate(-cw / 2, -ch / 2);
    shadowBox(c, 0, 0, cw, ch, 8, 16, 10, dark ? '#000' : '#1E1400', dark ? 0.5 : 0.3);
    cassette(c, 0, 0, cw, { H: 638, shell: 'black', fill: '#F4EEDF', inner: handLabel(t, ink), angles, p: 0.3 });
    c.restore();
  } else {
    const pw = square ? 196 : 264, k = pw / 300, px = (360 - pw) / 2 - 4 * k, py = square ? 62 : 146;
    c.save(); c.translate(px, py); c.scale(k, k);
    shadowBox(c, 0, 0, 300, 200, 16, 20, 14, shadow, dark ? 0.6 : 0.22);
    player(c, t, ink, angles, dark);
    c.restore();
    const listTop = py + 200 * k + (square ? 8 : 12), row = square ? 17.5 : 20;
    playerList(c, t, square ? 26 : 30, listTop, square ? 308 : 300, row, square ? 0.92 : 1, dark, ink);
  }
  c.restore();
}

/** A cut's ground, wordmark, heading and foot (the figures, trackhop.org/hopback), where the label's are (paintLabel). */
function frame(c, W, H, square, dark, ink, muted, head, lines, m, icon) {
  c.textBaseline = 'alphabetic';
  if (!square) {
    ground(c, W, H, dark, W / 2, 0, H * 0.6 / 0.7);
    wordmarkOn(c, dark ? 'd' : 'l', 72, 270, 78, ink);
    font(c, 600, 45); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(head, W - 72, 328);
    c.textAlign = 'center';
    let y = 1376;
    if (lines[0]) { font(c, 600, 46.5); c.fillStyle = ink; c.fillText(fit(c, lines[0], W - 144), W / 2, y); y += 54; }
    if (lines[1]) { c.font = '400 40.5px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif'; c.fillStyle = muted; c.fillText(fit(c, lines[1], W - 144), W / 2, y); y += 50; }
    font(c, 600, 39); c.fillStyle = ink;
    const site = SITE, sw = c.measureText(site).width, iw = 66, total = iw + 24 + sw;
    if (icon) c.drawImage(icon, W / 2 - total / 2, y - 18, iw, iw);
    c.textAlign = 'left'; c.fillText(site, W / 2 - total / 2 + iw + 24, y + 28);
    return;
  }
  ground(c, W, H, dark, 216, 324, 760 / 0.7);
  wordmarkOn(c, dark ? 'd' : 'l', 66, 60, 60, ink);
  font(c, 600, 39); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(head, W - 66, 108); c.textAlign = 'left';
  font(c, 600, 40.5); c.fillStyle = ink;
  if (lines[0]) c.fillText(fit(c, lines[0], W - 132 - 120), 66, H - 120);
  c.font = '400 36px system-ui, -apple-system, "Segoe UI", Roboto, sans-serif'; c.fillStyle = muted;
  const second = [lines[1], m.source && m.source.name].filter(Boolean).join(' · ');
  if (second) c.fillText(fit(c, second, W - 132 - 120), 66, H - 66);
  if (icon) c.drawImage(icon, W - 66 - 90, H - 60 - 90, 90, 90);
  font(c, 600, 30); c.fillStyle = muted; c.textAlign = 'right'; c.fillText(SITE, W - 66, H - 60 - 90 - 24); c.textAlign = 'left';
}

/** The last card's picture as chosen: the cassette in [style] (TAPES), its reels turned by [angles], or the record (null). */
export async function drawPicture(canvas, m, S = EN, num = (n) => n.toLocaleString('en'), square = false, lk = look(), style = null, angles = [0, 0]) {
  const icon = await appIcon();
  if (style) paintTape(canvas, m, S, num, square, lk, style, icon, angles);
  else paintLabel(canvas, m, S, num, square, lk, icon);
}

// ---------------------------------------------------------------- the label as a video

/** The fonts the pictures are drawn in, loaded (else the system's are used). */
async function fontsIn() {
  if (!document.fonts || !document.fonts.load) return;
  try { await Promise.all([document.fonts.load('700 40px "Hopback Outfit"'), document.fonts.load('600 40px "Hopback Caveat"')]); } catch (e) { /* the system's font */ }
}

/**
 * The 9:16 label as a short video (VIDEO): its ground drawn once, then each frame that and the label turned by
 * videoAngle(i), drawn on a canvas off the page at the pace of the video (MediaRecorder stamps frames as they come) and
 * recorded as [type] (videoType). [progress] is told 0..1; [signal] stops it (an AbortError). Resolves to the Blob.
 */
export async function labelVideo(m, S, num, lk, type, { progress = () => {}, signal, style = null } = {}) {
  await fontsIn();
  const icon = await appIcon();
  const bg = document.createElement('canvas');
  if (!style) paintLabel(bg, m, S, num, false, lk, icon, 'ground');
  const cv = document.createElement('canvas');
  cv.width = VIDEO.width; cv.height = VIDEO.height;
  // On the page, out of sight: some browsers record a canvas only while it is in the document.
  cv.setAttribute('aria-hidden', 'true');
  cv.style.cssText = 'position:fixed;left:-30000px;top:0;width:16px;height:28px;pointer-events:none;';
  document.body.append(cv);
  const c = cv.getContext('2d');
  // The record: its ground, then its label turned. The cassette: drawn whole, its reels turned (reelAngles).
  const frame = style ? (i) => paintTape(cv, m, S, num, false, lk, style, icon, reelAngles(i))
    : (i) => { c.drawImage(bg, 0, 0); paintLabel(cv, m, S, num, false, lk, icon, 'label', videoAngle(i)); };
  frame(0);
  let stream = cv.captureStream(0), track = stream.getVideoTracks()[0];
  const manual = track && typeof track.requestFrame === 'function';
  if (!manual) { stream.getTracks().forEach((t) => t.stop()); stream = cv.captureStream(VIDEO.fps); track = stream.getVideoTracks()[0]; }
  const chunks = [];
  const rec = new MediaRecorder(stream, { mimeType: type.mime, videoBitsPerSecond: VIDEO.bits });
  rec.ondataavailable = (e) => { if (e.data && e.data.size) chunks.push(e.data); };
  const stopped = new Promise((resolve, reject) => { rec.onstop = resolve; rec.onerror = (e) => reject(e.error || new Error('recorder')); });
  try {
    rec.start(1000);
    const n = videoFrames(), t0 = performance.now();
    for (let i = 0; i < n; i++) {
      if (signal && signal.aborted) break;
      if (i) frame(i);
      if (manual) track.requestFrame();
      progress((i + 1) / n);
      const wait = t0 + videoAt(i + 1) - performance.now();
      await new Promise((r) => setTimeout(r, Math.max(0, wait)));
    }
    if (rec.state !== 'inactive') rec.stop();
    await stopped;
  } finally {
    stream.getTracks().forEach((t) => t.stop());
    cv.remove();
  }
  if (signal && signal.aborted) throw new DOMException('cancelled', 'AbortError');
  if (!chunks.length) throw new Error('no video');
  return new Blob(chunks, { type: type.type });
}

// ---------------------------------------------------------------- a card as a PNG

let cssCache = null;
async function dataUrl(url) {
  const res = await fetch(url, { credentials: 'same-origin' });
  if (!res.ok) throw new Error(String(res.status));
  const blob = await res.blob();
  return new Promise((resolve, reject) => { const r = new FileReader(); r.onload = () => resolve(r.result); r.onerror = reject; r.readAsDataURL(blob); });
}
/** The story's stylesheet with its font inside, for a card drawn away from the page. */
function storyCss() {
  if (!cssCache) {
    cssCache = (async () => {
      const css = await (await fetch(new URL('hopback-story.css', import.meta.url))).text();
      let font = '';
      try { font = await dataUrl(new URL('hopback-outfit.woff2', import.meta.url)); } catch (e) { /* the system's font then */ }
      return (font ? css.replace('url(hopback-outfit.woff2)', 'url(' + font + ')') : css).replace(/&/g, '&amp;').replace(/</g, '&lt;');
    })();
    cssCache.catch(() => { cssCache = null; });
  }
  return cssCache;
}
const loadImage = (src) => new Promise((resolve, reject) => { const img = new Image(); img.onload = () => resolve(img); img.onerror = () => reject(new Error('image')); img.src = src; });
const canvasBlob = (canvas) => new Promise((resolve, reject) => {
  try { canvas.toBlob((b) => (b ? resolve(b) : reject(new Error('canvas'))), 'image/png'); } catch (e) { reject(e); }
});

/** [section] (a card on the page) as a 1080 × 1920 PNG, at its last frame. Throws where the browser will not. */
export async function cardPng(section) {
  const clone = section.cloneNode(true);
  for (const img of [...clone.querySelectorAll('img')]) {
    try { img.setAttribute('src', await dataUrl(img.src)); img.removeAttribute('loading'); } catch (e) { img.remove(); }
  }
  const css = await storyCss();
  const xml = new XMLSerializer().serializeToString(clone);
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="1920" viewBox="0 0 360 640"><foreignObject x="0" y="0" width="360" height="640">' +
    '<div xmlns="http://www.w3.org/1999/xhtml" class="hb" style="width:360px;height:640px;margin:0"><style>' + css + '</style>' + xml + '</div></foreignObject></svg>';
  const img = await loadImage('data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg));
  const canvas = document.createElement('canvas');
  canvas.width = 1080; canvas.height = 1920;
  const c = canvas.getContext('2d');
  c.drawImage(img, 0, 0, 1080, 1920);
  // Some browsers draw the pictures inside only from the second time.
  await new Promise((r) => setTimeout(r, 60));
  c.clearRect(0, 0, 1080, 1920); c.drawImage(img, 0, 0, 1080, 1920);
  return canvasBlob(canvas);
}

function download(blob, name) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url; a.download = name;
  document.body.append(a); a.click(); a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 30000);
}
/** iPhone and iPad: a file "downloaded" goes to Files, so the picture is shown to be pressed and held into Photos. */
function apple() {
  const n = globalThis.navigator || {};
  return /iP(hone|od|ad)/.test(n.userAgent || '') || (n.platform === 'MacIntel' && n.maxTouchPoints > 1);
}
const blobData = (blob) => new Promise((resolve, reject) => { const r = new FileReader(); r.onload = () => resolve(r.result); r.onerror = reject; r.readAsDataURL(blob); });
function canShareFiles(type = 'image/png', name = 'h.png') {
  try { return !!(navigator.canShare && navigator.share && navigator.canShare({ files: [new File([new Blob([''], { type })], name, { type })] })); } catch (e) { return false; }
}

// ---------------------------------------------------------------- the story

/** Puts the story of [m] in [box] (its content is replaced). Returns { go(i), mode(name), index() }. */
export function mount(box, model, options = {}) {
  // Video titles and channel names made plain once, for the cards, the label and both saved cuts alike.
  const m = tidy(model);
  const S = { ...EN, ...(options.strings || {}), units: { ...EN.units, ...((options.strings || {}).units || {}) } };
  const num = options.num || ((n) => new Intl.NumberFormat(options.lang || 'en').format(n));
  const motion = !(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches);
  let colours = {};
  const list = cards(m, S, num, colours);
  const n = list.length;
  const sharing = canShareFiles();
  const btn = (act, label, icon, main) => '<button type="button" class="hb-btn' + (main ? ' hb-main' : '') + '" data-act="' + act + '">' + ICONS[icon] + '<span>' + escAttr(label) + '</span></button>';
  // The label's look, kept in this browser (as the app keeps it in its settings): light or dark, and its colour.
  const LOOK_KEY = 'trackhop.hopback.label';
  let lk = look();
  try { lk = look(JSON.parse(localStorage.getItem(LOOK_KEY) || 'null')); } catch (e) { /* none kept, or no storage */ }
  // What the last card shows: the record (the top artists) or, with three top songs or more, a cassette of the top
  // songs in one of three styles. Kept in this browser beside the look (as the app keeps it in its settings).
  const TAPE_KEY = 'trackhop.hopback.tape';
  let ch = tapeChoice();
  try { ch = tapeChoice(JSON.parse(localStorage.getItem(TAPE_KEY) || 'null')); } catch (e) { /* none kept, or no storage */ }
  const tapeOk = offersTape(m);
  const style = () => shownTape(m, ch);
  const pickControls = !tapeOk ? '' : '<span class="hb-pickrow"><span class="hb-what" role="radiogroup" aria-label="' + escAttr(S.pick_label) + '">' +
    '<button type="button" class="hb-whatb" role="radio" data-what="artists">' + ICONS.record + '<span>' + escAttr(S.pick_artists) + '</span></button>' +
    '<button type="button" class="hb-whatb" role="radio" data-what="songs">' + ICONS.tape + '<span>' + escAttr(S.pick_songs) + '</span></button></span>' +
    '<span class="hb-tapes" role="radiogroup" aria-label="' + escAttr(S.tape_styles) + '">' +
    TAPES.map((k) => '<button type="button" class="hb-tapeb" role="radio" data-tape="' + k + '">' + escAttr(S['tape_' + k]) + '</button>').join('') + '</span></span>';
  const lookControls = pickControls + '<span class="hb-look"><button type="button" class="hb-theme"></button><span class="hb-inks" role="radiogroup" aria-label="' + escAttr(S.label_inks) + '">' +
    INKS.map(([key, hex], i) => '<button type="button" class="hb-ink" role="radio" data-ink="' + key + '" style="--ink:' + hex + '" aria-label="' + escAttr(say(S.label_ink, { i: i + 1, n: INKS.length })) + '"></button>').join('') + '</span></span>';
  // The label as a video too, where this browser can record a canvas (MP4 where it can, else WebM).
  const vtype = recordable(window);
  // The guess has no picture to keep: "tap one of the three" is nothing on an image.
  const acts = (kind) => kind === 'needle' ? '' : kind === 'label'
    ? lookControls + btn('save-story', S.save_story, 'save', true) + btn('save-square', S.save_square, 'save') + (vtype ? btn('video', S.video, 'video') : '') + (sharing ? btn('share-label', S.share, 'share') : '')
    : btn('save', S.save, 'save') + (sharing ? btn('share', S.share, 'share') : '');
  const slots = list.map((card, i) => '<figure class="hb-slot" data-i="' + i + '"><div class="hb-frame">' + card.html + '</div><figcaption class="hb-slot-acts">' + acts(card.kind) + '</figcaption></figure>').join('');
  const square = '<figure class="hb-slot hb-extra"><div class="hb-frame hb-square"><canvas class="hb-label-sq" width="1080" height="1080" role="img" aria-label="' + escAttr(say(S.label_alt, { text: labelLines(m, S, num).join('. ') })) + '"></canvas></div>' +
    '<figcaption class="hb-slot-acts">' + btn('save-square', S.save_square, 'save') + '</figcaption></figure>';
  box.innerHTML = '<div class="hb is-story' + (motion ? ' hb-go' : '') + '">' +
    '<div class="hb-top">' + btn('mode', S.see_all, 'grid') + '</div>' +
    '<div class="hb-view" aria-roledescription="carousel" aria-label="Hopback">' +
    '<div class="hb-deck">' + slots + square + '</div>' +
    '<div class="hb-prog" aria-hidden="true"><div class="hb-segs">' + '<i></i>'.repeat(n) + '</div><span class="hb-hopx"><span class="hb-hopy"></span></span></div>' +
    '<button type="button" class="hb-nav hb-prev" aria-label="' + escAttr(S.prev) + '">' + ICONS.prev + '</button>' +
    '<button type="button" class="hb-nav hb-next" aria-label="' + escAttr(S.next) + '">' + ICONS.next + '</button></div>' +
    '<p class="hb-msg" role="status" aria-live="polite"></p><p class="hb-sr" aria-live="polite" data-say></p></div>';
  const root = box.querySelector('.hb');
  const view = root.querySelector('.hb-view'), deck = root.querySelector('.hb-deck');
  const slotEls = [...deck.querySelectorAll('.hb-slot:not(.hb-extra)')];
  const segs = [...root.querySelectorAll('.hb-segs i')], hop = root.querySelector('.hb-hopx');
  const msg = root.querySelector('.hb-msg'), told = root.querySelector('[data-say]');
  const modeBtn = root.querySelector('[data-act="mode"]');
  let cur = 0, story = true;

  // A cover that does not load leaves its initials.
  root.addEventListener('error', (e) => { if (e.target.tagName === 'IMG') e.target.remove(); }, true);

  // The labels, once the font is in.
  const labels = () => {
    const draw = () => {
      for (const cv of root.querySelectorAll('canvas.hb-label')) drawPicture(cv, m, S, num, false, lk, style());
      drawPicture(root.querySelector('canvas.hb-label-sq'), m, S, num, true, lk, style());
    };
    draw();
    fontsIn().then(draw, () => {});
  };
  labels();

  // The look's controls say what is chosen; a change is drawn at once, and kept.
  function showLook() {
    root.classList.toggle('label-dark', lk.dark);
    for (const sec of root.querySelectorAll('.hb-c-label')) sec.classList.toggle('hb-dark', lk.dark);
    for (const t of root.querySelectorAll('.hb-theme')) { t.innerHTML = lk.dark ? ICONS.sun : ICONS.moon; t.setAttribute('aria-label', lk.dark ? S.label_light : S.label_dark); }
    for (const b of root.querySelectorAll('.hb-ink')) { const on = b.dataset.ink === lk.ink; b.setAttribute('aria-checked', String(on)); b.tabIndex = on ? 0 : -1; }
    for (const b of root.querySelectorAll('.hb-whatb')) { const on = (b.dataset.what === 'songs') === ch.songs; b.setAttribute('aria-checked', String(on)); b.tabIndex = on ? 0 : -1; }
    for (const b of root.querySelectorAll('.hb-tapeb')) { const on = b.dataset.tape === ch.tape; b.setAttribute('aria-checked', String(on)); b.tabIndex = on ? 0 : -1; }
    for (const r of root.querySelectorAll('.hb-tapes')) r.hidden = !style();
    // The picture's words: the record's, or the cassette's songs.
    const alt = style() ? say(S.tape_alt, { text: tapeText(m) }) : say(S.label_alt, { text: labelLines(m, S, num).join('. ') });
    for (const cv of root.querySelectorAll('canvas.hb-label, canvas.hb-label-sq')) cv.setAttribute('aria-label', alt);
  }
  function setChoice(v) {
    ch = tapeChoice(v);
    try { localStorage.setItem(TAPE_KEY, JSON.stringify(ch)); } catch (e) { /* kept for this page only */ }
    showLook(); labels();
  }
  function setLook(v) {
    lk = look(v);
    try { localStorage.setItem(LOOK_KEY, JSON.stringify(lk)); } catch (e) { /* kept for this page only */ }
    showLook(); labels();
  }
  showLook();
  root.addEventListener('click', (e) => {
    if (e.target.closest('.hb-theme')) return setLook({ ...lk, dark: !lk.dark });
    const what = e.target.closest('.hb-whatb');
    if (what) return setChoice({ ...ch, songs: what.dataset.what === 'songs' });
    const tape = e.target.closest('.hb-tapeb');
    if (tape) return setChoice({ ...ch, songs: true, tape: tape.dataset.tape });
    const ink = e.target.closest('.hb-ink');
    if (ink) setLook({ ...lk, ink: ink.dataset.ink });
  });
  root.addEventListener('keydown', (e) => {
    // A radio group's arrows: the inks, Artists or Songs, the cassette's styles.
    const radio = e.target.closest && e.target.closest('.hb-ink, .hb-whatb, .hb-tapeb');
    if (!radio || !['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(e.key)) return;
    e.preventDefault(); e.stopPropagation();
    const cls = radio.classList.contains('hb-ink') ? '.hb-ink' : radio.classList.contains('hb-whatb') ? '.hb-whatb' : '.hb-tapeb';
    const all = [...radio.parentNode.querySelectorAll(cls)], k = all.indexOf(radio) + (e.key === 'ArrowLeft' || e.key === 'ArrowUp' ? -1 : 1);
    const next = all[(k + all.length) % all.length];
    if (cls === '.hb-ink') setLook({ ...lk, ink: next.dataset.ink });
    else if (cls === '.hb-whatb') setChoice({ ...ch, songs: next.dataset.what === 'songs' });
    else setChoice({ ...ch, songs: true, tape: next.dataset.tape });
    next.focus();
  });

  function scale() {
    const wide = Math.max(240, root.clientWidth || box.clientWidth || 360);
    let k;
    if (story) {
      const room = (window.innerHeight || 800) - 150;
      k = Math.min(1.3, Math.max(0.6, Math.min(room / 640, (wide - (wide > 520 ? 130 : 0)) / 360)));
    } else k = Math.min(0.8, (wide - 8) / 360);
    root.style.setProperty('--k', k.toFixed(3));
  }
  scale();
  window.addEventListener('resize', scale);

  const segX = (i) => { const seg = (328 - 4 * (n - 1)) / n; return 16 + i * (seg + 4) + seg; };
  function go(i, quiet) {
    i = Math.max(0, Math.min(n - 1, i));
    const from = cur;
    cur = i;
    slotEls.forEach((s, k) => s.classList.toggle('hb-cur', k === i));
    segs.forEach((s, k) => s.classList.toggle('on', k <= i));
    root.classList.toggle('on-label', list[i].kind === 'label');
    root.querySelector('.hb-prev').hidden = i === 0;
    root.querySelector('.hb-next').hidden = i === n - 1;
    hop.style.left = segX(i).toFixed(1) + 'px';
    hop.style.setProperty('--from', (segX(from) - segX(i)).toFixed(1) + 'px');
    hop.classList.remove('hb-hop'); void hop.offsetWidth; if (from !== i) hop.classList.add('hb-hop');
    msg.textContent = '';
    if (!quiet) told.textContent = say(S.pos, { i: i + 1, n }) + ': ' + list[i].title;
  }
  function mode(name) {
    story = name !== 'all';
    root.classList.toggle('is-story', story);
    modeBtn.innerHTML = story ? ICONS.grid + '<span>' + escAttr(S.see_all) + '</span>' : ICONS.story + '<span>' + escAttr(S.story) + '</span>';
    scale();
    if (options.onMode) options.onMode(story ? 'story' : 'all');
  }
  go(0, true);

  // Tap: the left third goes back, the rest forward. Swipe: either way. Keys: the arrows.
  let swiped = false, sx = 0, sy = 0, down = false;
  view.addEventListener('pointerdown', (e) => { down = true; sx = e.clientX; sy = e.clientY; swiped = false; });
  view.addEventListener('pointerup', (e) => {
    if (!down || !story) return;
    down = false;
    const dx = e.clientX - sx, dy = e.clientY - sy;
    if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy) * 1.2) { swiped = true; go(cur + (dx < 0 ? 1 : -1)); }
  });
  view.addEventListener('click', (e) => {
    const t = e.target;
    if (t.closest('.hb-prev')) return go(cur - 1);
    if (t.closest('.hb-next')) return go(cur + 1);
    if (t.closest('.hb-pick')) return pick(t.closest('.hb-pick'));
    if (!story || swiped || t.closest('button, a, input, select, textarea, .hb-slot-acts')) { swiped = false; return; }
    const r = slotEls[cur].querySelector('.hb-frame').getBoundingClientRect();
    if (e.clientY > r.bottom) return;
    go(cur + (e.clientX - r.left < r.width / 3 ? -1 : 1));
  });
  document.addEventListener('keydown', (e) => {
    if (!story || !root.isConnected || e.altKey || e.ctrlKey || e.metaKey || root.querySelector('.hb-sheet')) return;
    if (e.target.closest && e.target.closest('input, select, textarea, [contenteditable]')) return;
    const r = view.getBoundingClientRect();
    if (r.bottom < 0 || r.top > (window.innerHeight || 0)) return;
    if (e.key === 'ArrowRight' || e.key === 'PageDown') { e.preventDefault(); go(cur + 1); }
    else if (e.key === 'ArrowLeft' || e.key === 'PageUp') { e.preventDefault(); go(cur - 1); }
  });

  // Drop the needle: the record picked goes on the platter, the arm drops, the answer is said.
  function pick(b) {
    const card = b.closest('.hb-c');
    card.querySelector('.hb-onmat').replaceChildren(b.querySelector('.hb-cv').cloneNode(true));
    card.classList.add('hb-played');
    for (const p of card.querySelectorAll('.hb-pick')) p.setAttribute('aria-pressed', String(p === b));
    const ans = card.querySelector('.hb-answer');
    ans.innerHTML = b.dataset.ok === '1' ? ans.dataset.right : ans.dataset.wrong;
  }

  // Saving and sharing.
  const yearName = m.year != null ? String(m.year) : 'hopback';
  async function image(act, slot) {
    const kind = slot.querySelector('.hb-c')?.dataset.kind || 'label';
    const pic = style() ? 'tape' : 'label';
    if (act === 'save-story' || act === 'share-label') { await labelsReady(); return { blob: await canvasBlob(slot.querySelector('canvas.hb-label')), name: say(S.file, { year: yearName, card: pic }) }; }
    if (act === 'save-square') { await labelsReady(); return { blob: await canvasBlob(root.querySelector('canvas.hb-label-sq')), name: say(S.file, { year: yearName, card: pic + '-square' }) }; }
    return { blob: await cardPng(slot.querySelector('.hb-c')), name: say(S.file, { year: yearName, card: kind }) };
  }
  const labelsReady = () => fontsIn().then(() => Promise.all([...root.querySelectorAll('canvas.hb-label')].map((cv) => drawPicture(cv, m, S, num, false, lk, style())).concat(drawPicture(root.querySelector('canvas.hb-label-sq'), m, S, num, true, lk, style()))));
  const shareFile = (blob, name) => navigator.share({ files: [new File([blob], name, { type: blob.type || 'image/png' })], title: 'Hopback' });
  /**
   * The picture made, on a sheet over the page: pressed and held, it goes to Photos on an iPhone; Share and Download
   * beside it. Shown where a download would end up in Files, and where Share was refused (the tap that asked for it
   * is too long ago once the picture is made: a second tap here shares at once).
   */
  async function sheet(blob, name, from) {
    // A video plays in it (looping, muted); a picture is pressed and held into Photos.
    const video = /^video\//.test(blob.type || '');
    const can = video ? canShareFiles(blob.type, name) : sharing;
    let src;
    if (video) src = URL.createObjectURL(blob);
    else try { src = await blobData(blob); } catch (e) { src = URL.createObjectURL(blob); }
    for (const old of root.querySelectorAll('.hb-sheet')) old.remove();
    const box = document.createElement('div');
    box.className = 'hb-sheet';
    box.setAttribute('role', 'dialog'); box.setAttribute('aria-modal', 'true'); box.setAttribute('aria-label', name);
    box.innerHTML = '<div class="hb-sheet-in">' + (video ? '<video src="' + escAttr(src) + '" autoplay loop muted playsinline controls></video>' : '<img alt="" src="' + escAttr(src) + '">') +
      '<p>' + escAttr(video ? S.video_hold : S.hold) + '</p><div class="hb-sheet-acts">' +
      (can ? btn('sheet-share', S.share, 'share', true) : '') + btn('sheet-save', S.download, 'save', !can) + btn('sheet-close', S.close, 'close') + '</div></div>';
    root.append(box);
    const close = () => {
      box.remove();
      document.removeEventListener('keydown', esc, true);
      if (src.startsWith('blob:')) URL.revokeObjectURL(src);
      if (from && from.isConnected) from.focus();
    };
    const esc = (e) => { if (e.key === 'Escape') { e.preventDefault(); close(); } };
    document.addEventListener('keydown', esc, true);
    box.addEventListener('click', (e) => {
      const b = e.target.closest('button');
      if (e.target === box || (b && b.dataset.act === 'sheet-close')) return close();
      if (b && b.dataset.act === 'sheet-share') shareFile(blob, name).catch(() => {});
      if (b && b.dataset.act === 'sheet-save') download(blob, name);
    });
    box.querySelector('[data-act="sheet-close"]').focus();
  }
  // The label's video: the button turns into Cancel while it is made; then the sheet (Share, Download) where a file
  // can be shared or a download would land in Files (iPhone), else a download. A WebM says so (some apps take MP4 only).
  let making = null;
  async function makeVideo(b) {
    if (making) { making.abort(); return; }
    making = new AbortController();
    const label = b.querySelector('span'), was = label.textContent;
    label.textContent = S.cancel;
    msg.textContent = S.video_making;
    try {
      const st = style();
      const blob = await labelVideo(m, S, num, lk, vtype, { style: st, signal: making.signal, progress: (p) => { msg.textContent = S.video_making + ' ' + Math.round(p * 100) + '%'; } });
      msg.textContent = vtype.ext === 'webm' ? S.video_webm : '';
      const name = videoName(S, m.year, vtype.ext, !!st);
      if (canShareFiles(blob.type, name) || apple()) await sheet(blob, name, b);
      else download(blob, name);
    } catch (err) {
      msg.textContent = err && err.name === 'AbortError' ? '' : S.video_failed;
    } finally { making = null; label.textContent = was; }
  }
  deck.addEventListener('click', async (e) => {
    const b = e.target.closest('.hb-slot-acts .hb-btn');
    if (!b) return;
    if (b.dataset.act === 'video') return makeVideo(b);
    const act = b.dataset.act, slot = b.closest('.hb-slot');
    b.disabled = true; msg.textContent = S.making;
    try {
      const { blob, name } = await image(act, slot);
      msg.textContent = '';
      if (act.startsWith('share')) {
        try { await shareFile(blob, name); } catch (err) { if (!err || err.name !== 'AbortError') await sheet(blob, name, b); }
      } else if (apple()) await sheet(blob, name, b);
      else download(blob, name);
    } catch (err) {
      msg.textContent = S.failed;
    } finally { b.disabled = false; }
  });
  modeBtn.addEventListener('click', () => mode(story ? 'all' : 'story'));

  // The covers' own colours, read from pictures of this page's address (the server's copies of them).
  if (options.sample) sampleColours();
  async function sampleColours() {
    const wanted = [];
    for (const a of m.topArtists || []) if (a.cover) wanted.push([a.name, a.cover]);
    for (const s of m.topSongs || []) if (s.cover) wanted.push([s.title, s.cover]);
    const found = {};
    await Promise.all(wanted.map(async ([name, url]) => {
      try {
        const img = await loadImage(url);
        const cv = document.createElement('canvas'); cv.width = cv.height = 32;
        const c = cv.getContext('2d', { willReadFrequently: true });
        c.drawImage(img, 0, 0, 32, 32);
        const px = dominant(c.getImageData(0, 0, 32, 32).data);
        if (px.length) found[name] = px;
      } catch (e) { /* not readable: the name's colours stay */ }
    }));
    if (!Object.keys(found).length) return;
    colours = found;
    const again = cards(m, S, num, colours);
    slotEls.forEach((s, i) => { const sec = s.querySelector('.hb-c'); if (sec && again[i]) sec.setAttribute('style', /style="([^"]*)"/.exec(again[i].html)[1]); });
  }

  return { go, mode, index: () => cur, root };
}
