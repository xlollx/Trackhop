"""What search engines and assistants read of trackhop.org, checked on the built site as it is served (no script run):

    jekyll build -s docs -d <folder> && SITE=<folder> python3 -m unittest scripts/tests/test_site.py

Without SITE the pages' tests are skipped. The links themselves are scripts/site_links.py's.
"""
import collections
import json
import os
import re
import sys
import unittest
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urljoin, urlsplit

SITE = os.environ.get("SITE", "")
HOST = "https://trackhop.org"
# Reached from the app's licences page, not from the site.
NOT_LINKED = {"/ai-artists-sources"}
# Shown in Google's results (Search Console, 10 December 2026): title and description have to fit there. Add a page when it is.
SEEN = {"/", "/it/", *("/guide/" + x for x in (
    "getting-started", "iniziare", "desktop", "fix-greyed-out-songs", "brani-non-riproducibili", "youtube-music-to-spotify",
    "trasferire-playlist-youtube-music-spotify", "spotify-to-youtube-music", "trasferire-playlist-spotify-youtube-music",
    "apple-music-to-spotify", "trasferire-playlist-apple-music-spotify", "spotify-to-tidal", "trasferire-playlist-spotify-tidal",
    "soundiiz-alternative", "alternativa-soundiiz", "tunemymusic-alternative", "alternativa-tunemymusic", "freeyourmusic-alternative"))}
# https://developers.google.com/search/docs/appearance/structured-data/software-app
APP_CATEGORIES = {"GameApplication", "MultimediaApplication", "UtilitiesApplication", "EntertainmentApplication"}


class Page(HTMLParser):
    def __init__(self, text):
        super().__init__()
        self.lang, self.titles, self.h1 = "en", [], 0
        self.meta, self.links, self.main_links = collections.defaultdict(list), set(), set()
        self.canonical, self.alternates, self.images, self.videos, self.ld = [], {}, [], [], []
        self._text, self._main, self._svg = None, False, 0
        self.size = len(text.encode())
        self.feed(text)

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        if tag == "html":
            self.lang = a.get("lang") or "en"
        elif tag == "main":
            self._main = True
        elif tag == "svg":
            self._svg += 1
        elif tag == "h1":
            self.h1 += 1
        elif tag == "meta" and a.get("name"):
            self.meta[a["name"]].append(a.get("content") or "")
        elif tag == "link" and a.get("rel") == "canonical":
            self.canonical.append(a["href"])
        elif tag == "link" and a.get("hreflang"):
            self.alternates[a["hreflang"]] = a["href"]
        elif tag == "a" and a.get("href"):
            self.links.add(a["href"])
            if self._main:
                self.main_links.add(a["href"])
        elif tag == "img":
            self.images.append(a)
        elif tag == "video":
            self.videos.append(a)
        elif tag == "title" and not self._svg or tag == "script" and a.get("type") == "application/ld+json":
            self._text = []

    def handle_data(self, data):
        if self._text is not None:
            self._text.append(data)

    def handle_endtag(self, tag):
        if tag == "main":
            self._main = False
        elif tag == "svg":
            self._svg -= 1
        if self._text is not None and tag in ("title", "script"):
            (self.titles if tag == "title" else self.ld).append("".join(self._text).strip())
            self._text = None


