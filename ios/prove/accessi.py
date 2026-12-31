#!/usr/bin/env python3
"""Every sign-in made on a service's own page, clicked through on Linux: the app's program, a Chrome in the place of its web views (viste.py),
made-up sites (siti.py). accessi.py <program> <packed files> <out> [service…]. Ends with 1 when something is wrong."""
import http.client, html, json, os, re, socket, subprocess, sys, tempfile, threading, time, urllib.parse as u

PROGRAM, FILES, OUT = sys.argv[1:4]; ONLY = sys.argv[4:]; HERE = os.path.dirname(os.path.abspath(__file__)); os.makedirs(OUT, exist_ok=True)
with socket.socket() as free: free.bind(("127.0.0.1", 0)); FAKE = free.getsockname()[1]
fake = subprocess.Popen([sys.executable, HERE + "/tidal-finto.py", str(FAKE), OUT + "/siti.log"])
wrong = []; jar = {}; NOTICE = []

# Service, its site's name, who its page is signed in as, how the window presents itself on the sign-in page and on the hidden page after it.
OWN, PHONE, DESKTOP = ("Mobile/15E148", "Version/"), ("Safari/604.1", None), ("Macintosh", None)
ALL = [("ytm", "YouTube Music", "yt tester", OWN, OWN), ("apple_bridge", "Apple Music", "Apple Music", OWN, OWN), ("apple", "Apple Music", "Apple Music", OWN, None), ("spotify_bridge", "Spotify", "sp tester", PHONE, DESKTOP),
       ("deezer_bridge", "Deezer", "web tester", DESKTOP, None), ("soundcloud", "SoundCloud", "sc tester", OWN, None), ("amazon", "Amazon Music", "az tester", DESKTOP, DESKTOP),
       ("audiomack_web", "Audiomack", "am tester", DESKTOP, None), ("tunefind_web", "Tunefind", "tf tester", DESKTOP, None), ("liveone_web", "LiveOne", "LiveOne 77", DESKTOP, None),
       ("gaana_web", "Gaana", "Gaana", DESKTOP, None), ("qobuz_web", "Qobuz", "qo tester", DESKTOP, DESKTOP), ("anghami_web", "Anghami", "Anghami", DESKTOP, DESKTOP)]


def ask(port, method, path, form=None, follow=True):
    for _ in range(8):
        c = http.client.HTTPConnection("127.0.0.1", port, timeout=90); heads = {"Cookie": "; ".join("%s=%s" % x for x in jar.items())} if jar and port != FAKE else {}; body = None
        if form is not None: body = form if isinstance(form, str) else u.urlencode(form); heads["Content-Type"] = "application/x-www-form-urlencoded"; heads["Origin"] = "http://127.0.0.1:%d" % port
        c.request(method, path, body, heads); r = c.getresponse(); text = r.read().decode("utf-8", "replace")
        if port != FAKE:
            for k, v in r.getheaders():
                if k.lower() == "set-cookie": n, _, x = v.split(";")[0].partition("="); jar[n] = x
        to = r.getheader("Location")
        if not (to and follow): return r.status, to or text
        method, path, form = "GET", to.replace("http://127.0.0.1:%d" % port, ""), None
    return 599, ""


