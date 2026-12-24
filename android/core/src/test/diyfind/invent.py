"""
Gives a captured page of a public playlist invented values of the same shape, for the bench of the do-it-yourself connector: every word of a
text, every code, number, date and address becomes another one, the same one wherever it comes again, so that a cursor is still the next call's and a
playlist's code is still in its address. What stays: the names of the fields, the hosts, counts and page sizes, words of the interface
("Recommended for you"), the kinds ("type": "song"). No capture is kept in the repository, only what comes out of here.
"""
import json, random, re, urllib.parse as U

KEEP = set("""a an and as at by de di el en et for from il in is it la le lo of on or the to un with y e o i my your you me may also like more less all no not
 new now play playing played show hide view see load next previous back page pages home search login sign up register follow followers share add remove save edit close open menu about help terms privacy
 playlist playlists song songs track tracks tracklist album albums artist artists user users label labels release releases genre genres mood moods chart charts top trending popular recommended recommendation recommendations
 similar related featured discover explore radio station stations history recent recently latest best hot editorial picks single ep live remix mix mixes version extended original edit remaster remastered feat ft featuring vs pt vol
 min mins minutes hours hour sec duration time title name date length number api v1 v2 v3 v4 json ajax html web www com org net rest graphql query list lists item items data image images img cover covers artwork media audio video static assets
 public get post id uuid type kind true false null undefined none gmt utc am pm day days week month year today yesterday library collection collections favorites favourites loved liked likes plays views comments comment reviews buy download stream listen
 details metadata nowplaying more event events shows episodes episode set sets concert setlist setlists venue tour encore stats statistics""".split())
KINDS = re.compile(r"^(@?type|\$?kind|__typename|@context|role|status|format|visibility|privacy|state|lang|language|currency|mode|itemtype|resourcetype|object|joinphrase|join_phrase)$", re.I)
COUNTS = re.compile(r"(count|total|limit|offset|size|pages?|per_?page|num|numberof\w+|position|index|rank|tracknumber|track_number|year)$", re.I)
LENGTHS = re.compile(r"(duration|length|dur|runtime|playtime|millis|time_?ms|seconds)\w*$", re.I)
ISRC = re.compile(r"\b[A-Z]{2}[A-Z0-9]{3}\d{7}\b")
UUID = re.compile(r"\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\b", re.I)
DATE = re.compile(r"\b((?:19|20)\d\d)-(\d\d)-(\d\d)(?:([T ])(\d\d):(\d\d)(?::(\d\d)(\.\d+)?)?)?")
CLOCK = re.compile(r"(?<![\d:])(\d{1,2}):([0-5]\d)(?::([0-5]\d))?(?![\d:])")
ISO = re.compile(r"\bPT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)(?:\.\d+)?S)?\b")
URL = re.compile(r"(?:https?:)?//[^\s\"'<>\\)]+")
SPLIT = re.compile(r"[^\W_]+(?:'[^\W_]+)?", re.U)
SYL = "ba be bi bo bra ca ce co cri da de di do dra el en fa fi fo gra ha he ho in jo ka ke ki la le li lo lu ma me mi mo na ne ni no or pa pe pi po pra ra re ri ro ru sa se si so sta ta te ti to tra tu va ve vi vo za zo".split()