@unittest.skipUnless(SITE, "SITE is not set: no built site to read")
class Site(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.pages = {}
        for f in sorted(Path(SITE).rglob("*.html")):
            url = "/" + f.relative_to(SITE).as_posix()[:-len(".html")]
            cls.pages[url[:-len("index")] if url.endswith("/index") else url] = Page(f.read_text(encoding="utf-8"))
        cls.sitemap = [u[len(HOST):] for u in re.findall(r"<loc>([^<]*)</loc>", (Path(SITE) / "sitemap.xml").read_text(encoding="utf-8"))]
        cls.indexed = {u: cls.pages[u] for u in cls.sitemap if u in cls.pages}

    def none(self, bad):
        self.assertEqual([], sorted(bad))

    def path(self, page, link):
        u = urlsplit(urljoin(HOST + page, link))
        return u.path if u.netloc == "trackhop.org" else None

    def test_the_sitemap_has_the_pages_for_a_search_and_nothing_else(self):
        self.assertEqual(len(self.sitemap), len(set(self.sitemap)))
        meant = {u for u, p in self.pages.items() if p.canonical == [HOST + u] and "noindex" not in "".join(p.meta["robots"])}
        self.assertEqual(sorted(meant), sorted(self.sitemap))

    def test_a_page_kept_out_of_the_sitemap_asks_not_to_be_indexed(self):
        self.assertIn("noindex", "".join(self.pages["/audius-redirect"].meta["robots"]))

    def test_each_page_has_one_title_description_and_h1_of_its_own(self):
        self.none(u for u, p in self.indexed.items() if len(p.titles) != 1 or len(p.meta["description"]) != 1 or p.h1 != 1)
        for name, text in (("title", lambda p: p.titles[0]), ("description", lambda p: p.meta["description"][0])):
            same = collections.defaultdict(list)
            for u, p in self.indexed.items():
                same[text(p)].append(u)
            self.none(us for t, us in same.items() if len(us) > 1 or not t)

    def test_what_is_said_of_another_service_is_dated_and_has_its_sources(self):
        bad = []
        for key, host in (("soundiiz", "soundiiz.com"), ("tunemymusic", "www.tunemymusic.com")):
            for lang, page in self.pages[f"/guide/{key}-alternative"].alternates.items():
                with open(SITE + page[len(HOST):] + ".html", encoding="utf-8") as f:
                    t = f.read()
                facts = t[t.find(f'id="{key}-facts"'):] if f'id="{key}-facts"' in t else ""
                if not re.search("23", facts[:200]) or f"https://{host}" not in facts:
                    bad.append(f"{lang} {page}")
        self.none(bad)

    def test_two_pages_on_the_same_thing_lead_to_each_other(self):
        pairs = [("fix-greyed-out-songs", "unplayable-tracks"), ("soundcloud", "soundcloud-to-spotify"), ("free-playlist-sync", "sync-playlists"),
                 ("sync-playlists", "two-way-sync"), ("docker", "playlist-sync-nas"), ("docker", "self-hosted-playlist-sync"),
                 ("playlist-sync-nas", "self-hosted-playlist-sync"), ("remove-duplicates-spotify", "merge-playlists-remove-duplicates"),
                 ("soundiiz-alternative", "tunemymusic-alternative"), ("alternativa-soundiiz", "alternativa-tunemymusic")]
        pairs = [("/guide/" + a, "/guide/" + b) for a, b in pairs]
        for lang, home in self.pages["/"].alternates.items():
            p = "" if lang in ("en", "x-default") else "/" + lang[:2]
            for guide, tool in (("text-list-to-playlist", "text-to-playlist"), ("sort-playlist-alphabetically", "reorder")):
                own = self.pages["/guide/" + guide].alternates.get(lang)
                pairs.append((own[len(HOST):], f"{p}/{tool}"))
        self.none(f"{a} -> {b}" for x, y in pairs for a, b in ((x, y), (y, x)) if b not in {self.path(a, k) for k in self.pages[a].main_links})

    def test_what_google_shows_of_the_seen_pages_is_not_cut(self):
        self.none(f"{u}: title {len(self.indexed[u].titles[0])}" for u in SEEN if len(self.indexed[u].titles[0]) > 66 and u != "/")
        self.none(f"{u}: description {len(self.indexed[u].meta['description'][0])}" for u in SEEN if len(self.indexed[u].meta["description"][0]) > 160)

    def test_the_translations_of_a_page_name_each_other(self):
        bad = []
        for u, p in self.indexed.items():
            alts = p.alternates
            if not alts:
                if p.lang != "en":
                    bad.append(f"{u}: {p.lang}, in no group of _data/i18n_pages.yml")
                continue
            if HOST + u not in alts.values() or alts.get("x-default") != alts.get("en") or ("pt-BR" in alts) != ("pt" in alts):
                bad.append(f"{u}: itself, x-default or pt missing")
            for lang, href in alts.items():
                other = self.pages.get(href[len(HOST):])
                if other is None or other.alternates != alts:
                    bad.append(f"{u}: {href} does not name it back")
                elif lang not in ("x-default", "pt") and other.lang != lang:
                    bad.append(f"{u}: {href} is {other.lang}, not {lang}: `lang` in its front matter")
        self.none(bad)

    def test_every_page_is_linked_from_another_one_without_script(self):
        linked = {self.path(u, x) for u, p in self.pages.items() for x in p.links if self.path(u, x) != u}
        self.none(set(self.indexed) - linked - NOT_LINKED)

    def test_a_translated_page_links_to_its_own_language(self):
        bad = []
        for u, p in self.indexed.items():
            if p.lang == "en":
                continue
            for x in p.main_links:
                target = self.pages.get(self.path(u, x))
                own = target and target.lang == "en" and target.alternates.get(p.lang)
                # Its own English original, a paragraph of a page (#…) and the release notes (always English) are meant.
                if own and own != HOST + u and "#" not in x and not u.endswith("/whats-new"):
                    bad.append(f"{u}: {x}, there is {own}")
        self.none(bad)

    def text_of(self, url):
        name = url.lstrip("/") + ("index.html" if url.endswith("/") else ".html")
        return (Path(SITE) / name).read_text(encoding="utf-8")

    def test_the_words_around_a_page_are_in_its_language(self):
        words = json.loads((Path(SITE) / "assets/menu.json").read_text(encoding="utf-8"))
        flat = {lang: {**w, **{k: " | ".join(v) for k, v in w["items"].items()}} for lang, w in words.items()}
        self.assertEqual({p.lang[:2] for p in self.indexed.values()}, set(words))
        for lang, w in flat.items():
            self.assertEqual(set(flat["en"]), set(w), lang)
            # A translation left in English: a word that is the same in both (Hopback, Shop) is short.
            self.none(f"{lang}: {k}" for k, v in w.items() if lang != "en" and k != "items" and (not v or v == flat["en"][k] and len(v) > 9))
        bad = []
        for u, p in self.indexed.items():
            w, text = words[p.lang[:2]], self.text_of(u).replace("&quot;", '"').replace("&#39;", "'")
            bad += [f"{u}: {v}" for v in (w["guide"], w["support"], w["pages"], w["hb"], w["items"]["merge"][0], w["f_issue"], w["f_legal"]) if v not in text]
        self.none(bad)

    def test_every_page_people_see_has_the_theme_switch_and_picks_the_theme_before_it_is_drawn(self):
        words = json.loads((Path(SITE) / "assets/menu.json").read_text(encoding="utf-8"))
        self.none(lang for lang, w in words.items() if not w.get("theme"))
        bad = []
        for u, p in self.pages.items():
            text = self.text_of(u)
            if 'http-equiv="refresh"' in text or u.startswith("/google"):  # sent on at once; Google's own file
                continue
            head, _, body = text.partition("<body")
            choice, style = head.find('localStorage.getItem("theme")'), head.find('rel="stylesheet"')
            if not 0 < choice < style or f'class="theme" type="button" role="switch" aria-checked="false" aria-label="{words[p.lang[:2]]["theme"]}"' not in body:
                bad.append(u)
        self.none(bad)

    def test_the_band_at_the_top_changes_with_the_theme(self):
        """The switch turned the bar alone: .hero was dark, its text white, in both themes."""
        css = re.sub(r"/\*.*?\*/", "", (Path(SITE) / "assets/site.css").read_text(encoding="utf-8"), flags=re.S)
        blocks = lambda start: " ".join(re.findall(re.escape(start) + r"\s*{([^}]*)}", css))
        light, device, chosen = (dict(re.findall(r"(--[\w-]+):\s*([^;]+);", blocks(x)))
                                 for x in (":root", ':root:not([data-theme="light"])', ':root[data-theme="dark"]'))
        self.assertEqual(device, chosen, "the device's dark and the chosen dark are not the same")
        for name in ("--hero-bg", "--hero-ink", "--hero-ink-2", "--hero-veil", "--hero-tab", "--hero-tab-ink"):
            self.assertIn(name, light)
            self.assertNotEqual(light[name], chosen.get(name, light[name]), name)
        lum = lambda h: sum(k * (c / 12.92 if c <= .04045 else ((c + .055) / 1.055) ** 2.4)
                            for k, c in zip((.2126, .7152, .0722), (int(h[i:i + 2], 16) / 255 for i in (1, 3, 5))))
        for theme, v in (("light", light), ("dark", {**light, **chosen})):
            for ink, ground in (("--hero-ink", "--hero-bg"), ("--hero-ink-2", "--hero-bg"), ("--hero-tab-ink", "--hero-tab")):
                a, b = sorted((lum(v[ink]), lum(v[ground])), reverse=True)
                self.assertGreater((a + .05) / (b + .05), 4.5, f"{theme}: {ink} on {ground}")
        # What stands on the band takes its colours from there: no white or grey of its own.
        fixed = [r for r in re.findall(r"[^{}]*{[^{}]*}", css)
                 if re.search(r"\.(hero|get|platforms|panel|iphone-note|playnote|trust|downloads)\b(?!:?:(?:before|after))[^{]*{", r)
                 and re.search(r"(?<!-)\b(background(?:-color)?|color|border(?:-color)?):[^;]*(#[0-9a-fA-F]{3,8}\b|(?:rgb|hsl)a?\(\d|(?<![\w-])(?:white|black)\b)", r)]
        self.none(fixed)

    def test_on_a_phone_the_record_is_behind_the_page_and_no_text_is_read_through_it(self):
        self.none(u for u in self.indexed if self.text_of(u).count('<div class="record" aria-hidden="true"><i></i></div>') != 1)
        css = re.sub(r"/\*.*?\*/", "", (Path(SITE) / "assets/site.css").read_text(encoding="utf-8"), flags=re.S)
        phone = next(x for x in re.split(r"(?=@media)", css) if "(max-width: 860px)" in x and ".record {" in x)
        self.assertRegex(phone, r"\.record {[^}]*position: fixed[^}]*overflow: hidden")
        # Every block of text stands on the page's own colour.
        self.assertRegex(phone, r":where\(\.prose, \.foot\) > \*, :where\(\.section \.wrap\) > :where\(h2, h3, p\)[^{]*{ background: var\(--bg\)")

    def test_the_iphone_alpha_is_everywhere_or_nowhere(self):
        """_data/iphone_alpha.yml: off, no page names it; on, every home page asks for testers and no page says there is no iPhone app."""
        shown = {u for u in self.pages if '<aside class="ia"' in self.text_of(u)}
        own = {u for u in self.pages if u in ("/guide/iphone-alpha", "/guide/alpha-su-iphone", "/ios/", "/it/ios")}
        if not shown:
            self.assertEqual(set(), own, "online with the banner off: scripts/iphone_alpha.py")
            self.none(u for u in self.pages if re.search('iphone-alpha|alpha-su-iphone|href="/(?:it/)?ios/?"', self.text_of(u)))
            return
        self.assertEqual(4, len(own), "the guides and the download page are not online with the banner")
        homes = {h[len(HOST):] for h in self.pages["/"].alternates.values()}
        self.none((homes | {"/guide/iphone", "/guide/trackhop-su-iphone"}) - shown)
        said = re.compile("There is no (?:Trackhop app for iPhone|iPhone app)|Un'app Trackhop per iPhone (?:o iPad )?non c'è")
        self.none(u for u in self.indexed if said.search(self.text_of(u).replace("\u2019", "'")))

    def test_the_iphone_page_gives_the_file_of_the_source(self):
        """/ios/ and the source SideStore and AltStore read say the same version, file and checksum; the page loads nothing of others."""
        source = Path(SITE) / "ios/source.json"
        if "/ios/" not in self.pages:
            self.skipTest("the iPhone page is not online")
        data = json.loads(source.read_text(encoding="utf-8"))
        self.assertEqual(json.loads((Path(__file__).resolve().parents[2] / "docs/_data/iphone_source.json").read_text(encoding="utf-8")), data)
        new = data["apps"][0]["versions"][0]
        for u in ("/ios/", "/it/ios"):
            page = self.text_of(u)
            main = page[page.index("<main"):page.index("</main>")]
            self.assertIn(f'<a class="button-dl ios-dl" href="{new["downloadURL"]}">', main)
            for x in (new["version"], new["sha256"], new["date"], f'{new["size"]} byte'):
                self.assertIn(x, main)
            for x in ("sidestore://source?url=https://trackhop.org/ios/source.json", "https://altstore.io/source/trackhop.org/ios/source.json"):
                self.assertIn(x, self.pages[u].main_links)
            self.assertNotRegex(main, r'<(?:script|iframe)|<img[^>]*src="(?:https?:)?//')

    def test_a_shared_link_asks_nothing_of_another_site(self):
        for u in ("/open", "/join", "/wishlist"):
            text = self.text_of(u)
            self.none(f"{u}: {x}" for x in re.findall(r'<(?:script|img|iframe|link)[^>]*(?:src|href)="((?:https?:)?//[^"]*)"', text))
            self.assertNotIn("url(http", text)
            self.assertIn('<meta name="referrer" content="no-referrer">', text)

    def test_a_command_to_copy_has_no_hidden_character(self):
        for u in (u for u, p in self.indexed.items() if u == "/" or re.fullmatch(r"/[a-z]{2}/", u)):
            text = self.text_of(u)
            command = re.sub(r"<[^>]*>", "", re.search(r"docker run -d.*?</code>", text, re.S).group())
            self.assertRegex(command, r"^docker run -d -p 8080:8080 \\\n  -v trackhop-data:/data \\\n  -e SONGPORT_PASSWORD=[a-z-]+ \\\n  ghcr\.io/xlollx/trackhop$", u)

    def test_the_structured_data_is_json_and_claims_nothing_we_do_not_have(self):
        for u, p in self.pages.items():
            for text in p.ld:
                data = json.loads(text)
                self.assertFalse({"aggregateRating", "review"} & set(data), u)
                if data["@type"] in ("SoftwareApplication", "WebApplication"):
                    self.assertIn(data["applicationCategory"], APP_CATEGORIES, u)

    def test_the_assistants_index_names_pages_that_are_there(self):
        text = (Path(SITE) / "llms.txt").read_text(encoding="utf-8")
        self.assertNotRegex(text, r"{[{%]")
        self.none(u for u in re.findall(r"\(https://trackhop\.org(/[^)]*)\)", text) if u not in self.indexed)
        self.assertRegex((Path(SITE) / "robots.txt").read_text(encoding="utf-8"), r"^User-agent: \*\nAllow: /\nSitemap: https://trackhop.org/sitemap.xml\s*$")

    def test_a_phone_gets_the_home_page_without_waiting_for_its_films(self):
        for u, p in self.indexed.items():
            self.none(f"{u}: {v}" for v in p.videos if "autoplay" in v or v.get("preload") != "none")
            now = {i["src"] for i in p.images if i.get("loading") != "lazy" and i["src"].startswith("/")}
            weight = sum((Path(SITE) / x.lstrip("/")).stat().st_size for x in now)
            if u != "/press":  # the kit shows its files as they are
                self.assertLess(weight, 200_000, f"{u}: bytes of pictures before the page is ready: loading=\"lazy\", or smaller ones")

    def test_no_picture_of_ours_moves_the_page_when_it_arrives(self):
        self.none(f"{u}: {i.get('src')}" for u, p in self.indexed.items() for i in p.images
                  if (i.get("src") or "").startswith("/") and not (i.get("width") and i.get("height")))

    def test_no_page_carries_half_a_megabyte_of_text(self):
        # The guide's search index was inside /guide/: now guide/search.json, fetched when it is used.
        self.none(f"{u}: {p.size}" for u, p in self.indexed.items() if p.size > 500_000)


    def test_whats_new_is_short_and_no_version_is_lost(self):
        folder = Path(SITE)
        every = [r["id"] for r in json.loads((Path(__file__).resolve().parents[2] / "docs/_data/releases.json").read_text(encoding="utf-8"))]
        for lang in {p.lang[:2] for p in self.indexed.values()}:
            at = folder if lang == "en" else folder / lang
            new, older = ((at / f"{x}.html").read_text(encoding="utf-8") for x in ("whats-new", "older-versions"))
            ids = [re.findall(r'<article class="wn-rel" id="([^"]*)"', x) for x in (new, older)]
            self.assertEqual(every, ids[0] + ids[1], lang)
            self.assertEqual(20, len(ids[0]), lang)
            self.assertIn(f'href="{"" if lang == "en" else "/" + lang}/older-versions"', new)


class OfficialVersions(unittest.TestCase):
    """"Trackhop's official versions are only the ones listed on trackhop.org": then the list has to be whole, and be reached."""
    ROOT = Path(__file__).resolve().parents[2]
    LIST = "/guide/versions#official-downloads"

    def test_every_live_channel_is_in_the_list(self):
        guide = (self.ROOT / "docs/guide/versions.md").read_text(encoding="utf-8")
        listed = guide.split("\n## Official downloads\n")[1].split("\n## ")[0]
        rows = re.findall(r"^\| ([^|]+?) \|[^|]*\| ([^|]*) \|", (self.ROOT / "packaging/README.md").read_text(encoding="utf-8"), re.M)
        live = [re.sub(r" \(.*", "", name) for name, status in rows if "**live**" in status.lower()]
        self.assertGreater(len(live), 10)
        self.assertEqual([], [c for c in live + ["Google Play", "AppGallery", "F-Droid", "Obtainium", "SourceForge", "itch.io", "Azure", "ghcr.io"] if c not in listed])

    def test_the_readme_and_every_home_page_lead_to_it(self):
        texts = {p.stem: p.read_text(encoding="utf-8") for p in (self.ROOT / "docs/_data/home").glob("*.yml")}
        texts["README"] = (self.ROOT / "README.md").read_text(encoding="utf-8")
        self.assertEqual([], [k for k, t in texts.items() if self.LIST not in t])


class PageDates(unittest.TestCase):
    """The sitemap's lastmod: a page made of data changes when the data does."""

    def setUp(self):
        sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
        self.addCleanup(sys.path.pop, 0)
        import site_data
        self.includes = {"notes.html": "{% for r in site.data.releases %}{{ site.data.lastmod }}", "home.html": "{% assign h = site.data.home[hl] %}{{ site.data.home.en }}"}
        self.shown = lambda text: site_data.shown_files(text, lambda name: self.includes.get(name, ""))

    def test_the_data_an_include_shows_counts(self):
        shown = self.shown("---\ntitle: x\n---\n{% include notes.html %}")
        self.assertLessEqual({"_includes/notes.html", "_data/releases.json"}, shown)
        self.assertNotIn("_data/lastmod.json", shown)

    def test_a_translation_is_dated_by_its_own_texts(self):
        shown = self.shown("---\nlang: de\n---\n{%- include home.html -%}")
        self.assertIn("_data/home/de.yml", shown)
        self.assertNotIn("_data/home/fr.yml", shown)


class IndexNow(unittest.TestCase):
    """What the search engines are told after a change (scripts/indexnow.py)."""

    def setUp(self):
        sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
        self.addCleanup(sys.path.pop, 0)

    def test_only_new_and_changed_pages_are_sent(self):
        import indexnow
        page = "<url><loc>https://trackhop.org/{}</loc><lastmod>{}</lastmod></url>".format
        before = page("same", "2026-12-01") + page("changed", "2026-12-01") + page("gone", "2026-12-01")
        after = page("same", "2026-12-01") + page("changed", "2026-12-24") + page("a&amp;b", "2026-12-24") + "<url><loc>https://other.org/</loc></url>"
        self.assertEqual(["https://trackhop.org/a&b", "https://trackhop.org/changed"], indexnow.changed(before, after))

    def test_the_key_is_on_the_site(self):
        import indexnow
        self.assertEqual(indexnow.KEY, (Path(indexnow.__file__).parent.parent / f"docs/{indexnow.KEY}.txt").read_text())


if __name__ == "__main__":
    unittest.main()
