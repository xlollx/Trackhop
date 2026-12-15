# Plugins, phase 1 (2.4, "Stremio style"): design notes

Working notes for the branch `win/plugins-24`. The full design is the maintainer's `plugins-design.md`;
this file records what phase 1 builds, the rules each build follows, and what is left. Code:
`android/core/src/main/kotlin/com/xlollx/songport/plugins/` (shared by the app, Desktop and Docker),
the registry skeleton in `plugins-registry/` (to become the repository `xlollx/trackhop-plugins`).

## Two kinds of plugin

| Kind | What it is | Installed by | Runs where |
|---|---|---|---|
| **web** | An address that answers the small HTTP+JSON contract below, described by a manifest. Data only: Trackhop never downloads or runs code. | Trackhop itself, after the user allows each capability | Android (every build), Desktop, Docker |
| **app** | A separate app (Android APK, like Trackhop Bridge or the Scrobbler) | The user, from outside Trackhop (browser, Obtainium, F-Droid). Trackhop never installs it | Android |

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
- Strict JSON everywhere: no comments, no trailing commas, no key twice in one object.

## Registry and catalog

- Repository `xlollx/trackhop-plugins` (skeleton in `plugins-registry/`): one `plugins/<id>.json` per
  plugin, added by pull request; CI checks schema, rules, id/file name, version bump, and runs the
  conformance check on web plugins.
- Published on Pages: `index.json` (everything), `index-play.json` (official web plugins with
  `play: true` only), `trust.json` (app plugins: id, package, certificates; no names or texts), each
  with a detached Ed25519 signature `<file>.sig` made in the publishing workflow (secret
  `REGISTRY_SIGNING_KEY`). The apps pin the public key (`PluginRegistry.KEYS`, a placeholder until the
  key exists: until then no catalog is used).
- The app caches the last good files, refreshes them once a day, and works offline from the cache. A
  file older than the cached one is refused (no rollback). Entries that fail the checks are skipped
  one by one; a newer manifest format is skipped as "needs a newer Trackhop".

## What each build offers (rules as of 15/12, coordinator message)

**Catalog (the list shown in Settings › Web plugins)**

- Google Play and AppGallery (`STORE_BUILD`), and the Microsoft Store package of Desktop
  (`officialOnly`): only official web plugins with `play: true`. They fetch `index-play.json` and filter
  again on their side. Never an app plugin, never the Bridge, never an unofficial service.
- GitHub, F-Droid, Desktop, Docker: the whole `index.json` (app plugins shown with where to get them,
  except in the builds that already contain what the plugin adds, such as the Bridge in GitHub/F-Droid).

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

**App plugins (APK)**

- Every Android build, Play included, detects an installed app plugin and checks its signing
  certificate against the registry's `trust.json` (the same check everywhere). The Bridge and Trackhop's
  own packages keep their built-in list (`PluginSigning.TRUSTED`), so they work offline and no registry
  entry can change who may sign them.
- The store builds never list, name, link, download or install an app plugin, and never say where to
  get one. Settings › Web plugins shows plugin apps (the list's and the installed ones, with their
  check) in the GitHub and F-Droid builds only (`PluginApps` in `src/full` and `src/storeCommon`); the
  texts about them live in `src/full/res`, so the store APKs do not carry them. The Play build keeps its
  existing Settings › Plugins section (installed connector apps, neutral wording) unchanged.
- Phase 1 checks and shows them; calling a third-party app plugin needs the `describe` API and the
  multi-plugin registry of `plugins-design.md` §4.1 (not built yet). The Bridge keeps its current path.

