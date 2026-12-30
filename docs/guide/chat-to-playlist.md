---
title: Turn a Telegram or WhatsApp chat into a playlist
description: Export a chat where you keep or share music, open the file in Trackhop, and get its audio files, song links and names as a playlist for Spotify, Apple Music, YouTube Music and more. Read on your device. Free and open source.
---

# Turn a chat into a playlist

Many people keep their music in a chat: a Telegram group with only themselves in it, a channel full of
audio files, a WhatsApp group where friends send each other songs. Trackhop (since 2.6) reads the
chat's export and makes a playlist of it, in the order of the chat.

## 1. Export the chat

**Telegram**, with [Telegram Desktop](https://telegram.org/blog/export-and-more) on a computer:

1. Open the chat, then its menu and **Export chat history**.
2. Leave out photos, videos and files: the music itself is not needed, only its names.
3. As the format, choose **JSON**, not HTML.
4. Export. The file to use is **`result.json`**.

*Export Telegram data*, in Telegram Desktop's settings, exports all your chats at once: Trackhop
then lists the songs of all of them together. For one chat, export only that one.

**WhatsApp**, on the phone ([WhatsApp's own page](https://faq.whatsapp.com/1180414079177245/)):

1. On Android, open the chat, then **⋮ › More › Export chat**. On iPhone, open the chat, tap the
   contact's or the group's name, then **Export chat**.
2. Choose **Without media**.
3. Save the file: a **`.txt`**, or a **`.zip`** with the text in it. Trackhop takes both.

## 2. Open it in Trackhop

- **On the phone**: *Tools › Songs from a text › Open an exported chat*.
- **On Desktop and Docker**: *Tools › Songs from a text*, the second box.
- **From the command line**: `trackhop songs result.json`, and `--save-as "My chat"` to keep it.
- **From a script**: `POST /api/v1/tools/chat` with the file as the body ([API](docker#api)).

A long chat takes a moment: the file is read a piece at a time, so its size does not matter.

## 3. Look at the list, then save it

Trackhop lists what it found and saves nothing yet. Untick what you do not want, give the playlist a
name and save it: it becomes a **File playlist**, and *Send to a service* makes a playlist of it on a
service you have connected, each song found the way a sync finds songs.

From here on it can go by itself: with a bot of your own in the Telegram chat, each new song written
there reaches your playlist. See [Music in your Telegram chat](notification-channels#music-in-your-telegram-chat).

## A chat that feeds a group

Friends who already send each other songs in a Telegram chat can get them as a playlist, each on their
own service. From Trackhop 2.6, in three steps:

1. Make a [shared playlist](shared-playlists), or open one you are a curator of.
2. On its page, choose **Music in your Telegram chat** and pick the chat, or set one up there.
3. Send the group's invite to your friends: they choose their service and get the playlist.

A song written in the chat goes into your playlist of the group, and from there to everybody. One
of you sets this up; the others need neither the bot nor Telegram. Whoever writes in the chat then adds songs for
the whole group, so choose a chat of people you trust with that. Nothing is taken out this way: a song leaves when a curator
takes it off their playlist.

## What counts as a song

- **Audio files** sent as music: artist, title and length, as Telegram saved them. When a file has no
  artist, its name is read (`Artist - Title.mp3`); one with only a title is listed but not ticked.
  Voice messages are left out.
- **Links to a song** on Spotify, Apple Music, YouTube, Deezer, TIDAL and the other services Trackhop
  can read, short links included. A YouTube video that does not look like a song is listed but not ticked.
- **Names written as `Artist - Title`**, or a title in quotes followed by *by* and the artist.

A song sent many times is listed once, with the number of times, where it came first.

## What happens to the rest of the chat

It is dropped while the file is read. The other messages, people's names and phone numbers are not
shown, not kept, not written in the log and not sent to anybody, and no AI is asked, even if you have
connected one. In the app the file never leaves the phone; on Desktop and Docker it goes only to your
own Trackhop. For a song known only by its link, Trackhop asks that song's service for its name.

## If it does not work

- *Trackhop cannot read a chat in this file*: from Telegram it is usually the HTML format. Export again
  and choose JSON.
- *No song found in this chat*: songs written another way, such as "listen to Tall Grass, it is great",
  are not guessed. Copy that part and paste it in *Songs from a text*, where you can also ask your own AI.
- At most 10,000 songs are taken from one file; the page says when there were more.

A list you already have as text? See [Turn a text list into a playlist](text-list-to-playlist).
