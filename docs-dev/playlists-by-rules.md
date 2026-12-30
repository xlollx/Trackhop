# Playlists by rules — design

Dev note. Status: engine, API, CLI, MCP, server page and app page in place. A source made of rules
over lists the user already has, used as the source of an ordinary sync.

## What was there before

`LibraryFilter` (one-off playlists from an iTunes or rekordbox file) and `PlaylistOps` (merge, split,
sort: one-off, on one service). Nothing that stays up to date and nothing across services.

## Decision: a provider, not a new kind of sync

`providers/RulesProvider` (service `rules`, no sign-in, read only) lists the rule lists as playlists.
A sync, a multi sync, the API and the CLI use one as any other source; the engine learned only that a
source may work its list out of others (`worksOutItsList`, `readsFrom`, `undecided`, `readNotes`).
The rules (`sync/RuleList`) are in the settings: they travel in the configuration file, merged by id.

Songs of `from` (any, or all of them) less those of `minus`, then the filters (artists, not artists,
genres, years, added in the last N days, explicit), the order, the limit. The same song from two
services is one (ISRC, else artist, title and length).

## What is not known is never hidden

Each filter answers yes, no or *unknown*. A song no filter refuses and one cannot judge is left out
(default) or kept, by the user's choice, and always counted and named: in the preview, in the run's
report, in the API (`unjudged`, with what was missing).

| Field | Where it comes from |
|---|---|
| year | the album's edition, as the service gives it (a remaster has its own year) |
| genre | Apple Music, Subsonic, Jellyfin, Synology and files; the others do not say |
| added | the service, else the first time Trackhop saw the song in the list (`SongDates`) |
| explicit | the service |

### First dates (`sync/SongDates`)

One line a song, for each list without dates that a rule on the days reads, kept on its own: it does not
depend on the time machine's setting, and starts from its versions when there are any. A song under a new
id is the same song; one missing for under a week was only not listed; when more songs are new at once than
there were, nobody can say what happened and they have no date. Songs there at the first look can be judged
only once that day is older than the days asked for: the preview and the report say from when.

## Not read whole: nothing is added, nothing is removed, and the run says why

1. A list that cannot be read stops the run: a sum with a part missing is not a result.
2. So does one that is not read whole (`WholeListing`: count and listing differ twice), on either side:
   short in `from` it takes songs off, or lets others in under a limit; short in `minus` it lets songs in.
3. A list that had songs and comes empty is not believed for a day, nor a `minus` list that lost more than
   half of its songs. The last sizes are kept with the rules (`rule_list_sizes`), not in the time machine.
4. A result less than half of what the target holds waits for a yes, even where the sync follows every
   change of its source.
5. An empty result removes nothing (the engine's old rule), and the engine's cap on removals is unchanged.
6. Songs on the target that cannot be judged now stay there. What a run could not judge travels with its
   own songs, so another reading of the same rules changes nothing for it.
7. A target inside its own rules is refused, by whichever route or account, and so is one that another sync
   (or a chain of them) copies back into a list the rules read. Rules cannot read themselves.
8. A run holds the lists it reads: it waits for a sync that is writing one of them.

A preview writes nothing down.

Tests: `RuleListTest`, `RulesSyncTest`.

## Left out on purpose

A random order (every run would rewrite the target), nested conditions (or/and groups: a playlist by
rules can read another), and asking other catalogues for a missing year or genre (requests).

## Ready-made ones

`sync/RuleRecipes.kt` fills in a `RuleList` from the playlists the user chooses; it reads and judges nothing,
and what it makes is an ordinary list of rules. Which ones are offered depends on what is connected. The
weekly playlist (Discover Weekly and the like) is offered first only where the connection can read it
(`ChangingPlaylists.weekly`); Spotify's official connection cannot, by Spotify's rule: there the card is the last
and says why, and opens nothing. A sync made from one with a weekly list has "The source renews itself" on
(`RuleRecipes.renews`), as most of its songs go every week.

## Likes by date

Liked songs show the last one saved on top, and most services take no day for a like. Looked up in December 2026:

| Service | The day of a like, read | Written |
|---|---|---|
| Spotify, official | `added_at` | `PUT /me/tracks` with `timestamped_ids`, ordered by the minute: in the Business reference, not in the Personal one, whose `PUT /me/library` takes no day |
| Spotify and Deezer, web | yes | no |
| TIDAL | `meta.addedAt` | `meta.addedAt` on `POST /userCollectionTracks/me/relationships/items` |
| Subsonic, Navidrome | `starred` | no (`star` takes ids) |
| Last.fm, Libre.fm, ListenBrainz | `date.uts`, `created` | no |
| Audius, SoundCloud, Yandex Music | yes | no |
| Jellyfin, iBroadcast | the file's day only: not used | no |

- `MusicProvider.likeDates` says when songs were liked, `likeDateStep` whether the service takes the day (and how far apart two
  likes must be). A service that refused it once is not asked again until the next sign-in (`providers/LikeDates.kt`).
- `sync/LikeOrder.kt`, called from one line of `SyncEngine.apply`, puts the songs to add in order: from the oldest to the newest, a song
  with no day beside its neighbour. It moves songs and never leaves one out, so a wrong day costs a place, not a song.
- No day is given where another two-way sync reads the same Liked songs: it tells a song liked again from one unliked by its day.
- A multi sync keeps the days of its songs on this device only (`GroupState.liked`), the earliest any member says. The signed
  format is as it was. Its list goes from the oldest to the newest: the songs of one block have moments one after the other.
- Never: a like taken off and saved again to move it.
- `KeptMerge.likesByDate` is the way for every service: rules over all the Liked songs (`RuleList.byLikes`: the first day of a song liked
  on two services counts) and a sync to a new playlist. Over 1,500 songs the order is not corrected later (`MAX_REORDER`).

## As a file (`sync/RulesFile`)

JSON with the API's field names, plus `"trackhop": "rules"` and `"version": 1` (raised only when an older Trackhop
would get the rules wrong). Of each list: the service (not the route nor the account), the playlist id and the
name. Left out: the list's own id, the id of the liked songs of a second account, an id that is an address or holds the account's
name; that name is taken out of the playlist names too.

Reading trusts nothing: 64 KB at most, limits on every text, number and count, unknown fields passed over, a wrong value
refused by the field's name. The result is a `RuleList` with a new id that nobody has kept. A list no connected
service lists has the provider `choose:<service>`; `RuleList.problem` says `rules_error_choose` as long as one is
there, so neither a save, a preview nor a sync can use it. On servers of one's own (Plex, Jellyfin…) and
do-it-yourself services the name must agree with the id: another server has another 4711. The liked songs are to
choose when two accounts here have some.

Not there: the API and the command line, which have `GET` and `POST /api/v1/rules` already.
