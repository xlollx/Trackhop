# Plugins, phase 1: decisions and open questions

For review before merge. Each point: what phase 1 does, why, and what is still open. Code:
`android/core/src/main/kotlin/com/xlollx/songport/plugins/` (shared by the app and the server),
`server/.../PluginsWeb.kt`, `android/app/.../ui/PluginsSection.kt`.

## What phase 1 is

- Manifest format 1 (web plugins: data plus HTTPS endpoints) with its JSON schema, a Kotlin model and
  a validator in `:core` (`PluginManifest.kt`).
- A registry client (`PluginRegistry.kt`): one signed `index.json` from
  `https://raw.githubusercontent.com/xlollx/trackhop-plugins/main/index.json`, checked, kept on disk,
  asked for once a day.
- `WebPluginProvider`: a web plugin as a read-only connector (catalogue, a playlist's tracks, search),
  behind a sandboxed HTTP client (`PluginHttp`).
- `Plugins`: install, turn on and off, remove; the active plugins' connectors are added to
  `Providers`. The same object on Android, Desktop and Docker.
- App: Settings › Plugin catalogue in every build. Desktop/Docker: Settings › Plugins, `/api/v1/plugins`
  and `trackhop plugins`.

## 1. Signatures and keys

**Chosen.** The registry signs the exact bytes of `index.json` with Ed25519; `index.json.sig` holds
the 64-byte signature in base64. The app pins the registry's public keys in
`PluginRegistry.PINNED_KEYS` (a list, so a second key can be added before a rotation). The index is
trusted as a whole: manifests are not signed one by one, and an author's identity is the GitHub
account that opened the registry pull request. Verification reuses the existing `shared/Ed25519.kt`
(the platform's Ed25519 where there is one, the RFC 8032 code elsewhere; tested against RFC vectors
and the JDK).

- An index with an older `generated` than the one held is refused, so an old signed index cannot
  bring back a plugin the registry took off.
- Plugins of a valid index that fail the validator are dropped one by one; an index that fails its
  own checks (format, `generated`, duplicate ids) is refused whole.
- The copy on disk is checked again when read back.
- The manifest field `signature` is only the APK certificate pin of **app** plugins
  (`apkCertSha256`); web plugins have none of their own.

**Open.**

1. **No key exists yet.** `PINNED_KEYS` is empty, so every build refuses every index and the
   catalogue stays empty until the key is made. Proposed: generate it offline
   (`openssl genpkey -algorithm ed25519 -out registry.pem`; public key for the app:
   `openssl pkey -in registry.pem -pubout -outform DER | tail -c 32 | base64`), keep the private key
   as a secret of the registry repository (name proposal: `PLUGINS_SIGNING_KEY`), in a GitHub
   environment with required reviewers, used only by the workflow that publishes `index.json` from
   `main` (`openssl pkeyutl -sign -inkey registry.pem -rawin -in index.json | base64 -w0`). Is a CI-held
   key acceptable, or should signing be done by hand offline (safer, slower to list a plugin)?
2. **Per-author signatures.** Not in phase 1. They would let a plugin be verified outside the index
   (a backup, a mirror). Worth it?
3. **Freshness.** A delisted plugin stops at the next daily refresh (up to 24 h, longer offline).
   Should a refresh that fails for more than N days turn web plugins off, or keep them going (today:
   they keep going on the stored manifest)?
4. **Where the index lives.** raw.githubusercontent.com (not the GitHub API, as decided). Pages
   or a release asset would also work; the URL is one constant.
5. The signature is over exact bytes: the registry repository must mark `index.json` as `-text` in
   `.gitattributes` (a Windows checkout with autocrlf otherwise changes its line endings; this repo
   does it for the sample) and must never reformat the file after signing.
6. The test key of `index.sample.json.sig` is derived from a public sentence (see
   `PluginRegistryTest.TEST_SEED`): it must never be pinned.

## 2. Sandbox

**Chosen** (`PluginHttp`, every request of a web plugin goes through it):

- GET only, HTTPS only, to a host listed in the manifest's `hosts` (exact match, checked before
  anything can rewrite the request). The validator also requires the endpoint on one of those hosts,
  port 443, no user info, and refuses IP addresses, `localhost` and wildcards as hosts.
- Redirects are not followed (a 3xx is an error), so a plugin cannot bounce Trackhop elsewhere.
- Names that resolve only to loopback, private, link-local or unique-local addresses are refused, so a
  plugin cannot reach the user's network or the machine (SSRF), notably on Docker.
