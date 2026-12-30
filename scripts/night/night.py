"""The night test's driver: sets Trackhop up between two made-up servers, disturbs it, and says at the end what did not hold."""
import base64, http.cookiejar, json, os, random, re, statistics as st, subprocess, sys, threading, time, urllib.error, urllib.parse as U, urllib.request as R
from datetime import datetime, timedelta, timezone
from multi import Multis

E = os.environ
T = float(E.get("MINUTES", "120")) * 60
BASE, PW, DATA = E["BASE"], E.get("PASSWORD", ""), E.get("DATA", "")
SEEN = {x: E["SEEN_" + x.upper()] for x in "abc"}; CTL = {x: E["CTL_" + x.upper()] for x in "abc"}
N = int(E.get("SYNCS", "10")); LONG = T >= 115 * 60
bad, notes, samples, runs, beats, quiet = [], [], [], {}, [], []
T0 = time.time()
# The set-up and the troubles keep the times they have in two hours; a longer night is a longer first life, with nothing disturbed.
SPAN = min(T, 7200)
at = lambda f: T0 + (f * SPAN if f < 0.5 else T - (1 - f) * SPAN)
SEED = int(E.get("SEED") or random.randrange(10 ** 6)); RND = random.Random(SEED)
def say(x): print(f"[{(time.time() - T0) / 60:6.1f} min] {x}", flush=True)
def fail(x): bad.append(x); say("FAIL " + x)
def sh(name, check=True):
    try: r = subprocess.run(E[name], shell=True, capture_output=True, text=True, timeout=180)
    except subprocess.TimeoutExpired: fail(f"{name}: no answer after 180 s"); return ""
    if check and r.returncode: fail(f"{name}: exit {r.returncode} {r.stderr.strip()[:200]}")
    return r.stdout.strip()

class Stay(R.HTTPRedirectHandler):
    def redirect_request(self, *a): return None
OP = R.build_opener(Stay, R.HTTPCookieProcessor(http.cookiejar.CookieJar()))
def http(method, path, body=None, form=None, auth=None, timeout=30):
    h = {"Accept": "*/*"}
    if auth: h["Authorization"] = auth
    elif PW: h["Authorization"] = "Basic " + base64.b64encode(f"night:{PW}".encode()).decode()
    data = None
    if form is not None: data = U.urlencode(form).encode(); h["Content-Type"] = "application/x-www-form-urlencoded"
    elif body is not None: data = json.dumps(body).encode(); h["Content-Type"] = "application/json"
    try:
        with OP.open(R.Request(BASE + path, data=data, headers=h, method=method), timeout=timeout) as r: return r.status, r.read().decode(), r.headers
    except urllib.error.HTTPError as e: return e.code, e.read().decode(), e.headers

TOKEN = None
def token():
    """Docker: a token made on the page. Desktop: the key each start leaves for the command line (cli.json)."""
    global TOKEN
    if PW:
        if TOKEN: return
        TOKEN = re.search(r"th_[\w-]+", http("POST", "/tools/api", form={"action": "token"})[1]).group()
    else: TOKEN = json.load(open(os.path.join(DATA, "cli.json")))["key"]
def api(method, path, body=None):
    c, t, _ = http(method, "/api/v1" + path, body=body, auth="Bearer " + TOKEN)
    if c >= 300: raise RuntimeError(f"{method} {path}: {c} {t[:300]}")
    return json.loads(t)
def fake(s, what, **q):
    with R.urlopen(f"{CTL[s]}/_ctl/{what}?{U.urlencode(q, doseq=True)}", timeout=10) as r: return json.load(r)

def health():
    t = time.time()
    try: c, b, _ = http("GET", "/health", timeout=5)
    except Exception as e: return False, str(e)[:80], time.time() - t
    return c == 200 and b.strip() == "ok", f"{c} {b.strip()[:60]}", time.time() - t
