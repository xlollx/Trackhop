"""A made-up music server (Subsonic API, JSON) for the night test: a library, playlists in memory, no real music.
usage: fake_music.py <letter> <port>    songs are <letter>-0 ... <letter>-439, the same songs on every letter"""
import json, sys, threading, time, urllib.parse as U
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

L, PORT = sys.argv[1], int(sys.argv[2])
ADJ = "Amber Broken Crimson Distant Electric Frozen Golden Hollow Ivory Jagged Kindred Lonely Marble Northern Olive Paper Quiet Rusty Silver Velvet".split()
NOUN = "Anchor Bridge Candle Desert Engine Falcon Garden Harbor Island Jungle Kettle Lantern Mirror Needle Orchard Pillow Quarry River Shadow Thunder Valley Window".split()
ART = "Mara Lind,Otis Vane,Tessa Crow,Juno Hale,Piet Marsh,Ada Quill,Rufus Bay,Lena Storck,Ivo Tarn,Nia Frost".split(",")
SONGS = [{"id": f"{L}-{i}", "title": f"{ADJ[i % 20]} {NOUN[i // 20]}", "artist": ART[i * 7 % 10], "album": f"{NOUN[i // 20]} Sessions",
          "duration": 150 + i * 13 % 170, "isrc": [f"QZNIT26{i:05d}"], "isDir": False} for i in range(440)]
BY = {s["id"]: s for s in SONGS}
PL, LOCK, STATS = {}, threading.RLock(), {"calls": 0, "writes": 0, "refused": 0}
CUT = [0]    # 1: every connection just ends; 2: taken and never answered, as on a network gone silent
SLOW = [0.0]    # seconds each answer takes: a sync long enough to be caught half way

def playlist(pid, full=False):
    p = PL[pid]
    d = {"id": pid, "name": p["name"], "songCount": len(p["ids"]), "owner": "night", "public": False, "changed": p["changed"], "created": p["changed"]}
    return d | ({"entry": [BY[i] for i in p["ids"]]} if full else {})

def touch(pid): PL[pid]["changed"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
def new(pid, name, ids=()): PL[pid] = {"name": name, "ids": list(ids), "changed": ""}; touch(pid)

def answer(m, q):
    one = lambda k, d=None: q.get(k, [d])[0]
    if one("u") != "night": return None, (40, "Wrong username or password")
    if m == "getPlaylists": return {"playlists": {"playlist": [playlist(i) for i in PL]}}, None
    if m in ("getPlaylist", "updatePlaylist", "deletePlaylist") or (m == "createPlaylist" and one("playlistId")):
        pid = one("id") or one("playlistId")
        if pid not in PL: return None, (70, "Playlist not found")
        if m == "getPlaylist": return {"playlist": playlist(pid, True)}, None
        STATS["writes"] += 1
        if m == "deletePlaylist": del PL[pid]; return {}, None
        if m == "createPlaylist": PL[pid]["ids"] = [i for i in q.get("songId", []) if i in BY]
        else:
            drop = {int(i) for i in q.get("songIndexToRemove", [])}
            PL[pid]["ids"] = [s for n, s in enumerate(PL[pid]["ids"]) if n not in drop] + [i for i in q.get("songIdToAdd", []) if i in BY]
            if one("name"): PL[pid]["name"] = one("name")
        touch(pid)
        return ({"playlist": playlist(pid, True)} if m == "createPlaylist" else {}), None
    if m == "createPlaylist":
        STATS["writes"] += 1; pid = f"{L}-new-{len(PL)}"; new(pid, one("name", "?"), [i for i in q.get("songId", []) if i in BY])
        return {"playlist": playlist(pid, True)}, None
    if m == "getSong": return ({"song": BY[one("id")]}, None) if one("id") in BY else (None, (70, "Song not found"))
    if m == "search3":
        words = one("query", "").strip('"').lower().split(); at, n = int(one("songOffset", "0")), int(one("songCount", "20"))
        hit = [s for s in SONGS if all(w in f'{s["title"]} {s["artist"]} {s["album"]}'.lower() for w in words)]
        return {"searchResult3": {"song": hit[at:at + n]}}, None
    if m == "getStarred2": return {"starred2": {}}, None
    if m == "getCoverArt": return None, (70, "No picture")
    return {}, None    # ping, getScanStatus, getOpenSubsonicExtensions, star, scrobble...

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def out(self, body):
        b = json.dumps(body).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def go(self):
        u = U.urlsplit(self.path); q = U.parse_qs(u.query, keep_blank_values=True)
        n = int(self.headers.get("Content-Length") or 0)
        if n: q |= U.parse_qs(self.rfile.read(n).decode(), keep_blank_values=True)
        with LOCK:
            if u.path.startswith("/_ctl/"):    # the driver's own door: never cut
                what, pid = u.path[6:], q.get("pl", [""])[0]
                if what == "new": new(pid, pid, [f"{L}-{i}" for i in q.get("n", []) if i])
                elif what == "add": PL[pid]["ids"].append(f'{L}-{q["n"][0]}'); touch(pid)
                elif what == "drop": PL[pid]["ids"].remove(f'{L}-{q["n"][0]}') if "n" in q else PL[pid]["ids"].pop(0); touch(pid)
                elif what == "cut": CUT[0] = int(q["on"][0])
                elif what == "slow": SLOW[0] = float(q["by"][0])
                return self.out({"playlists": {k: [int(i.split("-")[1]) for i in v["ids"]] for k, v in PL.items()}, "stats": STATS, "now": time.time()})
            STATS["calls"] += 1; cut = CUT[0]
            if cut: STATS["refused"] += 1
            else: r, e = answer(u.path.rsplit("/", 1)[-1].removesuffix(".view"), q)
        if not cut and SLOW[0]: time.sleep(SLOW[0])
        if cut:
            if cut == 2: time.sleep(90)
            self.close_connection = True; self.connection.close(); return
        base = {"version": "1.16.1", "type": "nightfake", "openSubsonic": True}
        self.out({"subsonic-response": base | ({"status": "ok"} | r if e is None else {"status": "failed", "error": {"code": e[0], "message": e[1]}})})
    do_GET = do_POST = go

class Server(ThreadingHTTPServer):
    daemon_threads = True
    def handle_error(self, request, address):    # the server under test was killed: its connections end, nothing to say
        if not isinstance(sys.exc_info()[1], OSError): super().handle_error(request, address)
Server(("0.0.0.0", PORT), H).serve_forever()
