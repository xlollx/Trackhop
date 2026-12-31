# Notices inside Trackhop

"Amazon Music changed something, a fix is on its way." A sentence that Trackhop shows once in its bell, and on the card of
the service it is about until its last day, only in the versions it names. It is not news, not a tip and never an
advertisement: only something that stopped working, or that the person has to do.

They are written here, in [`notices.json`](../notices.json), because this repository already has a key that Trackhop knows.
They have nothing to do with the plugins: who has none reads them too. Only the owner writes them.

## Writing one, from a phone too

1. On github.com open [`notices.json`](https://github.com/xlollx/trackhop-plugins/edit/main/notices.json) to edit it. It is `[]`
   when there is nothing to say. Put this in its place and change it:

```json
[
  {
    "id": "example-2027-01",
    "services": ["example"],
    "from": "2.6.0",
    "to": "2.6.1",
    "until": "2027-01-31",
    "in": ["app", "store", "server"],
    "text": {
      "en": "Example Music changed something: syncs to it fail. A fix is on its way.",
      "it": "Example Music ha cambiato qualcosa: le sincronizzazioni non riescono. La correzione è in arrivo."
    }
  }
]
```

2. **Commit changes**, on a new branch, and open the pull request it offers. The check `check` says in its summary what will be
   shown, where and until when, or what is wrong.
3. Merge it. [Publish](../.github/workflows/publish.yml) signs it and puts it online in some minutes. Each Trackhop reads it
   within a day of being opened.

**To take it back**, put `[]` again, the same way: it leaves the cards and the bell too, at the next daily look.

| Field | |
|---|---|
| `id` | Never used before: small letters, digits, hyphens. A person sees an id once in the bell, for good. New words that everybody should read need a new id. |
| `services` | The ids of the services whose cards show it: `spotify`, `apple`, `ytm`, `deezer`, `tidal`, `amazon`… (what `GET /api/v1/services` of Trackhop's server calls them, without what follows `@`). None: only the bell. |
| `from`, `to` | The first and the last version that show it. `to` is the last one **without** the fix. |
| `until` | Its last day (UTC), 90 days from now at most. After it nobody sees it, whatever happens here. |
| `in` | `app` (GitHub and F-Droid), `store` (Google Play, AppGallery, the Microsoft Store), `server` (Docker, Desktop, iPhone). |
| `text` | One or two plain sentences, 300 characters at most. English always; the others Trackhop speaks are it, fr, de, es, pt-BR, pl, ru, tr, zh, ja, ko. No address, no HTML. |
| `link` | Optional: one page of https://trackhop.org, no other site. |

One for the store versions does not speak of plugins, of the Bridge or of a service those versions do not have, and does not
send to a page that offers a download. The check stops the first two; the rest is for whoever writes.

## What stands behind it

- What is signed is the line `trackhop-notices-v1` and then the file. A signed plugin list has no such line, so it can never pass
  for a notice, nor a notice for a list.
- `generated` is the time of the run that signed it, and only grows: Trackhop refuses a file older than the one it has.
  Somebody who served an old file again to a new Trackhop could show a notice of ours that was taken back, until its last day.
- Trackhop shows the words as words, and leaves out a notice with an address in them or a link to another site, signed or not.
- Whoever can merge into `main` can write one ([security-model.md](security-model.md)): a sentence with Trackhop's name on it. No
  code, no button and no other site can come with it.
