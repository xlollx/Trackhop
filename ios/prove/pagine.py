#!/usr/bin/env python3
"""The app's pages without the app: the Linux build of the same code (pagine), a made-up TIDAL, and every page opened.
pagine.py <program> <packed files> <out>. Says how many pages opened and how fast, what a program without the window's cookie gets, a
sign-in, a playlist, a repeated song taken away, and what the "store" edition still names. Ends with 1 when something is wrong."""
import http.client, json, os, queue, re, socket, subprocess, sys, tempfile, threading, time, urllib.parse as u

PROGRAM, FILES, OUT = sys.argv[1:4]
HERE = os.path.dirname(os.path.abspath(__file__)); os.makedirs(OUT, exist_ok=True)
wrong = []
FAKE = 18080
fake = subprocess.Popen([sys.executable, HERE + "/tidal-finto.py", str(FAKE), OUT + "/tidal.log"])
# Services and tools a store does not carry: none of their names may be on a page of that edition.
# "YouTube Music (Google API)" is the official connector's own name, on Play too.
NOT_IN_STORE = ["YouTube Music (web)", "Amazon Music", "SoundCloud", "Qobuz", "Anghami", "Gaana", "LiveOne", "Audiomack", "Tunefind", "NetEase", "QQ Music", "JioSaavn",
                "TikTok", "Vivaticket", "TicketOne", "Yandex", "Bridge", "unofficial", "(web)", "cookies", "plugin", "Ko-fi", "github.com/sponsors"]


class Window:
    """The app's window: one cookie jar, no redirects by itself."""
    def __init__(self, port): self.port = port; self.jar = {}
    def ask(self, method, path, form=None, follow=True):
        for _ in range(8):
            c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=60)
            heads = {"Cookie": "; ".join("%s=%s" % x for x in self.jar.items())} if self.jar else {}
            body = None
            if form is not None: body = u.urlencode(form); heads["Content-Type"] = "application/x-www-form-urlencoded"; heads["Origin"] = "http://127.0.0.1:%d" % self.port
            t = time.time(); c.request(method, path, body, heads); r = c.getresponse(); text = r.read(); took = time.time() - t
            for k, v in r.getheaders():
                if k.lower() == "set-cookie": n, _, x = v.split(";")[0].partition("="); self.jar[n] = x
            to = r.getheader("Location")
            if to and follow and (to.startswith("/") or to.startswith("http://127.0.0.1:%d/" % self.port)):
                method, path, form = "GET", to.replace("http://127.0.0.1:%d" % self.port, ""), None
                continue
            return r.status, r.getheader("Content-Type", ""), text, to, took
        return 599, "", b"", None, 0


