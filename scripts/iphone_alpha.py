#!/usr/bin/env python3
"""
The iPhone alpha on the site, on or off everywhere with one command:

  python3 scripts/iphone_alpha.py on|off

  the site         `show` in docs/_data/iphone_alpha.yml: the banner, and the pages that say there is no iPhone app
  its pages        the download page (/ios/, /it/ios) and the two guides: with or without `published: false`
  the README       its banner, out of or inside an HTML comment
  the issue form   docs-dev/iphone_alpha.issue-template.yml, moved to .github/ISSUE_TEMPLATE/iphone_alpha.yml, where GitHub offers it

"on" wants a released .ipa: the download page shows the newest version of docs/_data/iphone_source.json, which the workflow
"iPhone release" writes. "off" leaves that file and /ios/source.json alone: who has the app goes on getting updates.
scripts/tests/test_iphone_alpha.py checks that the four agree.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA, README, SOURCE = "docs/_data/iphone_alpha.yml", "README.md", "docs/_data/iphone_source.json"
PAGES = ("docs/ios/index.html", "docs/it/ios.html", "docs/guide/iphone-alpha.md", "docs/guide/alpha-su-iphone.md")
PARKED, FORM = "docs-dev/iphone_alpha.issue-template.yml", ".github/ISSUE_TEMPLATE/iphone_alpha.yml"
# The README's banner: the marks around it when it is off and when it is on.
OFF = ("<!-- iphone-alpha:off (scripts/iphone_alpha.py)\n", "iphone-alpha:end -->\n")
ON = ("<!-- iphone-alpha:on (scripts/iphone_alpha.py) -->\n", "<!-- iphone-alpha:end -->\n")
HIDDEN = "---\npublished: false\n"


def state(root=ROOT):
    """What each of the four places says: True is on."""
    readme = (root / README).read_text(encoding="utf-8")
    shown, form = ON[0] in readme, (root / FORM).exists()
    if (OFF[0] in readme) == shown or (root / PARKED).exists() == form:
        raise ValueError("the README's marks or the issue form are not where they should be")
    show = re.search(r"^show: (true|false)$", (root / DATA).read_text(encoding="utf-8"), re.M).group(1)
    pages = {not (root / p).read_text(encoding="utf-8").startswith(HIDDEN) for p in PAGES}
    if len(pages) > 1:
        raise ValueError("some of the iPhone pages are published and some are not")
    return {"site": show == "true", "pages": pages.pop(), "README": shown, "form": form}


def released(root=ROOT):
    """The newest version people can download, or None before the first one."""
    source = root / SOURCE
    return json.loads(source.read_text(encoding="utf-8"))["apps"][0]["versions"][0]["version"] if source.exists() else None


def turn(on, root=ROOT):
    now = state(root)
    if on and not released(root):
        raise ValueError(f"no .ipa is out yet ({SOURCE} is missing): push the tag ios-v<version>, wait for \"iPhone release\", pull main")
    data = root / DATA
    data.write_text(re.sub(r"^show: \w+$", f"show: {str(on).lower()}", data.read_text(encoding="utf-8"), flags=re.M), encoding="utf-8")
    if now["pages"] != on:
        for page in PAGES:
            text = (root / page).read_text(encoding="utf-8")
            text = text.replace(HIDDEN, "---\n", 1) if on else text.replace("---\n", HIDDEN, 1)
            (root / page).write_text(text, encoding="utf-8")
    if now["README"] != on:
        readme = root / README
        text = readme.read_text(encoding="utf-8")
        for old, new in zip(*((OFF, ON) if on else (ON, OFF))):
            text = text.replace(old, new)
        readme.write_text(text, encoding="utf-8")
    if now["form"] != on:
        (root / (PARKED if on else FORM)).rename(root / (FORM if on else PARKED))


if __name__ == "__main__":
    if sys.argv[1:] not in (["on"], ["off"]):
        sys.exit(__doc__)
    try:
        turn(sys.argv[1] == "on")
    except ValueError as e:
        sys.exit(f"Nothing changed: {e}")
    print(state(), "newest version:", released())
