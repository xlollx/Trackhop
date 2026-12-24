#!/usr/bin/env python3
"""
Tells the search engines that take IndexNow (Bing, Yandex, Seznam, Naver and others; not Google) which
pages of trackhop.org changed, instead of leaving them to find out.

  python3 scripts/indexnow.py sitemap-before.xml [--dry-run]

sitemap-before.xml is the site's sitemap from before the change. This waits until the published one has
other dates (GitHub Pages takes a minute or two), then sends the addresses that are new or changed, and
nothing else. The key is public on purpose: the file docs/<key>.txt proves the list comes from the site's
owner. Run by the Site data workflow after it has written the pages' dates. https://www.indexnow.org
"""
import html
import json
import re
import sys
import time
import urllib.request
from pathlib import Path

HOST = "trackhop.org"
KEY = "13748b6a2d8d5176d53e6dcf8b262155"
WAIT = 8 * 60  # seconds, for GitHub Pages to publish


def pages(sitemap):
    """Address -> date of its last change, "" without one."""
    found = re.findall(r"<url><loc>(.*?)</loc>(?:<lastmod>(.*?)</lastmod>)?</url>", sitemap)
    return {html.unescape(address): date for address, date in found}


def changed(before, after):
    old = pages(before)
    return sorted(a for a, date in pages(after).items() if a.startswith(f"https://{HOST}/") and old.get(a) != date)


def published():
    # The question mark: the CDN keeps a copy of the plain address for ten minutes.
    ask = urllib.request.Request(f"https://{HOST}/sitemap.xml?{time.time_ns()}", headers={"User-Agent": "trackhop.org site data"})
    return urllib.request.urlopen(ask, timeout=30).read().decode()


def main():
    file = Path(sys.argv[1])
    before = file.read_text() if file.exists() else ""
    if not pages(before):
        return print("No sitemap from before the change: nothing to compare, nothing sent.")
    end = time.monotonic() + WAIT
    while not (urls := changed(before, published())):
        if time.monotonic() > end:
            return print("The site still shows the old dates: nothing sent.")
        time.sleep(20)
    print(f"{len(urls)} pages changed:", *urls, sep="\n  ")
    if "--dry-run" in sys.argv:
        return
    body = {"host": HOST, "key": KEY, "keyLocation": f"https://{HOST}/{KEY}.txt", "urlList": urls}
    ask = urllib.request.Request("https://api.indexnow.org/indexnow", json.dumps(body).encode(), {"Content-Type": "application/json; charset=utf-8"})
    print("IndexNow answered", urllib.request.urlopen(ask, timeout=30).status)


if __name__ == "__main__":
    main()
