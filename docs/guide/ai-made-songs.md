---
title: "How many AI-made songs are in your playlists?"
description: "Trackhop looks through your playlists and liked songs for artists on a public community list of AI-made music: at least how many, which ones, and what you can do."
---

# AI-made songs in your playlists

Music made with AI ends up in playlists without anybody noticing: a recommended song, a playlist
somebody shared, an artist nobody has ever seen. **Trackhop** can look through your playlists and
liked songs and tell you **at least** how many of the songs are by artists that people have listed as
AI-made, and which ones.

## Where

**Tools** → pick the service → **AI-made songs**. Choose one playlist, or all of yours and the liked
songs, and tap **Check**. It is in the Android app and on [Desktop and Docker](docker), so on an
iPhone too, through your own server ([iPhone and iPad](iphone)).

The look only reads. You can leave the page or stop it: **Continue** goes on from the playlist where
it was.

## How it knows

It does **not** listen to the songs. It looks for their artists on a public list kept by a community,
the same one the *Skip known AI artists* switch uses, renewed once a week
([the sources and their licences](../ai-artists-sources)). So:

- **The number is a minimum.** An artist nobody has listed yet is not found.
- **A name alone is never sure.** You see two figures, for example *12 sure, 5 to check*: the percentage
  comes from the sure ones only.
- **The list can be wrong.** It holds people's judgements, not proof. If an artist you know is on it
  by mistake, choose **Not AI**: Trackhop does not bring them up again, on any service.
- **No service helps here yet.** Some of them mark AI-made music in their own apps, but none gives
  that mark to other programs, so Trackhop does not show it, and does not guess it.

Every song says why it is there:

| It says | It means | Figure |
|---|---|---|
| Artist on the community's list | The service gives the artist's own id, and that id is on the list. Another artist with the same name is not taken for it. Spotify only: the list holds Spotify's ids | Sure |
| Same name as a listed artist, may be somebody else | The service gives no id the list knows, and the whole name is the same as that of one artist on the list. Look for yourself before you do anything | To check |
| Featuring a listed artist | The main artist is not on the list, a guest is | Neither |

So on every service but Spotify all the songs found are to check. **Select all** ticks the sure ones only.
Two artists written in one field ("Luna, Nova") are read as two, never as one called "Luna Nova".

The *Skip known AI artists* switch goes by the id too, or, where there is none, by a whole name of two
words or more: a name of one word alone never keeps a song out.

The *Skip known AI artists* switch goes by the same rule: a name of one word alone never keeps a song out.

Very short names, and names that several listed artists share, are left out where there is no id.

## What you can do

Nothing happens by itself. Tick songs, then:

- **Remove** takes them out of their playlists. It asks first, and **Undo** puts them back.
- **Move to a playlist** puts them in another playlist of yours, or in a new one, and only when they are
  seen there takes them out of where they were. A new playlist stays, empty, if you undo the move.
- The question also says **what your syncs would do**, playlist by playlist: "This sync would remove them
  on Deezer too" (a mirror from that playlist, a two-way sync that spreads removals, a shared playlist) or
  "This sync would put them back" (one that writes into it: block the artists too, or switch it off).
- **Undo** takes back the last change, then the one before it: the last five are kept.
- **Not AI**: the list is wrong about this artist. For good; you can take it back in
  **Settings › Blocklist**.
- **Block in syncs**: Trackhop's syncs do not add this artist's songs any more. What is in your
  playlists stays.

On a service that lets no app take songs out of a playlist, you see the list and can block artists or
mark them as not AI.

**Report a missing artist** opens the community list's own public form on GitHub, with the name filled
in. Nothing is sent unless you submit it there.

## From the terminal and the API

`trackhop ai-songs spotify` looks and prints the songs, numbered, and under them the mark of that look.
`trackhop ai-songs remove spotify 1 3 --look <mark>` says what taking two of them out would do, and what
your syncs would make of it; `--yes` does it, `--new "To hear again"` moves them to a new playlist,
`trackhop ai-songs undo spotify` puts them back ([the command](cli)). A number is always the same song
within one look, whatever you removed since; after another look the old numbers are refused.
`all` instead of the numbers takes the sure ones, `--by-name` those to check too.

The API has the same under `/api/v1/services/{service}/ai-songs` ([API](docker#api)): without
`"confirm": true` a removal is only described.

[Unplayable tracks](unplayable-tracks) · [Remove duplicate songs](remove-duplicates-spotify) · [Back to the guide](./)
