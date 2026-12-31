# Put a playlist in order — design

Dev note. Engine `sync/PlaylistOrder.kt`, app `ui/OrderPlaylist.kt`, server `OrderWeb.kt` (page, API), `trackhop order`,
three MCP tools.

## The rule: only moves

`MusicProvider.reorderTracks` was made for syncs that keep the order. Here it runs on a playlist the person made, so only
the ways that cannot lose a song are used:

- one move a request (Spotify, TIDAL, YouTube, YouTube Music, Jellyfin/Emby): whatever stops it leaves every song in;
- the order alone in one call (`ordersAlone`: Deezer, iBroadcast), from a listing known to be whole (`WholeList`).

Off, with the reason on the page: services where an order is sent by writing the playlist again (`reorderWritesWhole` with
`orderDropsUnlisted` and not `ordersAlone`), Jellyfin/Emby playlists that hold a song twice, likes and library lists,
playlists that are not the person's own, more than 1,500 songs, and listings that are not whole.

## The steps of a run

1. Read again; another list than the one shown: nothing is moved.
2. Copy of the order (`RunCopies.beforeOrder`, also with the copies before syncs off: Undo needs it).
3. `reorderTracks`, under the same lock and lease as a sync's writes.
4. Read once more, fresh, and compare: done, in part, or changed by somebody else meanwhile.

Undo is the same run towards the copy; done, it uses the copy up, so two orders in a row are undone one by one.
A shuffle depends on its seed and the songs only: one that stopped goes on with the same seed.

## Details of the orders

Songs without the detail go last, also backwards. Tempo is `Track.bpm`, kept in memory only, from the listing itself (TIDAL).
Deezer gives it only song by song, one request each: not used.

## YouTube

A move costs quota. The page says how many are left today and a plan that does not fit is refused before the first move.
