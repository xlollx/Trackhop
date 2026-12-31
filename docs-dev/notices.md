# Notices to the people who use Trackhop

"Amazon Music changed something, a fix is on its way." A plain sentence, shown once in the bell and on the card of the
service it is about, only in the versions it names, until its last day. It is not news, not a tip and never an
advertisement: only something that stopped working, or that the person has to do.

**How to write one, from a phone too, and how to take it back:** `docs/notices.md` in
[xlollx/trackhop-plugins](https://github.com/xlollx/trackhop-plugins) (a copy is in `plugins-registry/docs/notices.md`).

## How it travels

- It is written in `notices.json` of `xlollx/trackhop-plugins`, checked and signed there by the workflow that signs the plugin
  list, and read at `https://xlollx.github.io/trackhop-plugins/notices.json`. Code: `notify/SiteNotices.kt` in core,
  `ui/SiteNoticesUi.kt` in the app, `SiteNoticesWeb.kt` on the server. It has nothing to do with the plugins: it is read
  whether they are on or off, in the stores' builds too. Until the first publishing the address answers 404, and
  nothing is shown.
- It is read once a day at most: by the app when it is opened, beside the look for updates (which asks GitHub's API, so
  this is a request of its own), by Docker and Desktop from the scheduler. When the file has not changed that is one empty
  answer (`If-None-Match`); when it has, the file and its signature. The request says "Trackhop (plugin API 1)" as every
  request to that site, and nothing else: no version, no build, no id, no cookie. The version is compared on the device.
  Without a connection it is tried again after an hour.
- The switch is **Settings › About › Notices from Trackhop**. Until somebody touches it, it is on where **Automatic
  update check** is on. It is off in the F-Droid build and where F-Droid, IzzyOnDroid, Obtainium and the like installed
  Trackhop: [F-Droid](https://f-droid.org/docs/Anti-Features/#tracking) counts a look at the developer's site that nobody
  asked for as *Tracking*. On a server `SONGPORT_UPDATE_CHECK=false` keeps it off, whatever the switch. The privacy page says it.

## If somebody else could write that file

A sentence of theirs would stand inside every Trackhop with our name on it: "your session ended, sign in here". No code could
come with it, but a person would believe it. So:

- the file counts only with a signature of the plugin list's key (`PluginRegistry.KEYS`). What is signed is
  `trackhop-notices-v1`, a new line, and the file's bytes: a signed plugin list can never pass for a notice, nor the other way
  round;
- `generated`, the time it was signed, only grows: a file older than the copy here is refused. Every notice has a last
  day, 90 days from its writing at most, after which nobody sees it;
- the words cannot hold an address, and are shown as words, never as HTML. The one link a notice may have is a page of
  trackhop.org, opened in the browser. No button does anything;
- each of these is checked here again, signed or not.

What is left: who can merge into `main` of that repository (the owner's account) can write one; an old file served to a Trackhop
that has no copy yet can show a notice that was taken back, until its last day; and a file taken away shows nothing.