def start(edition, language, port):
    folder = tempfile.mkdtemp()
    p = subprocess.Popen([PROGRAM, folder, language, str(port), "http://127.0.0.1:%d" % FAKE, edition], env=dict(os.environ, TRACKHOP_FILES=FILES), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
    log = open("%s/%s-%s.log" % (OUT, edition, language), "w"); t = time.time()
    for line in p.stdout:
        log.write(line)
        if line.startswith("ENTRANCE "): break
    else: log.close(); print(open(log.name).read()[-3000:]); sys.exit("the pages did not start")
    print("%s, %s: started in %.1f s" % (edition, language, time.time() - t))
    p.says = queue.Queue(); threading.Thread(target=lambda: [log.write(l) or log.flush() or p.says.put(l) for l in p.stdout], daemon=True).start()
    return p, enter(line)


def enter(line):
    """The window on the address the program gave, as its owner."""
    at = u.urlsplit(line.split()[1]); w = Window(at.port); got = w.ask("GET", at.path + "?" + at.query)
    if got[0] != 200: wrong.append("the entrance answered %d" % got[0])
    return w


def another_app(port):
    """Another app on the same phone that has [port]: answers "not Trackhop" and keeps what it was sent."""
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", port)); s.listen(8); got = []
    def serve():
        while True:
            c, _ = s.accept(); got.append(c.recv(65536)); c.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: 12\r\nConnection: close\r\n\r\nnot Trackhop"); c.close()
    threading.Thread(target=serve, daemon=True).start()
    return got


def port_taken():
    """The app starts, and comes back from the background, with its port in the hands of another app."""
    first = another_app(8642)
    p, w = start("whole", "en", 8642)
    if w.port == 8642: return wrong.append("8642 was taken and the app says it is there")
    s, _, body, _, _ = w.ask("GET", "/settings")
    if s != 200 or b"Trackhop" not in body: wrong.append("with 8642 taken: /settings answered %d" % s)
    if first: wrong.append("the other app on 8642 was asked something: %r" % first[0][:200])
    print("8642 taken: the pages are on %d" % w.port)
    def said(word):
        while not (line := p.says.get(timeout=30)).startswith(word): pass
        return line
    # Suspended by iOS, and back on the same port.
    p.stdin.write("asleep\nback\n"); again = enter(said("ENTRANCE"))
    if again.port != w.port or w.ask("GET", "/tools")[0] != 200: wrong.append("back from the background: not on the same port, or the window is no longer the owner's")
    # Suspended, and another app takes the port: another one, and the cookie that app may have seen opens nothing.
    p.stdin.write("asleep\n"); said("ASLEEP"); another_app(w.port); p.stdin.write("back\n"); now = enter(said("ENTRANCE"))
    old = Window(now.port); old.jar = dict(w.jar)
    if now.port == w.port or now.ask("GET", "/tools")[0] != 200: wrong.append("the port taken while asleep: no pages")
    if old.ask("GET", "/tools")[0] != 403: wrong.append("the port taken while asleep: the old cookie still opens the pages")
    print("taken while the app slept: from %d to %d, the old cookie answers %d" % (w.port, now.port, old.ask("GET", "/tools")[0]))
    p.terminate()


def every_page(w, name, most=400):
    """Every address a page links to, once (one of each kind for the long lists), GET only."""
    todo = ["/", "/connectors", "/connectors/add", "/playlists", "/tools", "/settings", "/log", "/syncs/new", "/settings/schedules", "/notifications", "/tofix"]; seen = {}; texts = {}
    while todo and len(seen) < most:
        path = todo.pop(0)
        if path in seen or re.search(r"quit|logout|/export|\.(csv|zip|ics|png|jpg|js|css|webmanifest)\b", path): continue
        status, kind, body, to, took = w.ask("GET", path)
        seen[path] = (status, round(took, 3), len(body))
        if status >= 500 or status == 404 and path in ("/", "/connectors", "/playlists", "/tools", "/settings"): wrong.append("%s: %s answered %d %s" % (name, path, status, re.sub(rb"<[^>]+>|\s+", b" ", body)[:160]))
        if "html" not in kind: continue
        texts[path] = body.decode("utf-8", "replace")
        for h in re.findall(r'href="(/[^"#]*)', texts[path]):
            h = h.replace("&amp;", "&")
            if h not in seen and h not in todo: todo.append(h)
    times = sorted(t for _, t, _ in seen.values()); codes = {}
    for s, _, _ in seen.values(): codes[s] = codes.get(s, 0) + 1
    print("%s: %d pages opened, answers %s, median %.0f ms, slowest %.0f ms (%s)" % (name, len(seen), codes, times[len(times) // 2] * 1000, times[-1] * 1000, max(seen, key=lambda p: seen[p][1])))
    json.dump(seen, open("%s/%s.json" % (OUT, name), "w"), indent=1)
    os.makedirs("%s/%s" % (OUT, name), exist_ok=True)
    for path, html in texts.items(): open("%s/%s/%s.html" % (OUT, name, re.sub(r"\W+", "-", path).strip("-")[:120] or "home"), "w").write(html)
    return texts


def plain(html): return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", re.sub(r"(?s)<(script|style).*?</\1>", " ", html)))


try:
    p, w = start("whole", "en", 8642)
    # Another program on the same phone: no cookie, a guessed one.
    for jar in ({}, {"trackhop_owner": "guess"}):
        other = Window(8642); other.jar = dict(jar)
        for path in ("/", "/connectors", "/tools", "/settings", "/log", "/api/v1/status", "/unlock?c=guess", "/callback?code=x&state=y", "/icon.svg"):
            s, _, body, to, _ = other.ask("GET", path, follow=False)
            print("without the window, %s, %s -> %d%s, %d bytes" % ("no cookie" if not jar else "a guessed cookie", path, s, " to " + to if to else "", len(body)))
            if s == 200 and path in ("/", "/connectors", "/tools", "/settings", "/log", "/api/v1/status"): wrong.append("a page without the cookie: " + path)
    # The sign-in, as the window and the system's own sheet do it.
    w.ask("POST", "/connectors/add", {"service": "tidal"})
    s, _, body, to, _ = w.ask("POST", "/connectors/tidal/connect", {})
    print("sign-in: %d, to %s" % (s, re.sub(r"(challenge|state)=[^&]+", r"\1=…", to or "") or plain(body.decode())[:300]))
    if to:
        c = http.client.HTTPConnection("127.0.0.1", FAKE); at = u.urlsplit(to); c.request("GET", at.path + "?" + at.query); page = c.getresponse().read().decode()
        back = re.search(r'id="allow" href="([^"]+)"', page).group(1).replace("&amp;", "&")
        print("the service sends back to", back.split("?")[0])
        s, _, body, _, _ = w.ask("GET", "/callback?" + back.split("?", 1)[1])
        if b"tester" not in body: wrong.append("not signed in: %d %s" % (s, plain(body.decode())[:400]))
        else: print("signed in as tester")
    else: wrong.append("no sign-in address")
    texts = every_page(w, "whole-en")
    said = plain(" ".join(texts.values()))
    for asked in ("Road trip", "Karma Police"):
        if asked not in said: wrong.append("not on any page: " + asked)
    p.terminate()
    p, w = start("whole", "it", 8643); w.ask("POST", "/connectors/add", {"service": "tidal"}); t = every_page(w, "whole-it")
    open(OUT + "/home-it.txt", "w").write(plain(t.get("/", ""))); p.terminate()
    p, w = start("store", "en", 8644); t = every_page(w, "store-en"); p.terminate()
    for name in NOT_IN_STORE:
        where = [k for k, v in t.items() if name.lower() in plain(v).lower()]
        if where: print("STORE still says %r on %d pages: %s" % (name, len(where), " ".join(where[:4])))
    port_taken()
finally:
    fake.terminate()
    try: p.terminate()
    except NameError: pass
for x in wrong: print("WRONG", x[:600])
sys.exit(1 if wrong else 0)
