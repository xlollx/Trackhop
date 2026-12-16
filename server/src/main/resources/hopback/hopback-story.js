// Hopback's story on a page: the cards of hopback-cards.js one at a time (tap, arrow keys, swipe), a progress
// line with a small record hopping along it, "See all" side by side, and each card saved or shared as a PNG.
// The label (the last card) is drawn here on a canvas, 9:16 and 1:1, light or dark in a colour chosen under it:
// what is seen is what is saved. The 9:16 label is also made as a short looping video of its record turning
// (MediaRecorder: MP4 where the browser records it, else WebM), where the browser can record a canvas.
// Shared by the site's /hopback and the page of Trackhop Desktop and Docker (a copy, the same bytes, in
// server/src/main/resources/hopback/). It makes no request but for the cover pictures already on the page.
//
// mount(box, model, options) takes the Hopback as a model:
//   year, listening (plays, not a library), what ("The last 12 months of your plays on Last.fm"), from (the
//   eyebrow), periodLine ("Last.fm · last 12 months"), source {name, mark, color}, plays, minutes, songs,
//   artists, hours, days, share (of the No. 1), age, bornIn, topArtists [{name, count, unit, cover, song}],
//   topSongs [{title, artist, plays, cover}], decades [{decade, percent}], discoveries [names], newest and
//   oldest {title, artist, year}, covers [urls].
// options: strings (in place of EN's), lang, num (writes a number), sample (read the covers' colours: only
// for pictures of the page's own address), onMode (told "story" or "all").
import { cards, EN, say, labelLines, rpm, dominant, look, inkColour, INKS, trackLines, tidy, VIDEO, videoFrames, videoAngle, videoAt, recordable, videoName } from './hopback-cards.js';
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
};
const DISP = '"Hopback Outfit", Outfit, system-ui, sans-serif';
const escAttr = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));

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
  const year = m.year != null ? String(m.year) : '';
  const speed = rpm(m.age);
  const names = (m.topArtists || []).slice(0, 5).map((a) => a.name);
  const lines = labelLines(m, S, num);
  const head = S.subtitle + (year ? ' · ' + year : '');
  const hole = (cx, cy) => {
    c.beginPath(); c.arc(cx, cy, 10.5, 0, 2 * Math.PI); c.fillStyle = dark ? '#0a0a0b' : '#F3EFE7'; c.fill();
    c.lineWidth = 4.5; c.strokeStyle = dark ? 'rgba(255,255,255,.35)' : shade(label, 0.25); c.stroke();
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
    const site = 'trackhop.org', sw = c.measureText(site).width, iw = 66, total = iw + 24 + sw;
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
    font(c, 500, 7.4); arcText(c, '℗ ' + (year || new Date().getFullYear()) + ' · TRACKHOP.ORG', 110, 110, 97, false, 1.3);
    c.textAlign = 'center';
    font(c, 500, 9); spaced(c, 'HOPBACK', 110, 56, 2);
    font(c, 700, 23); c.fillText(year || 'hopback', 110, 80);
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
  c.textAlign = 'center'; font(c, 700, 15); c.fillText(year || 'hopback', 50, 72);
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
  font(c, 600, 30); c.fillStyle = muted; c.textAlign = 'right'; c.fillText('trackhop.org', W - 66, H - 60 - 90 - 24); c.textAlign = 'left';
}

// ---------------------------------------------------------------- the label as a video

/**
 * The 9:16 label as a short video (VIDEO): its ground drawn once, then each frame that and the label turned by
 * videoAngle(i), drawn on a canvas off the page at the pace of the video (MediaRecorder stamps frames as they come) and
 * recorded as [type] (videoType). [progress] is told 0..1; [signal] stops it (an AbortError). Resolves to the Blob.
 */
