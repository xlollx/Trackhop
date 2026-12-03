---
bridge: false
title: KKBOX playlists and charts as a source for your playlists
description: Use a public KKBOX playlist or chart, from a pasted link, as the source of a sync with Trackhop, with your own free KKBOX Open API key. Catalogue only. Free and open source.
---

# KKBOX (catalogue only, preview)

[KKBOX](https://www.kkbox.com) is the music service of Taiwan, Hong Kong, Singapore, Malaysia and
Japan. Trackhop reads its **public playlists and charts** as the source of a sync, from a pasted link
or from the list of charts, towards any other service. It never reads or writes your KKBOX account:
there is no sign-in, only the public catalogue.

In every build: the Android app (Google Play included), [Desktop](desktop) and [Docker](docker), through
KKBOX's official Open API.

## Your own free key

KKBOX's Open API reads the catalogue only with an app key. Trackhop ships **none**: you make your own,
free, and the limits are yours alone (like [YouTube Music with your own Google key](youtube-google-key)).

1. In Trackhop open **Services**, add **KKBOX**: the setup guide opens.
2. Sign in at [developer.kkbox.com](https://developer.kkbox.com/) with your KKBOX account and create a
   new app in the console (any name, for example Trackhop).
3. Copy its **Client ID** and **Client secret** into Trackhop, then tap to connect.

The key stays on your device (or your server), encrypted with the rest of your sign-ins. KKBOX's
public web pages are behind a bot check, so they are not read: the API is the way.

## Use a link

1. In KKBOX, open a playlist or a chart and copy its link. Links like
   `https://www.kkbox.com/tw/tc/playlist/…`, `https://play.kkbox.com/playlist/…` and
   `https://event.kkbox.com/content/playlist/…` are recognised.
2. Start a new sync and paste the link as the source; pick the destination as usual. Or pick one of the
   listed **charts** and **new hits** playlists.
3. The sync runs like any other, by hand or on a schedule.

## What works

| | |
|---|---|
| A public (shared) playlist or chart from its link | Yes |
| The list of KKBOX's charts and new-hits playlists | Yes |
| Matching with ISRC | Yes: KKBOX lists the ISRC of its tracks |
| Your own KKBOX library, favourites, a destination | No: catalogue only |

## Good to know

- The **Taiwan catalogue** is read (KKBOX's home territory); a song only licensed elsewhere is still
  listed, and may end up in the review.
- Long playlists are read 500 songs a call, up to 10,000.
- It is marked **preview**: written on the documented API and tested against sample answers, not yet
  against many real keys. If something does not behave as written here,
  [report it](reporting-a-problem).

## When it fails

- *"KKBOX needs your own Open API key"*: set it up in Services first.
- *"KKBOX refused this key"*: check the Client ID and the Client secret in the setup guide.
- *"This KKBOX playlist could not be found"*: it is private, was removed, or is not in the Taiwan
  catalogue.

See also: [Shared links](shared-links), [NetEase Cloud Music and QQ Music](netease-qq-music).

[Back to the guide](./)
