#!/usr/bin/env python3
"""
Puts a Trackhop server version first in the Flatpak's metainfo: what GNOME Software, KDE Discover and
`flatpak list` show as the version of the installed package.

  python3 scripts/flatpak_release.py [X.Y.Z [YYYY-MM-DD [FILE]]]

Without a version: server/VERSION; without a date: today; without a file: the one in packaging/flatpak.
A version that is already first, or older than the first, changes nothing. Run by flatpak.yml before
each build and by channels.yml after each release (which keeps the file here up to date, for Flathub).
"""
import datetime
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FILE = ROOT / "packaging/flatpak/io.github.xlollx.Trackhop.metainfo.xml"
FIRST = re.compile(r'(<releases>\n)(\s*)<release version="(\d+\.\d+\.\d+)"')


def key(v):
    return tuple(int(x) for x in v.split("."))


def main():
    args = sys.argv[1:]
    v = args[0] if args else (ROOT / "server/VERSION").read_text(encoding="utf-8").strip()
    day = args[1] if len(args) > 1 else datetime.datetime.now(datetime.timezone.utc).date().isoformat()
    file = Path(args[2]) if len(args) > 2 else FILE
    if not re.fullmatch(r"\d+\.\d+\.\d+", v) or not re.fullmatch(r"\d{4}-\d\d-\d\d", day):
        sys.exit(__doc__)
    text = file.read_text(encoding="utf-8")
    first = FIRST.search(text)
    if not first:
        sys.exit(f"{file}: no <releases> with a version found (has the file's format changed?)")
    if key(first.group(3)) >= key(v):
        print(f"{file}: on {first.group(3)} already.")
        return
    pad = first.group(2)
    entry = (f'{pad}<release version="{v}" date="{day}">\n'
             f'{pad}  <url type="details">https://github.com/xlollx/Trackhop/releases/tag/server-v{v}</url>\n'
             f'{pad}</release>\n')
    at = first.end(1)
    file.write_text(text[:at] + entry + text[at:], encoding="utf-8")
    print(f"{file}: {v} added.")


if __name__ == "__main__":
    main()
