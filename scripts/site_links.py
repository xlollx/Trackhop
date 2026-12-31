#!/usr/bin/env python3
"""
The links between the site's own pages, checked on the built site: every page, file and #anchor a link
of trackhop.org names has to be there. Links to other sites are not asked.

  jekyll build -s docs -d <folder> && python3 scripts/site_links.py <folder>

Exits 1 when a link leads nowhere, and says on which page it is.
"""
import os
import sys
from html.parser import HTMLParser
from urllib.parse import unquote, urljoin, urlsplit

HOSTS = ("trackhop.org", "www.trackhop.org")


class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links, self.ids = [], set()

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        self.ids.update(v for v in (a.get("id"), a.get("name") if tag == "a" else None) if v)
        self.links += [a[k] for k in ("href", "src", "poster") if a.get(k)]


def main(root):
    pages = {}
    for folder, _, files in os.walk(root):
        for f in files:
            if f.endswith(".html"):
                path = os.path.join(folder, f)
                pages[path] = page = Page()
                with open(path, encoding="utf-8") as text:
                    page.feed(text.read())
    if not pages:
        sys.exit(f"{root}: no pages there")

    def find(path):
        """The file GitHub Pages serves for an address: itself, with .html, or a folder's index."""
        base = os.path.join(root, path.lstrip("/"))
        tries = [os.path.join(base, "index.html")] if path.endswith("/") else [base, base + ".html", os.path.join(base, "index.html")]
        return next((os.path.normpath(t) for t in tries if os.path.isfile(t)), None)

    pages = {os.path.normpath(p): page for p, page in pages.items()}
    bad = 0
    for path, page in sorted(pages.items()):
        here = "/" + os.path.relpath(path, root).replace(os.sep, "/")
        for link in page.links:
            u = urlsplit(urljoin("https://trackhop.org" + here, link))
            if u.scheme not in ("http", "https") or u.netloc not in HOSTS:
                continue
            target = find(unquote(u.path))
            if target is None:
                print(f"{here}: {link}: no such page or file")
                bad += 1
            # The shared-music, invite and wish list pages read their fragment themselves: it is no anchor.
            elif u.fragment and target in pages and unquote(u.fragment) not in pages[target].ids \
                    and u.path not in ("/open", "/join", "/wishlist"):
                print(f"{here}: {link}: no such anchor on that page")
                bad += 1
    print(f"{len(pages)} pages, {bad} broken links")
    return 1 if bad else 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1]))
