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
| added | the service, else the first time the time machine saw the song in the list |
| explicit | the service |

## The destination is never emptied

1. A list that cannot be read stops the run: a sum with a part missing is not a result.
2. A list that comes short holds the removals back; a short `minus` list stops the run (it would let
   back in what it should keep out).
3. A list that had songs and comes empty is not believed for a day.
4. A result less than half of what the target holds waits for a yes, even where the sync follows every
   change of its source.
5. An empty result removes nothing (the engine's old rule), and the engine's cap on removals is unchanged.
6. Songs on the target that cannot be judged now stay there.
7. A target inside its own rules is refused, and so are rules that read themselves.

Tests: `RuleListTest`, `RulesSyncTest`.

## Left out on purpose

A random order (every run would rewrite the target), nested conditions (or/and groups: a playlist by
rules can read another), and asking other catalogues for a missing year or genre (requests).
