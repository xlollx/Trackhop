# The iPhone app, from the build to the phone

How the unsigned `.ipa` of the whole app (`ios/app-intera`) reaches people. **Nothing here is published yet.** Two ways, both with a
free Apple Account:

- **A, first in the guide**: [iloader](https://iloader.app) on a computer signs and installs the `.ipa` ("Import IPA"), again every
  7 days. Nothing else on the iPhone, no VPN.
- **B**: iloader installs SideStore, which reads our source, installs the app and renews it on the iPhone. Since 26/12/2026 its
  guide asks for the WireGuard app in place of LocalDevVPN, which has left the App Store.

Before anything is, go through [CHECKLIST.md](CHECKLIST.md).

| File | What it is |
|---|---|
| `.github/workflows/ios-release.yml` | Builds a version: tests on a simulator, the `.ipa`, the source. With a tag it publishes them |
| `notes/<version>.txt` | What is new, in a few plain lines. Without it no version is built |
| `source.template.json` | The app's page in SideStore: texts, icon, colour, pictures (`docs/ios/*.jpg`: they have to be on the site before the first version). No version in it |
| `make_source.py` | Checks an `.ipa` and writes the finished source: version, date, size, checksum, address, oldest iOS, privacy texts |
| `test_make_source.py` | `python3 -m unittest discover packaging/ios` |
| `docs/_data/iphone_source.json` | The finished source of the last release, written by the workflow. **The one file with version, address, size and `sha256`**: the download page and `docs/ios/source.json` are both made from it. Not there before the first release |
| `docs/ios/index.html`, `docs/it/ios.html` | The download page, [trackhop.org/ios/](https://trackhop.org/ios/): the fixed address of the newest `.ipa` (`releases/latest` is the Android app's). Words in `docs/_data/iphone_page.yml` |
| `docs/guide/iphone-alpha.md`, `docs/guide/alpha-su-iphone.md` | The testers' guide |
| `scripts/iphone_alpha.py on` / `off` | Puts online, or takes away, the download page, the guides, the banner and the issue form, together. It refuses `on` before the first release |

## Making a version

1. Raise `MARKETING_VERSION` in `ios/app-intera/Version.xcconfig`. **SideStore compares only this number**: the same version
   with a higher build number is never offered as an update. Write `notes/<version>.txt`.
2. **Try**: run "iPhone release" by hand (until it is on main: "iPhone (trial)" on the branch `ios-alpha`, box `release`).
   The artifact `Trackhop-iphone` has the `.ipa`, `source.json` and the tests for a real iPhone. Nothing is published.
   Then the real iPhones: "Real phones (BrowserStack)" takes that `.ipa` (box `iphone`).
3. **Publish**: push the tag `ios-v<version>` on that commit. The workflow builds it again, makes the GitHub **prerelease**
   (never "latest": the Android app's update check reads `releases/latest`), downloads the file back to see that it is what
   the source says, and then puts `docs/_data/iphone_source.json` on main, which the site is made from. In this order, because SideStore offers what the
   source says at once, to everybody, and refuses a file with another size or checksum.
4. **The first time only**: pull main, `python3 scripts/iphone_alpha.py on`, commit, pull request. From then on every release
   changes the page by itself.

How people hear of it: SideStore reads the source again by itself and shows **Update** next to Trackhop, with the words of
the notes. The first version in the list is the newest; the older ones stay below it.

A wrong `.ipa` (signed, for the simulator, with extensions, another id, a name with special letters) or a version that is
not higher stops the run before anything is published.

## Where it lives

- **Source**: `https://trackhop.org/ios/source.json` (`docs/ios/source.json` prints `docs/_data/iphone_source.json`). SideStore knows a source by its
  address: once people have added it, the address can never change.
- **`.ipa`**: GitHub releases. Any https address works.
- **Link that adds the source**: `sidestore://source?url=https://trackhop.org/ios/source.json`. It works only with
  SideStore already installed: the download page says so beside the button. For AltStore:
  `https://altstore.io/source/trackhop.org/ios/source.json` ([format](https://faq.altstore.io/developers/download-on-altstore-badge)).
- **The app's id**, `com.xlollx.trackhop.whole`: after the first release it can never change either, or everybody starts
  again from an empty app.

## What SideStore asks, today

From its own pages, read again on 30/12/2026: [make a source](https://docs.sidestore.io/docs/advanced/app-sources),
[FAQ](https://docs.sidestore.io/docs/faq), [install](https://docs.sidestore.io/docs/installation/install).

- **The `.ipa`**: "Your apps shouldn't need any modification to work with SideStore": it signs them again with the user's own
  certificate. No signature of ours is needed, not even an ad hoc one.
- **The source**: AltStore's format, **without `marketplaceID` and the build number**, or SideStore takes it for one of
  Apple's notarized sources and refuses it.
- **The user**: iOS 15 or later with a passcode, a free Apple Account, Wi-Fi, a small VPN (WireGuard with SideStore's own tunnel file, or LocalDevVPN for who still has it) on at every install, update and
  renewal; a computer only for the first install, and to replace a pairing file that has stopped working. At most 3 apps at
  a time with a free account, SideStore included.

## What we know, and from where

Read on 23/12/2026, the lines about WireGuard, sign-in and iloader on 30/12/2026. "Code" is SideStore's own at tag `0.7.0-alpha` (commit `6032424a`), the build iloader installs today.

| Fact | Source |
|---|---|
| SideStore reads AltStore's source format. Required: source `name`, `apps`, `news`; app `name`, `bundleIdentifier`, `developerName`, `localizedDescription`, `iconURL`, `versions`, `appPermissions`; version `version`, `date`, `downloadURL`, `size` | [AltStore](https://faq.altstore.io/developers/make-a-source), [SideStore](https://docs.sidestore.io/docs/advanced/app-sources) |
| Leave out `marketplaceID` and the build field, or SideStore may take the source for a notarized one. AltStore's page lists `buildVersion` as required, but AltStore's own live source has none | [SideStore](https://docs.sidestore.io/docs/advanced/app-sources), [apps.altstore.io](https://apps.altstore.io) |
| `sha256` is not in AltStore's guide; SideStore checks it when it is there | Code, `VerifyAppOperation.swift` |
| Every privacy text and entitlement must be listed, or AltStore refuses the app | [AltStore](https://faq.altstore.io/developers/make-a-source) |
| The first version in the list that fits the phone's iOS is "the latest"; it is an update only if its `version` is higher | [AltStore](https://faq.altstore.io/developers/updating-apps); code, `InstalledApp.swift` (`hasUpdate`) |
| An unsigned `.ipa` is right (BrowserStack too takes it and signs it itself: run 51666709006): SideStore signs it with the user's own certificate. It is a zip with `Payload/<name>.app` | [FAQ](https://docs.sidestore.io/docs/faq); code, `ResignAppOperation.swift` |
| The app's name is sent to Apple: letters outside plain ASCII can give error 3009 | [Error codes](https://docs.sidestore.io/docs/troubleshooting/error-codes); code, `FetchProvisioningProfilesOperation.swift` |
| Free account: 3 apps on the phone (SideStore is one), 10 App IDs, all lasting 7 days. Each extension takes an App ID | [Apple](https://developer.apple.com/help/account/basics/about-your-developer-account), [AltStore](https://faq.altstore.io/altstore-classic/app-ids) |
| Free account, allowed by Apple: app groups, background modes, data protection, Keychain sharing. Not allowed: push, associated domains, iCloud, Sign in with Apple, VPN, Siri, access to Wi-Fi information | [Apple](https://developer.apple.com/help/account/reference/supported-capabilities-ios) |
| SideStore itself asks Apple only for app groups and inter-app audio on a free account | Code of SideSign (`a731c0d5`), `Feature.swift` |
| The 7-day renewal only installs a new profile: the app and its data are not touched | Code, `RefreshAppOperation.swift` |
| An update keeps the data if the app is not removed first | [FAQ](https://docs.sidestore.io/docs/faq) |
| SideStore adds the user's team id to the app id. The Keychain belongs to team id + app id: **with another Apple Account it is another app**, without the old data | Code, `FetchProvisioningProfilesOperation.swift`; [Apple](https://developer.apple.com/documentation/security/sharing-access-to-keychain-items-among-a-collection-of-apps) |
| "Deactivate" copies the app's Documents and Library, not the Keychain | Code, `SideBackup/BackupEngine.swift` |
| SideStore 0.6.4 and older cannot sign in any more; 0.7.0-alpha is the "latest", and is what iloader calls "Stable" | [Releases](https://github.com/SideStore/SideStore/releases); [iloader](https://github.com/nab138/iloader), `src-tauri/src/sideload.rs` |
| **LocalDevVPN, the VPN app SideStore's guide asked for until 26/12/2026, was removed from the App Store.** Who had it can still download it from their purchases | [LocalDevVPN](https://github.com/jkcoxson/LocalDevVPN) (README of 10/12/2026); Apple's catalogue answers "nothing" for Italy, Germany and the US |
| SideStore's sign-in answers -20970 to the right password since 26/12/2026; the correction is not merged (30/12). iloader is corrected since 2.4.8. When SideStore is too: `sidestore_broken: false` in `docs/_data/iphone_alpha.yml` | [1861](https://github.com/SideStore/SideStore/issues/1861), [SideSign 15](https://github.com/SideStore/SideSign/pull/15), [iloader](https://github.com/nab138/iloader/releases) |
| iloader alone installs any `.ipa`: it adds the user's team id to the app id, as SideStore does | [iloader](https://iloader.app); code of `isideload`. Never tried with ours |
| WireGuard takes its place, with the file `SideStore.conf` and the switch "EMProxy (WireGuard) Server". Wi-Fi is needed. Reported to need SideStore closed and opened again after a while | [Prerequisites](https://docs.sidestore.io/docs/installation/prerequisites), [install](https://docs.sidestore.io/docs/installation/install); issues [1826](https://github.com/SideStore/SideStore/issues/1826) and [1839](https://github.com/SideStore/SideStore/issues/1839) |
| iOS 15 or later for SideStore. Open reports of trouble on iOS 16 | [Prerequisites](https://docs.sidestore.io/docs/installation/prerequisites); issues [1466](https://github.com/SideStore/SideStore/issues/1466), [1780](https://github.com/SideStore/SideStore/issues/1780) |
| iOS 27: nothing official. One report of 23/12: renewal fails on an iPad with 27.3, works on the same person's iPhone (version not given) | [1847](https://github.com/SideStore/SideStore/issues/1847) |

**To be confirmed**, because no page or code we read settles it: which iOS 27 versions work; whether LocalDevVPN can be
had from AltStore PAL in the EU (SideStore's guide says so, its address answered with an error on 23/12); whether the
Keychain survives deleting the app; what an expired app looks like, and that its data is still there after a renewal.

## Another way: AltStore Classic

It reads the same source. With a computer that stays on, on the same Wi-Fi, it installs and renews **without any VPN app**
([AltServer](https://faq.altstore.io/altstore-classic/altserver)). It needs iOS 17.4 or later
([notes](https://faq.altstore.io/release-notes/altstore)). Not tried with Trackhop.

## AltStore PAL and the EU

Not possible without a paid account. PAL takes only apps notarized by Apple, sent through App Store Connect with a paid
Apple Developer account ([AltStore](https://faq.altstore.io/developers/distribute-with-altstore-pal)).
It would bring no 7 days, no limit of 3 apps and no computer, but only in the EU, Japan and Brazil ([comparison](https://faq.altstore.io/altstore-pal-v.-altstore-classic)).
