# Trackhop Desktop updating itself — design and threat model

Dev note. Status: built and tested with a throwaway key, off until a real public key is in the code
(`DesktopUpdateKeys.EMBEDDED`). First release: only **Update now**, pressed by the owner. *Update
automatically* is written and tested but not offered (`DesktopUpdater.AUTOMATIC`).

## Who updates what

`DesktopInstall.kt` tells how Trackhop was installed. It updates itself only from the release's `.msi`,
`.zip`, `.dmg` and `.tar.gz`, in a folder its user can write. Everything else keeps the notice with a link:
stores and package managers, the `.deb` (only root can replace it), a run as root, an `.msi` whose source
Windows' registry does not tell (it may be winget's). In doubt it is not ours.

## The steps

1. `Updates` finds the new version, as before. The owner presses *Update now*.
2. `DesktopUpdater.prepare`: `SHA256SUMS`, its signature and the package are downloaded into the user's own
   update folder; the signature is checked against the keys in the code, the package against the list, the
   version against the one running. The new version is unpacked beside the app and its files are
   fingerprinted.
3. `handOff`: a fresh copy of the running app is started as the helper (`--update-helper`). It checks all
   of it again and only then answers; without the answer Trackhop stays open.
4. Trackhop finishes its syncs and closes. The helper copies the data, swaps the folders (or runs Windows
   Installer), starts the new version and waits for its sign of life.
5. No sign of life: the helper puts the old version and the data back and marks the version as failed.

## What it protects from

- A file changed on the release's page, on a mirror or on the way: signature and SHA-256.
- An old release offered as new: the names in the signed list carry the version, and only a newer
  version is taken.
- Another key, a missing or cut signature, a build with no key: refused, nothing changes.
- GitHub, or whoever takes over the account: they cannot sign, when the owner signs on their own
  computer (way A, `packaging/README.md`). With the key in CI (way B) this one is **not** covered.
- Files changed on the disk between the check and the installation: checked again by the helper.
- A web page or another program without the owner's cookie asking for an update: refused.
- Someone starting `--update-helper` with a plan of their own: it needs a trusted key in the build, the
  user's own update folder, not root, and a newer version.
- Deleting what is not ours: only folders written down in `beside.list` before they were made, owned by
  this user, reached through no link; links and Windows junctions are never followed.
- The test key in a release: every package is opened and looked at on its own system.

## Accepted limits

- **No recall of a signed version.** Right before an automatic installation, and when *Update now* is
  pressed, GitHub is asked whether the version is still the newest one out; if it was taken back, it is not
  installed. That answer is not signed, so whoever controls GitHub can keep offering an old, signed, newer
  than installed version. Without an answer the automatic one waits; *Update now* goes on, as the signature
  holds. A bad version already installed is mended only by a newer one.
- **The signature says who, not what.** A signed release with bad code in it is installed. The owner's look
  at version and commit before signing is the only guard.
- **A program running as the same user** can change the app's folder, its data and the update folder without
  any update. Nothing here tries to stop it.
- **Power lost** between the two renames of the swap (milliseconds) leaves the old version beside the app as
  `.trackhop-previous-<version>`; lost while the new version proves itself, nobody goes back by
  itself. The data is safe in both cases; installing by hand mends it.
- **The `.msi`** depends on Windows Installer; without the previous package kept there is no way back, and an
  automatic update does not go ahead.
- **macOS** may ask for the *App Management* permission, and the app is not signed by Apple. **Windows**
  SmartScreen or an antivirus may stop the new files. Both need a look on real machines.
- **An app folder that belongs to another user** but can be written: updated, and its previous version stays
  beside it as `.trackhop-previous-<version>`, since only this user's own folders are removed.
- **A lost key**: installs already out are updated by hand once.

## Before *Update automatically* is offered

Some releases installed by *Update now* without trouble; then `AUTOMATIC = true` and the guide. It stays off
until the person turns it on, waits a day after a release, and installs only when Trackhop is idle and
GitHub confirms the version.
