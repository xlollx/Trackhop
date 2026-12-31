---
title: Share music links to Trackhop and add tracks
description: "Share a Spotify, Apple Music, YouTube Music, Deezer or TIDAL track link to Trackhop. It is matched and added to one of your playlists after you confirm."
---
# Shared links

Someone sends you a Spotify link and you are on YouTube Music, or on your own Navidrome. Share
that link to Trackhop and the track lands in one of your playlists there, matched the way a sync
matches, and shown to you before it is added.

## Share a track

1. In the app the link came from (a messenger, a browser, the music app itself), tap **Share**
   and pick **Trackhop**. Spotify, Apple Music, YouTube Music, Amazon Music, Deezer and TIDAL
   track links are recognised, short share links too.
2. The **Add to…** sheet opens with the track at the top. If the link's own service is not
   connected, Trackhop reads the title from public pages, with no account involved.
3. Pick **where** it goes: every connected service is listed, the last one used first. Navidrome,
   Subsonic, Jellyfin, Emby and Plex are targets like the others.
4. Trackhop looks for the same recording there. When the service knows the very track (its own
   link, or one song.link maps), you see it as is; otherwise the best match with its score, and
   **Change** shows the other candidates with the usual search.
5. **Add to playlist…** opens the list of your playlists (and liked songs, where the service
   supports it). **Open in…** opens the matched track in that service's app or site;
   **Copy link** keeps the original address.

Playlist links keep working as before: shared to Trackhop, they become the source of a new sync.
A `trackhop.org/open` link holds its songs itself: a song opens this same sheet, a playlist the list of its songs.

## Send a playlist

A playlist's menu (on Docker and Desktop, the playlist's page) has **Send it to someone on another
service**: a `trackhop.org/open` link that anyone opens in a browser, without Trackhop. The songs are
in the link itself; the page searches each one on the service your friend uses.

If your syncs keep the same playlist on other services, **With the playlists on other services**
is on: the page starts with *Open on Spotify*, *Open on YouTube Music*, *Open on TIDAL*… and your
friend opens the whole playlist where they listen. Under the switch is each service, with who can
open the playlist there:

- **Public**, or **whoever has its link**: it goes in the link. Untick the ones you'd rather leave out.
- **Private**: nobody else could open it, so it stays out. A button makes it public there, or lets
  whoever has the link open it where the service has that (TIDAL, YouTube). Trackhop changes one
  playlist at a time, and only when you tap its button.
- **Trackhop can't tell**: some connections don't say who can open a playlist. It goes in; check it on
  the service, or untick it.

Turn the switch off and the link holds only the songs.

A playlist counts as the same when a sync that is on, and has run at least once, keeps the two in step:
a multi sync, a shared playlist or a simple sync. The link never holds your personal servers
(Navidrome, Jellyfin, Emby, Plex…), files, your liked songs, or a playlist without a public address
(Amazon Music, an Apple Music playlist that is only in your library). SoundCloud, Audiomack, Yandex
Music and JioSaavn stay out too: their playlists' addresses can hold your account's name.

The link is a picture of the moment for the songs; the playlists on the services go on changing with
your syncs. A link made with an earlier version still opens, and one made now shows its songs in an
earlier Trackhop too.

## Send a song, an album or an artist

Open a playlist in **Tools › Manage playlists**: the menu of each song shares **the song, its album or
its artist** as a `trackhop.org/open` link; so does the menu of a saved album or of an artist you follow.
On Docker and Desktop it is *Share*, beside each song. The page asks where your friend listens and
opens a search there: an album is looked for by its title and artist, an artist by name.

A link like this shared to Trackhop opens the same choice in the app. A Trackhop older than 2.6.0
can't read an album's or an artist's link, and says so.

## Let others follow a playlist

The same link can also let whoever opens it **follow the playlist**, with a copy on their own service, kept up to date:
your playlist can stay private. It is off until you turn on **Let others follow it**
under a playlist's link. The page then has a part *Follow it on your service*: its button opens Trackhop
(2.6.0 or later), which makes a playlist on the service they pick and brings in what you add and take
out from then on. No friend's account, no group to manage: they only follow.

Before the first link Trackhop says what it means:

- **Whoever has the link can read the playlist**, also if somebody passes it on: its songs and when
  each one came. The link is the key; send it to people, not to a public place, if the playlist is private.
- **Only you can change it.** You don't see who follows it: they are listed only if they give a name,
  and only to you: the name is sealed with your key, so nobody else who has the link can read it. Your own name is optional too; whoever has the link sees it.
