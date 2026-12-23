# The manifest (format 1)

`plugins/<id>.json` here, and `manifest.json` at the plugin's address: the same file. The exact rules are
in [manifest.schema.json](../schema/manifest.schema.json); complete examples in
[tests/fixtures/valid](../tests/fixtures/valid).

```json
{
  "manifest": 1,
  "id": "org.example.radio",
  "kind": "web",
  "name": "Example Radio",
  "version": "1.0.0",
  "description": "What Example Radio played: today, and the last seven days.",
  "author": "Jane Doe",
  "license": "MIT",
  "source": "https://github.com/example/radio-plugin",
  "homepage": "https://example.org/radio-plugin",
  "official": true,
  "minAppVersion": { "android": "2.6.0", "desktop": "2.6.0", "docker": "2.6.0" },
  "capabilities": { "playlists": true },
  "auth": { "type": "none" },
  "web": { "base": "https://example.org/radio-plugin/v1" }
}
```

| Field | What it is |
|---|---|
| `manifest`, `kind` | Always `1` and `"web"` |
| `id` | The reverse of a domain you control. It never changes. |
| `name`, `description`, `author` | What people read, in English: at most 50, 300 and 80 characters |
| `version` | `x.y.z`, higher at every change of this file |
| `license`, `source` | [SPDX](https://spdx.org/licenses/) name of an open-source license, and the public repository |
| `homepage` | Optional: a page about the plugin |
| `official` | `true`: only official interfaces or public data. `false` needs a `notice` (at most 600 characters), shown before the user allows it. |
| `play` | `true`: may be offered in the store versions of Trackhop. Official plugins only. |
| `minAppVersion` | The first Trackhop version for `android`, `desktop`, `docker`. One left out does not offer the plugin. |
| `capabilities` | What it does: `playlists`, `links`, `search`, `write`. See [the contract](contract.md). |
| `urlPatterns` | With `links`: the addresses it reads, `https://example.org/show/*`. One site each, at most 4 `*` in the path. |
| `auth` | `{"type": "none"}`, or a key the user pastes: `{"type": "key", "label": "API key", "header": "X-Api-Key"}`. The header is `Authorization` (with an optional `"scheme": "Bearer"` or `"Token"`) or one that starts with `X-`; `help` is the page where the key is made. |
| `web` | `{"base": "https://…"}` without a final `/`; or `{"selfHosted": true}`, with an optional `path`, for a plugin that each user runs on a server of theirs |

`tools/validate.py` also refuses an address that is not on a public domain (an IP address, a home-network name, a port, a
user, a query), a pattern wider than one site, a file over 64 KB, and characters that do not show or that turn
the reading direction.
