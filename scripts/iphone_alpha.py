#!/usr/bin/env python3
"""
The invitation to try the iPhone alpha, on or off everywhere with one command:

  python3 scripts/iphone_alpha.py on|off

  the site         `show` in docs/_data/iphone_alpha.yml: the banner, and the pages that say there is no iPhone app
  the README       its banner, out of or inside an HTML comment
  the issue form   docs-dev/iphone_alpha.issue-template.yml, moved to .github/ISSUE_TEMPLATE/iphone_alpha.yml, where GitHub offers it

scripts/tests/test_iphone_alpha.py checks that the three agree.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DATA, README = "docs/_data/iphone_alpha.yml", "README.md"
PARKED, FORM = "docs-dev/iphone_alpha.issue-template.yml", ".github/ISSUE_TEMPLATE/iphone_alpha.yml"
# The README's banner: the marks around it when it is off and when it is on.
OFF = ("<!-- iphone-alpha:off (scripts/iphone_alpha.py)\n", "iphone-alpha:end -->\n")
ON = ("<!-- iphone-alpha:on (scripts/iphone_alpha.py) -->\n", "<!-- iphone-alpha:end -->\n")


def state(root=ROOT):
    """What each of the three places says: True is on."""
    readme = (root / README).read_text(encoding="utf-8")
    shown, form = ON[0] in readme, (root / FORM).exists()
    if (OFF[0] in readme) == shown or (root / PARKED).exists() == form:
        raise ValueError("the README's marks or the issue form are not where they should be")
    show = re.search(r"^show: (true|false)$", (root / DATA).read_text(encoding="utf-8"), re.M).group(1)
    return {"site": show == "true", "README": shown, "form": form}


def turn(on, root=ROOT):
    now = state(root)
    data = root / DATA
    data.write_text(re.sub(r"^show: \w+$", f"show: {str(on).lower()}", data.read_text(encoding="utf-8"), flags=re.M), encoding="utf-8")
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
    turn(sys.argv[1] == "on")
    print(state())
