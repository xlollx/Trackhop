"""Web views for the Linux build of the app, made of a real Chrome (PhoneViews in ios/server; the iPhone's own are WebViews.kt). The program asks
for them at the host "views.test", which tidal-finto.py hands here. What a page's scripts do is therefore really done; what only WebKit does is
not shown by this. The test plays the person: click, done, cancel."""
import base64, itertools, json, os, queue, shutil, subprocess, tempfile, threading, urllib.parse as u

SAFARI = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) "
FACES = {"OWN": SAFARI + "Mobile/15E148", "PHONE": SAFARI + "Version/18.5 Mobile/15E148 Safari/604.1",
         "DESKTOP": "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Safari/605.1.15"}


class Chrome:
    def __init__(self):
        self.home = tempfile.mkdtemp(prefix="viste-")
        exe = os.environ.get("CHROME") or next(filter(None, map(shutil.which, ("google-chrome", "chromium", "chromium-browser"))))
        self.p = subprocess.Popen(["/bin/sh", "-c", 'exec "$0" "$@" 3<&0 4>&1 </dev/null >/dev/null 2>/dev/null', exe, "--headless=new", "--no-sandbox", "--remote-debugging-pipe", "--no-first-run", "--disable-popup-blocking",
                                   "--no-proxy-server", "--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1", "--user-data-dir=" + self.home, "about:blank"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        self.ids = itertools.count(1); self.waiting = {}; self.lock = threading.Lock(); self.views = {}; self.contexts = {}
        threading.Thread(target=self.read, daemon=True).start()

    def call(self, method, session=None, **p):
        i = next(self.ids); q = self.waiting[i] = queue.Queue()
        m = {"id": i, "method": method, "params": p}
        if session: m["sessionId"] = session
        with self.lock: self.p.stdin.write(json.dumps(m).encode() + b"\0"); self.p.stdin.flush()
        r = q.get(timeout=30)
        if "error" in r: raise RuntimeError(method + ": " + r["error"]["message"])
        return r["result"]

    def read(self):
        rest = b""
        while True:
            b = self.p.stdout.read1(1 << 16)
            if not b: return
            *whole, rest = (rest + b).split(b"\0")
            for m in map(json.loads, whole):
                if "id" in m: self.waiting.pop(m["id"]).put(m)
                else:
                    v = next((v for v in list(self.views.values()) if v.session == m.get("sessionId")), None)
                    if v: v.event(m["method"], m["params"])

    def context(self, profile):
        with self.lock: c = self.contexts.get(profile)
        if not c: c = self.contexts[profile] = self.call("Target.createBrowserContext")["browserContextId"]
        return c


class View:
    def __init__(self, c, profile, title, face, wide):
        self.c = c; self.title = title; self.face = face; self.wide = wide; self.said = queue.Queue(); self.at = None; self.open = True; self.gone = False; self.shown = "PCFkb2N0eXBlIGh0bWw+"; self.empty = None
        self.target = c.call("Target.createTarget", url="about:blank", browserContextId=c.context(profile))["targetId"]
        self.session = c.call("Target.attachToTarget", targetId=self.target, flatten=True)["sessionId"]
        self.do("Page.enable"); self.do("Runtime.enable"); self.do("Emulation.setUserAgentOverride", userAgent=FACES[face])
        self.do("Emulation.setDeviceMetricsOverride", width=1280 if wide else 390, height=844, deviceScaleFactor=1, mobile=False)

    def do(self, method, **p): return self.c.call(method, self.session, **p)

    def event(self, method, p):
        if method == "Page.frameNavigated" and "parentId" not in p["frame"] and p["frame"]["url"] != "about:blank": self.at = p["frame"]["url"]; self.said.put(["arrived", self.at])
        elif method == "Page.navigatedWithinDocument": self.at = p["url"]
        elif method == "Page.loadEventFired" and self.at: self.said.put(["loaded"])
        elif method == "Runtime.bindingCalled" and p["name"] == "__views": self.said.put(["said", p["payload"]])
        elif method == "Fetch.requestPaused":
            threading.Thread(target=lambda: self.do("Fetch.fulfillRequest", requestId=p["requestId"], responseCode=200, responseHeaders=[{"name": "Content-Type", "value": "text/html"}], body=self.shown), daemon=True).start()

    def front(self):
        """Where the hand is: the last window the page opened, or the page."""
        popups = [t["targetId"] for t in self.c.call("Target.getTargets")["targetInfos"] if t.get("openerId") == self.target]
        return self.c.call("Target.attachToTarget", targetId=popups[-1], flatten=True)["sessionId"] if popups else self.session

    def load(self, url):
        def go():
            try: r = self.do("Page.navigate", url=url)
            except Exception as e: r = {"errorText": str(e)}
            if r.get("errorText") and r["errorText"] != "net::ERR_ABORTED": self.said.put(["failed", r["errorText"]])
        threading.Thread(target=go, daemon=True).start()

    def close(self, done=None):
        self.open = False
        if done is not None: return self.said.put(["closed", done])  # Off the screen, and still there until the program lets it go.
        if self.gone: return
        self.gone = True
        self.said.put(["over"])
        try: self.c.call("Target.closeTarget", targetId=self.target)
        except Exception: pass


chrome = None; start = threading.Lock(); names = itertools.count(1)


def answer(path, q, raw):
    """One request of the program, or of the test; None when there is no such thing."""
    global chrome
    with start: chrome = chrome or Chrome()
    c = chrome; op = path.strip("/"); v = c.views.get(q.get("view"))
    if op == "cookies":
        return [dict({k: x[k] for k in ("name", "value", "domain", "path", "secure", "httpOnly")}, **({"session": True} if x["session"] else {"expires": x["expires"]})) for x in c.call("Storage.getCookies", browserContextId=c.context(q["profile"]))["cookies"]]
    if op == "put":
        keep = ("name", "value", "domain", "url", "path", "secure", "httpOnly", "expires", "sameSite")
        c.call("Storage.setCookies", browserContextId=c.context(q["profile"]), cookies=[{k: x[k] for k in keep if k in x} for x in json.loads(raw)]); return {}
    if op == "forget":
        old = c.contexts.pop(q["profile"], None)
        if old: c.call("Target.disposeBrowserContext", browserContextId=old)
        return {}
    if op == "open":
        i = str(next(names)); c.views[i] = View(c, q["profile"], q.get("title"), q["face"], q["wide"] == "true"); return {"view": i}
    if op == "windows": return [{"view": i, "title": x.title, "at": x.at, "face": x.face, "wide": x.wide} for i, x in c.views.items() if x.open and x.title is not None]
    if v is None: return None
    if op == "events":
        out = []
        try:
            out.append(v.said.get(timeout=15))
            while True: out.append(v.said.get_nowait())
        except queue.Empty: return out
    if op == "at": return {"at": v.at}
    if op == "load": v.load(raw); return {}
    if op == "blank":
        v.do("Fetch.enable", patterns=[{"urlPattern": "*"}]); v.load(raw + "/"); return {}
    if op == "show":
        at, _, text = raw.partition("\n"); v.shown = base64.b64encode(text.encode()).decode(); v.do("Fetch.enable", patterns=[{"urlPattern": at}]); v.load(at); return {}
    if op == "script": v.do("Page.addScriptToEvaluateOnNewDocument", source=raw); return {}
    if op == "listen":
        v.do("Runtime.addBinding", name="__views")
        v.do("Page.addScriptToEvaluateOnNewDocument", source="(function(){var s=window.__views;window.webkit={messageHandlers:{trackhop:{postMessage:function(t){s(t)}}}}})()"); return {}
    if op == "ask":
        r = v.do("Runtime.evaluate", expression=raw, returnByValue=True); return {"error": True} if "exceptionDetails" in r else {"value": r["result"].get("value")}
    if op == "close": v.close(); return {}
    if op in ("done", "cancel"): v.close(op == "done"); return {}
    if op == "click":
        r = c.call("Runtime.evaluate", v.front(), expression="(function(){var e=document.querySelector(%s);if(!e)return false;e.click();return true})()" % json.dumps(q["on"]), returnByValue=True); return {"clicked": r["result"].get("value")}
    if op == "picture": return v.do("Page.captureScreenshot", format="png")
    return None


import atexit
@atexit.register
def leave():
    if chrome: chrome.p.terminate(); chrome.p.wait(); shutil.rmtree(chrome.home, ignore_errors=True)
