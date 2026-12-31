#!/usr/bin/env python3
"""Whether "Report a problem" takes reports now: docs/community/status.json, which Trackhop reads at
https://trackhop.org/community/status.json (CommunityStatus.kt). Missing, "report": false or more than 48
hours old: closed.

    python3 scripts/community_status.py ask             asks the database and prints true or false
    python3 scripts/community_status.py write true      writes the file if it has to change

The question (community_ping) also keeps the project awake: Supabase pauses one that nobody asks.
What the database answers is outside text: only a "report" that is exactly true opens anything.
"""
import datetime
import json
import re
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
FILE = ROOT / "docs/community/status.json"
SERVER = ROOT / "android/core/src/main/kotlin/com/xlollx/songport/community/CommunityServer.kt"
RENEW = datetime.timedelta(hours=20)  # a commit a day while nothing changes; the app takes a file for 48 hours


def target(source):
    """(address, publishable key) as the app has them, or None while there are none."""
    address = re.search(r'address = "(https://[a-z0-9]{20}\.supabase\.co)"', source)
    key = re.search(r'key = "(sb_publishable_[A-Za-z0-9_-]{20,})"', source)
    return (address[1], key[1]) if address and key else None


def ask(address, key, opener=urllib.request.urlopen, sleep=time.sleep):
    for wait in (5, 20, 0):
        try:
            request = urllib.request.Request(address + "/rest/v1/rpc/community_ping", data=b"{}", method="POST",
                                             headers={"apikey": key, "Content-Type": "application/json"})
            with opener(request, timeout=20) as r:
                answer = json.loads(r.read(1000))
            return isinstance(answer, dict) and answer.get("report") is True
        except (OSError, ValueError):
            sleep(wait)
    return False


def renewed(old, is_open, now):
    """The new text of the file, or None when the old one still says it."""
    try:
        was = json.loads(old)
        at = datetime.datetime.fromisoformat(was["at"].replace("Z", "+00:00"))
        if was["report"] is is_open and datetime.timedelta(0) <= now - at < RENEW:
            return None
    except (ValueError, KeyError, TypeError, AttributeError):
        pass
    return json.dumps({"v": 1, "report": is_open, "at": now.strftime("%Y-%m-%dT%H:%M:%SZ")}) + "\n"


def main(argv):
    if argv[1:] == ["ask"]:
        where = target(SERVER.read_text(encoding="utf-8"))
        print("true" if where and ask(*where) else "false")
    elif argv[1:] in (["write", "true"], ["write", "false"]):
        text = renewed(FILE.read_text(encoding="utf-8") if FILE.exists() else "", argv[2] == "true", datetime.datetime.now(datetime.timezone.utc))
        if text:
            FILE.parent.mkdir(exist_ok=True)
            FILE.write_text(text, encoding="utf-8")
        print("Written." if text else "Nothing new.")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main(sys.argv)
