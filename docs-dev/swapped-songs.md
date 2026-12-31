# Songs gone or swapped by their service (2.6.0)

"This is no longer your version", and the weekly look for songs that no longer play, in one list
(`sync/PlaylistNotices`), one notice a day at most and one switch (`Settings.unplayableCheck`, as before).
Guide: `docs/guide/swapped-songs.md`. Nothing is ever put right by itself.

## Where a swap is seen (`sync/SongSwaps`)

- **In every whole listing** a sync, a backup or the look hands to the time machine (`PlaylistHistory.record`):
  compared with the newest version, on its writer's thread, without a request. With the history off there is
  nothing to compare with.
- **In the weekly look**, where the service says itself what it plays instead (Spotify's relinking).

Two questions; a wrong yes is worse than a swap missed.

1. **Another recording?** Not when the code is the same, or title, version, artist and nearly the length. A
   length within 1.5 s outweighs a title that only says more ("Live" added by a reissue) or was translated;
   never "remix", "cover" and the like. The clean version of an explicit song is a swap.
2. **Was it the service?** What the listing gives (`MusicProvider.entryProof`):

| Proof | Services | How |
|---|---|---|
| `ENTRY_ID` | TIDAL, YouTube, YouTube Music, Qobuz, Apple Music (playlists) | the entry a person made holds another song |
| `ADDED_DATE` | Spotify, Deezer | a song dated before the last reading, which did not have it |
| `NONE` | the rest, and their likes | same place, same neighbours, same song in another version, no sync writes there: shown as "maybe you changed it yourself", never told |

The same id with another length or code is a swap too, unless many change at once: then it is the connector
that describes them another way. What Trackhop itself replaced is noted and never taken for one.

Not looked at: playlists of others, albums, podcasts, the user's own servers.

The entries' ids (shortened) and the lengths of the last reading are in `<playlist>.marks`, beside the
versions: the files of the time machine are as they were, and a Trackhop without this reads them.

## The answers

- *Put mine back* (`sync/SwapBack`): the same song where it is still offered, else surely the same recording under
  another id. Not found: nothing changes. It goes through `LibraryTools.applyUnplayable`, so it has its undo. Where
  the service would take out every copy of the other one, that one stays, and it is said.
- *It's fine like this*: this pair is not brought up again; another change is. "Remove from this list" says it of the
  whole card.

## A song that plays again (`sync/PlaysAgain`)

The songs that did not play and that the person kept (`LibraryTools.leaveUnplayable`, `SongSwaps.acceptGone`) or took out
(`applyUnplayable` with remove) are in `plays-again.json`: 500 at most, 365 days, in the backup too. A replaced one is not.

- **The look** goes with the weekly one, and by itself where that is off (`Settings.playsAgain`, on from the start): each song once
  a week at most, 50 of a service in one look (the ones not looked at for longest first), 1.5 s between two requests, and a
  "too many requests" ends it for that service until the next week.
- **What counts as playing**: `MusicProvider.offers` by id (`PLAYABLE` only; `UNKNOWN` is not a yes), else `offer` or `track`. When its id
  does not play, one search, and only a version a sync would take alone and the service says it plays. An id the service
  called playable while its own playlist said it was not proves nothing until it has said no once.
- **The question** is in the news (`Kind.AGAIN`), with Yes and No on Android's notification. A no holds until "Ask me again".
- **The yes** reads the playlist and the song again under the tools' lock, writes through `LibraryTools.applyHeld`, so it has its undo, and
  takes the songs out of what the time machine notes as removed.
- **The syncs** never add a song taken out that way (`takenOut` in `SyncEngine.plan`), nor the same recording under another id while the
  look is on: `note_taken_out` counts them. In a two-way sync it leaves the other side as any song taken out by hand.

| Service | Requests |
|---|---|
| TIDAL | one for 20 songs |
| Apple Music | one for 100 songs, catalogue and library apart |
| YouTube (own key) | 1 unit for 50 songs; 10 searches a look |
| Spotify (API) | one a song |
| Deezer | one a song |
| the others | one search a song |

## What the look costs (`sync/PlaylistCheck`)

A playlist read in the last 6 days by anybody is not read; one at a time, 1.5 s between two; 10,000 songs a
service and look, the ones not seen for longest first; "too many requests" ends it for that service.

| Service | Requests |
|---|---|
| Spotify (API) | one for 100 songs with the user's market; a second one where something was relinked |
| Deezer | one for 100 songs |
| TIDAL | one for 20 songs |
| Apple Music, YouTube Music | the ordinary listing |
| YouTube (own key) | 2 units for 50 songs, at most 1,000 units a look and never past half of the day |

From the API sizes in the code, not measured on real accounts.
