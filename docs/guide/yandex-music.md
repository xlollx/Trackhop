---
bridge: false
title: Yandex Music playlists and liked songs as a source (experimental)
description: Read your Yandex Music playlists and liked songs with Trackhop and copy them to another service or your own server. Experimental, read only, unofficial, with a token of your own. Free and open source.
---

# Yandex Music (experimental, read only)

**We have not yet tried this on a real account.** Nobody on the project can reach Yandex Music, so it was
written from what is publicly known of the service and tested on made-up answers. It is in Trackhop since
2.5.0, and it may not work at all. If you use it, [tell us how it went](#report-how-it-went).

Yandex Music works in Russia, Belarus and Kazakhstan, and this connector only there. With this connector
Trackhop reads your account as the **source** of a sync, towards any other service, your own server or a file:

- your playlists, and the ones of other people you saved;
- your liked songs, the newest first.

It **only reads**. It has no way to add, change or delete anything on Yandex Music. Saved albums,
followed artists and playlist links are not read yet.

Only in the GitHub and F-Droid builds, [Desktop](desktop) from this site and [Docker](docker). The Google
Play, AppGallery and Microsoft Store builds do not have it.

## Before you start

- **It is unofficial.** Yandex has no public interface for other apps, and could change or close this
  one at any time.
- **You need a token of your own.** Trackhop cannot get one for you and this page does not explain how
  to. The tokens in use today belong to Yandex's own app, and Yandex could object to their use
  elsewhere. A **second account** is safer than your main one.
- **A token is like a password.** Never send it to anyone, and never put it in a report. Trackhop keeps
  it on your device or server, sends it only to `api.music.yandex.net` and never writes it in its log.
- **It must run where the service answers.** Trackhop, on your phone, computer or server, has to
  connect from a country Yandex Music serves.

## Connect it

1. In Trackhop open **Services**, add a service and search for **Yandex** (it is under *Regional*).
2. Paste the token alone, not a web address, and connect. Trackhop checks it with two reads.
3. Make a sync with Yandex Music as the source. Begin with a **small playlist** and a **new playlist**
   as the target.

To stop, disconnect the service in Trackhop: the token is deleted from your device or server.

## What the messages mean

| Message | What to do |
|---|---|
| Yandex Music did not accept the token | It is wrong or has expired: paste a new one. |
| Yandex Music does not answer from this country | The connection Trackhop uses is outside the served countries. |
| Yandex wants to check that you are not a robot | Open music.yandex.ru in the browser on the same connection, pass the check, try again later. |
| Yandex Music gave only … of … songs | The answer was cut short, so Trackhop did not use it and changed nothing. Try again later. |
| Yandex Music asks to slow down | Wait a few minutes. A running sync waits by itself. |
| Yandex Music gave an answer Trackhop does not understand | Please report it (below): the service answers differently from what we expected. |

## Good to know

- Songs that are no longer available stay in the list, marked as such.
- Yandex Music gives no ISRC (the code that identifies a recording), so songs are matched by title,
  artist and length.
- A list of more than 10,000 songs is refused rather than read in part.
- When Yandex Music counts more songs than it gives, a sync that removes songs still adds the new ones,
  takes nothing off the target and says so.
- In a multi sync Yandex Music can only be the playlist the others copy from.

## Report how it went

Good or bad, it helps: [open an issue](https://github.com/xlollx/Trackhop/issues/new/choose) and attach
the technical details report (Settings › *Sync log* › *Share technical details*). Your token is never in it.
Names of playlists and songs from the log can be: read it before you post it. See
[Reporting a problem](reporting-a-problem).
