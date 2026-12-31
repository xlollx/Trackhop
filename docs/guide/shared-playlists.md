---
title: A playlist shared by a group, each on their own service
description: Share one playlist with friends or family who use different music services (Spotify, TIDAL, Apple Music, YouTube Music, Deezer, your own server), kept in step through an encrypted channel with nothing to set up, a file in your own cloud, a folder you share or your own Trackhop server. Free and open source, no account.
---

# A playlist shared by a group, each on their own service

A **shared playlist** is one playlist for a group of people who don't all use the same service:
one listens on TIDAL, another on Spotify, a third on YouTube Music. Each of you keeps your own copy
on your own service, and Trackhop keeps the copies in step: a song added by one of you shows up
for the others, a song taken out goes from everyone's copy.

There is no public playlist and no server of ours in between. The group's changes travel through
an **encrypted channel** (on [ntfy.sh](https://ntfy.sh), a free public service, or on your own ntfy
server), with nothing to set up and no account; or, if you prefer, through **a file in your own
cloud**, a **folder you share**, or **your own Trackhop server** (Docker) when one of you runs one.

Only want to show a playlist to someone, not share it? [Send its link](shared-links#send-a-playlist):
it opens in a browser, on the services that have it. And if only you change the playlist and the others
just want it on their own service, [let them follow it from the link](shared-links#let-others-follow-a-playlist):
no group, and they stay unnamed if they like.

## Ways for the group to meet

The person who creates the group picks one; everyone in the group uses the same. *Automatic* is chosen
for you: if you don't know which to take, leave it. The others are under *Other ways*.

**Automatic: an encrypted channel, nothing to set up.** Trackhop makes the group a channel of its own on ntfy.sh;
you send the invite, the others open it, and that is all. The changes travel through an
[ntfy](https://ntfy.sh) server, ntfy.sh or one you run yourself. Everything is encrypted on each
phone or computer before it leaves, with a key only the group has; the server sees messages it cannot
read on a topic named after that key, never the group's name, its songs or its members. The key
travels in the invite, so **anyone with the invite can read the group**: send it only to the people
you are inviting, and not in a public place. The server does see that someone sends and fetches
messages, and from which internet address, as any server you connect to does.

**A file in your cloud** (from Trackhop 2.6). You keep one file in your own cloud: Google Drive, Dropbox,
Nextcloud, or any other that shares a file by link and hands the file itself to whoever has the link,
without a sign-in. Trackhop writes the playlist in it after each sync, and the others read it by its link.
They need no account with that cloud, and Trackhop asks the cloud for no permission: it only knows the file you
made.

1. *Make the file*: on Android the phone asks where to save it, and you pick your cloud there. On Desktop
   and Docker you give a folder that the cloud's program keeps in step on that computer. Trackhop puts one file in it.
2. In the cloud's own app or site, share that file so that **anyone with the link can view** it, and
   paste the link in Trackhop. It is tried at once, as a friend's Trackhop would: if the cloud asks
   to sign in, or the link leads to another file, you are told before the group is made.

What is in the file is encrypted with the group's key, which only the invite holds: the cloud, and whoever finds
the link, see scrambled text. The cloud does see that the file is read, and from which internet addresses; and in the
file, how many groups it serves, the random code of each, how large each part is and when it changes. Whoever has left
the group still holds its key, and can go on reading until you make a new group. One file is
enough for all your groups. Don't edit, move or delete it: its link would stop working, and you would have to make
another on the group's page (*Your file*). On an iPhone Trackhop can read such a file, not make one: to start a
group there, take *Automatic* or a Nextcloud folder.

Who only follows needs nothing more. A friend who should **add songs** makes a file of their own on the
group's page (*Your file*) and sends you its link; you add it there with *Add a friend's file*, and make them a
curator. From then on the files name each other, so nobody else has to paste anything.

A cloud can take some minutes to pass on a new version, and may hand out an old one meanwhile: Trackhop
knows by a number inside, and never goes back to it.

**A Nextcloud or ownCloud folder** (from Trackhop 2.6). One of you makes an empty folder, shares it with a public link that
**allows editing**, and gives Trackhop that link, with its password if it has one. The invite carries it, so everyone
reads and writes in that folder without an account there. The files are encrypted as above; but whoever has the invite
can also delete them. They come back with each member's next sync.

**A shared folder.** Each member's Trackhop writes one file in the folder and reads everyone else's.
A Google Drive, Dropbox, Nextcloud or Syncthing folder will do, if you can all open it and Trackhop can
write in it: on Android, one the phone's folder picker lets you choose (when an app's folders are not
listed there, use *A file in your cloud* instead); on Desktop and Docker, any folder of the computer. Who can read the group is who can open
the folder: the files are not encrypted, so the company that stores the folder can read them, as it can
read anything else you keep there. The invite holds no secret: on its own, it lets nobody in. On an
iPhone there is no such folder for Trackhop: use *Automatic*.

**My Trackhop server.** For someone who runs [Trackhop on Docker](docker) and has set
*Settings › Advanced › Coordinate with my server* in the app. Creating the group makes a mailbox for
it on that server, with a key for that group alone; the key travels in the invite. The others need
no account on the server: the key opens the group's mailbox and nothing else there (not the
server's syncs, settings or accounts, nor any other group). Again, **anyone with the invite can read
the group**: send it only to the people you are inviting. What the server keeps is not encrypted:
whoever runs it can see the group's songs (titles, artists, ISRCs), the members' names and
services, and who added or took out each song, and when. Who is a curator they can work out too,
from the signed list of curators, but they cannot change it, nor change the playlist: the server only stores what
the members' phones signed, and each phone checks every signature itself. The server also sees which
internet address each member syncs from. A server that is off or unreachable only delays the
group: changes wait on each phone until the next sync. Nothing is deleted by age, so someone back
after months catches up from where they were.

Whichever way, reading is not writing: changes count only when a curator signed them (see below),
so someone who got hold of the folder or the invite can follow the playlist but not change it.

## Who changes what

- **Curators** change the playlist for everyone: what they add or take out reaches the whole group.
  The person who creates the group is the first curator, and can make anyone else a curator too.
  A group always has at least one.
- Everyone else **follows**: they receive the changes, nothing they do reaches the others. Each
  person who follows picks how their own copy behaves:
  - **Exact copy**: their playlist stays the same as the group's; a song they add themselves is
    taken out again, a song they take out comes back.
  - **Keep my additions**: what they add stays in their own playlist only, and is never sent.

Roles are kept by the app itself, not just shown on screen: every change is signed with its
author's key, and the list of curators is signed by the group's creator. A change from someone
who isn't a curator is ignored by everyone, whatever app wrote it.

## When a service doesn't have a song

Every member's Trackhop looks each song up on their own service, the way any sync does. A song that
your service can't find is **never removed for the others**: it waits in your sync's review, where
you can pick a match by hand or leave it out of your copy.

## When two people change the same song

The most recent change wins. If one curator takes a song out and another adds it back later, it
stays. A song taken out stays out: an old copy of the group's files (a sync app's conflict copy,
say) doesn't bring it back.

## Step by step

**Creating the group**

1. *Tools → Shared playlists → Create a group*, or *⋮ → Share with a group* on a sync's card. From
   Trackhop 2.6 this works on Desktop and Docker too, on the page of the same name.
2. Pick **your service and your playlist** (the songs it holds become the group's), give the group
   a name and say how the others will see you.
3. **Choose how the group meets**, or leave it as it is:
   - *Automatic* (already chosen): an encrypted channel on ntfy.sh. With *Use another ntfy
     server* you put the address of your own; if it needs sign-in, enter your access token
     (`tk_…`), or your user name and password there.
   - *Other ways → A file in your cloud*: make the file, share it, paste its link.
   - *A Nextcloud or ownCloud folder*: paste the folder's public link.
   - *Shared folder*: pick the folder your group shares, as your phone sees it. On Desktop, write
     the folder's path; on Docker, a folder the server's administrator has given to the container.
   - *My Trackhop server*: offered when *Coordinate with my server* has your server's address and
     API token. The token stays on your phone; only the group's key goes in the invite.
4. On the group's page, **send the invite**: the others scan the QR code with their phone's camera,
   or you send them the link. For an encrypted channel, the page reminds you that the invite is
   the key to the group (for your Trackhop server too).

**Joining**

1. Open the invite link on the phone (or send it to Trackhop with *Share*), or paste it in
   *Tools → Shared playlists → Join with a link*.
2. Check the **group code** under the link (20 characters in four groups, like `Q9W1D-FWF07-7YMGA-183F5`):
   it must be the same as the one on the group's page of whoever invited you (ask them, or look at
   their screen), group by group. A link changed on its way would show another code. The invite
   page on trackhop.org shows it too.
3. Pick **your service**: Trackhop makes a new playlist there, named after the group.
4. For a group on a shared folder, **choose the shared folder**, the same one the group uses. For
   the other ways there is nothing to choose: the invite says where the
   group is.
5. The playlist fills up with the group's songs on the first sync. You join as someone who
   follows; the creator can make you a curator from the group's page.

## The group's page

- **Sync now**: sends your changes and brings in everyone else's. The group's syncs also run on
  their own, every 6 hours; their cards wear a group mark. From Trackhop 2.5, on an ntfy channel or a
  Trackhop server, new songs are also looked for about once an hour and brought in when there are
  any. So a song reaches the others within about an hour of being sent, and it is sent at the next
  run of whoever added it, or at once with their **Sync now**. Songs taken out wait for the usual
  run. A sync you set to run less often, or at a time of day, is left as you chose.
- **Invite**: the QR code and the link, to add someone else.
- **Songs from a Telegram chat** (curators): a chat you write songs in feeds the group. Write a
  title there, or send a link, and the song goes into your playlist and from there to everybody,
  each on their own service. The others need no Telegram. [How it works](chat-to-playlist#a-chat-that-feeds-a-group).
- **Members**: who is in the group, on which service, and their role. The creator changes roles
  here.
- **Your file** and **Add a friend's file**, in a group that meets through files in your clouds.
- **Who changed what**: the group's log, newest first.
- **Change folder**, if the shared folder moved (for an encrypted channel or a Trackhop server,
  the server it uses), and **Leave group**: you stop receiving changes,
  your playlist stays as it is on your service, and the songs you added stay with the group.

## Several playlists, one invite

From Trackhop 2.1 a group can share a **collection**: several playlists behind one invite, code or
channel. When you create a group, choose **Several playlists together**, name the collection and tick
the playlists; you can also have the playlists you create later added to it.

Whoever joins picks **All** (every playlist, the ones added later too) or **Pick** (only the ones they
tick; new playlists are then proposed, with Add or Ignore, never added by themselves), and one or more
of their services: on several services each playlist is kept the same on all of them. A playlist of
the same name they already have is used, and the tracks it holds stay.

The collection is one card in Syncs, with a switch per playlist: switch one off and it stops syncing
and stays as it is on your service. Each playlist inside works like a shared playlist of its own.

## Good to know

- On a shared folder, everyone in the group needs access to the folder: inviting someone to the
  group means sharing the folder with them too, in the app the folder belongs to.
- Each member has one file in the folder, written by their Trackhop. Leave the files alone; a copy
  a sync app makes on a conflict is fine, Trackhop reads it too.
- An ntfy server keeps messages only for some hours. So each member's Trackhop sends the whole
  group again from time to time, followers' too: someone whose phone was off for days catches up
  completely as soon as any other member's Trackhop syncs.
- ntfy.sh takes about 250 messages a day from each internet connection. A group sends only what
  changed, usually one message for a run, so ordinary playlists stay far from that. When it is
  reached, the group's page says so, and until when: **nothing is lost**, the changes wait and go out
  by themselves. A very large playlist (from about two thousand songs) is sent in parts, over some days; for one
  like that your own ntfy server, a folder or a Trackhop server is quicker.
- Trackhop 2.6 and older versions work together in one group. A file in your cloud and a Nextcloud folder need
  2.6 for everyone: an older Trackhop does not take their invites, and the invite's page says so.
- What the clouds themselves say about such links: Dropbox stops a link that is read too much (on its free plan, 20 GB or
  100,000 downloads in a day), far more than a playlist needs. Google Drive has a limit it does not publish. OneDrive
  does not promise the file without a sign-in: Trackhop tries the link and tells you.
- An ntfy server that needs sign-in: each member enters their own access token or user name and
  password, when joining or later on the group's page (*Sign-in to the ntfy server*). They stay on
  that phone and never go in the invite, which only says the server needs sign-in; give each member
  an account (or token) with read and write access to the group's topic.
- A curator can move a group on ntfy to another ntfy server: *Change server* on the group's page.
  The group is written there first, then a signed word of the move goes on the old server, and
  the others' Trackhop follows it on their next sync (a word signed by someone who is not a curator
  is ignored). Anyone who missed it (the old server gone, or a phone off for longer than the server
  keeps messages) opens the group's new invite: Trackhop sees it is the same group and only changes
  the server. A server that needs sign-in asks each member for their own on the group's page.
- On your Trackhop server, the group's creator can **Replace the key** from the group's page: the
  current invite stops working for everyone, to shut out someone who should no longer read the
  group. Send the new invite to the members you want to keep; opening it in Trackhop swaps the key
  and they keep their place and role. The server's owner can also delete the group's mailbox, or
  turn the server's API off, which closes every group on it ([details](docker#shared-playlists-on-this-server)).
- Trackhop Desktop answers only the computer it runs on: for a group, use a Docker server the
  members' phones can reach.
- The group's key stays on your phone: a configuration file leaves the group's syncs out. On a new
  phone, join the group again with the invite.
- Large removals wait for a confirmation in the sync's preview, as in any two-way sync.
- Each phone is its own member: on a second phone, join with the invite again (and, to change the
  group from there too, ask the creator to make it a curator).
- Only the phone that created the group can change roles. If it is lost or reset, the group goes on
  with the curators it has, but nobody can change them any more: to start over, create a new group.

Related: [keep playlists in sync](sync-playlists) between two services of your own, and
[shared links](shared-links) to send someone a song or a playlist on their own service.
