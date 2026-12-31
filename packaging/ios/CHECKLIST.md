# Before offering the iPhone alpha to anyone

Everything must be ticked. "Phone" means a real iPhone with a free Apple Account: simulators and BrowserStack do not
show SideStore's signing, the renewal or the Keychain after it.

## The package

- [ ] "iPhone release" is green on the exact commit of the tag, and "Real phones (BrowserStack)" on its `.ipa`: somebody watched
      the videos, not only the green mark.
- [ ] `make_source.py` accepts that `.ipa` (id, name in plain letters, no extensions, unsigned, iPhone build).
- [ ] The app id (`com.xlollx.trackhop.whole`) is final. Changing it later means a new, empty app for everybody.
- [ ] Two signatures on a copy work on a Mac: `codesign -f -s - Payload/Trackhop.app`, then `codesign -v`.
- [ ] AGPL-3.0: the release names the commit it was built from.

## On one phone, start to end

- [ ] First install by following only our guide, step by step. Every "to be confirmed" in it is settled and taken out.
- [ ] The way to get the VPN app works for somebody who never had LocalDevVPN.
- [ ] The app installs from the source, not only from the file, and opens.
- [ ] A Navidrome at home over `http://` and one over `https://`: sign in, one list, one sync, right result on the server.
- [ ] The question about the local network appears; saying no gives a message that can be understood.
- [ ] Renewal by hand: servers, syncs and passwords still there.
- [ ] Renewal by itself in the background: seen to happen, or the guide goes on saying not to count on it.
- [ ] After the 7 days have run out: what is seen, and that a renewal brings the app back with its data.
- [ ] Update from one version to the next through the source: offered, installed, data still there.
- [ ] Deactivate and activate again: if the password is gone, the app asks for it and loses nothing else.
- [ ] iOS versions tried are written in the guide. The others are called "not tried".

## The words

- [ ] "Alpha" in the name, on the first screen, in the source and in the guide.
- [ ] The log was read by a person: no password. It can hold addresses and user names: the guide says to take them out.
- [ ] The app's texts, the source and the guide say the same things about what it does.
- [ ] The bug report form has a place for iPhone (today it asks for the Android version).
- [ ] `guide/iphone`, `guide/trackhop-su-iphone` and the home page no longer say that there is no iPhone app.

## Publishing (only with the owner's yes, in this order)

- [ ] The tag `ios-v<version>`: the release is a **prerelease, never latest**. `releases/latest` is still the Android app.
- [ ] The file downloaded from the release has the size and `sha256` written in the source.
- [ ] `docs/ios/source.json` published; SideStore adds it and shows the app.
- [ ] Both guides: `published: false` taken out, links from the iPhone pages added.
- [ ] Somebody reads the reports every day for the first two weeks.
- [ ] If it goes wrong: put a corrected, **higher** version first in the source. Taking a version out does not remove it from phones.
