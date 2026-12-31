# Where is this song?, and the playlists kept an eye on

`sync/SongFinder.kt`, `sync/SongFile.kt`, `sync/WatchedPlaylists.kt`; what they say: `sync/FinderWords.kt`.

## Why copies of its own

A search never asks a service: hundreds of playlists read for one question would take minutes, and on
YouTube the day's quota. The time machine has the songs, but as differences in gzipped JSON: too slow to
open 200 of them on a phone. So each playlist also has one plain file, `song-finder/<key>.txt`: a header
line, the songs' words folded (one line per song), the songs' fields. A search reads the header and scans
the words as bytes; only the lines that match are read as songs.

Measured (`SongFinderTest.aLargeLibraryAnswersAtOnce`, and on a device `SongFinderSpeedTest`, which fails
past a second): 200 playlists of 1,000 songs take 26 MB; one song about 0.1 s, a word that many
songs have 0.13 s, a letter wrong 0.3 s on the build machine.

The files are written by whoever writes a version in the time machine, and by the button that reads the
playlists again. With the time machine off only the button writes them; turning it off deletes them.

## What is certain and what is not

- What is on the page may be days old, and says so. Before a song is taken out or added, the playlist is
  read again (`WholeListing`), before the question and once more before writing, under the sync's own lock.
- One entry goes, the nearest to where the user saw it. A service that can only take every copy of a
  song says so in the question (`removesSingleEntry`).
- `putBack`: syncs that write here; `reach`: syncs that take a removal to other playlists. By the syncs'
  settings, not by their last run.
- Added is the id that another playlist of the same service has, before any search.
- A refresh takes a fifth of YouTube's day at most and leaves half of it to the syncs.

## Playlists kept an eye on

At most 20, a setting (they go in the backups). How each was the last time is a file of the device,
`watched/`: on a new device the first look tells nothing. Read once a day by the platform (`WorkManager`,
the server's runner) before the day's notice, so what is new is in the same notice (`PlaylistNotices`).
Not read whole, or suddenly empty: nothing is told, the next day tries again.

Refused before anything is kept: lists that renew themselves (every day everything would be news), and
other people's playlists on a Spotify key, which may read only its owner's.