def wait_up(what, limit=60):
    t = time.time()
    while time.time() - t < limit:
        if health()[0]: token(); return time.time() - t
        time.sleep(1)
    fail(f"{what}: no answer after {limit} s"); return limit

def connect(service, letter):
    http("POST", "/connectors/add", form={"service": service + ("" if letter == "a" else "@new")})
    cid = service + {"a": "", "b": "@2", "c": "@3"}[letter]
    _, _, h = http("POST", f"/connectors/{U.quote(cid)}/connect", form={"url": SEEN[letter], "user": "night", "secret": "night"})
    if "ok=" not in (h.get("Location") or ""): sys.exit(f"sign-in to the made-up server {letter} failed: {U.unquote_plus(h.get('Location') or '?')}")
    return cid
def collect(limit=60):
    for r in api("GET", f"/runs?limit={limit}")["runs"]: runs[r["id"]] = r
def of(sync): return sorted((r for r in runs.values() if r["syncId"] == sync), key=lambda r: r["started"])
def disturbed(t, before=0): return any(a - before <= t <= b + tail for a, b, tail in quiet)    # a cut is felt until the retry, 15 minutes later
def intact(when):
    if not DATA: return
    out = sh("CMD_FILES")    # every *.json of the data folder parsed; damaged copies listed
    if out: fail(f"{when}: {out[:400]}")

# ---- set up
wait_up("start"); api("PATCH", "/settings", {"isrcLookup": False})    # no question about made-up songs: MusicBrainz is blocked too, and what still asks it is counted at the end
A, B, C = (connect("subsonic", x) for x in "abc")
multi = Multis(api, fake, fail, RND, {"a": A, "b": B, "c": C})
nxt, should = {}, {}    # night i: the number of its next song; the songs its two playlists must hold in the end
def make(i):
    base = i * 30
    fake("a", "new", pl=f"src-{i}", n=[base + k for k in range(24)]); fake("b", "new", pl=f"dst-{i}")
    nxt[i] = base + 24; should[i] = set(range(base, base + 24))
    two = i == 0
    api("POST", "/syncs", {"id": f"night-{i}", "name": f"night {i}", "source": {"service": A, "playlist": f"src-{i}"}, "target": {"service": B, "playlist": f"dst-{i}"},
        "every": 60, **({"twoWay": True, "twoWayRemovals": True} if two else {"changes": "mirror"})})
def change(i):
    fake("a", "add", pl=f"src-{i}", n=nxt[i]); should[i].add(nxt[i]); nxt[i] += 1
    if i == 0: fake("b", "add", pl="dst-0", n=nxt[i]); should[i].add(nxt[i]); nxt[i] += 1    # two-way: something new on each side
    else: fake("a", "drop", pl=f"src-{i}"); should[i].discard(i * 30)
def clock(ahead):
    due = (datetime.now(timezone.utc) + timedelta(minutes=ahead)).replace(second=0, microsecond=0)
    return due.timestamp(), {"days": [due.isoweekday()], "at": due.strftime("%H:%M")}
def beat(ahead=3):
    """The one sync with a time of day: a song more, and its time three minutes from now."""
    global beatN
    fake("a", "add", pl="beat-src", n=300 + beatN % 100) if beatN < 100 else fake("a", "drop", pl="beat-src")
    beatN += 1
    due, when = clock(ahead)
    api("PATCH", "/syncs/night-beat", when); beats.append(due)
beatN = 0
fake("a", "new", pl="beat-src", n=list(range(390, 400))); fake("b", "new", pl="beat-dst")
api("POST", "/syncs", {"id": "night-beat", "name": "night beat", "source": {"service": A, "playlist": "beat-src"}, "target": {"service": B, "playlist": "beat-dst"}, "changes": "add", "schedule": "manual"})
api("POST", "/syncs/night-beat/run"); time.sleep(5); collect()    # once by hand: the next ones are its clock's
beat()
# A sync with a time of day that has never run: it must start at its time too, without a first run by hand.
fake("a", "new", pl="new-src", n=[390, 391, 392]); fake("b", "new", pl="new-dst"); newDue, when = clock(4)
api("POST", "/syncs", {"id": "night-new", "name": "night new", "source": {"service": A, "playlist": "new-src"}, "target": {"service": B, "playlist": "new-dst"}, "changes": "add", **when})