class Invent:
    def __init__(self, name, names=()):
        self.r = random.Random("invent:" + name)
        self.known, self.sec = {}, {}
        # Names that stand in an address like a plain word: a user's, a show's.
        self.names = {n.lower() for n in names}
        # Titles made only of words or numbers that would stay as they are.
        self.force = set()
        self.hosts = set()

    def _of(self, key, make):
        if key not in self.known: self.known[key] = make()
        return self.known[key]

    def seconds(self, s):
        if s not in self.sec: self.sec[s] = self.r.randint(125, 420) if 30 <= s <= 1500 else max(1, int(s * self.r.uniform(.7, 1.4)))
        return self.sec[s]

    def digits(self, d):
        if len(d) < 4 or len(d) == 4 and d[:2] in ("19", "20"): return d
        return self._of("d" + d, lambda: d[0] + "".join(self.r.choice("0123456789") for _ in d[1:]))

    def code(self, c):
        """Letters for letters, digits for digits; a hexadecimal code stays one."""
        if c.isdigit(): return self.digits(c)
        hexa = len(c) >= 4 and all(x in "0123456789abcdef" for x in c.lower())
        def one(x):
            if x.isdigit(): return self.r.choice("0123456789")
            if hexa: return self.r.choice("abcdef") if x.islower() else self.r.choice("ABCDEF")
            return self.r.choice("abcdefghijklmnopqrstuvwxyz") if x.islower() else self.r.choice("ABCDEFGHIJKLMNOPQRSTUVWXYZ") if x.isupper() else x
        return self._of("c" + c, lambda: "".join(one(x) for x in c))

    def word(self, w):
        low = w.lower()
        if low in KEEP and low not in self.names or len(w) == 1 and w.isascii(): return w
        if any(ord(x) > 0x2E80 for x in w): new = self._of("w" + low, lambda: "".join(self.r.choice("花月山川風空海星雨夏冬春音夢道光") for _ in w)); return new
        def make():
            while True:
                n = ""
                while len(n) < len(low): n += self.r.choice(SYL)
                n = n[: max(2, len(low))]
                if n not in KEEP: return n
        new = self._of("w" + low, make)
        return new.upper() if w.isupper() and len(w) > 1 else new.capitalize() if w[0].isupper() else new

    def token(self, t):
        if t.isdigit(): return self.digits(t)
        if any(x.isdigit() for x in t): return self.code(t) if len(t) >= 4 else t
        # A code without digits by chance: capitals in the middle of it.
        if len(t) >= 6 and re.search(r"[a-z][A-Z]", t) and re.search(r"[A-Z].*[A-Z]", t) and t.isascii() and not re.fullmatch(r"(?:[A-Z]?[a-z]{2,})(?:[A-Z][a-z]{2,})+", t): return self.code(t)
        return self.word(t)

    def text(self, s):
        if s.strip() in self.force: return self._of("f" + s, lambda: " ".join("".join(self.r.choice(SYL) for _ in range(2)).capitalize() for _ in s.split()) if s == s.strip() else " " + self.text(s.strip()) + " ")
        marks = []
        def put(v): marks.append(v); return "\0%d\0" % (len(marks) - 1)
        s = URL.sub(lambda m: put(self.url(m.group())), s)
        s = UUID.sub(lambda m: put("-".join(self._of("u" + m.group().lower(), lambda: "".join(self.r.choice("0123456789abcdef") if x != "-" else "-" for x in m.group())).split("-"))), s)
        s = ISRC.sub(lambda m: put(self._of("i" + m.group(), lambda: "ZZ" + self.code("A" + m.group()[2:])[1:])), s)
        def date(m):
            def make():
                out = f"{m[1]}-{self.r.randint(1, 12):02d}-{self.r.randint(1, 28):02d}"
                if m[4]: out += f"{m[4]}{self.r.randint(0, 23):02d}:{self.r.randint(0, 59):02d}" + (f":{self.r.randint(0, 59):02d}" if m[7] else "") + ("." + "".join(self.r.choice("0123456789") for _ in m[8][1:]) if m[8] else "")
                return out
            return put(self._of("t" + m.group(), make))
        s = DATE.sub(date, s)
        def iso(m):
            if not any(m.groups()): return m.group()
            n = self.seconds(int(m[1] or 0) * 3600 + int(m[2] or 0) * 60 + int(m[3] or 0))
            return put("PT0M%dS" % n if m[2] == "0" else "PT%dM%dS" % divmod(n, 60))
        s = ISO.sub(iso, s)
        def clock(m):
            n = self.seconds(int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]) if m[3] else int(m[1]) * 60 + int(m[2]))
            w = len(m[1])
            return put(f"{n // 3600:0{w}d}:{n // 60 % 60:02d}:{n % 60:02d}" if m[3] else f"{n // 60:0{w}d}:{n % 60:02d}")
        s = CLOCK.sub(clock, s)
        s = "".join(p if p.startswith("\0") else SPLIT.sub(lambda m: self.token(m.group()), p) for p in re.split(r"(\0\d+\0)", s))
        return re.sub(r"\0(\d+)\0", lambda m: marks[int(m[1])], s)

    def segment(self, p, call=False):
        """A piece of a path. In a [call]'s own address a plain word says what is asked; in a link of the page it may be somebody's title."""
        d = U.unquote(p)
        if call and re.fullmatch(r"[a-z]+(?:_[a-z0-9]+)*(?:\.[a-z]{2,4})?|[a-z]+(?:[A-Z][a-z]+)+|[a-z]{2,8}\d(?:\.\d)?", d) and len(d) <= 32 and d.lower() not in self.names: return p
        if re.fullmatch(r"v\d{1,2}(\.\d+)?", d): return p
        return U.quote(self.text(d), safe="{}:,;=@!$&'()*+~.-")

    def url(self, u, call=False):
        m = re.match(r"((?:https?:)?//[^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$", u)
        if not m: return self.text(U.unquote_plus(u))
        path = "/".join(self.segment(p, call) for p in m[2].split("/"))
        q = ""
        if m[3]:
            parts = []
            for kv in m[3][1:].split("&"):
                k, eq, v = kv.partition("=")
                parts.append(k + eq + (U.quote(self.value(U.unquote_plus(v), k), safe="") if eq else ""))
            q = "?" + "&".join(parts)
        return self.host(m[1]) + path + q + ("" if not m[4] else "#" + self.segment(m[4][1:]))

    def host(self, h):
        """The hosts the case's own calls go to stay; any other may be somebody's name (`<artist>.example.com`)."""
        head, _, name = h.partition("//")
        if name.lower() in self.hosts: return h
        l = name.split(".")
        return head + "//" + ".".join(x if i == len(l) - 1 or x in ("www", "api", "cdn", "img", "co", "com") else self.word(re.sub(r"[^a-z]", "a", x.lower())) if x else x for i, x in enumerate(l))

    def value(self, v, key):
        """A text that stands under a name: a parameter's, a field's."""
        if KINDS.match(key) and re.fullmatch(r"[\w#:/. -]{0,60}", v) and not re.search(r"\d{4}", v): return v
        if v[:1] in "{[" and len(v) > 2:
            try: return json.dumps(self.json(json.loads(v)), ensure_ascii=False, separators=(",", ":"))
            except ValueError: pass
        if re.fullmatch(r"-?\d+(\.\d+)?", v):
            if COUNTS.search(key): return v
            if LENGTHS.search(key): return self.length(v)
        if re.fullmatch(r"[a-z]+([_-][a-z]+)?", v) and len(v) <= 12 and re.search(r"(?i)platform|include|extra|mode|sort|order|filter|locale|lang|format|scope|app_?name", key): return v
        return self.text(v)

    def length(self, v):
        f = float(v)
        if f > 5e6 or f <= 0: return str(int(f * self.r.uniform(.8, 1.2)))
        if f > 20_000: n = self.seconds(int(f // 1000)) * 1000 + self._of("ms" + v, lambda: self.r.randint(0, 999)); return str(n) + (".5" if "." in v else "")
        return str(self.seconds(int(f))) + (".5" if "." in v else "")

    def json(self, o, key="", most=10 ** 6):
        """[most]: rows of a list that stay, where a page has hundreds."""
        if isinstance(o, dict):
            # A dictionary by code or by somebody's name: its keys are values too.
            by = len(o) >= 8 and all(isinstance(v, dict) for v in o.values()) and len({tuple(sorted(v)) for v in o.values()}) <= max(1, len(o) // 3)
            return {(self.text(k) if by or re.search(r"\d{4}|//|-.*-.*-|^[a-z]+\d+$", k) and not k.startswith("http") else k): self.json(v, k, most) for k, v in o.items()}
        if isinstance(o, list): return [self.json(v, key, most) for v in o[:most]]
        if isinstance(o, bool) or o is None: return o
        if isinstance(o, (int, float)):
            s = repr(o)
            if COUNTS.search(key) or "e" in s: return o
            if LENGTHS.search(key): v = self.length(s); return float(v) if isinstance(o, float) else int(float(v))
            if isinstance(o, float): return round(o * self._of("f" + s, lambda: self.r.uniform(.8, 1.2)), 3)
            return -int(self.digits(s[1:])) if o < 0 else int(self.digits(s))
        s = o if len(o) <= 400 else o[:200]
        return self.value(s, key)


# ---- pages

def rows_of(p):
    """`1a:{...}` up to the line's end, or `2b:T4f,` and a text as long as it says, in bytes, with nothing after it."""
    b, at = p.encode(), 0
    while at < len(b):
        m = re.compile(rb"([0-9a-f]{1,8}):(?:T([0-9a-f]{1,6}),)?").match(b, at)
        end = b.find(b"\n", at)
        end = len(b) if end < 0 else end
        if m and m[2]: at = m.end() + int(m[2], 16); continue
        if m: yield m[1].decode(), b[m.end():end].decode("utf-8", "replace")
        at = end + 1


def page(inv, html, keep_scripts=True, drop=(), most=10 ** 6):
    """The page without what no reader looks at, its texts and addresses invented; [drop]: selectors of parts far from the songs, left out for size."""
    import bs4
    soup = bs4.BeautifulSoup(html, "lxml")
    for sel in drop:
        for t in soup.select(sel): t.decompose()
    scripts = []
    pushed = ""
    for s in soup.find_all("script"):
        body, kind = (s.string or "").strip(), (s.get("type") or "")
        if keep_scripts and "json" in kind and body[:1] in "{[":
            try: s.string = json.dumps(inv.json(json.loads(body), most=most), ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/"); s.attrs = {k: v for k, v in s.attrs.items() if k in ("type", "id")}; continue
            except ValueError: pass
        elif keep_scripts and "__next_f.push" in body[:80]:
            m = re.search(r"push\((\[.*\])\)", body, re.S)
            try: a = json.loads(m[1]); pushed += a[1] if len(a) > 1 and isinstance(a[1], str) else ""
            except (ValueError, TypeError): pass
        elif keep_scripts:
            for m in re.finditer(r"(?:window\.|var )([A-Za-z_$][\w$]{1,60})\s*=\s*(?=[{\[])", body):
                try: d, _ = json.JSONDecoder().raw_decode(body[m.end():])
                except ValueError: continue
                t = json.dumps(inv.json(d, most=most), ensure_ascii=False, separators=(",", ":"))
                if len(t) > 200: scripts.append(f"window.{m[1]} = {t};".replace("</", "<\\/"))
        s.decompose()
    lines = []
    for k, v in rows_of(pushed):
        try: d = json.loads(v)
        except ValueError: continue
        if isinstance(d, (dict, list)) and len(v) > 200: lines.append(k + ":" + json.dumps(inv.json(d, most=most), ensure_ascii=False, separators=(",", ":")))
    if lines: scripts.append("self.__next_f.push(" + json.dumps([1, "\n".join(lines) + "\n"], ensure_ascii=False).replace("</", "<\\/") + ")")
    for c in soup.find_all(string=lambda t: isinstance(t, bs4.Comment)): c.extract()
    for t in soup(["style", "svg", "noscript", "iframe", "template", "link", "meta", "object", "video", "audio", "source", "picture", "img", "button", "input", "form", "footer"]):
        if t.attrs is not None and not t.get("itemprop"): t.decompose()  # one inside another is already gone
    for t in soup.find_all(True):
        if t.name == "script": continue
        at = {}
        for k, v in t.attrs.items():
            v = " ".join(v) if isinstance(v, list) else v
            if k in ("class", "id"): at[k] = re.sub(r"\d{4,}", lambda m: inv.digits(m.group()), v)
            elif k in ("itemprop", "itemscope", "itemtype", "role", "scope", "colspan"): at[k] = v
            elif k in ("href", "src"): at[k] = inv.url(v) if "//" in v else "/".join(inv.segment(p) for p in v.split("?")[0].split("/"))
            elif k in ("content", "title", "datetime", "alt") or k.startswith("data-") and len(v) < (300 if v[:1] != "{" else 3_000): at[k] = inv.value(v, k)
        t.attrs = at
    for n in soup.find_all(string=True):
        if n.parent.name != "script" and n.strip(): n.replace_with(re.sub(r"\s+", " ", inv.text(str(n))))
        elif n.parent.name != "script": n.replace_with(" ")
    out = str(soup.body or soup) if not soup.head else "<html><head>" + "".join(str(s) for s in soup.head.find_all("script")) + "</head>" + str(soup.body) + "</html>"
    return out + "".join(f"<script>{s}</script>" for s in scripts)
