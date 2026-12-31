# Security model

What stands between a mistake, or an attack, in this repository and the people who use Trackhop. It says what does
not hold, too.

## What a plugin can do to somebody

A plugin is data. Trackhop never downloads or runs code from it, never opens an address found in its answers, sends no
cookies and follows no redirects. A plugin sees an IP address, the time, and which of its playlists is read; the link the user
pasted, when it reads links; its own key, when it has one. It learns nothing of the user's accounts and playlists.

What it **can** do is give wrong songs. A sync that also removes songs follows its source: when the plugin gives other songs, or
validly says that a playlist is now empty, the user's copy changes. Trackhop refuses broken answers whole, but it cannot tell a
wrong list from a right one. That is the real harm a bad plugin can do, and the reason for the rule "an error, never a shorter list".

## What a bad merge can do

`main` is what gets signed. Once a change is on `main`, within a day or so every Trackhop has it:

| Change | What happens to the users of the plugin |
|---|---|
| A new plugin | Nothing until somebody adds it and allows it |
| Another address, key header, `official` turned off, more link patterns (for those who allowed links) | Waits: each user sees old and new, and agrees or not |
| Name, description, notice, home page, a new capability | Applied by itself; a new capability stays off until the user allows it |
| A plugin taken out, or `off.json` | It stops, for everybody, at the next daily look |
| `"play": true` on a plugin | It is offered in the store versions |

So a bad merge cannot move people to another server without their yes, read their keys, or run anything. It can stop
plugins, show misleading text under a plugin's name, and offer a bad one with the look of approval. Undoing it takes
a revert, the publishing run, and up to a day until every Trackhop has looked.

**The address itself is trusted.** The list signs a plugin's manifest, not its answers. If a plugin's server or domain changes hands,
nothing here notices, unless the weekly [health](../.github/workflows/health.yml) call finds it broken.

**The plugins hosted here are part of `main`.** Their playlists come from `generators/`, which nobody's yes stands between: a bad
generator, or false data at its source, reaches everybody who syncs one of those playlists within a week. Wikidata can be
edited by anybody. What limits it: a playlist that lost most of its songs is not taken, a song's name and performer are compared with other
fields of the same item, and a list goes by the number of Wikipedia pages, which takes work to fake. A few wrong songs can still get in.

## Who can sign

- The key is the secret `REGISTRY_SIGNING_KEY`. Only the `sign` job of [publish.yml](../.github/workflows/publish.yml) reads
  it, in one step that runs `openssl` and nothing else.
- **What is signed is made in that job, from `main`**: it takes the commit, puts the manifests of `plugins/` together with
  Python's standard library, and signs the result. It installs nothing, and signs nothing that another job made: not the
  playlists of the plugins hosted here, not a list. The job before it checks the same manifests, and stops it when one is wrong.
- **`main` is trusted.** Somebody who can change it gets a signed list without ever seeing the key.
- **A repository secret can be read by any workflow in any branch of this repository**, so by everybody with write access.
  Today that is the owner alone. The job asks for the environment `signing`: with the secret moved there, and the
  environment limited to `main`, a branch can no longer reach it. Until both are done in the settings, the environment
  protects nothing.
- Pull requests from forks get no secret and a token that only reads. No workflow uses `pull_request_target`.
- The deploy to Pages needs no key. Somebody who could publish other files there without the key would get them refused by every
  Trackhop: the lists by their signature. They could serve an old signed list again (refused by those who have a newer one,
  and good for adding plugins for 10 days only) or nothing at all.
- The `keep` job of [data.yml](../.github/workflows/data.yml) has a token that can write to this repository, for the branch `data`. It runs no
  code of the repository, and the protection of `main` holds for it too.
- **The branch `data` is protected by nothing**, so nothing in it is trusted: not the ids, which must be plain file names, and no
  link is followed ([hosted.py](../tools/hosted.py), [static_plugin.py](../generators/static_plugin.py)). Somebody who can write that branch
  and not `main` can change the songs of the playlists hosted here, and nothing else: not the list, not another plugin.

## What the checks do not do

What a pull request changes in a plugin is said by the tools **of `main`**, and a pull request with a plugin, from anybody but the owner,
may change nothing else. The other steps of `check` run the pull request's own tools, and the workflow file itself is the pull
request's: one that changes `check.yml` can make it say yes to anything. `check` finds mistakes; it does not stop an attacker. What
stops one is the review: the branch protection asks for a pull request, `CODEOWNERS` sends all of it to the maintainer, and
changes in `.github/` and `tools/` deserve more attention than any manifest.

There is one maintainer. Nobody checks the owner's own merges, and whoever takes over the owner's GitHub account can sign a
list. Two-step sign-in on that account is the most important protection of this repository, and it is not in this repository.

## If the key leaks

Whoever has it can sign a list, but must also get Trackhop to read it: from this repository's Pages site, or by
standing between a user and GitHub with a valid certificate. The harm is then that of a bad merge, above.

1. Delete the secret and stop the Publish workflow. The last list stays up and works.
2. Release a Trackhop with a new public half **in place of** the old one, and say so in the release notes.
3. Put the new key in the secret and in `publish.yml`, and publish. Versions with the old key alone refuse the new list, keep the
   last good one, and say after 30 days that it is old.

There is no way to tell older versions that a key is no longer good: only an update of Trackhop does.
