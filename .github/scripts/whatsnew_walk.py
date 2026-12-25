"""On the signed app after the update: "What's new" opens by itself; walk it with real swipes on a small screen with large text."""
import glob, re, subprocess, sys, time
import xml.etree.ElementTree as ET

out, src = sys.argv[1], "android/app/src"
def adb(*a, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True).stdout
    return r if raw else r.decode("utf-8", "replace")
def strings(path):
    d = {}
    for e in ET.parse(path).getroot().iter("string"):
        t = "".join(e.itertext()).strip()
        d[e.get("name")] = re.sub(r"\\(['\"@?])", r"\1", t.strip('"')).replace("\\n", "\n")
    return d
S = {}
for f in glob.glob("android/*/src/*/res/values/strings.xml") + glob.glob("android/*/src/texts/values/strings.xml"): S = {**strings(f), **S} if "/app/src/main/" not in f else {**S, **strings(f)}
code = open(src + "/main/java/com/xlollx/songport/ui/WhatsNew.kt").read()
block = code[code.index('"2.5",'):code.index('"2.4.1",')]
own = open(src + "/full/java/com/xlollx/songport/ui/OwnWhatsNew.kt").read()
keys = re.findall(r"R\.string\.(whats_new_25_\w+)", block) + re.findall(r"R\.string\.(whats_new_25_\w+)", own)
want = [S[k] for k in keys]
norm = lambda t: " ".join(t.split())
want = [norm(t) for t in want]

def nodes():
    for _ in range(5):
        adb("shell", "rm", "-f", "/data/local/tmp/ui.xml"); adb("shell", "uiautomator", "dump", "/data/local/tmp/ui.xml")
        x = adb("exec-out", "cat", "/data/local/tmp/ui.xml", raw=True)
        try: root = ET.fromstring(x)
        except ET.ParseError: time.sleep(2); continue
        r = []
        for n in root.iter("node"):
            t = norm(n.get("text") or n.get("content-desc") or "")
            if t: r.append((t, tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))))
        if any("isn't responding" in t for t, _ in r):
            for t, b in r:
                if t in ("Wait", "Close app"): tap(b); break
            time.sleep(4); continue
        return r
    return []
def tap(b): adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
def shot(name): open(f"{out}/{name}.png", "wb").write(adb("exec-out", "screencap", "-p", raw=True))
def pixels(): return adb("exec-out", "screencap", raw=True)[16 + 720 * 4 * 90:]  # Without the status bar's clock.
def say(t): print("CHECK whatsnew:", t, flush=True)

title = norm(S["whats_new_title"].replace("%1$s", "2.5")); got = norm(S["whats_new_got_it"]); every = norm(S["whats_new_all_changes"])
r = nodes(); say("opens by itself: %s" % any(t == title for t, _ in r))
bad = not any(t == title for t, _ in r)
wish = any(t == norm(S["whats_new_holidays"]) for t, _ in r); bad |= not wish; say("the wish for the holidays on top: %s" % wish)
tall, order, last, step = {}, [], None, 0
while step < 60:
    for t, b in r:
        tall[t] = max(tall.get(t, 0), b[3] - b[1])
        if t in want and t not in order: order.append(t)
    shot("whatsnew-%02d" % step)
    now = pixels()
    if last == now: break  # The screen itself no longer moves: a text taller than the screen gives the same dump twice.
    last = now; step += 1
    adb("shell", "input", "swipe", "360", "980", "360", "560", "900"); time.sleep(1.5); r = nodes()
say("%d swipes; %d of %d texts of 2.5 seen" % (step, len(order), len(want)))
missing = [t[:60] for t in want if t not in order]
if missing: bad = True; say("NOT SEEN: %s" % missing)
say("in the sheet's order: %s" % (order == [t for t in want if t in order]))
at = dict(r); end = want[-1]
ok = end in at and got in at and every in at and at[end][3] <= at[got][1] and at[every][3] <= 1280
say("at the end: the last item %s ends at %s, 'Got it' at %s, 'All changes' at %s, screen 720x1280: %s" % (keys[-1], at.get(end), at.get(got), at.get(every), "good" if ok else "BAD"))
bad |= not ok
if got in at:
    tap(at[got]); time.sleep(4); r = nodes(); shot("whatsnew-closed")
    gone = not any(t == title for t, _ in r); say("closed by 'Got it': %s; behind it: %s" % (gone, " | ".join(dict.fromkeys(t for t, _ in r))[:700])); bad |= not gone
sys.exit(1 if bad else 0)
