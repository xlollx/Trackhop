#!/usr/bin/env python3
"""
Writes the source SideStore and AltStore Classic read (a JSON file) from an unsigned .ipa.

  python3 packaging/ios/make_source.py Trackhop.ipa --notes "What is new" --out source.json
      [--previous source.json] [--url https://...] [--date 2026-12-31]

The texts come from source.template.json. Version, size, checksum, oldest iOS and privacy texts are read
from the .ipa; the date is today's (UTC) and the address is that of the release ios-v<version>, unless given.
On a release the file goes to docs/_data/iphone_source.json, which trackhop.org/ios/ and /ios/source.json are both made from.
--previous keeps the versions already published: the new one goes first, as SideStore wants.
An .ipa that would not install, or a version SideStore would not see as new, stops it: nothing is written.
"""
import argparse
import datetime
import hashlib
import json
import plistlib
import re
import struct
import sys
import urllib.parse
import zipfile
from pathlib import Path

TEMPLATE = Path(__file__).resolve().parent / "source.template.json"
RELEASES = "https://github.com/xlollx/Trackhop/releases/download"


class Problem(Exception):
    """Something in the .ipa or in the arguments that must be put right first."""


def need(ok, text):
    if not ok:
        raise Problem(text)


def numbers(version):
    return tuple(int(n) for n in version.split("."))


def check_program(data):
    """An iPhone program (64-bit ARM, nothing else inside) that nobody signed."""
    need(len(data) >= 32 and data[:4] == b"\xcf\xfa\xed\xfe" and struct.unpack_from("<I", data, 4)[0] == 0x0100000C,
         "the program is not for iPhone (arm64 only)")
    at = 32
    for _ in range(struct.unpack_from("<I", data, 16)[0]):
        need(at + 8 <= len(data), "the program is cut short")
        command, size = struct.unpack_from("<II", data, at)
        need(command != 0x1D, "the program is signed: build it with CODE_SIGNING_ALLOWED=NO")
        need(size >= 8, "the program is damaged")
        at += size


def read_ipa(path):
    """The app's Info.plist, once the package is checked."""
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            need(z.testzip() is None, "the .ipa is damaged")
            plists = [n for n in names if re.fullmatch(r"Payload/[^/]+\.app/Info\.plist", n)]
            need(len(plists) == 1, "the .ipa must hold one app: Payload/<name>.app/Info.plist")
            app = plists[0][: -len("Info.plist")]
            info = plistlib.loads(z.read(plists[0]))
            inside = [n[len(app):] for n in names if n.startswith(app)]
            need(not any(re.match(r"(PlugIns|Extensions|AppClips|Watch)/.", n) for n in inside),
                 "app extensions are not allowed: each takes one of the user's 10 App IDs")
            need(not any(re.search(r"(^|/)(_CodeSignature/|embedded\.mobileprovision$)", n) for n in inside),
                 "the app has a signature or a profile in it: it must be unsigned")
            program = app + str(info.get("CFBundleExecutable"))
            need(program in names, "the app's program is missing")
            need(z.getinfo(program).external_attr >> 16 & 0o111, "the app's program is not marked as executable (zip it on a Mac or Linux)")
            check_program(z.read(program))
    except (zipfile.BadZipFile, plistlib.InvalidFileException, struct.error) as e:
        raise Problem(f"not a good .ipa: {e}") from e
    return info


def make(ipa, notes, url=None, date=None, previous=None, template=TEMPLATE):
    info = read_ipa(ipa)
    source = json.loads(Path(template).read_text(encoding="utf-8"))
    app = source["apps"][0]

    need(info.get("CFBundleIdentifier") == app["bundleIdentifier"],
         f"the app's id is {info.get('CFBundleIdentifier')}, not {app['bundleIdentifier']}: with another id users lose their data")
    need(info.get("CFBundleSupportedPlatforms") == ["iPhoneOS"], "this is not a build for a real iPhone")
    shown = info.get("CFBundleDisplayName") or info.get("CFBundleName") or ""
    need(shown and shown.isascii(), f"the app's name {shown!r} must be plain letters: Apple refuses others (SideStore error 3009)")
    version = str(info.get("CFBundleShortVersionString"))
    need(re.fullmatch(r"\d+\.\d+\.\d+", version), f"the version {version!r} must be three numbers, as 0.1.0")
    oldest = str(info.get("MinimumOSVersion"))
    need(re.fullmatch(r"\d+(\.\d+)*", oldest), "MinimumOSVersion is missing")
    privacy = {k: v for k, v in sorted(info.items()) if k.endswith("UsageDescription")}
    need(all(isinstance(v, str) and v.strip() for v in privacy.values()), "a privacy text is empty")

    need(notes.strip(), "say what is new (--notes)")
    date = date or datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    try:
        datetime.date.fromisoformat(date)
    except ValueError as e:
        raise Problem(f"the date must be as 2026-12-31: {e}") from e
    url = url or f"{RELEASES}/ios-v{version}/{urllib.parse.quote(Path(ipa).name)}"
    need(re.fullmatch(r"https://[^/\s]+/\S+\.ipa", url), "the address must be https and end in .ipa")

    older = []
    if previous:
        published = json.loads(Path(previous).read_text(encoding="utf-8"))["apps"][0]
        need(published["bundleIdentifier"] == app["bundleIdentifier"], "the previous source is for another app id")
        older = published["versions"]
        # SideStore looks at the version only, never at the build number or the date.
        need(all(numbers(version) > numbers(v["version"]) for v in older),
             f"{version} is not higher than what is published: SideStore would not offer it")

    data = Path(ipa).read_bytes()
    # No buildVersion and no marketplaceID: SideStore's docs say they make it take the source for a notarized one.
    app["versions"] = [{
        "version": version,
        "date": date,
        "localizedDescription": notes.strip(),
        "downloadURL": url,
        "size": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
        "minOSVersion": oldest,
    }] + older
    app["appPermissions"]["privacy"] = privacy
    return source


def main():
    p = argparse.ArgumentParser(description="The SideStore source of an unsigned .ipa.")
    p.add_argument("ipa")
    p.add_argument("--notes", required=True)
    p.add_argument("--out", required=True)
    p.add_argument("--previous")
    p.add_argument("--url")
    p.add_argument("--date")
    a = p.parse_args()
    try:
        source = make(a.ipa, a.notes, a.url, a.date, a.previous)
    except (Problem, OSError) as e:
        sys.exit(f"Not written: {e}")
    Path(a.out).write_text(json.dumps(source, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    new = source["apps"][0]["versions"][0]
    print(f"{a.out}: {new['version']}, {new['size']} bytes, iOS {new['minOSVersion']} or later\n{new['downloadURL']}")


if __name__ == "__main__":
    main()