multi.set_up()

# Four syncs, and a multi sync, run by hand at every look of the first, undisturbed life: the work that would show a leak.
busyOn = False
def busy_make():
    global busyOn
    for k in range(4):
        fake("a", "new", pl=f"busy-a{k}", n=RND.sample(range(400), 30)); fake("b", "new", pl=f"busy-b{k}")
        s, t = ({"service": A, "playlist": f"busy-a{k}"}, {"service": B, "playlist": f"busy-b{k}"})
        api("POST", "/syncs", {"id": f"busy-{k}", "name": f"busy {k}", "source": s, "target": t, "schedule": "manual", **({"twoWay": True, "twoWayRemovals": True} if k == 0 else {"changes": "add" if k == 1 else "mirror"})})
    busyOn = True
def busy():
    for k in range(4):
        fake("a", "add", pl=f"busy-a{k}", n=RND.randrange(400)); fake("a", "drop", pl=f"busy-a{k}")
        api("POST", f"/syncs/busy-{k}/run")
    multi.load()

# ---- killed again and again
KILLS, MKILLS = int(E.get("KILLS", "12")), int(E.get("MKILLS", "6")); halves, known = set(), set()
storms = dict.fromkeys(("kills", "in a sync", "in its writes", "in a multi sync", "in the writes of one", "in a file"), 0)
def wait_idle(limit=120):
    t = time.time()
    while time.time() - t < limit:
        if not api("GET", "/status").get("running"): return
        time.sleep(1)
    fail(f"a sync is still running after {limit} s")
def interrupted(name): return sh("CMD_LOG", check=False).count(f"Interrupted by a restart: {name}")
def syncs(): return {s["id"] for s in api("GET", "/syncs")}
def still_there(before, when):
    lost = before - syncs()
    if lost: fail(f"{when}: syncs lost: {sorted(lost)[:5]}")
def strike(what, then=lambda: None):
    """The power cut, now, and a start: every file must open, and every sync be there still."""
    global life
    sh("CMD_KILL"); then()
    half = set(sh("CMD_HALF", check=False).splitlines())    # what a write leaves beside the file until it takes its name
    storms["in a file"] += bool(half - halves); halves.update(half); storms["kills"] += 1
    intact(f"after {what}"); sh("CMD_START"); wait_up(f"start after {what}"); life += 1; collect(200)
    still_there(known, f"after {what}")
def moment(n, writes, limit=15):
    """When to strike: each second time right after the first change on a server, else at any moment."""
    if n % 2 == 0: return time.sleep(RND.uniform(0.1, 4))
    before, end = writes(), time.time() + limit
    while writes() == before and time.time() < end: time.sleep(0.02)
    time.sleep(RND.uniform(0, 0.3))
def catch_a_save(limit=30):
    """Chance alone may never strike while a file is being saved: the process is held still, looked at, and let go again,
    until it is held with a half-written file on the disk. It stays held: the kill comes next."""
    end = time.time() + limit
    while time.time() < end:
        sh("CMD_HOLD"); time.sleep(0.05)
        if set(sh("CMD_HALF", check=False).splitlines()) - halves: return
        sh("CMD_LET_GO"); time.sleep(RND.uniform(0.01, 0.1))
