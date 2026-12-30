# Notices to the people who use Trackhop

"Amazon Music changed something, a fix is on its way." A sentence in twelve languages and at most one link,
shown once in the bell and on the card of the service it is about, only in the versions it names, until the day
it ends. It is not news, not a tip and never an advertisement: only something that stopped working, or that the
person has to do.

## How it travels

- The file is `docs/data/notices.json`, served as `https://trackhop.org/data/notices.json`, with its signature
  beside it (`notices.json.sig`). Code: `notify/SiteNotices.kt` in core, `ui/SiteNoticesUi.kt` in the app,
  `SiteNoticesWeb.kt` on the server.
- It is read once a day at most: by the app when it is opened, beside the look for updates (which asks GitHub,
  not our site, so this is a request of its own), by Docker and Desktop from the scheduler. When the file has not
  changed that is one empty answer (`If-None-Match`); when it has, the file and its signature. The request says
  "Trackhop" and nothing else: no version, no build, no id, no cookie. The version is compared on the device.
- The switch is **Settings › About › Notices from Trackhop**. Until somebody touches it, it follows the switch of
  the update check. It starts **off** in the F-Droid build and where F-Droid, IzzyOnDroid, Obtainium and the like
  installed Trackhop: [F-Droid](https://f-droid.org/docs/Anti-Features/#tracking) counts a look at the developer's
  site that nobody asked for as *Tracking*. On a server `SONGPORT_UPDATE_CHECK=false` keeps it off too.

## Why it is signed

Whoever can write on the site (a stolen GitHub account, a merged pull request nobody read well, the domain) could
otherwise put a sentence of theirs inside every Trackhop, with our name on it: "your session ended, sign in here".
No code could come with it, but a person would believe it. So:

- the file counts only if signed with a key that is **not on GitHub**: not in the repository, not in a secret;
- an older file served again is refused, and every notice ends by itself;
- the words cannot hold an address; the link can only be a page of trackhop.org or of Trackhop's repositories on
  GitHub, and in a store's build only of trackhop.org;
- words are shown as words, never as HTML.

What is left: with the site in their hands, somebody could change the page a true notice leads to, or take the
file away (then nothing is shown).

Until the key's public half is in `SiteNotices.KEYS`, Trackhop asks nothing and the switch is not there.

## The key, once

On a computer of the owner's, never in a workflow or in a cloud session:

```sh
python3 scripts/site_notices.py key ~/trackhop-notices.pem
```

1. Keep a copy offline. Put the line it prints in `KEYS`.
2. `python3 scripts/site_notices.py sign ~/trackhop-notices.pem`, so that the empty file is signed as well.
3. The privacy page says what is read, in the same change.
4. Release. Versions without the key never read the file.

To change the key: add the new public half beside the old one, release, sign with the new one when the versions
that only know the old one have faded, then take the old one out. If it leaked: a new version at once, without it.

## Writing a notice

```json
{
  "format": 1,
  "generated": "2027-01-10T08:00:00Z",
  "notices": [
    {
      "id": "example-2027-01",
      "services": ["example"],
      "from": "2.6.0",
      "to": "2.6.1",
      "until": "2027-01-31",
      "in": ["app", "server"],
      "text": { "en": "Example Music changed something: syncs to it fail. A fix is on its way.", "it": "…" },
      "link": "https://trackhop.org/whats-new"
    }
  ]
}
```

| Field | |
|---|---|
| `id` | Never used before: small letters, digits, hyphens. A person sees an id once in the bell, for good. New words that everybody should read need a new id. |
| `services` | Service ids as in `GET /api/v1/services` (without what follows `@`): the cards it is on. Empty: the bell only. |
| `from`, `to` | The first and the last version that show it. `to` is the last one **without** the fix. The app and the servers have different numbers sometimes: then write two notices. |
| `until` | The last day (UTC), 90 days from now at most. |
| `in` | `app` (GitHub and F-Droid), `store` (Google Play, AppGallery, the Microsoft Store), `server` (Docker, Desktop and the iPhone app). |
| `text` | English always, 300 characters at most; the other eleven languages of the app when there is time. No address in it. |
| `link` | Optional: one page of ours. |

A notice with `store` never speaks of the Bridge, of plugins or of a service those builds don't have, and never
sends anyone to a download. The script stops the first two; the service is for whoever writes to check.

```sh
python3 scripts/site_notices.py check
python3 scripts/site_notices.py sign ~/trackhop-notices.pem
```

Commit `notices.json` and `notices.json.sig` together (a pull request, as any change to the site). People see it
within a day of opening Trackhop. To take a notice back, remove it, sign and commit: it leaves the bell too.