- **The songs travel** encrypted through an [ntfy](https://ntfy.sh) server (ntfy.sh or one of yours), which
  sees when something is sent or read, how much, and from which internet address, never the songs; or
  through your own Trackhop server, where whoever runs it can read them.
- **To stop**, *Stop sharing it* under the link or on its page in *Tools › Shared playlists*: nothing new
  arrives any more. The copies already made stay with whoever has them. On your own Trackhop server the
  link stops at once; an ntfy server forgets what was sent within about 12 hours.

The switch is off again each time you make a link, also when others follow the playlist already: a link
without it holds no key. It is one key for each playlist: to shut out a link that went too far, stop
sharing and turn it on again, then send the new link to those you want.

A new song reaches them after your next sync and then theirs, like in a [shared playlist](shared-playlists).
On an ntfy channel somebody who opens the link gets the songs at once if your Trackhop has synced in the
last hours, otherwise after its next sync. On Docker and Desktop the choice is in the playlist's page, over
ntfy; `trackhop link <service> <playlist> --follow` does it from the command line.

## Tell them when a playlist changes

For who wants no channel at all. Under a playlist's link turn on **Offer to tell them when it changes**
and send the link as you always do. When a later sync finds that the playlist changed, *Tools › News about
your playlists* says so (*Road trip: 3 added, 1 removed. Tell them?*). **Tell them** opens your messaging
apps with a short text, the first songs by name and the link. You choose who gets it and you send it:
Trackhop never sends a message, and asks for no permission to send SMS.

Whoever opens the link with Trackhop 2.6.0 or later can make **their own copy** on their service. When the
next link arrives and they open it, Trackhop shows what it would add and take out, and does it only after
a yes, also when only the order is new. On Android the page's *Open in Trackhop* button does it; on Docker, Desktop and the iPhone paste the
message in *Tools › Songs from a text*.

- **Only songs that came with your links are ever taken out.** What they added to their copy stays, and a
  song they took out of it doesn't come back.
- **Only your links can update it.** Each link is signed with a key that your device made for that playlist.
  The link carries its public half: a random code, without your name. The same playlist sent to two people has
  the same code; two playlists of yours have nothing in common.
- **A playlist too long for one link** goes in several the first time, then only its changes. If somebody
  missed one, Trackhop says so and they ask you for the whole playlist, which is under *Send it to someone
  on another service*. Trackhop puts together up to 200 links of one playlist (some 20,000 songs) and reads
  the first 60 of one text: paste the others after, in any order.
- **Only the whole playlist is sent.** When the service lists only a part of it, Trackhop makes no link and
  offers to read it again: the others would take the missing songs for removed ones.
- **Without Trackhop** the page shows what changed, and opens the songs one by one as always.

Trackhop notices a change when it reads the playlist: during a sync that uses it, when you open it or
when it is among those you keep an eye on. The key stays on this device and is in no backup: on another
phone you start again with a new link. Turned off, the next links are ordinary ones and the copies stay as
they are. `trackhop link <service> <playlist> --updates` gives the message from the command line, and
`trackhop open-link "<message>"` reads one.

## Music links open with Trackhop

Off by default. In **Settings › Offer Trackhop for music links**, turn it on and Android lists
Trackhop among the apps that can open music links. Trackhop never takes a link by itself, and which
app opens a tapped one stays Android's choice:

- **Android 12 and later**: a tapped link goes straight to the service's app, or to the browser,
  until you allow Trackhop for that site. *Android's setting for links*, in the same place of
  Trackhop's Settings, opens the page: **Add link**, then tick the sites. A site belongs to one app at
  a time: where the service's app has it, take it off there first (that app's *Open by default*).
- **Android 11 and earlier**: Android asks which app to use.

Turn the switch off and Trackhop disappears from those choices again.

## Open music links on your service

You listen on one service and your friends send links from all the others. In **Settings › Open
music links on…** pick yours once: from then on a link shared to Trackhop, or tapped where you
allowed it above, opens on that service.

- **A song**: the very same recording, where song.link knows it there. When it does not, the
  service's search opens with the artist and the title, and Trackhop says so.
- **A playlist**: opened as it is when it is of your service, or when one of your syncs keeps the
  same playlist there.
- **Something else to do with it** on the same sheet leads to the usual choices: add the song to a
  playlist, copy the playlist, make a sync.

Off by default: with no service picked, Trackhop asks what to do with a link, as before.

This is for the links **you get**. For the ones you send, see [Send a playlist](#send-a-playlist):
that page lets whoever opens it choose their own service.

**On Docker, Desktop and iPhone** the setting has the same name, and its page has a
box to paste a link in (also from *Tools › Add a song from a link*); or ask with `trackhop open-on <link>`, `POST /api/v1/tracks/open` or the MCP tool
`open_link_on`. An iPhone gives a tapped link only to the app of its own site, so Trackhop can't
take it there; a shortcut in the share sheet does the same job. In Apple's **Shortcuts** app: a new
shortcut, **Show in Share Sheet** on, receiving *URLs*; add **URL Encode** of the *Shortcut Input*;
then **Open URLs** with your server's address followed by `/tools/openlink?link=` and the encoded
text. Then *Share › your shortcut* on any music link.

## Where the title comes from

For a link whose service is connected, from that service. Otherwise, in this order: a connected
service that song.link knows the track on; Deezer's public catalogue (Deezer links); Apple's
lookup (Apple Music links); the page's own title (Spotify, YouTube, TIDAL, Amazon). None of these
needs an account. When none answers, the sheet asks you to search by hand.

[Back to the guide](./)
