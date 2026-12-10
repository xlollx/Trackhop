---
title: "Known AI artists: sources and licenses"
description: "Where the Skip known AI artists list comes from, the sources and licenses behind it, and how to correct an entry. Community judgments, not proof."
---
# Known AI artists: sources and licenses

The "Skip known AI artists" switch (Blocklist, in the app and on the server) uses a list of artists that
people have reported or reviewed as AI-generated. It is **not a guarantee**: these are community
judgments, not proof, and a real artist can be listed by mistake. Trackhop builds the list weekly into
[trackhop.org/data/ai-artists.json](https://trackhop.org/data/ai-artists.json) with
`scripts/ai_artists.py`, one entry per Spotify artist id, each tagged with the sources that name it.
The file is a modified, merged copy of the lists below; we changed only its format.

To correct an entry, use the form of the list that names it (the app's "Report as AI" opens the first one).

| Source | Data license | Used | Link |
|---|---|---|---|
| spotify-ai-blocker by CennoxX (`cennoxx`) | MIT (repository, copyright 2026 CennoxX) | Yes | https://github.com/CennoxX/spotify-ai-blocker |
| loved.music AI Artists (`loved`) | CC BY 4.0, "credit loved.music with a link to https://loved.music" | Yes | https://loved.music, https://github.com/gounetmusic/loved-music-ai-artists |

## What is behind the CennoxX list

Its README ("Data Sources") says the list combines community submissions with artists imported from:

- loved.music AI Artists, CC BY 4.0 (above; also used by us directly).
- Zoundhub, formerly Soul Over AI (CC BY 4.0 as Soul Over AI). Zoundhub's own data terms are not clear
  (site "All rights reserved", no data license), so **we do not download Zoundhub**. Entries that reached
  the CennoxX list were published by its author under MIT; if an owner of that data objects, we remove them.
- Spotify AI Blocklist by eye-wave, GPL-3.0 (https://github.com/eye-wave/spotify-ai-blocklist).

Compatibility: MIT and CC BY 4.0 data may be redistributed with attribution (done here and in the app's
note). GPL-3.0 and AGPL-3.0 may be combined (GPLv3 section 13): the AGPL part covers Trackhop's code, the
list stays a separate data file under its sources' terms, and the data is not code. Nothing here limits
what GPL-3.0 allows. CC BY 4.0 asks for credit, a link to the license
(https://creativecommons.org/licenses/by/4.0/) and a note that the data was modified: this page is that.

## Not used

- Zoundhub (https://zoundhub.com): data license unclear, no permission asked yet. Not downloaded, not bundled.
- Soul Over AI: no longer updated; its entries come only through the lists above.
- MusicBrainz tags, streaming services' own AI labels: no public API, or too noisy.