def storm():
    """The power cut, KILLS times at random moments: three syncs at work on slow servers, and the data folder written
    without a pause (a refused review answer saves everything). Every file must open each time, and the server start."""
    global known
    # Of 150 songs 20 change each time, out of 35: so never more than 15 are to be removed, however many runs were
    # cut before. With many more Trackhop holds the removals back, as it should, and the lists would differ.
    songs = lambda: list(range(130)) + RND.sample(range(130, 165), 20)
    say(f"{KILLS} kills at random moments (seed {SEED})"); a0 = time.time()
    for k in range(3):
        fake("a", "new", pl=f"storm-a{k}", n=songs()); fake("b", "new", pl=f"storm-b{k}")
        api("POST", "/syncs", {"id": f"storm-{k}", "name": f"storm {k}", "source": {"service": A, "playlist": f"storm-a{k}"}, "target": {"service": B, "playlist": f"storm-b{k}"}, "schedule": "manual", "changes": "mirror"})
        api("POST", f"/syncs/storm-{k}/run")
    wait_idle(); collect(); run = next((r["id"] for r in runs.values() if r["syncId"] == "storm-0"), None); known = syncs()
    if not run: return fail("the storm's first run was not written down")
    multi.slow(0.1)
    for n in range(KILLS):
        for k in range(3): fake("a", "new", pl=f"storm-a{k}", n=songs())
        was = fake("b", "dump")["playlists"]; told = [interrupted(f"storm {k} ") for k in range(3)]
        for k in range(3): api("POST", f"/syncs/storm-{k}/run")
        over = threading.Event()
        def save():
            while not over.is_set():
                try: http("POST", f"/api/v1/runs/{run}/review", body={"action": "ignore", "tracks": ["none"]}, auth="Bearer " + TOKEN, timeout=5)
                except Exception: pass    # killed under it: that is the point
        hands = [threading.Thread(target=save, daemon=True) for _ in range(2)]
        for h in hands: h.start()
        moment(n, lambda: fake("b", "dump")["stats"]["writes"])
        if n % 4 == 2: catch_a_save()
        strike(f"kill {n + 1}", lambda: (over.set(), [h.join(10) for h in hands]))
        now = fake("b", "dump")["playlists"]; cut = [k for k in range(3) if interrupted(f"storm {k} ") > told[k]]    # the runs that Trackhop itself says were cut
        storms["in a sync"] += bool(cut); storms["in its writes"] += any(now[f"storm-b{k}"] != was[f"storm-b{k}"] for k in cut)
    multi.slow(0)
    for k in range(3): api("POST", f"/syncs/storm-{k}/run")
    time.sleep(2); wait_idle(); d = {"a": fake("a", "dump")["playlists"], "b": fake("b", "dump")["playlists"]}
    for k in range(3):
        x, y = d["a"][f"storm-a{k}"], d["b"][f"storm-b{k}"]
        if sorted(x) != sorted(y): fail(f"storm {k}: after the kills and one good run the target is not the source ({len(x)} and {len(y)} songs; missing {len(set(x) - set(y))}, too many {len(set(y) - set(x))}, twice {len(y) - len(set(y))})")
    if KILLS >= 10 and storms["in its writes"] < 3: fail(f"only {storms['in its writes']} kills fell on a sync that had begun to write: the test proved little")
    if KILLS >= 10 and not storms["in a file"]: fail("no kill fell while a file was being saved: the test proved little")
    intact("after the last kill"); quiet.append((a0, time.time(), 100))
