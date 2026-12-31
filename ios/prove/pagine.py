#!/usr/bin/env python3
"""The app's pages without the app: the Linux build of the same code (pagine), a made-up TIDAL, and every page opened.
pagine.py <program> <packed files> <out>. Says how many pages opened and how fast, what a program without the window's cookie gets, a
sign-in, a playlist, a repeated song taken away, and what the "store" edition still names. Ends with 1 when something is wrong."""
import http.client, json, os, queue, random, re, signal, socket, subprocess, sys, tempfile, threading, time, urllib.parse as u

PROGRAM, FILES, OUT = sys.argv[1:4]
HERE = os.path.dirname(os.path.abspath(__file__)); os.makedirs(OUT, exist_ok=True)
wrong = []
with socket.socket() as free: free.bind(("127.0.0.1", 0)); FAKE = free.getsockname()[1]
fake = subprocess.Popen([sys.executable, HERE + "/tidal-finto.py", str(FAKE), OUT + "/tidal.log"])
# Services and tools a store does not carry: none of their names may be on a page of that edition.
# "YouTube Music (Google API)" is the official connector's own name, on Play too.
NOT_IN_STORE = ["YouTube Music (web)", "Amazon Music", "SoundCloud", "Qobuz", "Anghami", "Gaana", "LiveOne", "Audiomack", "Tunefind", "NetEase", "QQ Music", "JioSaavn",
                "TikTok", "Vivaticket", "TicketOne", "Yandex", "Bridge", "unofficial", "(web)", "cookies", "plugin", "Ko-fi", "github.com/sponsors"]

NAMES = {n for d in ("app/src/main/res/values", "app/src/full/res/values", "yandex/src/texts/values", "../server/src/main/resources/connector-texts/values", "../server/src/phone/connector-texts/values") for f in os.listdir(HERE + "/../../android/" + d) if f.endswith(".xml") for n in re.findall(r'<(?:string|plurals)[^>]* name="([^"]+)"', open(HERE + "/../../android/" + d + "/" + f).read())}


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