def site(path): return json.loads(ask(FAKE, "POST", path, "")[1] or "null")
def plain(t): return html.unescape(re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", re.sub(r"(?s)<(script|style).*?</\1>", " ", t))))
def said(t): return plain(" ".join(re.findall(r'(?s)<div class="card(?: ok| err)?">.*?</div>', t)[:3]))
def until(what, seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        got = what()
        if got: return got
        time.sleep(0.3)


def check(right, what):
    if not right: wrong.append(what); print("   WRONG:", what)
    return right


def window():
    w = until(lambda: site("/views/windows"), 15)
    return w[-1] if w else None


def one(port, service, name, who, first, hidden):
    """The page's button, the window, "Sign in" on the site; the window closes by itself and the page says who it is."""
    at = "/connectors/" + service; print(service); mark = len(site("/seen"))
    ask(port, "POST", "/connectors/add", {"service": service}); code, text = ask(port, "GET", at)
    if "/notice-accept" in text:
        check("browser-signin" not in text and "liability" in text and not NOTICE, service + ": the notice comes first, and once"); NOTICE.append(service)
        text = ask(port, "POST", at + "/notice-accept", {})[1]
    if service == "amazon":
        check("browser-signin" not in text and "desktop website" in plain(text), "amazon: the notice comes before anything opens")
        text = ask(port, "POST", at + "/amazon-accept", {"understood": "on"})[1]
    if service == "apple":
        import siti
        check(re.search(r'href="https://developer\.apple\.com/', text) and "<textarea" in text and at + "/connect" not in text, "apple: the steps for the token, and no sign-in before it")
        text = ask(port, "POST", at + "/settings", {"clientId": siti.APPLE_DEV})[1]; form = "/connect"
    else: form = "/browser-signin"
    if not check(at + form in text, service + ": its page has no sign-in: " + plain(text)[-500:]): return
    # Cancel first: nothing is kept, and it is said.
    ask(port, "POST", at + form, {}); w = window()
    if not check(w, service + ": no window opened: " + plain(ask(port, "GET", at)[1])[-400:]): return
    check(w["title"] == name, "%s: the window is called %s" % (service, w["title"]))
    until(lambda: (window() or {}).get("at"), 15); site("/views/cancel?view=" + w["view"])
    until(lambda: ask(port, "GET", at + "/browser-state")[1] == "ended"); text = said(ask(port, "GET", at)[1])
    check("sign-in cancelled" in text, service + ": Cancel is not said: " + text)
    ask(port, "POST", at + form, {}); w = window()
    if not check(w, service + ": no second window"): return
    ok = until(lambda: site("/views/click?on=%23allow&view=" + w["view"])["clicked"], 20); check(ok, service + ": nothing to click in the window")
    gone = until(lambda: not site("/views/windows"), 12)
    if not gone and service in BY_HAND: site("/views/done?view=" + w["view"])
    check(bool(gone) != (service in BY_HAND), "%s: the window %s" % (service, "closed by itself" if gone else "stayed open"))
    check(until(lambda: ask(port, "GET", at + "/browser-state")[1] == "ended", 90), service + ": never ended")
    text = plain(ask(port, "GET", at)[1])
    check(who in text and at + "/disconnect" in ask(port, "GET", at)[1], service + ": not signed in: " + said(ask(port, "GET", at)[1])[:300])
    # How it presented itself.
    seen = site("/seen")[mark:]
    for what, page, face in (("sign-in", "/site/%s/login" % service, first), ("hidden page", "/site/%s/home" % service, hidden)):
        uas = {x["ua"] for x in seen if x["path"].startswith(page)} if service != "apple" else {x["ua"] for x in seen if x["path"].endswith("musickit.js")}
        if face is None: continue
        ua = [x["ua"] for x in seen if x["path"].startswith(page)][-1:] if what == "hidden page" else sorted(uas)
        check(ua and all(face[0] in x and not (face[1] and face[1] in x) for x in ua), "%s: the %s shows %s" % (service, what, ua))


def youtube(port):
    """YouTube Music after the sign-in: a session gone stale is renewed by the site's own page, unseen; a second account has its own cookies."""
    print("ytm: renewal, second account")
    calls = lambda: [l for l in open(OUT + "/siti.log") if " /youtubei/" in l]
    check(any(l.split()[1] == "-" for l in calls()), "ytm: its calls did not go out from a page of the site: %s" % calls()[-3:])
    site("/stale"); mark = len(site("/seen"))
    to = ask(port, "POST", "/connectors/ytm/reconnect", {}, follow=False)[1]
    check("ok=" in to, "ytm: a session gone stale is not renewed: " + u.unquote_plus(to))
    check(any(x["path"] == "/site/ytm/home" for x in site("/seen")[mark:]), "ytm: the site's page was not opened to renew the session")
    check("yt tester" in plain(ask(port, "GET", "/connectors/ytm")[1]), "ytm: signed out by the renewal")
    # A brand account's profile, chosen on the page: from then on the calls are made as it.
    shown = ask(port, "GET", "/connectors/ytm")[1]; check('value="112233"' in shown and "yt band" in shown, "ytm: its profiles are not listed: " + plain(shown)[:600])
    ask(port, "POST", "/connectors/ytm/channel", {"channel": "112233"}); ask(port, "POST", "/connectors/ytm/reconnect", {}, follow=False)
    check("yt band" in plain(ask(port, "GET", "/connectors/ytm")[1]) and re.search(r'value="112233" checked', ask(port, "GET", "/connectors/ytm")[1]), "ytm: the chosen profile is not kept")
    ask(port, "POST", "/connectors/ytm/channel", {"channel": ""})
    # Google's block: its own page, shown to the person, who goes on from it.
    site("/block"); check("google-check" not in ask(port, "GET", "/connectors/ytm")[1], "ytm: Google's page offered with no block")
    ask(port, "POST", "/connectors/ytm/reconnect", {}, follow=False); check("google-check" in ask(port, "GET", "/connectors/ytm")[1], "ytm: Google's block, and its page is not offered")
    ask(port, "POST", "/connectors/ytm/google-check", {}); w = window()
    if check(w, "ytm: Google's page did not open"):
        check(until(lambda: site("/views/click?on=%23allow&view=" + w["view"])["clicked"], 20), "ytm: Google's page is not what it sent")
        check(until(lambda: not site("/views/windows"), 20), "ytm: Google's page stays open after it")
        check(until(lambda: "google-check" not in ask(port, "GET", "/connectors/ytm")[1], 10), "ytm: the block is not over")
        to = ask(port, "POST", "/connectors/ytm/reconnect", {}, follow=False)[1]; check("ok=" in to, "ytm: no calls after the block: " + u.unquote_plus(to))
    to = ask(port, "POST", "/connectors/add", {"service": "ytm", "another": "on"}, follow=False)[1]; at = to.split("?")[0]
    if not check(at.startswith("/connectors/ytm") and at != "/connectors/ytm", "ytm: no second account: " + to): return
    mark = len(site("/seen")); ask(port, "POST", at + "/browser-signin", {}); w = window()
    if not check(w, "ytm: no window for the second account"): return
    check(until(lambda: site("/views/click?on=%23allow&view=" + w["view"])["clicked"], 20), "ytm: nothing to click for the second account")
    first = [x["cookie"] for x in site("/seen")[mark:] if x["path"] == "/site/ytm/login"]
    check(first and "SAPISID" not in first[0], "ytm: the second account's window knows the first's session")
    check(until(lambda: ask(port, "GET", at + "/browser-state")[1] == "ended", 60) and at + "/disconnect" in ask(port, "GET", at)[1], "ytm: the second account is not signed in")
    ask(port, "POST", at + "/disconnect", {}); to = ask(port, "POST", "/connectors/ytm/reconnect", {}, follow=False)[1]
    check("ok=" in to, "ytm: signing the second account out touched the first: " + u.unquote_plus(to))


def concerts(port):
    """Tools › Concerts in Italy: TicketOne's page read out of sight, its cookie banner answered with "only necessary", a check page left alone."""
    print("ticketone"); mark = len(site("/seen"))
    text = ask(port, "POST", "/tools/concerts", {"service": "csv", "playlist": "Concerts", "country": "IT"}, follow=False)[1]
    task = re.search(r"/tools/task/[\w-]+", text)
    if not check(task, "ticketone: no search began: " + plain(text)[-300:]): return
    text = until(lambda: (lambda t: t if "The Made Ups" in t and "Tickets on TicketOne" in t or "No date" in t else None)(ask(port, "GET", task.group())[1]), 60) or ask(port, "GET", task.group())[1]
    check("%d-06-04" % (time.gmtime().tm_year + 1) in text and "Made-up Arena" in text and "Tickets on TicketOne (unofficial)" in text, "ticketone: no date: " + plain(text)[-700:])
    check("opened out of sight on this phone" in text, "ticketone: how it is read is not said")
    seen = [x for x in site("/seen")[mark:] if "ticketone" in x["path"]]
    check([x["path"] for x in seen][:2] == ["ticketone /search/", "/site/ticketone/necessary"] and OWN[0] in seen[0]["ua"], "ticketone: asked %s" % seen)


def setlists(port):
    """Tools › Setlists without a key: the site in the app's window, a concert opened there, "Done", and its songs as a playlist."""
    print("setlist.fm")
    page = ask(port, "GET", "/tools/setlists")[1]; check("Browse setlist.fm" in page and "then press Done" in page, "setlist.fm: not offered")
    def browse(end):
        task = ask(port, "POST", "/tools/setlists", {"action": "browse", "artist": "The Made Ups"}, follow=False)[1]; w = window()
        if not check(w and "/tools/task/" in task, "setlist.fm: no window opened"): return ""
        if end == "done": check(until(lambda: site("/views/click?on=%23allow&view=" + w["view"])["clicked"], 20), "setlist.fm: no concert to open"); until(lambda: "/setlist/" in ((window() or {}).get("at") or ""), 15); time.sleep(0.5)
        else: until(lambda: (window() or {}).get("at"), 15)
        site("/views/%s?view=%s" % (end, w["view"]))
        return until(lambda: (lambda t: t if "Browse setlist.fm" in t or "action=\"file\"" in t or "made-up song" in t else None)(ask(port, "GET", task)[1]), 30) or ask(port, "GET", task)[1]
    check("Browse setlist.fm" in browse("cancel"), "setlist.fm: closed without a choice, and the page is lost")
    text = browse("done"); check("Second made-up song" in text and "Made-up Arena" in text, "setlist.fm: not read: " + plain(text)[-500:])
    id = re.search(r'name="setlist" value="([^"]+)"', text)
    if not check(id, "setlist.fm: no way to keep it"): return
    task = ask(port, "POST", "/tools/setlists", {"action": "file", "setlist": html.unescape(id.group(1))}, follow=False)[1]
    text = until(lambda: (lambda t: t if "saved as" in t.lower() else None)(ask(port, "GET", task)[1]), 20); check(text, "setlist.fm: not kept as a playlist: " + plain(ask(port, "GET", task)[1])[-400:])


# Nothing that can be read without touching the page says somebody is signed in: "Done" does, as Android's button.
BY_HAND = {"tunefind_web", "qobuz_web"}


def main():
    folder = tempfile.mkdtemp(); port = 0
    os.mkdir(folder + "/csv"); open(folder + "/csv/Concerts.csv", "w").write("Title,Artist\nA made-up song,The Made Ups\n")
    p = subprocess.Popen([PROGRAM, folder, "en-US", "0", "http://127.0.0.1:%d" % FAKE, "full"], env=dict(os.environ, TRACKHOP_FILES=FILES, TRACKHOP_VIEWS="1"), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1)
    log = open(OUT + "/accessi.log", "w")
    for line in p.stdout:
        log.write(line)
        if line.startswith("ENTRANCE "): break
    else: sys.exit("the pages did not start:\n" + open(log.name).read()[-3000:])
    threading.Thread(target=lambda: [(log.write(l), log.flush()) for l in p.stdout], daemon=True).start()
    at = u.urlsplit(line.split()[1]); port = at.port; ask(port, "GET", at.path + "?" + at.query)
    for one_of in ALL:
        if not ONLY or one_of[0] in ONLY:
            try: one(port, *one_of)
            except Exception as e: check(False, "%s: %s: %s" % (one_of[0], type(e).__name__, e))
            for left in site("/views/windows"): site("/views/cancel?view=" + left["view"])
    if not ONLY or "ticketone" in ONLY: concerts(port)
    if not ONLY or "setlist" in ONLY: setlists(port)
    if not ONLY or "ytm" in ONLY: youtube(port)
    check(NOTICE or ONLY, "the notice about the web players never came")
    p.stdin.close(); p.terminate(); p.wait(); fake.terminate(); fake.wait()
    print("sign-ins: " + ("WRONG:\n  " + "\n  ".join(wrong) if wrong else "all as they should be")); sys.exit(1 if wrong else 0)


main()