def storm_multi():
    """The same for the multi syncs: MKILLS kills of "equal" and "copy" at work, a change before each, then a good run; and one
    kill in the first run of each of three that take over the choices of an older sync."""
    global known
    say(f"{MKILLS} kills of the multi syncs, and 3 of new ones that take over earlier choices"); a0 = time.time(); multi.idle(); multi.slow(0.1)
    for n in range(MKILLS + 3):
        k = n - MKILLS; name = f"choice{k}" if k >= 0 else "equal"
        if k >= 0: multi.join(k); known = syncs()
        else: multi.change("equal"); multi.change("copy")
        was, told, settled = multi.writes(), interrupted("multi "), sh("CMD_LOG", check=False).count("settled before for the same songs")
        multi.start(*([name] if k >= 0 else ["equal", "copy"]))
        if k == 0:    # in the moment the choices are taken over
            end = time.time() + 30
            while sh("CMD_LOG", check=False).count("settled before for the same songs") == settled and time.time() < end: time.sleep(0.02)
        else: moment(n, multi.writes)
        strike(f"kill {n + 1} of the multi syncs")
        if interrupted("multi ") > told: storms["in a multi sync"] += 1; storms["in the writes of one"] += multi.writes() > was
    multi.slow(0)
    for when in ("after the kills", "one more run after the kills"): multi.good_run(when, "equal", "copy", "choice0", "choice1", "choice2")
    intact("after the last kill of the multi syncs"); collect(200); quiet.append((a0, time.time(), 100))
    say(f"every multi sync ran twice more: {time.time() - a0:.0f} s for their kills and these runs")
    if time.time() < at(1) - 300: beat()
    if storms["in the writes of one"] < 2: fail(f"only {storms['in the writes of one']} kills fell on a multi sync that had begun to write: the test proved little")
    notes.append(f"kills: {storms['kills']} (seed {SEED}), of which {storms['in a sync']} during a sync, {storms['in its writes']} of these after it had begun to write, {storms['in a multi sync']} during a multi sync, {storms['in the writes of one']} of these after it had begun to write, and {storms['in a file']} while a file was being saved")

# ---- memory: what is still held after a full collection
heaps = []
def heap():
    """Live memory after a full collection, with the classes that hold it. Before it, the process as it is: Java's own
    count of its memory by part, and the pages by part (heap, code, malloc, files), to say what resident memory is."""
    open(f"native-{len(heaps) + 1}.txt", "w").write(sh("CMD_NATIVE", check=False))
    t = sh("CMD_HEAP", check=False); m = re.search(r"^Total\s+(\d+)\s+(\d+)", t, re.M)
    if not m: return fail("no answer to the question about memory: " + t[:200])
    rows = {c: int(b) for b, c in re.findall(r"^\s*\d+:\s+\d+\s+(\d+)\s+(\S+)", t, re.M)}
    heaps.append(((time.time() - T0) / 60, int(m[2]) / 1048576, rows)); open(f"heap-{len(heaps)}.txt", "w").write(t)

# ---- the two hours: (when, what), then every 20 s a look
def multi_at_work(): multi.idle(); multi.change("equal"); multi.slow(0.1); multi.start("equal"); time.sleep(1.5)
def restart():
    a = time.time(); say("clean restart, a multi sync at work"); before = syncs(); multi_at_work()
    stop = time.time(); sh("CMD_STOP"); stop = time.time() - stop
    if stop > 10: fail(f"the clean stop took {stop:.0f} s (10 at most)")
    intact("after the clean stop"); sh("CMD_START"); up = wait_up("clean restart"); still_there(before, "after the clean restart"); quiet.append((a, time.time(), 100)); notes.append(f"stop {stop:.1f} s, up again in {up:.0f} s")
    multi.slow(0); multi.good_run("after the restart", "equal")
def kill():
    a = time.time(); say("killed, as in a power cut"); before = syncs(); sh("CMD_KILL"); sh("CMD_START"); wait_up("start after the kill"); still_there(before, "after the kill"); quiet.append((a, time.time(), 100)); intact("after the kill")
cuts = []
def cut():
    beat(2); say("network cut, a multi sync at work")    # one start at least falls in the cut
    multi_at_work(); sh("CMD_CUT"); multi.slow(0)
    quiet.append((time.time(), at(9), 0)); cuts.append(time.time())