def start(edition, language, port, folder=None):
    new = not folder; folder = folder or tempfile.mkdtemp()
    p = subprocess.Popen([PROGRAM, folder, language, str(port), "http://127.0.0.1:%d" % FAKE, edition], env=dict(os.environ, TRACKHOP_FILES=FILES), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
    log = open("%s/%s-%s.log" % (OUT, edition, language), "w"); t = time.time()
    for line in p.stdout:
        log.write(line)
        if line.startswith("ENTRANCE "): break
    else: log.close(); print(open(log.name).read()[-3000:]); sys.exit("the pages did not start: the program ended with %s" % p.wait())
    if new: print("%s, %s: started in %.1f s" % (edition, language, time.time() - t))
    p.says = queue.Queue(); threading.Thread(target=lambda: [(log.write(l), log.flush(), p.says.put(l)) for l in p.stdout], daemon=True).start()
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


def sign_in(w):
    """The sign-in, as the window and the system's own sheet do it."""
    w.ask("POST", "/connectors/add", {"service": "tidal"})
    s, _, body, to, _ = w.ask("POST", "/connectors/tidal/connect", {})
    print("sign-in: %d, to %s" % (s, re.sub(r"(challenge|state)=[^&]+", r"\1=…", to or "") or plain(body.decode())[:300]))
    if not to: return wrong.append("no sign-in address")
    c = http.client.HTTPConnection("127.0.0.1", FAKE); at = u.urlsplit(to); c.request("GET", at.path + "?" + at.query); page = c.getresponse().read().decode()
    back = re.search(r'id="allow" href="([^"]+)"', page).group(1).replace("&amp;", "&")
    print("the service sends back to", back.split("?")[0])
    s, _, body, _, _ = w.ask("GET", "/callback?" + back.split("?", 1)[1])
    if b"tester" not in body: wrong.append("not signed in: %d %s" % (s, plain(body.decode())[:400]))
    else: print("signed in as tester")


def ended_by_the_phone(songs=600, times=40):
    """A long sync in an app that is ended at any moment, without a word (kill -9), again and again: what it had found is not searched again, and nothing is added twice."""
    rnd = random.Random(2512); folder = tempfile.mkdtemp(); log = open(OUT + "/tidal.log")
    def searched(): return {int(n) for n in re.findall(r"slow(?:%20|\+|%2520)song(?:%20|\+|%2520)(\d+)", log.read().lower())}
    def tell(p, word, answer):
        p.stdin.write(word + "\n")
        while not (line := p.says.get(timeout=60)).startswith(answer): pass
        return line.strip()
    p, w = start("whole", "en", 8646, folder); sign_in(w)
    w.ask("POST", "/files/text", {"name": "Slow list", "text": "\n".join("Slow band - Slow song %d" % i for i in range(1, songs + 1))})
    made = w.ask("POST", "/syncs", {"src": "csv", "dst": "tidal", "srcPlaylist": "Slow list", "dstPlaylist": "pl-3", "name": "Slow list"}, follow=False)
    at = re.search(r"/syncs/([\w-]+)", made[3] or "")
    if not at: return wrong.append("no sync made: %s %s" % (made[0], made[3]))
    run = "/syncs/%s/run" % at.group(1); before = set(); again = []; said = set(); searched()
    for n in range(times):
        w.ask("POST", run, {}, follow=False); time.sleep(rnd.uniform(0.5, 5.0)); p.kill(); p.wait()
        now = searched(); again.append(len(now & before)); before |= now
        p, w = start("whole", "en", 8646, folder)
        said |= set(re.findall(r"Paused since .{0,200}?lost\.", plain(w.ask("GET", "/")[2].decode())))
    print("ended %d times: %d of %d songs searched by then, searched again %d in all, at most %d at a time" % (times, len(before), songs, sum(again), max(again)))
    print("the first page then says:", sorted(said)[-1:] or "nothing")
    if max(again) > 10: wrong.append("searched again: %s" % again)
    if not any(" of %d done" % songs in x for x in said): wrong.append("the first page does not say how far the sync was: %s" % sorted(said)[:3])
    # Asleep and awake again with the app still in memory: it waits, and goes on by itself. Then to the end.
    w.ask("POST", run, {}, follow=False); time.sleep(3); tell(p, "look", "LOOK"); tell(p, "sleep", "SLEEP"); time.sleep(3); searched(); one = tell(p, "look", "LOOK"); time.sleep(4)
    if (quiet := searched()): wrong.append("asleep, and still searching: %s" % sorted(quiet))
    if one != (two := tell(p, "look", "LOOK")): wrong.append("asleep, and still counting: %s, %s" % (one, two))
    tell(p, "goon", "GOON"); t = time.time(); looks = [one]
    bars = []
    while time.time() - t < 400 and " ENDED Slow" not in looks[-1]:
        time.sleep(2); bars.append(tell(p, "going", "GOING")[6:]); looks.append(tell(p, "look", "LOOK"))
        # The service says "too many requests" for a while: iOS must see the bar move all the same.
        if len(bars) == 5: c = http.client.HTTPConnection("127.0.0.1", FAKE); c.request("GET", "/busy?s=25"); c.getresponse().read()
    going_on(bars, tell(p, "going", "GOING")[6:], songs)
    print("asleep at:", one, "- then, every ten seconds:", *looks[1::5], "- at the end:", looks[-1], sep="\n  ")
    asleep_with_a_question_open(p, w, tell)
    t = time.time(); w.ask("POST", run, {}, follow=False); time.sleep(0.3)
    while " ENDED Slow" not in tell(p, "look", "LOOK") and time.time() - t < 200: time.sleep(0.3)
    print("the same sync again, with nothing left to do: %.1f s for %d songs" % (time.time() - t, songs))
    s, _, body, _, _ = w.ask("GET", "/connectors/tidal"); c = http.client.HTTPConnection("127.0.0.1", FAKE); c.request("GET", "/made/pl-3"); there = json.loads(c.getresponse().read())
    said = tell(p, "report", "REPORT")
    if not all(x in said for x in ("Trackhop for iPhone", "|iPhone: made up|", "tidal: connected", "Slow list", "|Log:|")) or re.search(r"token-\d", said): wrong.append("the log to send: " + said[:1500])
    print("the log to send:", len(said), "characters")
    # Shortcuts' "Sync now", with no schedule set: every sync, once each.
    many = tell(p, "now", "NOW"); t = time.time()
    while "nothing" not in tell(p, "look", "LOOK").split(" ENDED")[0] and time.time() - t < 200: time.sleep(0.5)
    print("Sync now ran", many[4:], "syncs in %.1f s" % (time.time() - t))
    if many != "NOW 3": wrong.append("Sync now: " + many)
    print("on the service at the end: %d songs, %d different" % (len(there), len(set(there))))
    if len(there) != songs or len(set(there)) != songs: wrong.append("the playlist has %d songs, %d different, not %d" % (len(there), len(set(there)), songs))
    p.terminate()


def going_on(bars, after, songs):
    """What iOS 26 is told of a sync that goes on off the screen: always further, never the whole before the end, then nothing."""
    seen = [b.split("|") for b in bars if b != "nothing"]
    print("told to iOS, every ten seconds:", *("%4.1f%% %s" % (int(d) * 100 / int(of), words) for d, of, _, words in seen[::5]), "then " + after, sep="\n  ")
    if len(seen) < 10 or any(int(a[0]) >= int(b[0]) for a, b in zip(seen, seen[1:])): wrong.append("the bar for iOS stands still or goes back: %s" % bars)
    if any(int(d) >= int(of) or t != "Slow list" for d, of, t, _ in seen) or after != "nothing": wrong.append("the bar for iOS: %s, at the end %s" % (seen[-1:], after))
    if not any(w.endswith(" of %d" % songs) for *_, w in seen): wrong.append("iOS is not told which song it is at")


def asleep_with_a_question_open(p, w, tell):
    """iOS stops the whole program while a service is thinking, and the service hangs up meanwhile (seen on a real iPhone 17). Asleep
    for long, the question is asked again; for an instant, too short to notice, the sync that failed for it is begun again by itself."""
    def fake(path): c = http.client.HTTPConnection("127.0.0.1", FAKE); c.request("GET", path); return c.getresponse().read()
    # Songs of their own: those of the big list are known by now, and nobody would be asked.
    for name, nap, first in (("Long nap", 8, 601), ("Short nap", 1, 631)):
        w.ask("POST", "/files/text", {"name": name, "text": "\n".join("Slow band - Slow song %d" % i for i in range(first, first + 30))})
        made = w.ask("POST", "/syncs", {"src": "csv", "dst": "tidal", "srcPlaylist": name, "dstPlaylist": "", "name": name}, follow=False)
        at = "/syncs/" + re.search(r"/syncs/([\w-]+)", made[3]).group(1)
        fake("/pace?s=2"); w.ask("POST", at + "/run", {}, follow=False); time.sleep(5)
        tell(p, "look", "LOOK"); tell(p, "sleep", "SLEEP"); p.send_signal(signal.SIGSTOP); time.sleep(nap / 2); fake("/hang-up"); time.sleep(nap / 2); p.send_signal(signal.SIGCONT)
        time.sleep(1); tell(p, "goon", "GOON"); fake("/pace?s=0.1"); said = []; t = time.time()
        while time.time() - t < 90 and " ENDED " + name not in (said[-1] if said else ""): time.sleep(1); said.append(tell(p, "look", "LOOK"))
        print("asleep %d s with a question open: %s" % (nap, said[-1]))
        if not said[-1].endswith(name + ": songs added: 30"): wrong.append("the nap broke the sync for good: %s" % said[-1])
    fake("/pace?s=0.4")


def secrets_apart():
    """The sign-ins are not in the app's folder; those of a build before are moved; what the Keychain has of a deleted app is not used."""
    folder = tempfile.mkdtemp(); chain = folder + ".keychain"
    def name(w): return b"tester" in w.ask("GET", "/connectors/tidal")[2]
    p, w = start("whole", "en", 8647, folder); sign_in(w); p.terminate(); p.wait()
    held = [os.path.join(d, f) for d, _, fs in os.walk(folder) for f in fs if re.search(rb"token-\d", open(os.path.join(d, f), "rb").read())]
    if held or not os.path.exists(chain): wrong.append("a sign-in in the app's folder: %s" % held)
    # A notification channel's secret: with the sign-ins, and moved there from a build that left it with the channel.
    def lying(): return [f for d, _, fs in os.walk(folder) for f in fs if b"made-up-topic" in open(os.path.join(d, f), "rb").read()]
    p, w = start("whole", "en", 8647, folder); w.ask("POST", "/settings/notifications", {"action": "save", "kind": "ntfy", "name": "My channel", "enabled": "on", "f_server": "https://ntfy.example", "f_topic": "made-up-topic"}); p.terminate(); p.wait()
    kv = folder + "/kv/notify.json"; apart = not lying() and "made-up-topic" in open(chain).read(); had = json.load(open(kv)); chans = json.loads(had["channels"])
    chans[0]["settings"]["topic"] = "made-up-topic"; had["channels"] = json.dumps(chans); json.dump(had, open(kv, "w"))
    kept = {k: v for k, v in json.load(open(chain)).items() if "notify" not in k}; json.dump(kept, open(chain, "w"))
    p, w = start("whole", "en", 8647, folder); there = b"My channel" in w.ask("GET", "/settings/notifications")[2]; p.terminate(); p.wait()
    if not apart or not there or lying() or "made-up-topic" not in open(chain).read(): wrong.append("a channel's secret: apart %s, there %s, still in %s" % (apart, there, lying()))
    else: print("a notification channel's secret: in the Keychain's place, moved there from an older build")
    # As a build before this one left them.
    old = {k: json.loads(v) for k, v in json.load(open(chain)).items()}; os.remove(chain); json.dump(old, open(folder + "/tokens.json", "w"))
    p, w = start("whole", "en", 8647, folder); moved = name(w) and not os.path.exists(folder + "/tokens.json") and json.load(open(chain)); p.terminate(); p.wait()
    if not moved: wrong.append("the sign-ins of a build before were not moved: %s %s %s" % (name(start("whole", "en", 8648, folder)[1]), os.listdir(folder), [l for l in open(OUT + "/whole-en.log") if "Keychain" in l or "tokens" in l][:4]))
    # Deleted and installed again: an empty folder, and the Keychain as it was.
    fresh = tempfile.mkdtemp(); os.rename(chain, fresh + ".keychain")
    p, w = start("whole", "en", 8647, fresh); w.ask("POST", "/connectors/add", {"service": "tidal"})
    if name(w) or json.load(open(fresh + ".keychain")): wrong.append("installed again, and signed in with what the app deleted before had left")
    print("sign-ins: %d in the Keychain's place, none in the app's folder; moved from tokens.json: %s; gone for an app installed anew" % (len(old), bool(moved)))
    p.terminate()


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
        # The name of a text in place of the text: its file is not packed with the app.
        bare = set(re.findall(r"\b[a-z]+(?:_[a-z0-9]+)+\b", plain(texts[path]))) & NAMES
        if bare: wrong.append("%s: %s shows the name of a text: %s" % (name, path, ", ".join(sorted(bare))))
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
    sign_in(w)
    texts = every_page(w, "whole-en")
    said = plain(" ".join(texts.values()))
    for asked in ("Road trip", "Karma Police"):
        if asked not in said: wrong.append("not on any page: " + asked)
    p.terminate()
    p, w = start("whole", "it", 8643); hello = plain(w.ask("GET", "/")[2].decode())
    if "Benvenuto" not in hello: wrong.append("the first start does not say welcome in Italian: " + hello[:200])
    w.ask("POST", "/welcome", {"action": "done"}); w.ask("POST", "/connectors/add", {"service": "tidal"}); t = every_page(w, "whole-it")
    for path, words in (("/", "Opzioni"), ("/settings", "Questo iPhone")):
        if words not in plain(t.get(path, "")): wrong.append("the phone is Italian and %s has no %r" % (path, words))
    open(OUT + "/home-it.txt", "w").write(plain(t.get("/", ""))); p.terminate()
    p, w = start("store", "en", 8644); t = every_page(w, "store-en"); p.terminate()
    for name in NOT_IN_STORE:
        where = [k for k, v in t.items() if name.lower() in plain(v).lower()]
        if where: print("STORE still says %r on %d pages: %s" % (name, len(where), " ".join(where[:4])))
    port_taken()
    secrets_apart()
    ended_by_the_phone()
finally:
    fake.terminate()
    try: p.terminate()
    except NameError: pass
for x in wrong: print("WRONG", x[:600])
sys.exit(1 if wrong else 0)
