#!/usr/bin/env python3
"""
Every action of the workflows that is not ours is named by its commit, never by a tag its author can move: these
workflows hold the keys that sign and publish. Dependabot reads the version in the comment and proposes the next one.

  python3 scripts/pin_actions.py --check   # CI: says which are named by a tag or a branch, and fails
  python3 scripts/pin_actions.py           # writes the commit of each tag, with the exact version beside it
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
USES = re.compile(r"^(?P<head>\s*(?:-\s+)?uses:\s*)(?P<action>[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+)@(?P<ref>[^\s#]+)(?P<rest>.*)$")
COMMIT = re.compile(r"[0-9a-f]{40}")


def files():
    base = ROOT / ".github"
    return sorted([*base.glob("workflows/*.yml"), *base.glob("workflows/*.yaml"), *base.glob("actions/**/action.y*ml")])


def loose(text):
    """The lines of [text] whose action is not named by a commit: (line number, action, tag)."""
    out = []
    for n, line in enumerate(text.splitlines(), 1):
        m = USES.match(line)
        if m and not COMMIT.fullmatch(m["ref"]):
            out.append((n, m["action"], m["ref"]))
    return out


def resolve(action, ref):
    """The commit of the tag [ref] and the exact version it is now (v4 -> v4.0.4), from the action's own repository."""
    repo = "/".join(action.split("/")[:2])
    listed = subprocess.run(["git", "ls-remote", "--tags", f"https://github.com/{repo}"], check=True, capture_output=True, text=True, timeout=120).stdout
    tags = {}
    for line in listed.splitlines():
        commit, name = line.split("\t")
        # An annotated tag is listed twice: the second, with ^{}, is its commit.
        name = name.removeprefix("refs/tags/")
        if name.endswith("^{}"):
            tags[name[:-3]] = commit
        else:
            tags.setdefault(name, commit)
    commit = tags.get(ref)
    if not commit:
        raise SystemExit(f"{action}@{ref}: no such tag")
    exact = [t for t, c in tags.items() if c == commit and re.fullmatch(r"v?\d+\.\d+(\.\d+)?", t)]
    return commit, max(exact, key=len) if exact else ref


def main():
    found = [(f, *l) for f in files() for l in loose(f.read_text(encoding="utf-8"))]
    if "--check" in sys.argv:
        for f, n, action, ref in found:
            print(f"::error file={f.relative_to(ROOT)},line={n}::{action}@{ref}: name it by its commit (python3 scripts/pin_actions.py)")
        return 1 if found else 0
    known = {}
    for f in files():
        text = f.read_text(encoding="utf-8")
        lines = text.split("\n")
        for n, action, ref in loose(text):
            repo = "/".join(action.split("/")[:2])
            commit, version = known.get((repo, ref)) or known.setdefault((repo, ref), resolve(action, ref))
            m = USES.match(lines[n - 1])
            lines[n - 1] = f"{m['head']}{action}@{commit} # {version}"
        if lines != text.split("\n"):
            f.write_text("\n".join(lines), encoding="utf-8")
            print(f.relative_to(ROOT))
    return 0


if __name__ == "__main__":
    sys.exit(main())
