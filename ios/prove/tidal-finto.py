#!/usr/bin/env python3
"""A made-up TIDAL for the tests of the iPhone app: the sign-in page, the tokens, two playlists, the catalogue, all in memory; and
enough of the other services' sites (siti.py) for their sign-ins.
tidal-finto.py <port> [log]. The app is told to use it in place of every service (PhoneServer.pretend): the real host's name comes in
X-Host. Nobody's account, and no music."""
import base64, hashlib, json, sys, urllib.parse as u
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from threading import RLock
import siti, viste

SONGS = [("Karma Police", "Radiohead", 261), ("No Surprises", "Radiohead", 229), ("Jóga", "Björk", 305), ("One More Time", "Daft Punk", 320),
         ("Digital Love", "Daft Punk", 301), ("Zitti e buoni", "Måneskin", 194), ("Sinnerman", "Nina Simone", 622), ("Computerliebe", "Kraftwerk", 435),
         ("Here Comes the Sun", "The Beatles", 185), ("Bachelorette", "Björk", 312)]
ARTISTS = {str(900 + i): n for i, n in enumerate(dict.fromkeys(a for _, a, _ in SONGS))}
BY_NAME = {n: i for i, n in ARTISTS.items()}
TRACKS = {str(100 + i): s for i, s in enumerate(SONGS)}
# A long list, and a catalogue that takes its time to answer about it: what a sync of thousands of songs is like, in small.
SLOW = float(__import__("os").environ.get("SLOW", "0.4")); PACE = [SLOW]; HUNG = [0]; BUSY = [0.0]; ARTISTS["990"] = "Slow band"; BY_NAME["Slow band"] = "990"
TRACKS.update((str(1000 + i), ("Slow song %d" % i, "Slow band", 200)) for i in range(1, 1001))
LOCK = RLock(); CODES = {}; TOKENS = set(); LOG = open(sys.argv[2], "a") if len(sys.argv) > 2 else sys.stderr
made = [0]


def item(t): made[0] += 1; return (t, "item-%d" % made[0])


# "Road trip" has one song twice, and two that are in "Quiet evening" too.
LISTS = {"pl-1": {"name": "Road trip", "items": [item(t) for t in ("100", "103", "104", "102", "103", "105")]},
         "pl-2": {"name": "Quiet evening", "items": [item(t) for t in ("106", "101", "102", "104")]},
         "pl-3": {"name": "Slow evening", "items": []}}


def track(i):
    title, artist, seconds = TRACKS[i]
    return {"id": i, "type": "tracks", "attributes": {"title": title, "duration": "PT%dM%dS" % divmod(seconds, 60), "isrc": "XXTST26%05d" % int(i), "explicit": False, "availability": ["STREAM"]},
            "relationships": {"artists": {"data": [{"id": BY_NAME[artist], "type": "artists"}]}}}


def plist(i):
    p = LISTS[i]
    return {"id": i, "type": "playlists", "attributes": {"name": p["name"], "description": "", "numberOfItems": len(p["items"]), "accessType": "UNLISTED", "lastModifiedAt": "2026-12-01T10:00:%02dZ" % (len(p["items"]) % 60)}, "relationships": {}}


