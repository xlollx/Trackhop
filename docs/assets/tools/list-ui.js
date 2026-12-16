// What the playlist-file tools (/reorder, /merge, /stats, /lidarr-list) share in the page: reading dropped files one
// after the other with the progress line and the messages, and the "Download [as] [format]" row.
// Nothing here makes a request or stores anything.
import { readFile, encode, safeName, OUTPUTS } from './playlist.js';
import { ToolError } from './io.js';
import { OUTPUT_LIST, TYPES, tracksOf, baseName } from './files.js';
import { strings, fmt, num, el, message, dropArea, progress, save } from './ui.js';

/**
 * The files dropped on (or picked in) the drop area of [root] are read one by one; [onLists] gets the ones that could be read:
 * [{ name, base, tracks, format, size }]. A file that cannot be read gives its message under the drop area and is left
 * out. [max] is how many files are taken at a time.
 */
export function listDrop(root, onLists, { max = Infinity } = {}) {
  const errors = root.querySelector('.tool-errors');
  const bar = progress(root.querySelector('.tool-progress'));
  let busy = false;
  async function read(files) {
    if (busy) return;
    busy = true;
    errors.replaceChildren();
    const lists = [];
    for (const file of files.slice(0, max)) {
      try {
        const r = await readFile(file, { signal: bar.start(file.name), onProgress: (done, total) => bar.update(done, total) });
        const tracks = tracksOf(r);
        if (!tracks.length) throw new ToolError('empty');
        lists.push({ name: file.name, base: baseName(file.name), tracks, format: r.format, size: file.size });
      } catch (e) {
        if (e instanceof ToolError && e.code === 'cancelled') break;
        const text = message(e, file.name);
        if (text) errors.append(el('p', { text }));
      }
    }
    bar.stop();
    busy = false;
    if (lists.length) onLists(lists);
  }
  dropArea(root.querySelector('.tool-drop'), read);
  return { errors };
}

/**
 * The row "Download [as] [format]" in [box]. [tracks]() and [name]() give what to write and what to call it when the
 * button is pressed; [suffix] goes after the name in the file's name ("Night drive - reordered.m3u8"). Returns the
 * button, to be disabled while there is nothing to write, and set(output) to change the format.
 */
export function saveRow(box, { start = 'csv', label = strings.download, tracks, name, suffix = '' }) {
  let output = start;
  const select = el('select', { 'aria-label': strings.as, onchange: (e) => { output = e.target.value; } },
    ...OUTPUT_LIST.map((o) => el('option', { value: o, selected: o === output, text: strings.outputs[o] })));
  const button = el('button', { type: 'button', class: 'tool-btn', text: label, onclick: () => {
    const list = tracks(), base = name();
    save(new Blob([encode(output, base, list)], { type: TYPES[output] + ';charset=utf-8' }), safeName(base + suffix) + '.' + OUTPUTS[output]);
  } });
  box.replaceChildren(button, el('span', { text: strings.as }), select);
  return { button, set(o) { output = o; select.value = o; } };
}

/** A text of the page's strings with {n} in it (a pair is one and many), the number written the reader's way: "1 song", "1,204 songs". */
export const count = (text, n) => fmt(text, { n }).replace(String(n), num(n));

const NS = 'http://www.w3.org/2000/svg';
/** A line icon (24 x 24, stroked by the style sheet) with the path [d]. */
export function icon(d) {
  const svg = document.createElementNS(NS, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  const path = document.createElementNS(NS, 'path');
  path.setAttribute('d', d);
  svg.append(path);
  return svg;
}
