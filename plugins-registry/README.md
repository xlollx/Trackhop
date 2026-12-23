<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/wordmark-reversed.svg">
    <img src="docs/assets/wordmark.svg" width="320" alt="Trackhop">
  </picture>
</p>

<h1 align="center">Plugins</h1>

<p align="center"><b>More places to take playlists from.</b><br>
A plugin is an address on the web that gives Trackhop playlists. Trackhop reads them and never runs its code.</p>

<p align="center">
  <a href="https://github.com/xlollx/trackhop-plugins/actions/workflows/check.yml"><img src="https://github.com/xlollx/trackhop-plugins/actions/workflows/check.yml/badge.svg?branch=main" alt="Checks on main"></a>
  <a href="https://github.com/xlollx/trackhop-plugins/actions/workflows/codeql.yml"><img src="https://github.com/xlollx/trackhop-plugins/actions/workflows/codeql.yml/badge.svg?branch=main" alt="CodeQL on main"></a>
  <a href="https://github.com/xlollx/trackhop-plugins/actions/workflows/publish.yml"><img src="https://github.com/xlollx/trackhop-plugins/actions/workflows/publish.yml/badge.svg?branch=main" alt="Publishing of the list"></a>
  <a href="LICENSE"><img src="https://raw.githubusercontent.com/xlollx/Trackhop/badges/license.svg" alt="License: AGPL-3.0-only"></a>
</p>

## The plugins

<!-- plugins:start (made by tools/plugin_table.py) -->
The first plugins are on their way.
<!-- plugins:end -->

## Using one

Plugins are coming with a next version of [Trackhop](https://github.com/xlollx/Trackhop), on Android, Desktop and
Docker. You pick one from the list in Trackhop's settings, see what it asks for, and allow it or not. Then its
playlists are there to choose as the source of a sync.

- **It gets nothing about you.** Trackhop asks it for its playlists, with no account, no name and no list of yours. A
  plugin that needs a key of its own says so, and gets only that key.
- **It cannot change your playlists.** Trackhop reads from it and does the writing.
- **You can turn it off or remove it** at any time. One taken out of this list stops in every Trackhop within a day or so.
- **"Unofficial"** next to a plugin means that it does not use a service's official interface. Trackhop tells you what
  that means before you add it.

A plugin stopped working, or does something it should not? [Tell us](https://github.com/xlollx/trackhop-plugins/issues/new/choose).
A problem with Trackhop itself goes to [Trackhop's issues](https://github.com/xlollx/Trackhop/issues/new/choose).

## Making one

If you can put a few JSON files on a web server, you can make a plugin. No code runs on anybody's phone, so there is
no app to build and no SDK.

| | |
|---|---|
| [Contributing](CONTRIBUTING.md) | How to get your plugin listed |
| [The contract](docs/contract.md) | What Trackhop asks and what a plugin answers |
| [The manifest](docs/manifest.md) | The file that describes a plugin |
| [The demo plugin](examples/demo-source/server.py) | A complete one in a single Python file |

How the list is made and signed: [docs/publishing.md](docs/publishing.md). What protects the people who use it, and what
does not: [docs/security-model.md](docs/security-model.md).

## License

[AGPL-3.0-only](LICENSE), as Trackhop; the names and the logo: [NOTICE](NOTICE). Each listed plugin has its own
license and belongs to its author. Names of music services and radio stations belong to their owners.
