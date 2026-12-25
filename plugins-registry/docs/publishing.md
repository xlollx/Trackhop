# How the list is published

The [Publish](../.github/workflows/publish.yml) workflow runs on every push to `main` and once a week, and puts on GitHub Pages:

| File | What is in it | Who reads it |
|---|---|---|
| `index.json` | every plugin | Trackhop from GitHub and F-Droid, Desktop, Docker |
| `index-play.json` | official plugins with `"play": true` | Trackhop from Google Play, AppGallery and the Microsoft Store |
| `<file>.sig` | Ed25519 signature of each, in base64 | |
| `data/<name>/` | the [plugins hosted here](hosted-plugins.md): not signed, as no plugin's answers are | Trackhop, for those who added them |

Trackhop checks each signature with the public key built into it, looks for a new list once a day, keeps the last good one and works
from it offline. It refuses a list older than the one it has. Each file says which list it is (`channel`) and
when it was written (`generated`). After 30 days without a new one Trackhop says that the list is old, and it adds
nothing from one older than 10 days: that is what the weekly run is for. GitHub stops the schedule in a
repository without activity for 60 days; it writes to the owner, and a button in the Actions tab starts it again.

A plugin taken out of `plugins/` stops in every Trackhop at its next daily look. `off.json`, a list like
`["org.trackhop.<name>"]`, switches off a plugin built into Trackhop: that is all the list can do to those.

The formats (`"index": 1`, `"manifest": 1`) only grow by new optional fields. A new format number is
skipped by the versions that do not know it.

`python3 tools/build_index.py --out dist` builds the two files, unsigned.

## The signing key

The private half is the Actions secret `REGISTRY_SIGNING_KEY`, and a copy kept offline by the maintainer. The public half is in
Trackhop (`PluginRegistry.KEYS`) and in `publish.yml`, which stops when the two halves do not match.

To change it:

1. On a computer of yours, not in a workflow:

   ```sh
   openssl genpkey -algorithm ed25519 -out registry-key.pem
   openssl pkey -in registry-key.pem -pubout -outform DER | tail -c 32 | base64     # the public half
   ```

2. Add the new public half to `KEYS`, beside the old one, and release Trackhop.
3. When the versions with the old key alone have faded, put the new private half in the secret and the new public
   half in `publish.yml`.
4. Take the old one out of `KEYS`.

If the private half has leaked there is no time for that order: see [security-model.md](security-model.md#if-the-key-leaks).