def healed(): multi.good_run("after the network cut", "equal")
def hourly():
    """What changed on the sources long ago. In the long test a run of its own schedule has brought it to "copy" by now;
    the short one has no second hour, so everything on an hourly schedule runs once by hand."""
    global hourlyTo
    hourlyTo = time.time(); multi.idle()
    if LONG: return multi.check("copy", "after its hourly run")
    for s in api("GET", "/syncs"):    # a two-way sync is two, each with its own start
        if re.match(r"night \d", s["name"]): api("POST", f"/syncs/{s['id']}/run")
    wait_idle(); multi.good_run("changed by hand", "copy"); collect(200)
hourlyTo = 0
def mend(): sh("CMD_MEND"); cuts.append(time.time()); quiet[-1] = (quiet[-1][0], time.time(), 17 * 60); say("network back")
plan = [(at(0.01 + 0.24 * i / N), lambda i=i: make(i)) for i in range(N)] + [(at(0.27 + 0.18 * i / N), lambda i=i: change(i)) for i in range(N)]
plan += [(at(0.50), restart), (at(0.58), cut), (at(0.67), mend), (at(0.84), kill), (at(0.87), storm), (at(0.87), storm_multi), (at(0.005), busy_make)]
plan += [(at(0.10), multi.turn), (at(0.30), lambda: multi.change("copy", own=True)), (at(0.56), hourly), (at(0.78), healed)]
FIRST = at(0.5) - 60    # the end of the first life: from its 25th minute the history is full and the pages all seen, so what is held must stay
plan += [(T0 + m * 60, heap) for m in (range(25, int((FIRST - T0) / 60) - 5, 30) if LONG else [int(T / 300)])] + [(FIRST, heap)]
plan.sort(key=lambda p: p[0]); PAGES = ["/", "/connectors", "/syncs/night-beat", "/tools", "/syncs/new", "/connectors/add"]
turn = life = misses = 0; table = open("samples.csv", "w"); table.write("time,life,memory_mb,open_files,threads,health_s\n")
while time.time() < at(1):
    while plan and plan[0][0] <= time.time():
        f = plan.pop(0)[1]
        try: f()
        except Exception as e: fail(f"step: {type(e).__name__} {e}")
        if f in (restart, kill): life += 1
    ok, said, took = health()
    misses = 0 if ok else misses + 1
    if misses == 2: fail(f"/health twice in a row: {said}")
    p = sh("CMD_PROBE", check=False).split()
    if len(p) >= 3:
        samples.append((time.time(), life, int(p[0]) // 1024, int(p[1]), int(p[2]), took))
        table.write(",".join(str(round(v, 3)) for v in samples[-1]) + "\n"); table.flush()
    try:
        for x in (PAGES[turn % len(PAGES)], "/api/v1/status"):
            c = http("GET", x, auth=("Bearer " + TOKEN) if x.startswith("/api") else None)[0]
            if c != 200: fail(f"{x}: HTTP {c}")
        collect()
        if life == 0 and turn and time.time() < FIRST - 30 and busyOn: busy()
        # The next beat once the last one ran, or had its three minutes; the last ones leave time for the retry after the cut.
        if time.time() > beats[-1] + 100 and time.time() < at(1) - 300 and not (plan and plan[0][1] in (mend,)): beat()
    except Exception as e: fail(f"look: {type(e).__name__} {e}")
    turn += 1; time.sleep(max(0, 20 - (time.time() - T0) % 20))

# ---- what must hold; whatever happens here, what was found before is said
a = b = {"stats": {"calls": "?"}}; late, cutruns = [], []
try:
    collect(); intact("at the end"); a, b = fake("a", "dump"), fake("b", "dump")
    for i in range(N):
        s, d = a["playlists"][f"src-{i}"], b["playlists"][f"dst-{i}"]; rs = of(f"night-{i}")
        for side, songs in (("source", s), ("target", d)):
            if len(songs) != len(set(songs)): fail(f"night {i}: songs twice in the {side}: {sorted(x for x in set(songs) if songs.count(x) > 1)[:5]}")
        if not any(r["ok"] and r["started"] / 1000 < hourlyTo for r in rs): fail(f"night {i}: its first scheduled run never came, or failed")
        for side, songs in (("source", s), ("target", d)):
            if set(songs) != should[i]: fail(f"night {i}: the {side} has not the songs it should ({len(songs)}, {len(should[i])} expected; missing {sorted(should[i] - set(songs))[:5]}, too many {sorted(set(songs) - should[i])[:5]})")
        if LONG:
            good = [r["started"] / 1000 for r in rs if r["ok"]]
            if len(good) < 2: fail(f"night {i}: {len(good)} good runs in {T / 60:.0f} minutes, 2 expected")
            for x, y in zip(good, good[1:]):
                if y - x < 55 * 60: fail(f"night {i}: ran twice, {(y - x) / 60:.0f} minutes apart")
                if y - x > 62.5 * 60 and not any(p < y and q + tail > x + 55 * 60 for p, q, tail in quiet): fail(f"night {i}: {(y - x) / 60:.0f} minutes between runs, 60 expected")
    for name in multi.want: multi.check(name, "at the end")
    for sync in multi.syncs["copy"] if LONG else []:    # until it is run by hand
        began = [r["started"] / 1000 for r in of(sync) if r["started"] / 1000 < hourlyTo]
        if len(began) < 2: fail(f"multi copy: {len(began)} runs of its schedule, 2 expected at least")
        for x, y in zip(began, began[1:]):
            if not 55 * 60 <= y - x <= 62.5 * 60 and not any(p < y and q + tail > x + 55 * 60 for p, q, tail in quiet): fail(f"multi copy: {(y - x) / 60:.0f} minutes between runs, 60 expected")
    if not any(-1 <= r["started"] / 1000 - newDue <= 80 for r in of("night-new")): fail(f"a new sync with a time of day did not start at its time ({time.strftime('%H:%M', time.gmtime(newDue))} UTC): {len(of('night-new'))} runs")
    if sorted(b["playlists"]["new-dst"]) != [390, 391, 392]: fail(f"a new sync with a time of day: its target holds {b['playlists']['new-dst']}, not its three songs")
    late, br = [], [r["started"] / 1000 for r in of("night-beat")]
    for n, due in enumerate(beats):
        end = beats[n + 1] if n + 1 < len(beats) else time.time() + 1
        mine = [x for x in br if due - 1 <= x < end]
        if due > time.time() - 90 or disturbed(due, 90): continue    # cut or restarted near its time: the lists at the end tell
        if len(mine) != 1: fail(f"the sync due at {time.strftime('%H:%M', time.gmtime(due))} UTC ran {len(mine)} times")
        else: late.append(mine[0] - due)
    if late and max(late) > 80: fail(f"a sync started {max(late):.0f} s after its time (80 at most)")
    if len(late) < max(1, T // 900): fail(f"only {len(late)} timed runs could be judged")
    s, d = a["playlists"]["beat-src"], b["playlists"]["beat-dst"]
    if d != s: fail(f"night beat: target and source differ ({len(d)} and {len(s)} songs)")
    for r in runs.values():
        if not r["ok"] and not disturbed(r["started"] / 1000, 60): fail(f"{r['syncName']}: a run failed with nothing disturbed: {str(r['error'])[:160]}")
    cutruns = [r for r in runs.values() if not r["ok"]]
    inside = [r for r in runs.values() if cuts[0] <= r["started"] / 1000 <= cuts[1] - 1]    # one begun before had perhaps written all: its lists were judged after the cut
    if not inside: fail("no run started during the cut: the scheduler waited, or the run was not written down")
    for r in inside:    # one that waited for the network and then ended well is right; one that ended well without it is not
        if r["ok"] and (r["started"] + r["durationMs"]) / 1000 < cuts[1] - 2: fail(f"{r['syncName']}: a run with no network was said to be fine")
    notes.append(f"runs begun in the cut: {len(inside)}, of which failed {sum(not r['ok'] for r in inside)}: " + "; ".join(sorted({str(r["error"])[:120] for r in inside if not r["ok"]})))
    if any(re.search(r"Exception|java\.|null", str(r["error"])) for r in cutruns): fail("a run's error during the cut is not in plain words: " + str(next(r["error"] for r in cutruns if re.search(r"Exception|java\.|null", str(r["error"]))))[:160])
    for l in range(life + 1):
        x = [q for q in samples if q[1] == l]
        if len(x) < 12: continue
        k = len(x) // 4; first, last = x[k:2 * k], x[-k:]    # the first quarter is the start's own
        m = lambda part, c: st.median(q[c] for q in part)
        line = f"life {l + 1}: memory {m(first, 2):.0f} -> {m(last, 2):.0f} MB, open files {m(first, 3):.0f} -> {m(last, 3):.0f}, threads {m(first, 4):.0f} -> {m(last, 4):.0f}"; notes.append(line)
        if m(last, 3) - m(first, 3) > 40: fail("open files grow: " + line)
        if m(last, 4) - m(first, 4) > 30: fail("threads grow: " + line)
    if len(samples) < turn * 0.9: fail(f"memory, open files and threads were measured in {len(samples)} looks of {turn} only")
    if samples and max(q[2] for q in samples) > int(E.get("MAX_MB", "700")): fail(f"memory over the limit: {max(q[2] for q in samples)} MB")
    if samples and sorted(q[5] for q in samples)[int(len(samples) * .95)] > 2: fail("/health slower than 2 s in more than 1 look of 20")
    if busyOn:
        for k in range(4):
            s, d = a["playlists"][f"busy-a{k}"], b["playlists"][f"busy-b{k}"]
            if set(s) - set(d) or (k != 1 and set(d) - set(s)): fail(f"busy {k}: the target is not the source ({len(set(s))} and {len(set(d))} songs)")    # 1 only adds
    if heaps:
        (m0, x, r0), (m1, y, r1) = heaps[0], heaps[-1]
        grown = sorted(((r1[c] - r0.get(c, 0)) / 1048576, c) for c in r1)[::-1][:4]
        line = "held after a full collection: " + ", ".join(f"{h[1]:.1f} MB at {h[0]:.0f} min" for h in heaps) + "; most grown: " + ", ".join(f"{c} {g:+.2f} MB" for g, c in grown); notes.append(line)
        if LONG and len(heaps) > 1 and y - x > max(3, (m1 - m0) / 60 * 1.5): fail(f"memory grows and is not given back: {line}")
    log = sh("CMD_LOG", check=False)
    asked = len(re.findall(r"\[musicbrainz\]", log)); notes.append(f"MusicBrainz is blocked here and its lookups are off: {asked} lines in the log about it" + (" (0 expected from 2.5.0 on)" if asked else ""))
    for x in re.findall(r"^.*(?:\[scheduler\]|OutOfMemory|StackOverflow|could not be read|\.damaged-).*$", log, re.M)[:5]: fail("log: " + x[:200])
    extra = sh("CMD_EXTRA", check=False)
    if extra: fail(extra)
except Exception as e: fail(f"the last look could not be finished: {type(e).__name__} {e}")
out = [f"### Night test, {E.get('WHAT', '')}: {'**' + str(len(bad)) + ' things did not hold**' if bad else 'all held'}", f"{T / 60:.0f} minutes, {len(runs)} runs ({len(cutruns)} failed), {len(beats)} timed starts, latest {max(late, default=0):.0f} s after its time; fakes answered {a['stats']['calls']} and {b['stats']['calls']} calls", *notes, *("- " + x for x in bad)]
print("\n".join(out))
open("summary.md", "w").write("\n\n".join(out) + "\n")
sys.exit(1 if bad else 0)
