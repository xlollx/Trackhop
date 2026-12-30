"""The multi syncs of the night test: one playlist on three made-up servers, a, b and c. night.py says when, and does the harm.

equal   three playlists kept equal: what is added or removed on one reaches the other two.
copy    a is only read; b is an exact copy of it; c gets the same songs and keeps the ones it has of its own.
choice  three times: a had a sync of its own to b, with one song matched by hand and one ignored; then b joins a multi sync.
load    three short playlists kept equal, one song changed and the whole run again at every look: the work that would show a leak.

What each playlist must hold after a good run is written down song by song (want). A song that left is never put back,
and a new one was never there before: after a cut run there is only one right answer for each song."""
import time


class Multis:
    def __init__(self, api, fake, fail, rnd, services):
        self.api, self.fake, self.fail, self.rnd, self.on = api, fake, fail, rnd, services
        self.ids, self.want, self.syncs = {}, {}, {}
        self.fresh = iter(range(160, 400))
        self.turns, self.loaded = 0, False

    def lists(self, name):
        return {x: self.fake(x, "dump")["playlists"][f"{name}-{x}"] for x in "abc"}

    def make(self, name, b, c, songs, **more):
        """A multi sync that starts from a's playlist; b and c: what a change in them does (way)."""
        for x in "abc":
            if songs.get(x) is not None: self.fake(x, "new", pl=f"{name}-{x}", n=songs[x])
        g = self.api("POST", "/multi", {"name": f"multi {name}", "source": {"service": self.on["a"], "playlist": f"{name}-a"}, "confirm": True, "every": 60,
            "targets": [{"service": self.on[x], "playlist": f"{name}-{x}", "way": way} for x, way in (("b", b), ("c", c))], **more})
        self.ids[name] = g["id"]; self.syncs[name] = [t["syncId"] for t in g["targets"]]

    def set_up(self):
        self.make("equal", "two_way", "two_way", {"a": range(80), "b": range(40, 100), "c": []})
        self.want["equal"] = {x: set(range(100)) for x in "abc"}
        self.make("copy", "exact", "keep", {"a": range(100, 159), "b": [159, 100, 101], "c": [158, 98]})
        self.want["copy"] = {"a": set(range(100, 159)), "b": set(range(100, 159)), "c": set(range(100, 159)) | {98}}
        self.make("load", "two_way", "two_way", {"a": range(12), "b": [], "c": []}, enabled=False)
        self.want["load"] = {x: set(range(12)) for x in "abc"}
        for k in range(3): self.choose(k)

    # ---- the run
    def running(self):
        """The multi syncs at work. A sync's own state is not enough: between two playlists nothing seems to run."""
        return [g["name"] for g in self.api("GET", "/multi") if g["running"]]

    def idle(self, limit=180):
        end = time.time() + limit
        while self.running() or self.api("GET", "/status").get("running"):
            if time.time() > end: return self.fail(f"still running after {limit} s: {', '.join(self.running()) or 'a sync'}")
            time.sleep(0.5)

    def start(self, *names):
        for n in names: self.api("POST", f"/multi/{self.ids[n]}/run")

    def slow(self, by):
        for x in "abc": self.fake(x, "slow", by=by)

    def writes(self):
        return sum(self.fake(x, "dump")["stats"]["writes"] for x in "abc")

    # ---- what a person does to the playlists
    def change(self, name, own=False):
        """One song gone and one new. On "equal" each time from another playlist; own: also a song of their own on the two receivers of "copy"."""
        self.turns += 1
        want, now = self.want[name], self.lists(name)
        off, to = ("a", "a") if name == "copy" else ("abc"[self.turns % 3], "abc"[(self.turns + 1) % 3])
        gone, new = next(s for s in now[off] if s in want[off]), next(self.fresh)
        self.fake(off, "drop", pl=f"{name}-{off}", n=gone); self.fake(to, "add", pl=f"{name}-{to}", n=new)
        for x in "abc": want[x].discard(gone); want[x].add(new)
        if own:
            for x in "bc": self.fake(x, "add", pl=f"{name}-{x}", n=(mine := next(self.fresh)))    # b is an exact copy: it goes
            want["c"].add(mine)

    # ---- what must hold
    def check(self, name, when):
        for x, songs in self.lists(name).items():
            want = self.want[name][x]; twice = sorted({s for s in songs if songs.count(s) > 1})
            if twice: self.fail(f"multi {name}, {when}: songs twice on {x}: {twice[:5]}")
            if set(songs) != want: self.fail(f"multi {name}, {when}: {x} has not the songs it should ({len(set(songs))}, {len(want)} expected; missing {sorted(want - set(songs))[:5]}, too many {sorted(set(songs) - want)[:5]})")

    def good_run(self, when, *names):
        """One run with nothing in its way: from here on nothing may be left of what came before."""
        self.idle(); self.start(*names); self.idle()
        for n in names: self.check(n, when)

    def turn(self):
        """A change on each of the three, one after the other, each with a run of its own."""
        for _ in range(3): self.change("equal"); self.good_run("changed by hand", "equal")

    def load(self):
        """At every look: a song taken off one playlist, another put on another one, and the multi sync run."""
        if "multi load" in self.running(): return
        if not self.loaded: self.loaded = True; return self.start("load")    # the first run makes them equal
        now = self.lists("load"); off, to = self.rnd.sample("abc", 2)
        self.check("load", "after a run")
        gone, new = self.rnd.choice(now[off]), self.rnd.choice([s for s in range(400) if s not in now[to]])
        self.fake(off, "drop", pl=f"load-{off}", n=gone); self.fake(to, "add", pl=f"load-{to}", n=new)
        for x in "abc": self.want["load"][x].discard(gone); self.want["load"][x].add(new)
        self.start("load")

    # ---- the choices made before
    def choose(self, k):
        """A sync from a to b, ten songs. On b the first one is another song, picked by hand, and the second is ignored."""
        s = 400 + 10 * k; name = f"choice{k}"; now = int(time.time() * 1000)
        self.fake("a", "new", pl=f"{name}-a", n=range(s, s + 10)); self.fake("b", "new", pl=f"{name}-b"); self.fake("c", "new", pl=f"{name}-c")
        self.api("POST", "/syncs", {"id": f"classic-{k}", "name": f"classic {k}", "source": {"service": self.on["a"], "playlist": f"{name}-a"}, "target": {"service": self.on["b"], "playlist": f"{name}-b"}, "changes": "mirror", "schedule": "manual"})
        self.api("POST", f"/syncs/classic-{k}/decisions", {"decisions": [{"source": f"a-{s}", "kind": "match", "track": f"b-{430 + k}", "at": now}, {"source": f"a-{s + 1}", "kind": "ignore", "at": now}]})
        self.api("POST", f"/syncs/classic-{k}/run")
        ten = set(range(s, s + 10)); self.want[name] = {"a": ten, "b": ten - {s, s + 1} | {430 + k}, "c": set(ten)}

    def join(self, k):
        """b joins a multi sync with what the sync of its own left there; that sync is deleted before, stays, or is deleted after."""
        if k == 0: self.api("DELETE", "/syncs/classic-0")
        self.make(f"choice{k}", "keep", "two_way", {})
        if k == 2: self.api("DELETE", "/syncs/classic-2")
