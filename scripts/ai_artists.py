#!/usr/bin/env python3
"""Builds docs/data/ai-artists.json (trackhop.org/data/ai-artists.json): the community lists of AI
artists the "Skip known AI artists" switch uses, one file, deduplicated by Spotify artist id.
Sources and licenses: docs/ai-artists-sources.md. Stdlib only.

  python3 scripts/ai_artists.py [out.json]

The file keeps its old "updated" date when the artists did not change, so a weekly run with nothing
new commits nothing. The same file is bundled in android/core (see the copy step at the end).
"""
import csv, io, json, os, sys, urllib.request
from datetime import datetime, timezone

SOURCES = [
    {"id": "cennoxx", "name": "CennoxX/spotify-ai-blocker", "license": "MIT",
     "url": "https://github.com/CennoxX/spotify-ai-blocker",
     "csv": "https://raw.githubusercontent.com/CennoxX/spotify-ai-blocker/main/SpotifyAiArtists.csv"},
    {"id": "loved", "name": "loved.music", "license": "CC BY 4.0",
     "url": "https://loved.music",
     "csv": "https://raw.githubusercontent.com/gounetmusic/loved-music-ai-artists/main/ai-artists.csv"},
]
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "docs", "data", "ai-artists.json")
# The app's bundled copy (core resources): the same file.
BUNDLED = os.path.join(HERE, "..", "android", "core", "src", "main", "resources", "ai-artists.json")


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "trackhop-ai-artists"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read().decode("utf-8-sig")


def build(texts):
    """texts: {source id: csv text} -> the artists, merged by Spotify id (a row with no id: by lowercase name)."""
    merged = {}
    for s in SOURCES:
        for row in csv.DictReader(io.StringIO(texts[s["id"]])):
            name = (row.get("artist") or "").strip()
            sid = (row.get("id") or "").strip() or None
            if not name:
                continue
            key = sid or "n:" + name.lower()
            a = merged.setdefault(key, {"spotify": sid, "name": name, "src": []})
            if s["id"] not in a["src"]:
                a["src"].append(s["id"])
    return sorted(merged.values(), key=lambda a: (a["name"].lower(), a["spotify"] or ""))


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    artists = build({s["id"]: fetch(s["csv"]) for s in SOURCES})
    if len(artists) < 1000:
        sys.exit("only %d artists: a source is broken, nothing written" % len(artists))
    sources = [{k: v for k, v in s.items() if k != "csv"} for s in SOURCES]
    updated = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    try:
        old = json.load(open(out, encoding="utf-8"))
        if old.get("artists") == artists and old.get("sources") == sources:
            updated = old["updated"]
    except (OSError, ValueError, KeyError):
        pass
    doc = {"updated": updated, "sources": sources, "artists": artists}
    text = json.dumps(doc, ensure_ascii=False, separators=(",", ":"), sort_keys=False) + "\n"
    for path in {out, BUNDLED} if out == OUT else {out}:
        os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
        with open(path, "w", encoding="utf-8") as f:
            f.write(text)
    print("%d artists, %d bytes, updated %s" % (len(artists), len(text.encode()), updated))


if __name__ == "__main__":
    main()
