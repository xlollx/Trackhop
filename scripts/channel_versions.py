#!/usr/bin/env python3
"""
Moves the self-hosted channels' files to a Trackhop server version.

The Umbrel store, the Dokploy and CapRover templates, the Pi-Apps entry and the Grafana kit each name the version
(the image tag, a version field, the .deb's version): packaging/README.md, "Self-hosted app stores".
This rewrites those places, and only those, to the version given.

  python3 scripts/channel_versions.py X.Y.Z [PATH ...] [--check]

PATH is a folder or a file (default: packaging/umbrel, packaging/dokploy, packaging/caprover,
packaging/pi-apps, packaging/grafana/docker-compose.yml); a clone of xlollx/umbrel-apps or an upstream file works the same. A version
newer than X.Y.Z is left as it is (never a step back). --check writes nothing and exits 1 when a
file is behind. A file whose version place is not found (its format changed) is an error, exit 2:
nothing can be said of it. Run by the Channels workflow (.github/workflows/channels.yml) after each release.

Unraid, Railway, Render and Azure use the image's `latest`: nothing to move. The AUR, Chocolatey and
winget files are rewritten by stores.yml at release time.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT = ["packaging/umbrel", "packaging/dokploy", "packaging/caprover", "packaging/pi-apps", "packaging/grafana/docker-compose.yml"]
V = r"\d+\.\d+\.\d+"
IMAGE = (re.compile(rf"((?:ghcr\.io/|docker\.io/)?xlollx/trackhop:)({V})\b"), None)
# file name -> the places that hold the version (group 2 is the version, groups 1 and 3 stay)
RULES = {
    # Umbrel: the app's version and the image tag
    "umbrel-app.yml": [(re.compile(rf'^(version: ")({V})(")', re.M), None)],
    "docker-compose.yml": [IMAGE],
    # Dokploy: meta.json's version and the compose file's image tag (CONTRIBUTING.md, "Updating")
    "meta.json": [(re.compile(rf'^(  "version": ")({V})(")', re.M), None)],
    # CapRover: the default of $$cap_trackhop_version (the users pick the version at install)
    "trackhop.yml": [(re.compile(rf"(id: \$\$cap_trackhop_version\n(?:[ \t]+[a-zA-Z]+:.*\n)*?[ \t]+defaultValue: )({V})()"), None)],
    # Pi-Apps: the .deb's version (Pi-Apps' own updater does it once the app is in Pi-Apps)
    "install-64": [(re.compile(rf"^(version=)({V})()", re.M), None)],
}


def key(v):
    return tuple(int(x) for x in v.split("."))


def bump(text, rules, v):
    def repl(m):
        old = m.group(2)
        if key(old) >= key(v):
            return m.group(0)
        return m.group(1) + v + (m.group(3) if m.re.groups >= 3 else "")
    for rule, _ in rules:
        text = rule.sub(repl, text)
    return text


def files(paths):
    for p in paths:
        p = Path(p)
        if p.is_file():
            yield p
        elif p.is_dir():
            yield from (f for f in sorted(p.rglob("*")) if f.is_file() and f.name in RULES and ".git" not in f.parts)
        else:
            sys.exit(f"{p}: not found")


def main():
    args = [a for a in sys.argv[1:] if a != "--check"]
    check = "--check" in sys.argv[1:]
    if not args or not re.fullmatch(V, args[0]):
        sys.exit(__doc__)
    v, paths = args[0], args[1:] or [str(ROOT / d) for d in DEFAULT]
    behind, unknown = [], []
    for f in files(paths):
        rules = RULES.get(f.name)
        if not rules:
            continue
        old = f.read_text(encoding="utf-8")
        if any(not rule.search(old) for rule, _ in rules):
            unknown.append(f)
            continue
        new = bump(old, rules, v)
        if new != old:
            behind.append(f)
            if not check:
                f.write_text(new, encoding="utf-8")
    for f in behind:
        print(f"{f}: {'behind ' if check else 'moved to '}{v}")
    for f in unknown:
        print(f"{f}: no version found where it should be (has the file's format changed?)", file=sys.stderr)
    if unknown:
        sys.exit(2)
    if not behind:
        print(f"Every channel file is on {v} or newer.")
    sys.exit(1 if check and behind else 0)


if __name__ == "__main__":
    main()
