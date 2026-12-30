#!/usr/bin/env python3
"""Notices to the people who use Trackhop: docs/data/notices.json, read by the app and the servers (docs-dev/notices.md).

  site_notices.py check                  is the file written as Trackhop reads it?
  site_notices.py key ~/notices-key.pem  makes the signing key (once, on your own computer) and prints its public half
  site_notices.py sign ~/notices-key.pem checks the file, dates it and signs it (docs/data/notices.json.sig)

The key never goes into the repository nor into GitHub's secrets. Needs OpenSSL 3.
"""
import base64, datetime as dt, json, os, re, subprocess, sys
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
FILE = ROOT / "docs/data/notices.json"
CODE = ROOT / "android/core/src/main/kotlin/com/xlollx/songport/notify/SiteNotices.kt"
LANGUAGES = {"en", "it", "fr", "de", "es", "pt-BR", "pl", "ru", "tr", "zh", "ja", "ko"}
PLACES = {"app", "store", "server"}
KEYS = {"id", "services", "from", "to", "until", "in", "text", "link"}
MAX_TEXT = 300
# What the store builds and their texts never speak of.
NOT_IN_STORES = re.compile(r"bridge|plug-?in|unofficial|\bapk\b|github", re.I)


def problems(doc, today):
    """Why Trackhop would leave a notice of [doc] out, or should not show it; empty when all is well."""
    if not isinstance(doc, dict) or doc.get("format") != 1 or not isinstance(doc.get("notices"), list):
        return ['the file is {"format": 1, "generated": "...", "notices": [...]}']
    out, ids = [], set()
    if len(doc["notices"]) > 5:
        out.append("five notices at most")
    for n in doc["notices"]:
        if not isinstance(n, dict):
            out.append("a notice is an object")
            continue
        name = str(n.get("id"))
        bad = lambda why: out.append(f"{name}: {why}")
        if unknown := set(n) - KEYS:
            bad(f"unknown fields: {', '.join(sorted(unknown))}")
        if not re.fullmatch(r"[a-z0-9-]{1,40}", name) or name in ids:
            bad("the id is of small letters, digits and hyphens, 40 at most, and used once")
        ids.add(name)
        services = n.get("services", [])
        if not isinstance(services, list) or not all(isinstance(s, str) and re.fullmatch(r"[a-z0-9_-]+", s) for s in services):
            bad("services is a list of service ids")
        versions = [re.fullmatch(r"(\d+)\.(\d+)\.(\d+)", str(n.get(k))) for k in ("from", "to")]
        if not all(versions) or [int(x) for x in versions[0].groups()] > [int(x) for x in versions[1].groups()]:
            bad('from and to are versions like "2.6.0", from the first to the last that shows it')
        try:
            until = dt.date.fromisoformat(str(n.get("until")))
            if until < today or until > today + dt.timedelta(days=90):
                bad("until, the last day, is between today and 90 days from now")
        except ValueError:
            bad('until is a day like "2027-01-31"')
        places = n.get("in")
        if not isinstance(places, list) or not places or not set(map(str, places)) <= PLACES:
            bad("in is a list of app, store, server")
            places = []
        text = n.get("text")
        if not isinstance(text, dict) or "en" not in text:
            bad("text needs English (en)")
            text = {}
        if set(text) - LANGUAGES:
            bad(f"no such language: {', '.join(sorted(set(text) - LANGUAGES))}")
        for tag, words in text.items():
            if not isinstance(words, str) or not words.strip() or len(words) > MAX_TEXT:
                bad(f"{tag}: from 1 to {MAX_TEXT} characters")
            elif "://" in words or "www." in words.lower() or re.search(r"<[a-z/]", words, re.I):
                bad(f"{tag}: plain words only: no address (link has it), no HTML")
            elif "store" in places and NOT_IN_STORES.search(words):
                bad(f"{tag}: not for the stores' builds: {NOT_IN_STORES.search(words).group()}")
        if (link := n.get("link")) is not None and not ours(str(link), "store" in places):
            bad("link is a page of https://trackhop.org" + ("" if "store" in places else " or of https://github.com/xlollx/Trackhop…"))
    return out


def ours(link, store):
    u = urlsplit(link)
    return u.scheme == "https" and (u.netloc == "trackhop.org" or not store and u.netloc == "github.com" and u.path.lower().startswith("/xlollx/trackhop"))


def openssl(*args):
    return subprocess.run(["openssl", *args], check=True, capture_output=True).stdout


def public(key):
    return base64.b64encode(openssl("pkey", "-in", str(key), "-pubout", "-outform", "DER")[-32:]).decode()


def main(argv):
    if argv[:1] == ["key"] and len(argv) == 2:
        key = Path(argv[1]).expanduser().resolve()
        if key.exists() or ROOT in key.parents:
            return f"{key}: already there, or inside the repository: choose another place"
        os.umask(0o077)
        openssl("genpkey", "-algorithm", "ed25519", "-out", str(key))
        print(f"The key is in {key}: keep a copy offline.\nIts public half, for KEYS in SiteNotices.kt:\n{public(key)}")
        return 0
    if argv != ["check"] and not (argv[:1] == ["sign"] and len(argv) == 2):
        return __doc__
    doc = json.loads(FILE.read_text(encoding="utf-8"))
    if wrong := problems(doc, dt.date.today()):
        return "\n".join(wrong)
    if argv == ["check"]:
        print(f"{len(doc['notices'])} notices: fine")
        return 0
    key = Path(argv[1]).expanduser()
    if public(key) not in CODE.read_text(encoding="utf-8"):
        return "This key's public half is not in KEYS of SiteNotices.kt: no Trackhop would believe it"
    doc["generated"] = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    FILE.write_text(json.dumps(doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    signature = openssl("pkeyutl", "-sign", "-rawin", "-inkey", str(key), "-in", str(FILE))
    Path(f"{FILE}.sig").write_text(base64.b64encode(signature).decode() + "\n")
    print(f"{len(doc['notices'])} notices signed: commit {FILE.relative_to(ROOT)} and its .sig together")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
