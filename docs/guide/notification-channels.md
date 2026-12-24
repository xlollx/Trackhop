---
title: Playlist sync notifications on Telegram, ntfy, Discord, Slack, Matrix, Gotify, Pushover or Apprise
description: Get a message on Telegram, ntfy, Gotify, Discord, Slack, Matrix, Pushover or Apprise when a playlist sync adds or removes songs, fails or has songs to review, or fill a playlist from your own Telegram chat. In the Trackhop app, on Desktop and on Docker, with your keys kept encrypted.
---

# Notifications on Telegram, ntfy, Discord and more

Trackhop tells you on the phone when a sync changes something or fails. With **notification
channels** the same news can also reach a chat or a push service you already use: a Telegram bot,
an ntfy topic, a Discord or Slack channel, a Matrix room, Gotify, Pushover, or any of the services
[Apprise](https://github.com/caronc/apprise-api) reaches. Handy for syncs that
run at night, or on a [server](docker) nobody looks at.

## Set one up

In the app: **Settings › Notifications › Notification channels › Add a channel**. On
[Desktop](desktop) and [Docker](docker): **Settings › Notifications** on the web page.

1. Pick the kind of channel and give it a name.
2. Fill in what it needs (the steps for each are below and in the app, next to the fields).
3. Under **Tell me when**, tick the events you want:
   - a sync added or removed tracks;
   - a sync failed;
   - tracks to review;
   - removals waiting for your confirmation;
   - new releases of your artists (a weekly [New releases](new-releases) sync found new music).
   - a scheduled sync went ahead without a copy of its destination (the copy taken before a big
     sync could not be made).
4. Tap **Send test**: a test message arrives, or the channel's line says why it didn't. In the app, tap
   **Save** afterwards: the test alone doesn't keep the channel. On Desktop and Docker you save first, then send the test.

Add as many channels as you like, each with its own events: failures to your phone through ntfy,
everything else to a family Discord channel, for example.

## What each one needs

- **Telegram**: make a bot with @BotFather and paste its token; send the bot a message, then enter
  your chat id (@userinfobot tells it). In the app, **Find my chat id** lists the chats that wrote to
  the bot, newest first: tap one to fill it in. The test says plainly when the chat id is the bot's
  own id, or when the bot was never started (open it in Telegram and tap Start).
  In a group with topics, messages go to *General* unless you enter a **topic id**: the number
  after the group's in a message link from that topic (`t.me/c/…/<topic>/…`). Or write to the bot
  from that topic (`/start@yourbot`) and **Find my chat id** lists it as *Group › Topic*, filling
  both fields.
- **ntfy**: subscribe to a topic in the ntfy app and enter it; the server is ntfy.sh or your own.
  On ntfy.sh anyone who knows a topic can read it: pick one hard to guess, or use an access token
  for a protected topic.
- **Gotify**: in Gotify, *Apps › Create application*, then enter the server's address and the app's
  token.
- **Discord**: the channel's *Settings › Integrations › Webhooks › New webhook › Copy webhook URL*.
- **Slack**: an app with an incoming webhook for a channel; paste its URL.
- **Matrix**: an account (a bot's is best) that is in the room: the homeserver, its access token and
  the room's id.
- **Pushover**: your user key (on pushover.net's front page) and the API token of an application you
  create there.
- **Apprise**: the address of your Apprise API with the key of a saved configuration
  (`https://apprise.example.org/notify/<key>`), and optionally a tag: only the services with that tag
  get the message.

## Music in your Telegram chat

Since version 2.6.0 the same bot can do more than send notices: a Telegram chat of your own can fill
your playlists, and write down what is new in them. *Tools → Telegram chat*, in the app, on
[Desktop](desktop) and on [Docker](docker).

**From the chat to a playlist.** Write a song in the chat as *Artist - Title*, send its link from any
music app, or send or forward its audio file: it goes to the playlist you chose, on any service. The
bot answers with a 👍 when the song is there, and with one short line only when it did not find it or
is not sure. An audio file is never downloaded: Trackhop reads the artist and the title that Telegram
shows with it.

**From your playlists to the chat.** Choose some playlists, and the bot writes the songs that are new
in them, in one message, with links to your services. What a playlist holds on the day you choose it
is not written.

**Commands**, if you turn them on: `/sync` and a name starts that sync, `/last` tells how the last
ones went, `/help` lists them. None of them deletes anything.

### Set it up

1. In Telegram, open **@BotFather**, send `/newbot`, choose a name and copy the token. The bot is
   yours: Trackhop has none of its own, and no server in between.
2. Make a **group with only you and the bot**, or open the bot and tap *Start*. Write something there.
3. In Trackhop, *Tools → Telegram chat → Set up a chat*: paste the token (or use the bot of a
   notification channel you have), tap **Find my chat**, and choose it.
4. On the chat's page, **Choose the playlist…** makes an ordinary [sync](sync-playlists) that starts by
   itself when a song arrives, and only adds.

### Good to know

- **In a group, a bot does not see ordinary messages** until you make it an administrator, or send
  `/setprivacy` to @BotFather, choose *Disable*, and add the bot to the group again. Trackhop checks
  this and says so on the chat's page.
- **Telegram keeps new messages for 24 hours.** Desktop and Docker read them within seconds, as long as
  they run. The phone reads them about once an hour, when Android lets it, and all the time while the
  chat's page is open; if it stays off for more than a day, what was written meanwhile is lost.
- **A Telegram channel works too**, but there the bot cannot tell its own posts from yours: songs are taken
  from a channel only when it gets no sync notices. In a group both go together.
- **One bot, one reader.** The app and a server cannot both read the same bot: choose one, or make two
  bots. When two read it, Trackhop says so and leaves it alone for a while.
- **What was written before the bot came in** it cannot see. Export the chat from Telegram Desktop and
  open it in Trackhop: [Turn a chat into a playlist](chat-to-playlist).
- **WhatsApp** has no bots for personal chats, and the unofficial programs that act as one get numbers
  banned, so Trackhop does not use them. Share a song from WhatsApp to Trackhop, or
  [export the chat](chat-to-playlist).

### What is read and kept

- Only the chat you chose. Somebody else who writes to your bot gets no answer, and nothing of what they
  write is kept.
- Of a message, only the song is kept: its title, artist, link and time. Who wrote it, and every other
  word, is dropped at once. A line in small letters that only looks like a song is not looked up, unless
  you are alone in the chat with the bot.
- The token stays encrypted with your sign-ins. It is not in the exported set-up (only the encrypted
  backup carries it), nor in logs or problem reports; the chat's id and name are left out of those too.

## Privacy

- The message holds the sync's name, how many songs were added and removed, and the error's first
  line: never your sign-ins, tokens or server addresses.
- The channels' keys are kept encrypted with your sign-ins and are never put in an exported set-up.
  A channel that comes with an imported set-up stays off until you turn it on and enter its key.
- A message only goes to the address you entered: Trackhop never follows a redirect elsewhere.
- Sending happens apart from the sync: a channel that fails is noted and never makes the sync fail.

The full details for the server, and the `trackhop notify` command, are in the
[Docker guide](docker#notifications).

[All guide pages](./)
