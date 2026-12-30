# Plugins, phase 1 (2.4, "Stremio style"): design notes

Working notes for the branch `win/plugins-24`. The full design is the maintainer's `plugins-design.md`;
this file records what phase 1 builds, the rules each build follows, and what is left. Code:
`android/core/src/main/kotlin/com/xlollx/songport/plugins/` (shared by the app, Desktop and Docker),
the registry skeleton in `plugins-registry/` (to become the repository `xlollx/trackhop-plugins`).

## Nobody notices (the first requirement)

- Everything people could see is behind one constant, `PluginsSwitch.ON` (core), **off**: no page, row,
  onboarding page, card, address, API call or command in any build, nothing downloaded, no file
  written. The registry's public key is in `PluginRegistry.KEYS`, so the switch alone decides. Merging
  the branch changes nothing for anyone.
- The Bridge keeps its own path (`BridgePlugin`, `PluginSigning`, `PluginRelay`, the
  `*BridgeProvider`s): phase 1 touches none of those files, no account or sync moves, no stored id
  changes. Web plugins only add.
- Tests: `InvisibleUpdateTest` (app; on the Play build it talks to a stand-in Bridge from before slots,
  a current one and a newer one) and `InvisiblePluginsTest` (Desktop, Docker, Microsoft Store). Both
  start from `core/src/test/resources/invisible/store-2.4.5.json`, written by the engine of 2.4.5.

## Two kinds of plugin

| Kind | What it is | Installed by | Runs where |
|---|---|---|---|
| **web** | An address that answers the small HTTP+JSON contract below, described by a manifest. Data only: Trackhop never downloads or runs code. | Trackhop itself, after the user allows each capability | Android (every build), Desktop, Docker |
| **app** | A separate app (Android APK). In the manifest format only: phase 1 neither lists, checks nor calls one | The user, from outside Trackhop | Android, later |

## Manifest (format 1)

Schema: `plugins-registry/schema/manifest.schema.json`. Reader: `PluginManifest.kt`. Both run the
fixtures in `plugins-registry/tests/fixtures/{valid,invalid}`; `tools/validate.py` adds what a schema
cannot say (repeated keys, hosts, urlPattern wildcards) with the same rules as the app.

- `manifest` 1, `id` (reverse-DNS), `kind` web|app, `name`, `version` (x.y.z), `description`, `author`,
  `license` (SPDX), `source` (https), `homepage`.
- `official`: only official interfaces or public data. `false` needs a `notice`.
- `play`: may be offered by the store builds. Only for an official web plugin.
- `minAppVersion`: per platform (`android`, `desktop`, `docker`); a platform left out does not offer it.
- `capabilities` (booleans): `playlists`, `links` (with `urlPatterns`), `search`, `write` (needs
  playlists and search), `signIn` (app plugins). Unknown keys are ignored, so later ones are additive.
- `auth`: `none`, `key` (a key the user pastes, sent only to the plugin's own address, in
  `Authorization` or an `X-` header) or `app` (the app plugin signs in on its own screen).
- `web`: a fixed `base` (https, a public domain, no port), or `selfHosted: true` with a `path`: the user
  types the address of their own server (plain http allowed only on a home-network address).
- `app.android`: `package`, `certificates` (SHA-256 of the signing certificates), `minVersionCode`.
- "Trackhop" in a name or an author is for `org.trackhop.*` only; characters that do not show or that turn the reading
  direction are refused (in answers they are taken out).
- Strict JSON everywhere: no comments, no trailing commas, no key twice in one object.

## Registry and catalog

- Repository `xlollx/trackhop-plugins` (skeleton in `plugins-registry/`): one `plugins/<id>.json` per
  plugin, added by pull request; CI checks schema, rules, id/file name, version bump, and runs the
  conformance check on web plugins.
- Published on Pages: `index.json` (everything) and `index-play.json` (official web plugins with
  `play: true` only), each
  with a detached Ed25519 signature `<file>.sig` made in the publishing workflow (secret
  `REGISTRY_SIGNING_KEY`). The apps pin the public key (`PluginRegistry.KEYS`).
- The app caches the last good files, refreshes them once a day, and works offline from the cache. A
  file older than the last one accepted is refused, even when the cached copy got damaged (no rollback). Each file names its
  `channel`, so one list never passes for the other; one written more than 30 days ago still works and is said to be old
  (the publishing workflow signs again every week). Entries that fail the checks are skipped
  one by one; a newer manifest format is skipped as "needs a newer Trackhop".

## What each build offers (rules as of 15/12, coordinator message)