**Onboarding**: the "Plugins" page is shown in the non-store builds only (roadmap, 2.4), one switch
(`PluginsOnboarding`) to change it.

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
durationMs?, isrc?, explicit?, url?}` (the field names of the APK interface, `docs/plugin-interface.md`).
Errors: an HTTP error status, optionally with `{"error": {"code", "message"}}`. Static hosting works for
the GET part (a plugin can be a folder of JSON files on GitHub Pages).

What the runtime enforces: https only (a self-hosted address on the home network may use http); for a
fixed address, names that resolve to private, loopback or link-local addresses are refused; no
redirects, no cookies, no extra headers; 10 s to connect, 30 s per call; answers capped while reading;
at most 4 calls at once per plugin; 5 failures in a row pause it for 5 minutes; nothing is asked for a
capability the user did not allow; the link sent for `links` must match `urlPatterns`; addresses in
answers are never fetched; the log has the plugin id, the call, the time and the outcome, never
arguments or answers. Each plugin's state, key (token vault, `plugin:<id>`) and files
(`<data>/plugins/<id>/`) are its own and are wiped when it is removed.

## Where it is built (phase 1)

| Step | What | Where |
|---|---|---|
| a | Manifest model, strict JSON reader, validator, versions, link patterns; JSON Schema and shared fixtures | `core/.../plugins/{PluginManifest,StrictJson,PluginVersions,UrlPatterns}.kt`, `plugins-registry/{schema,tests/fixtures,tools/validate.py}` |
| b | Registry client: signed files, cache, once-a-day refresh, offline, rollback refusal, store filter, trust list | `core/.../plugins/{PluginNet,PluginRegistry,PluginCatalog,PluginTrust}.kt`; `plugins-registry/tools/build_index.py`, `check_changes.py`, workflows |
| c | Web plugin runtime (contract above), install store (consent, key, own folder), installer (catalog, pasted address, self-hosted, the build's rules); demo plugin and conformance check | `core/.../plugins/{WebPlugin,PluginStore,PluginInstaller}.kt`; `plugins-registry/examples/demo-source/server.py`, `tools/conformance.py` |
| d | Android: Settings › Web plugins (all builds), consent sheet, on/off, what it may do, remove, pending updates; plugin apps in the GitHub/F-Droid builds only; welcome page (non-store builds) | `app/.../plugins/AppPlugins.kt`, `app/.../ui/PluginsScreen.kt`, `app/src/{full,storeCommon}/.../ui/PluginApps.kt`, `OnboardingScreen.kt`, `build.gradle` (`PLUGINS_ANY_WEB_URL`) |
| e | Desktop and Docker: /settings/plugins, the API's /plugins, `trackhop plugins`; admin only on a shared server; Microsoft Store package = store rules | `server/.../PluginsWeb.kt` (+ hooks in Web, ApiParity, ApiDocs, Cli, CliCommands, SettingsWeb, Main) |
| f | trackhop.org/plugins (the list, read from the registry's signed index; `?from=play` = the store list); the app interface moved to /plugin-interface | `docs/plugins.md`, `docs/plugin-interface.md` |

Not yet wired: the installed web plugins are not offered as sources or targets in the sync editor
(the engine's `MusicProvider` adapter is the next step); the registry has no key yet, so every build
shows "the plugin list is not available yet" until `PluginRegistry.KEYS` holds the published key.

**Translations (TODO).** The new texts are in English only; Android falls back to English in the
other 11 languages until they are filled. Main (`values/strings.xml`, 51 keys), through the helper
workflow's `translate` action with these keys: plugins24_title plugins24_section_desc plugins24_open plugins24_open_desc plugins24_installed plugins24_installed_badge plugins24_manage plugins24_catalog plugins24_catalog_empty plugins24_catalog_offline plugins24_refresh plugins24_add_address plugins24_add_address_desc plugins24_address_hint plugins24_add plugins24_needs_newer plugins24_unofficial plugins24_not_listed plugins24_consent_title plugins24_consent_by plugins24_consent_from plugins24_cap_playlists plugins24_cap_links plugins24_cap_search plugins24_cap_write plugins24_cap_sign_in plugins24_key_label plugins24_key_help plugins24_server_desc plugins24_server_address plugins24_continue plugins24_allow plugins24_done plugins24_remove plugins24_remove_confirm plugins24_delisted plugins24_update_waiting plugins24_update_pending plugins24_approve plugins24_paused plugins24_err_install plugins24_err_address plugins24_err_not_listed plugins24_err_not_plugin plugins24_err_invalid plugins24_err_platform plugins24_err_wrong_address plugins24_err_reserved plugins24_err_unreachable onboarding_plugins_title onboarding_plugins_text.
GitHub/F-Droid only (`src/full/res/values/strings.xml`, 10 keys; the helper reads main's file only, so
these go by hand into `src/full/res/values-*/strings.xml`): plugins24_err_app plugins24_apps plugins24_app_section plugins24_app_note plugins24_app_get plugins24_app_verified plugins24_app_not_listed plugins24_app_other_signature plugins24_app_too_old plugins24_app_unknown. The Desktop/Docker page's texts are in
English only for now (not yet in the server's string table).