PAGE = """<!doctype html><meta name="viewport" content="width=device-width"><title>Made up</title><style>body{font:17px -apple-system,sans-serif;background:#111;color:#fff;
text-align:center;padding:15vh 24px}a{display:block;background:#fff;color:#111;border-radius:24px;padding:14px;margin-top:32px;text-decoration:none;font-weight:600}</style>
<h1>A made-up service</h1><p>For Trackhop's tests: nobody's account.</p><p>%s</p><a id="allow" href="%s">Allow</a>"""


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    cookies = []

    def log_message(self, *a): pass

    def send(self, code, body=None, kind="application/vnd.api+json", **heads):
        out = b"" if body is None else body.encode() if isinstance(body, str) else json.dumps(body).encode()
        self.send_response(code)
        for k, v in heads.items(): self.send_header(k.replace("_", "-"), v)
        for c in self.cookies: self.send_header("Set-Cookie", c)
        self.cookies = []
        self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(out))); self.end_headers(); self.wfile.write(out)
        print(self.command, self.headers.get("X-Host", "-"), self.path[:300], "->", code, file=LOG, flush=True)

    def serve(self):
        at = u.urlsplit(self.path); q = dict(u.parse_qsl(at.query)); host = self.headers.get("X-Host", "")
        raw = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        if "searchResults" in at.path and "slow" in u.unquote(self.path).lower():
            mark = HUNG[0]
            for _ in range(int(PACE[0] * 20)):
                __import__("time").sleep(0.05)
                if HUNG[0] != mark: self.close_connection = True; return   # hung up with the question open
        if host == "views.test" or at.path.startswith("/views/"):  # Web views for the program on Linux, and the person's hand on them.
            got = viste.answer(at.path.replace("/views", "", 1), q, raw); return self.send(404 if got is None else 200, {} if got is None else got, "application/json")
        with LOCK: self.answer(at.path, q, raw, host)

    do_GET = do_POST = do_PATCH = do_DELETE = do_PUT = serve

    def answer(self, path, q, raw, host):
        if path == "/hang-up": HUNG[0] += 1; return self.send(200, {}, "application/json")
        # On a Mac: iOS stops an app that is off the screen between one instruction and the next, and a simulator does it to nobody.
        # So its program is stopped from here for as long, the service hangs up meanwhile, and then it goes on.
        if path == "/nap" and "NAPS" in __import__("os").environ:
            import os, signal, subprocess, time
            who = [int(p) for p in subprocess.run(["pgrep", "-f", "/Trackhop[.]app/Trackhop( |$)"], capture_output=True, text=True).stdout.split()]
            for p in who: os.kill(p, signal.SIGSTOP)
            time.sleep(float(q["s"]) / 2); HUNG[0] += 1; time.sleep(float(q["s"]) / 2)
            for p in who: os.kill(p, signal.SIGCONT)
            return self.send(200, {"stopped": len(who)}, "application/json")
        if path == "/busy": BUSY[0] = __import__("time").time() + float(q["s"]); return self.send(200, {}, "application/json")
        if "searchResults" in path and __import__("time").time() < BUSY[0]: return self.send(429, {"errors": [{"status": "429", "detail": "too many requests"}]}, Retry_After="5")
        if path == "/pace": PACE[0] = float(q["s"]); return self.send(200, {}, "application/json")
        if path.startswith("/made/"): return self.send(200, [t for t, _ in LISTS[path[6:]]["items"]], "application/json")
        if path == "/block": siti.blocked.append("127.0.0.1:%d" % self.server.server_port); return self.send(200, "true", "application/json")
        if path == "/stale": siti.stale.append(1); return self.send(200, "true", "application/json")
        if path == "/seen": return self.send(200, siti.seen, "application/json")
        if (path.startswith("/site/") or path.endswith("/musickit.js")) and siti.page(self, path, q): return
        if path.startswith("/as/"): _, _, host, path = path.split("/", 3); path = "/" + path  # A page's own call to its service.
        if host == "www.deezer.com" and path == "/ajax/gw-light.php":
            known = "arl=" + "a" * 64 in self.headers.get("Cookie", "")
            if q.get("method") == "deezer.getUserData": return self.send(200, {"error": [], "results": {"USER": {"USER_ID": 77 if known else 0, "BLOG_NAME": "web tester"}, "checkForm": "form"}}, "application/json")
            return self.send(200, {"error": [], "results": {"data": [], "count": 0, "total": 0}}, "application/json")
        if siti.api(self, host, path, q, raw): return
        no = lambda code, why: self.send(code, {"errors": [{"status": str(code), "detail": why}]})
        if path == "/authorize":
            if q.get("code_challenge_method") != "S256" or not q.get("state"): return self.send(400, "no PKCE", "text/plain")
            code = "code-%d" % len(CODES); CODES[code] = q
            back = q["redirect_uri"] + "?" + u.urlencode({"code": code, "state": q["state"]})
            return self.send(200, PAGE % (q["scope"], back.replace("&", "&amp;")), "text/html; charset=utf-8")
        if path == "/v1/oauth2/token":
            f = dict(u.parse_qsl(raw))
            if f.get("grant_type") == "authorization_code":
                asked = CODES.pop(f.get("code"), None)
                right = asked and f.get("redirect_uri") == asked["redirect_uri"] and f.get("client_id") == asked["client_id"] and \
                    base64.urlsafe_b64encode(hashlib.sha256(f.get("code_verifier", "").encode()).digest()).decode().rstrip("=") == asked["code_challenge"]
                if not right: return self.send(400, {"error": "invalid_grant", "error_description": "wrong code, verifier or address"}, "application/json")
            t = "token-%d" % len(TOKENS); TOKENS.add(t)
            return self.send(200, {"access_token": t, "refresh_token": "refresh", "expires_in": 86400, "token_type": "Bearer", "scope": "user.read"}, "application/json")
        if host != "openapi.tidal.com" and not (host == "" and path.startswith("/v2/")): return self.send(404, {"error": "not in the tests: " + host}, "application/json")
        if self.headers.get("Authorization", "").replace("Bearer ", "") not in TOKENS: return no(401, "no token")
        p = path.split("/")[2:]
        ids = lambda key: [i for i in q.get("filter[%s]" % key, "").split(",") if i]
        if p == ["users", "me"]: return self.send(200, {"data": {"id": "1", "type": "users", "attributes": {"username": "tester", "country": "IT"}}})
        if p == ["artists"]: return self.send(200, {"data": [{"id": i, "type": "artists", "attributes": {"name": ARTISTS[i]}} for i in ids("id") if i in ARTISTS]})
        if p == ["tracks"]:
            return self.send(200, {"data": [track(i) for i in TRACKS if i in ids("id") or track(i)["attributes"]["isrc"] in ids("isrc")]})
        if p[0] == "tracks" and p[1:2] and p[1] in TRACKS: return self.send(200, {"data": track(p[1])})
        if p[0] == "searchResults":
            words = u.unquote(q.get("filter[query]") or p[1]).lower().split()
            found = [track(i) for i, (t, a, _) in TRACKS.items() if all(w in (t + " " + a).lower() for w in words)]
            return self.send(200, {"data": [{"id": u.quote(" ".join(words)), "type": "searchResults", "relationships": {"tracks": {"data": [{"id": x["id"], "type": "tracks"} for x in found]}}}] if len(p) == 1 else
                                   [{"id": x["id"], "type": "tracks"} for x in found], "included": found})
        if p == ["playlists"] and self.command == "GET": return self.send(200, {"data": [plist(i) for i in LISTS], "included": [], "links": {}})
        if p == ["playlists"]:
            i = "pl-%d" % (len(LISTS) + 1); LISTS[i] = {"name": json.loads(raw)["data"]["attributes"]["name"], "items": []}
            return self.send(201, {"data": plist(i)})
        if p[0] == "playlists" and p[1] in LISTS:
            l = LISTS[p[1]]
            if len(p) == 2:
                if self.command == "DELETE": del LISTS[p[1]]; return self.send(204)
                if self.command == "PATCH": l["name"] = json.loads(raw)["data"]["attributes"].get("name", l["name"])
                return self.send(200, {"data": plist(p[1])})
            if p[2:] == ["relationships", "items"]:
                if self.command == "GET":
                    return self.send(200, {"data": [{"id": t, "type": "tracks", "meta": {"itemId": n}} for t, n in l["items"]], "included": [track(t) for t in dict.fromkeys(t for t, _ in l["items"])], "links": {}})
                asked = json.loads(raw)["data"]
                if self.command == "POST": l["items"] += [item(d["id"]) for d in asked]
                if self.command == "DELETE": gone = {d["meta"]["itemId"] for d in asked}; l["items"] = [x for x in l["items"] if x[1] not in gone]
                return self.send(200 if self.command != "DELETE" else 204, {"data": []} if self.command != "DELETE" else None)
        if p[0].startswith("userCollection"):
            if len(p) == 2: return self.send(200, {"data": {"id": "me", "type": p[0], "attributes": {"numberOfItems": 0}}})
            return self.send(200, {"data": [], "included": [], "links": {}})
        no(404, "not in the tests: " + path)


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