**Catalog (the list shown in Settings › Web plugins)**

- Google Play and AppGallery (`STORE_BUILD`), and the Microsoft Store package of Desktop
  (`officialOnly`): only official web plugins with `play: true`. They fetch `index-play.json` and filter
  again on their side. Never an app plugin, never the Bridge, never an unofficial service.
- GitHub, F-Droid, Desktop, Docker: every web plugin of `index.json`. App plugins are left out.

**Adding a web plugin by pasting its address**

- A link to a listed plugin (its manifest or base address, or its trackhop.org/plugins link) always
  resolves to the registry's copy of the manifest, never to what the address serves.
- An unlisted web plugin (any valid manifest at the pasted https address, or a self-hosted one on the
  home network) is accepted where the build constant `PLUGINS_ANY_WEB_URL` is on: GitHub and F-Droid
  (Android), Desktop and Docker except the Microsoft Store package. It is **off** in Play and
  AppGallery: there, a pasted address installs only a listed `play: true` plugin. Turning it on there is
  a one-line flavor change (`android/app/build.gradle`), never a user setting. Either way the Play
  catalog stays filtered to `play: true`.
- The consent sheet says when a plugin is not in the Trackhop plugin list.

**App plugins (APK)**: not in phase 1. A first draft had a second signed file (`trust.json`), a check of
installed apps against it and a section listing them; nothing used the result, so it was taken out
(it is in this branch's history). It belongs with the `describe` API and the multi-plugin registry of
`plugins-design.md` §4.1. The Play build's existing Settings › Plugins section is unchanged.

**Onboarding**: the "Plugins" page is for the non-store builds only (roadmap, 2.4;
`PluginsOnboarding`), once plugins are switched on.

**Site**: trackhop.org/plugins lists the whole catalog; `?from=play` shows only official `play: true`
web plugins, with a "Show all plugins" button at the bottom (on the site only, never in the app).

## Web plugin contract (API 1)

All paths are under the plugin's base address; answers are JSON objects, at most 2 MB each, strict JSON.

| Capability | Request | Answer |
|---|---|---|
| (always) | `GET manifest.json` | the manifest; its `id` must be the installed one |
| playlists | `GET playlists.json` | `{"playlists": [Playlist]}` |
| playlists | `GET playlist/<id>.json` | `{"playlist": Playlist, "tracks": [Track], "next": "<path under base>"?}` |
| links | `POST resolve` `{"url"}` | `{"playlist", "tracks", "next"?}` or `{"track": Track}` |
| search | `POST search` `{"title", "artists", "album"?, "durationMs"?, "isrc"?, "limit"}` | `{"tracks": [Track]}` |
| write | `POST create` `{"name", "description"}` | `{"playlist": Playlist}` |
| write | `POST add` / `POST remove` `{"playlist", "tracks": [id]}` | `{}` |

Playlist: `{id, name, description?, count?, owned?, url?}`. Track: `{id, title, artists[], album?,
durationMs?, isrc?, explicit?, url?}`.
Errors: an HTTP error status, optionally with `{"error": {"code", "message"}}`. Static hosting works for
the GET part (a plugin can be a folder of JSON files on GitHub Pages).

What the runtime enforces: https only (a self-hosted address on the home network may use http); for a
fixed address, names that resolve to private, loopback or link-local addresses are refused (IPv4 ones
carried inside NAT64, 6to4 and mapped IPv6 addresses too), and it is called over IPv4 only: a device of the
home has a global IPv6 address like any other server's (`PluginNet.outsideHome`), so a plugin whose host has
IPv6 alone is refused with those words. Two IPv6 forms are kept, which only carry a public IPv4 address:
mapped, and NAT64's `64:ff9b::/96`; no
redirects, no cookies, no extra headers; 10 s to connect, 30 s per call; answers capped while reading;
at most 4 calls at once per plugin; 5 failures in a row pause it for 5 minutes; nothing is asked for a
capability the user did not allow; the link sent for `links` must match `urlPatterns`; addresses in
answers are never fetched; a playlist past the limits, whose pages repeat, or with a track that cannot be read, is an error and never a
shorter list (a sync that removes would take the rest for removed songs); the log has the plugin id, the call, the time and the outcome, never
arguments or answers. Each plugin's state, key (token vault, `plugin:<id>`) and files
(`<data>/plugins/<id>/`) are its own and are wiped when it is removed.

An update from the list waits for the user when it changes the address, the key's header, `official`, or
(with links allowed) adds link patterns. Old and new are shown, the approval names the update it is for, and
the key is deleted when the server changes. A manifest built into the app (`BuiltInPlugins`: Trackhop Community) can only be
switched off by the list (`off`).

## A plugin as a sync's source

`PluginSources` (core), set as `Providers.pluginSources` at the start by the app and by the server:

- The provider id is `plugin.<plugin id>` (a dot: a colon separates the parts of saved matches). `Providers.byId`
  knows it; `services()`, `connectors()` and the saved `settings.connectors` never do. With the switch off there is
  no such id at all: its syncs show and fail as those of any service a build does not have.
- Read-only: only in the lists of sources (the app's editor, /syncs/new, the API's `source.service`; the API's
  `/plugins` gives the id as `source`). Playlists are read whole or the run fails.
- A pasted or shared link goes to Trackhop's own services first, short links and pages included; a plugin is asked
  only when none of them knows it, or when the user picked that plugin and pasted the link there.
- The list is asked once a day on both sides (`Runner.tick`, `PluginListWorker`) while a plugin is installed.

## Backups

- `.trackhop`: an optional field `plugins` (manifest, address, what was allowed, on or off), left out when nothing is
  installed. No new format number: 2.4.5 and before skip it.
- Encrypted full backup: also `secrets.pluginKeys`, each key with the address it was given for. Not in `vault`, where an
  older version would take it for a service's sign-in.
- Restoring: what is installed stays. Whatever comes in is off (`InstalledPlugin.restored`), of the list or not: a file is no
  consent. The page names those that were in use where the backup was made (`wasOn`) and offers each one: its first
  switch-on is the consent sheet, with what was allowed there ticked (never "change playlists") and its key kept. One "of the
  list" waits until the signed list has it, and then is the list's copy. A backup made before the consent still says which
  were in use. An id the signed list has is the list's plugin, whatever the file says: from another address it does not come in, and
  the consent sheet shows the list's copy. A key goes back only to the same scheme, host and port. On a shared server only the admin's import brings plugins.

## What a backup and a report know of the plugins

The owner's rule: backups and logs take account of the plugins the person has, so that nothing is left to chance.
"Plugin app" is Trackhop Bridge, and any later app that declares itself one, on the store builds (the GitHub and F-Droid
builds have the same connectors inside); a "web plugin" is on the app and the server; "built in" is Trackhop Community.

### Before (2.4.6, and 2.5.0 up to this change)

| Where | Plugin app (Bridge) | Web plugin | Built in (Community) |
|---|---|---|---|
| Plain backup | not named; its syncs and accounts are there as any other's | manifest, address, what was allowed, on or off; no key | not named |
| Encrypted backup | as the plain one, and its sessions (official Bridge only) | as the plain one, and its key | not named; its delete keys stay out |
| Automatic backup | the plain one | the plain one | not named |
| Another device, restoring | syncs come in; nothing says the Bridge is missing, and once on they fail at every scheduled run. Its sessions without a Bridge: "could not be put back" | comes in, off unless it is of the list; a plugin this build does not take is dropped in silence | nothing said |
| Hand-over to the server | the sync goes if the same service is connected there, else the services missing are named | refused: the plugin is named as missing there | not a sync |
| Export the log, Report on GitHub, log sent to the server | version, its counts and its own log; not its id, its API level nor whether it answers | only its calls' lines, with a home-made one's id | nothing |
| Server diagnostics (page, API, CLI, MCP) | none there | only its calls' lines, with a home-made one's id and name | nothing |
| Report a problem | nothing: "its log is not in the report" | only its calls' lines, ids and names hidden | nothing |

### Now

| Where | Plugin app (Bridge) | Web plugin | Built in (Community) |
|---|---|---|---|
| Plain and automatic backup | `pluginsUsed`: id, name, version, the syncs and the accounts that need it | as before, and `pluginsUsed` | `pluginsUsed`: that it was on; no consent, no key |
| Encrypted backup | the same, and its sessions as before | the same, and its key as before | the same; its delete keys stay out |
| Another device, restoring | "Missing here" lists the services that need it, how many syncs, and what to do; those syncs wait | the same for one not here, off, or without its key. One the file brings is off until the person allows it, one of the list too: named the same way | said, never added |
| Hand-over to the server | as before | as before | not a sync |
| Export the log, Report on GitHub, log sent to the server | version, code, id, API level (an old one pointed out), whether it answers; its counts and log as before | a line each: one of the list by id and version, one's own only as "a plugin of the user"; its id, name and address out of every line (`AddedPlugins`) | version, on or off, whether reports are open |
| Server diagnostics | none there | the same line | the same line |
| Report a problem | "add-on", version, API level, whether it answers; its own log, cleaned | the same line | the same line |

- `pluginsUsed` (`PluginNeeds.used`) is left out when no plugin is there, and 2.4.6 skips it. It only tells the name of what is missing:
  what is missing comes from the syncs themselves, so a file of 2.4.6 is told the same way. Nothing is installed, switched on or
  trusted because of it.
- A restored sync whose plugin is not here is marked on the device (`StoreData.pluginWaits`). Its scheduled runs wait until the plugin
  is here, on and with its key, and the mark goes by itself. Run by hand it still says what is wrong. A sync no restore marked runs,
  and fails, as it always did: with `PluginsSwitch.ON = false` nobody who restores nothing sees a change.
- The plugin app is never named in the notice: only the store builds can lack it, and none of their texts names it.
- The web sign-ins of an encrypted file need the plugin app when the file is restored: without it the notice says to restore the
  same file again once it is there.
- The plugin app's log comes through its `log` call, which every released Bridge has: only from an app signed as a plugin must be and at that
  app's own provider, 80 lines of the last 24 hours, 4 seconds to answer. Trackhop cleans it (`ReportText`), the plugin app does not.

## Where it is built (phase 1)

| Step | What | Where |
|---|---|---|
| a | Manifest model, strict JSON reader, validator, versions, link patterns; JSON Schema and shared fixtures | `core/.../plugins/{PluginManifest,StrictJson,PluginVersions,UrlPatterns}.kt`, `plugins-registry/{schema,tests/fixtures,tools/validate.py}` |
| b | Registry client: signed files, cache, once-a-day refresh, offline, rollback refusal, store filter | `core/.../plugins/{PluginNet,PluginRegistry,PluginCatalog}.kt`; `plugins-registry/tools/build_index.py`, `check_changes.py`, workflows |
| c | Web plugin runtime (contract above), install store (consent, key, own folder), installer (catalog, pasted address, self-hosted, the build's rules); demo plugin and conformance check | `core/.../plugins/{WebPlugin,PluginStore,PluginInstaller}.kt`; `plugins-registry/examples/demo-source/server.py`, `tools/conformance.py` |
| d | Android: Settings › Web plugins (all builds), consent sheet, on/off, what it may do, remove, pending updates; welcome page (non-store builds) | `app/.../plugins/AppPlugins.kt`, `app/.../ui/PluginsScreen.kt`, `OnboardingScreen.kt`, `build.gradle` (`PLUGINS_ANY_WEB_URL`) |
| e | Desktop and Docker: /settings/plugins, the API's /plugins, `trackhop plugins`; admin only on a shared server; Microsoft Store package = store rules | `server/.../PluginsWeb.kt` (+ hooks in Web, ApiParity, ApiDocs, Cli, CliCommands, SettingsWeb, Main) |
| f | trackhop.org/plugins (the list, read from the registry's signed index; `?from=play` = the store list), /plugin-interface (for plugin apps, what was at /plugins), guide pages `web-plugins` and `plugin-web` | `docs/` |

**Switching on**

1. (Owner) The list is public and published: `https://xlollx.github.io/trackhop-plugins/index.json` answers.
2. `PluginsSwitch.ON = true` (a commit of its own), after the one with the public texts (site pages, guide, changelog).
   The What's new line (`ownMore`) shows by itself with the switch.

Not in the store builds (Google Play, AppGallery, the Microsoft Store's package) in 2.6.0: `PluginsSwitch.STORES` is false. No plugin has
`play: true` yet, so their page would have nothing to add. They keep every rule above for the day it is true.

Without a list the page says why (`RegistryProblem.emptyText`): not available yet (the site answers with an error, as before the list
is published), not reachable (no connection), or not a valid list of ours (wrong signature, format or an older one).

Another signing key: the public line in `PluginRegistry.KEYS`, and `REGISTRY_PUBLIC_KEY` in trackhop-plugins' `publish.yml`. Nothing else has it.

Not used by any sync yet: `search` and `write` (a plugin is a source only). The consent sheet asks for them
if a plugin declares them, so list no plugin that does until they are.

**The Community plugin** is built into the app (`community-plugin.md`): the capability `report` and its id are refused
in every manifest from outside, and it does not wait for the registry's key.

**Texts.** `plugins24_*` in main, in all 12 languages. `plugins24_note_badge`, `plugins24_unchecked` and
`onboarding_plugins_*` are twice, in `src/full/res` and `src/storeCommon/res`: what the store builds must not say is
not in their resources at all (`StoreTextsTest`). The Desktop/Docker page's texts are in English only (not in the
server's string table).
