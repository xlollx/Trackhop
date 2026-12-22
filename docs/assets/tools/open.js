// Reads the fragment of a universal link (trackhop.org/open#…), for docs/open.html. The format is the
// one android/core/…/sync/UniversalLink.kt writes: base64url (no padding) of raw DEFLATE of UTF-8 text,
// one record per line, fields separated by tabs. Keep the two in step (open.test.mjs).

export function b64(s) {
  s = s.replace(/-/g, '+').replace(/_/g, '/');
  while (s.length % 4) s += '=';
  const bin = atob(s), out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export async function inflate(bytes) {
  const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
  return new TextDecoder('utf-8').decode(await new Response(stream).arrayBuffer());
}

/** What the text says, or an error when it is not a link of ours or holds no song. */
export function parse(text) {
  const lines = text.split('\n');
  const head = lines[0].split('\t');
  if (head.length < 4 || head[0] !== '1') throw new Error('format');
  const items = lines.slice(1)
    .map((l) => { const f = l.split('\t'); return { title: f[0] || '', artist: f[1] || '', isrc: f[2] || '' }; })
    .filter((i) => i.title);
  if (!items.length) throw new Error('empty');
  // "P:2:3:301": the second of three links of a long playlist, starting at its 301st song.
  const kind = head[1].split(':');
  const parts = parseInt(kind[2], 10) > 1 ? parseInt(kind[2], 10) : 1;
  return {
    single: kind[0] === 'T', total: parseInt(head[2], 10) || items.length, name: head.slice(3).join('\t'), items,
    part: parts > 1 ? (parseInt(kind[1], 10) || 1) : 1, parts, first: parts > 1 ? (parseInt(kind[3], 10) || 1) : 1,
  };
}

/** The songs a fragment carries. Rejects on anything incomplete or damaged. */
export async function read(fragment) {
  return parse(await inflate(b64(fragment)));
}
