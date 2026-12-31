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
  setting (0 / 30 / **90** / 365; 0 deletes what is there), at most 200 versions a playlist.
- Room: 20 MB, 60 MB when a year is kept. A playlist of 1,000 songs that changes every day takes about
  140 KB for 90 days and 350 KB for a year (ten new songs a day), so a hundred of them fit. Past it the biggest files lose their
  older half until a tenth is free; a new playlist is not started when one version of each would leave no
  room for changes. The page, the API and the CLI say who was shortened and who is not followed.
- Written by one low-priority thread of its own: a sync hands its listing over and goes on; who reads
  waits for what was handed over (`settle`). One lock for the folder, so no two writers wait for each other.
- A change costs one comparison, whatever the versions kept: ids first, names only for what the ids do not
  settle, each cleaned up once (`SongSet.Names`). The old versions keep their counts.
- The user's own files in a Spotify playlist (`spotify:local:`) are no part of a version: no service takes
  them back.
- Liked songs carry the account they were read from: another account's can only be copied.
- A list known to be short (`leftOut`, `answeredShort`) is not written. An empty one over a playlist that
  had songs is believed only when it is still empty a day later.
- On this device only: not in the configuration file, not shared between app and server.

## The ways back (`sync/TimeMachine`)

`plan()` reads the playlist as it is now and writes nothing. `restore()` plans again right before it writes,
under the target's lock: a sync may have put the songs back since the page was opened. Both read through
`WholeListing`: when the count and the listing differ, the playlist is asked for once more; a couple of songs
(or 2%) apart both times the same way is how that service counts, anything else is **not read whole**: only
a copy is offered, and the reason is said.

| Way | What it does |
|---|---|
| `missing` (first) | adds the songs that left; removes nothing |
| `copy` | a new private playlist as it was; also when the playlist is gone |
| `exact` | the playlist as it was: also removes what came since, and the old order where the service can reorder and a move costs no quota (else the result says the songs are at the end) |

Guards: `exact` removes only the songs the person was shown, and only when at least half of the missing songs came back; an empty version
offers no way; the playlist as it is now is recorded first, so going back can itself be undone; the
same target locks as a sync; a sync with removals that would undo it is named before,
and so are the other syncs of the playlist (two-way, multi sync, a mirror of it); a playlist of somebody
else's is only copied; a version not read whole (`unread` songs, or `unsure`: no count from the service and a
list that may have ended early) never offers `exact`; the API, MCP and CLI want `seen` for `exact`; a block of songs whose answer was lost is looked for before it is sent again.

## Before each run (`sync/RunCopies`, `sync/RunMoment`)

The versions thin out with age, so "as it was before this sync" would often be only near. `RunCopies` keeps
the list a run read, right before it writes (one call in `SyncEngine.apply`), when the run changes something:

- From what the run has in hand, no request. A list the service did not give whole makes an entry without
  songs, and the run's row says so. When only a few songs could not be read, the copy is kept with their
  number. When the run read the playlist a second time, the copy is of that reading. A playlist the run has just made has none.
- The last 5 of each playlist (the setting *Copies kept*, 0 to 10), one gzip file a playlist, the older ones as
  differences; 20 MB in all, the playlist untouched for longest goes first.
- Written by the history's low-priority thread; a failure is a line in the log.
- Measured (`PutBackTest.aBigLibraryFitsTheRoom`): about 82 bytes a song
  with its five copies, so 200 playlists of 250 songs (50,000) take about 4 MB, a fifth of the room; the
  sync waits about 5 ms a run for it, the rest is done by the other thread.

`RunMoment` finds a run's copy, else the nearest version before it (`own` false). The playlist is the one the
report names (`targetService`, `targetAccount`, a hash): a sync edited since does not send an old run to its new
playlist. Reports from before 2.6.0 have none: only a copy with that run's id counts. `exact`: just before the run and whole.
`AfterPutBack` tells what
the playlist's syncs would do next: the same changes again, equal lists again (two-way, multi), or the same
removals in another playlist. Going back drops the pair links of the songs it moved, so a two-way or multi
sync reads them as new or missing and never as removed by the person: nothing is taken out elsewhere.
Pausing is offered, on by default, on the page and in the app; off unless asked in the API and the CLI.
`StoreData.undoPauses` is written before a sync is paused and cleared when it is on again or the person says to
leave it: the Syncs page asks as long as it is there. A run that waited for the playlist looks again whether its
sync is still on.

## Limits

- It knows a playlist from the first time a sync or a backup reads it with this version.
- A change made and undone between two reads is not seen.
- Songs no longer in the service's catalogue cannot be put back: they are named.
