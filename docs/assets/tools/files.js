// What the playlist-file tools (/reorder, /merge, /stats, /lidarr-list, /text-to-playlist) share and
// that needs no page: the files they write, and how a file that was read becomes one list of songs.

/** The files a list can be written as, in the order the pages offer them. */
export const OUTPUT_LIST = ['csv', 'm3u8', 'xspf', 'jspf', 'wpl', 'zpl', 'text'];

export const TYPES = {
  csv: 'text/csv', m3u8: 'audio/x-mpegurl', xspf: 'application/xspf+xml', jspf: 'application/json',
  wpl: 'application/vnd.ms-wpl', zpl: 'application/vnd.ms-wpl', text: 'text/plain',
};

/** The output that keeps the kind of file that came in, where we write it (a library or an OPML list goes out as CSV). */
const SAME = { csv: 'csv', m3u: 'm3u8', pls: 'm3u8', xspf: 'xspf', json: 'jspf', text: 'text', wpl: 'wpl' };
export const sameOutput = (format) => SAME[format] || 'csv';

/** The songs of a file that was read, as one list: a library or a playlist export alike. */
export const tracksOf = (read) => (read.library ? read.library.asOneList() : read.tracks) || [];

/** "Night drive.m3u8" as "Night drive". */
export const baseName = (fileName) => String(fileName).replace(/\.[^.]+$/, '') || String(fileName);