- No cookie jar, no cache; headers are only `Accept: application/json` and `User-Agent: Trackhop/<version>`.
  No token, key or cookie of any service exists on this path to be sent.
- 10 s to connect, 20 s to read, 30 s per call; answers over 2 MB are refused (after gzip). At most
  10 000 tracks and 200 pages per playlist, 500 playlists, 20 search results; strings are clipped.
- `search` sends only title, artists, album, duration and ISRC (the permission `tracks.metadata`,
  required by the validator and shown to the user), never a service's track id or URI.
- No playlist covers in format 1: an image would be loaded outside the sandbox (the app's image
  loader, a cover copied to a target), so its address could reach the user's network.
- One playlist read at a time per plugin (`readGate`), two searches at a time.
- Requests are logged by host in the connections log like every other.

**Open.**

1. **Home-network plugins are impossible** by design (Home Assistant, a local AI, the user's own
   server). They need a user-entered address with its own consent: phase 2 (`fields` sign-in).
2. With an HTTP proxy configured, the proxy resolves names, so the private-address filter does not
   apply. Acceptable?
3. The plugin's server sees the user's IP address and what is read or searched there. The catalogue
   says what is sent. Is that enough for Google Play's Data safety form (data sent at the user's
   choice, to a service they picked), or does the form need a line?
4. No circuit breaker yet: a dead plugin fails each of its calls (within the timeouts).

## 3. Google Play, AppGallery, Microsoft Store

**Chosen.**

- Channels (`PluginChannel`): GitHub, F-Droid, Desktop and Docker list every web plugin; Play and
  AppGallery (`STORE_BUILD`) list only web plugins with `play: true`; the Microsoft Store package
  (and server users without the unofficial connectors) only `play && official`.
- `play` and `official` are set by the registry and trusted because the index is signed.
- App plugins are not listed from the index anywhere in phase 1 (their installed copy must be checked
  against `signature.apkCertSha256`, which is phase 2). An installed one is refused by the validator
  if it claims `play`.
- The Trackhop Bridge appears only in the GitHub/F-Droid build, as the first row of the catalogue
  ("app plugin, built in"): the row comes from `BuiltIn.appPlugins` in `src/full`, and its name only
  from `src/full/res`. The Play build's code and texts do not name it. `BridgePlugin`/`BridgeCore`
  are unchanged, and the store builds' existing Plugins section (installed apps) is unchanged.

**Open.**

1. On Play the old Plugins section still says "Trackhop does not include, download or recommend any
   plugin" (`plugins_desc`, about separate apps), while the new catalogue lists web plugins. Not
   reworded here (a visible text change on Play needs the user's OK). Proposed: reword it, or merge the
   two sections on store builds.
2. Decision of 17/11 ("store builds: Plugins only when one is installed") against 20/11 ("Play:
   Settings › Plugins always visible with the web catalogue"): phase 1 follows 20/11 for the
   catalogue and leaves the old section as it was.
3. The policy text (downloaded code, Device and Network Abuse) should be read again before release:
   manifests are data, nothing is executed, nothing is installed by Trackhop.

## 4. Updates and consent

**Chosen.** A refresh takes a newer manifest of an installed plugin as it is (data only). If it adds
hosts or permissions, the plugin is turned off (`needsReview`) until the user turns it on again,
which accepts them. A plugin the registry no longer lists for this build stops (`delisted`) and
stays in the list until removed; its syncs stay.

## 5. Desktop and Docker

- Same code as the app (`Plugins` in `:core`), data in `<data>/plugins/`. The server checks the
  catalogue once an hour and refreshes it once a day.
- On a shared server each person's engine has its own plugins folder (its own class loader); only
  the admin may install, turn on or off and remove (`Permissions.ADMIN`), members can list.
  **Open:** should plugins be server-wide instead?
- `minTrackhop` is compared with the engine's version (the app version the server runs), not the
  server's own.

## Deferred (not in phase 1)

- App plugins from the registry: APK certificate check, several plugins at once, `describe` and the
  plugin API 1 of `plugins-design.md`; the Bridge as a registry entry.
- Process plugins on Desktop/Docker (stdio, HTTP sidecar).
- Write capabilities, sign-in for plugins, per-plugin settings.
- **Backups**: `plugins/installed.json` is not yet in the configuration backup or the phone/server
  hand-over. Needed before release (restoring a sync that uses a plugin connector).
- The "Plugins" step of the first-run guide, the site page, "update available" notices, plugin id in
  diagnostics, circuit breaker.
- The registry repository itself (`xlollx/trackhop-plugins`: CI with the schema, signing workflow).
