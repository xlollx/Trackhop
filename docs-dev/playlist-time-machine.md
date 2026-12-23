# Playlist time machine — design

Dev note. Status: engine, API, CLI, MCP, server page and app page in place. What a playlist was at an
earlier date, what came and went between two dates, and the way back.

## What was there before

- `DestinationCopies`: the target service saved whole before a big sync (last 5). Restore only adds.
- Dated CSV backups (`LibraryTools.backupAll`): 5 versions of each playlist.
- `Vanished` (Discover): the songs that left, as one list with no dates to go back to.
- Undo of the last removals of a sync.

None of them answers "how was this playlist three weeks ago". The first two are read by the time
machine as extra moments, not copied into it.

## Decision: one small store of differences, filled by reads that happen anyway

`sync/PlaylistHistory`: each time a sync, a backup or a copy has read a playlist whole, the list is
compared with the last one known, and a change becomes a version. **No request is made for it.**

- One file per playlist: its songs once, the newest order, older versions as differences.
- Kept: every change of the last 2 days, then one a day, after a month one a week, for the days of the
  setting (0 / 30 / **90** / 365; 0 deletes what is there), at most 150 versions a playlist and 20 MB in
  all (the biggest files lose their oldest versions first).
- A list known to be short (`leftOut`, `answeredShort`) is not written. An empty one over a playlist that
  had songs is believed only when it is still empty a day later.
- On this device only: not in the configuration file, not shared between app and server.

## The ways back (`sync/TimeMachine`)

`plan()` reads the playlist as it is now and writes nothing. `restore()`:

| Way | What it does |
|---|---|
| `missing` (first) | adds the songs that left; removes nothing |
| `copy` | a new private playlist as it was; also when the playlist is gone |
| `exact` | the playlist as it was: also removes what came since, and the old order where the service can reorder |

Guards: `exact` removes only when at least half of the missing songs came back; an empty version
offers no way; the playlist as it is now is recorded first, so going back can itself be undone; the
same target locks as a sync; a sync with removals that would undo it is named before.

## Limits

- It knows a playlist from the first time a sync or a backup reads it with this version.
- A change made and undone between two reads is not seen.
- Songs no longer in the service's catalogue cannot be put back: they are named.