export async function labelVideo(m, S, num, lk, type, { progress = () => {}, signal } = {}) {
  if (document.fonts && document.fonts.load) { try { await document.fonts.load('700 40px "Hopback Outfit"'); } catch (e) { /* the system's font */ } }
  const icon = await appIcon();
  const bg = document.createElement('canvas');
  paintLabel(bg, m, S, num, false, lk, icon, 'ground');
  const cv = document.createElement('canvas');
  cv.width = VIDEO.width; cv.height = VIDEO.height;
  // On the page, out of sight: some browsers record a canvas only while it is in the document.
  cv.setAttribute('aria-hidden', 'true');
  cv.style.cssText = 'position:fixed;left:-30000px;top:0;width:16px;height:28px;pointer-events:none;';
  document.body.append(cv);
  const c = cv.getContext('2d');
  const frame = (i) => { c.drawImage(bg, 0, 0); paintLabel(cv, m, S, num, false, lk, icon, 'label', videoAngle(i)); };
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
  const lookControls = '<span class="hb-look"><button type="button" class="hb-theme"></button><span class="hb-inks" role="radiogroup" aria-label="' + escAttr(S.label_inks) + '">' +
    INKS.map(([key, hex], i) => '<button type="button" class="hb-ink" role="radio" data-ink="' + key + '" style="--ink:' + hex + '" aria-label="' + escAttr(say(S.label_ink, { i: i + 1, n: INKS.length })) + '"></button>').join('') + '</span></span>';
  // The label as a video too, where this browser can record a canvas (MP4 where it can, else WebM).
  const vtype = recordable(window);
  const acts = (kind) => kind === 'label'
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
      for (const cv of root.querySelectorAll('canvas.hb-label')) drawLabel(cv, m, S, num, false, lk);
      drawLabel(root.querySelector('canvas.hb-label-sq'), m, S, num, true, lk);
    };
    draw();
    if (document.fonts && document.fonts.load) document.fonts.load('700 40px "Hopback Outfit"').then(draw, () => {});
  };
  labels();

  // The look's controls say what is chosen; a change is drawn at once, and kept.
  function showLook() {
    root.classList.toggle('label-dark', lk.dark);
    for (const sec of root.querySelectorAll('.hb-c-label')) sec.classList.toggle('hb-dark', lk.dark);
    for (const t of root.querySelectorAll('.hb-theme')) { t.innerHTML = lk.dark ? ICONS.sun : ICONS.moon; t.setAttribute('aria-label', lk.dark ? S.label_light : S.label_dark); }
    for (const b of root.querySelectorAll('.hb-ink')) { const on = b.dataset.ink === lk.ink; b.setAttribute('aria-checked', String(on)); b.tabIndex = on ? 0 : -1; }
  }
  function setLook(v) {
    lk = look(v);
    try { localStorage.setItem(LOOK_KEY, JSON.stringify(lk)); } catch (e) { /* kept for this page only */ }
    showLook(); labels();
  }
  showLook();
  root.addEventListener('click', (e) => {
    if (e.target.closest('.hb-theme')) return setLook({ ...lk, dark: !lk.dark });
    const ink = e.target.closest('.hb-ink');
    if (ink) setLook({ ...lk, ink: ink.dataset.ink });
  });
  root.addEventListener('keydown', (e) => {
    const ink = e.target.closest && e.target.closest('.hb-ink');
    if (!ink || !['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown'].includes(e.key)) return;
    e.preventDefault(); e.stopPropagation();
    const all = [...ink.parentNode.querySelectorAll('.hb-ink')], k = all.indexOf(ink) + (e.key === 'ArrowLeft' || e.key === 'ArrowUp' ? -1 : 1);
    const next = all[(k + all.length) % all.length];
    setLook({ ...lk, ink: next.dataset.ink }); next.focus();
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
    if (act === 'save-story' || act === 'share-label') { await labelsReady(); return { blob: await canvasBlob(slot.querySelector('canvas.hb-label')), name: say(S.file, { year: yearName, card: 'label' }) }; }
    if (act === 'save-square') { await labelsReady(); return { blob: await canvasBlob(root.querySelector('canvas.hb-label-sq')), name: say(S.file, { year: yearName, card: 'label-square' }) }; }
    return { blob: await cardPng(slot.querySelector('.hb-c')), name: say(S.file, { year: yearName, card: kind }) };
  }
  const labelsReady = () => (document.fonts && document.fonts.ready ? document.fonts.ready.then(() => Promise.all([...root.querySelectorAll('canvas.hb-label')].map((cv) => drawLabel(cv, m, S, num, false, lk)).concat(drawLabel(root.querySelector('canvas.hb-label-sq'), m, S, num, true, lk)))) : Promise.resolve());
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
      const blob = await labelVideo(m, S, num, lk, vtype, { signal: making.signal, progress: (p) => { msg.textContent = S.video_making + ' ' + Math.round(p * 100) + '%'; } });
      msg.textContent = vtype.ext === 'webm' ? S.video_webm : '';
      const name = videoName(S, m.year, vtype.ext);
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
