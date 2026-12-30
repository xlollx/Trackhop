#!/usr/bin/env python3
"""The app as a store installs it (the minified bundle, split for the device), walked through on an emulator.

  play-smoke.py <out folder> <new.aab> [<old.aab>]      env: LANG_TAG (pl-PL), PHASES, MINUTES (of one walk)

Offline and without accounts. Every page that can be reached by taps is opened, then again turned, dark, with the
largest text, with activities thrown away, after the process was killed, under monkey; the background work is run by
force; with <old.aab>, the new one is installed over the data the old one left. The process dying (an exception, a
native crash) or not answering is a failure: its stack is printed (still with R8's names) and kept in <out folder>.
Reads the screen with uiautomator, so it needs nothing in the app.
"""
import hashlib, json, os, random, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.xlollx.songport"
OUT, NEW = sys.argv[1], sys.argv[2]
OLD = sys.argv[3] if len(sys.argv) > 3 else None
TAG = os.environ.get("LANG_TAG", "pl-PL")
MIN = float(os.environ.get("MINUTES", "4"))
PHASES = (os.environ.get("PHASES") or "fresh shapes kill jobs memory monkey update syncs unreachable").split()
os.makedirs(OUT, exist_ok=True)


def run(*a, t=60):
    try:
        p = subprocess.run(a, capture_output=True, timeout=t)
        return (p.stdout + p.stderr).decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        return "TIMEOUT " + " ".join(a)


def adb(*a, t=60): return run("adb", *a, t=t)
def sh(c, t=60): return adb("shell", c, t=t)
def say(*a): print(time.strftime("%H:%M:%S"), *a, flush=True)


KEY = os.path.join(OUT, "smoke.keystore")


def install(aab, apks={}):
    """The bundle's splits for this device (its language, density, ABI), signed with one throw-away key."""
    if not os.path.exists(KEY):
        run("keytool", "-genkeypair", "-keystore", KEY, "-storepass", "android", "-keypass", "android", "-alias", "k",
            "-keyalg", "RSA", "-validity", "100", "-dname", "CN=smoke")
    if aab not in apks:
        apks[aab] = os.path.join(OUT, hashlib.md5(aab.encode()).hexdigest()[:6] + ".apks")
        o = run("java", "-jar", os.environ["BUNDLETOOL"], "build-apks", "--connected-device", "--bundle", aab, "--output", apks[aab],
                "--ks", KEY, "--ks-pass", "pass:android", "--ks-key-alias", "k", "--key-pass", "pass:android", "--overwrite", t=600)
        if not os.path.exists(apks[aab]): sys.exit("bundletool: " + o)
    say("install", os.path.basename(aab), run("java", "-jar", os.environ["BUNDLETOOL"], "install-apks", "--apks", apks[aab], t=300)[-300:])
    say(sh(f"dumpsys package {PKG} | grep -E 'versionName|splits=' | head -3"))


bad, seen, steps, where = [], set(), [], ""
offset = {"crash": 0}


def dead(doing):
    """New crashes and ANRs of the app since the last look."""
    log = adb("logcat", "-b", "crash", "-d")
    news = log[offset["crash"]:] if len(log) >= offset["crash"] else log
    offset["crash"] = len(log)
    if PKG in news:
        bad.append((where, doing, news))
        say("" if "made on purpose" in doing else "::error::", "THE APP DIED in", where, "while", doing, "after", steps[-6:])
        print(news[:9000], flush=True)
        shot("dead")
    ev = adb("logcat", "-b", "events", "-d", "-s", "am_anr:I")
    for l in ev.splitlines():
        if PKG in l and l not in seen:
            seen.add(l)
            bad.append((where, doing, "ANR " + l))
            say("::error::NOT ANSWERING in", where, "while", doing, l)
    return PKG in news


def shot(name):
    n = f"{where}-{len(os.listdir(OUT)):03d}-{name}"
    sh("screencap -p /data/local/tmp/s.png"); adb("pull", "/data/local/tmp/s.png", os.path.join(OUT, n + ".png"))


def start(extra=""):
    sh(f"am start -W -n {PKG}/.MainActivity {extra}")
    time.sleep(2)


def screen():
    """(package on top, [(label, x, y)], can it scroll, what names the page)"""
    for _ in range(3):
        sh("rm -f /data/local/tmp/u.xml; uiautomator dump /data/local/tmp/u.xml >/dev/null 2>&1", t=40)
        x = adb("exec-out", "cat", "/data/local/tmp/u.xml")
        if x.startswith("<?xml"): break
        time.sleep(1)
    else: return None, [], None, ""
    try: root = ET.fromstring(x)
    except ET.ParseError: return None, [], None, ""
    nodes = list(root.iter("node"))
    if not nodes: return None, [], None, ""
    pkgs = [n.get("package") for n in nodes]
    top = PKG if PKG in pkgs else pkgs[0]
    taps, scroll = [], None
    texts = [n.get("text") or n.get("content-desc") for n in nodes if (n.get("text") or n.get("content-desc")) and n.get("package") == top]
    for n in nodes:
        b = [int(v) for v in re.findall(r"-?\d+", n.get("bounds"))]
        if n.get("scrollable") == "true" and b[3] - b[1] > 500: scroll = b
        if n.get("clickable") == "true" and n.get("enabled") == "true" and n.get("package") == top and b[2] > b[0] and b[3] > b[1]:
            label = " ".join(dict.fromkeys(t for m in n.iter("node") for t in (m.get("text"), m.get("content-desc")) if t))[:60]
            taps.append((label or n.get("class", "").split(".")[-1], (b[0] + b[2]) // 2, (b[1] + b[3]) // 2, n.get("class", "").endswith("EditText")))
    return top, taps, scroll, "|".join(texts[:3])[:80]


def walk(minutes, seed=1):
    """Every tap not made yet on the page on top; nothing new: scroll, then back. Deterministic for a seed."""
    rnd, end, scrolled, tapped = random.Random(seed), time.time() + minutes * 60, 0, set()
    pages, idle = set(), 0
    while time.time() < end:
        top, taps, scroll, page = screen()
        if top != PKG:
            steps.append(f"left to {top}")
            if top and idle % 3 < 2: sh("input keyevent 4"); time.sleep(1)
            if PKG not in sh("dumpsys activity activities | grep -m1 -i resumedactivity"): start()
            dead(steps[-1]); idle += 1
            continue
        if page not in pages: pages.add(page); say("page", page)
        new = [t for t in taps if (page, t[0]) not in tapped]
        if new:
            t = new[0] if rnd.random() < .5 else rnd.choice(new)
            tapped.add((page, t[0]))
            steps.append(f"{page[:30]} > {t[0]}"); say("  tap", t[0])
            sh(f"input tap {t[1]} {t[2]}")
            if t[3]: sh("input text Muzyka1"); sh("input keyevent 111")
            scrolled = 0; idle = 0
        elif scroll and scrolled < 6:
            m = (scroll[0] + scroll[2]) // 2; h = scroll[3] - scroll[1]
            sh(f"input swipe {m} {scroll[1] + h * 3 // 4} {m} {scroll[1] + h // 4} 300"); scrolled += 1
        else:
            sh("input keyevent 4"); scrolled = 0; idle += 1; steps.append("back")
            if idle > 6: tapped = {t for t in tapped if rnd.random() < .4}; idle = 0
        time.sleep(.8)
        if dead(steps[-1] if steps else "start"): start()
    say(f"{len(pages)} pages, {len(tapped)} taps")


def exits(mark="::error::"):
    """How Android itself says the app's processes ended: also what leaves no stack (the memory limit of Android 17, a start too slow)."""
    x = sh(f"dumpsys activity exit-info {PKG}")
    ends = re.findall(r"timestamp=(\S+ \S+).*?reason=(\d+) \(([^)]*)\)(?: subreason=\d+ \(([^)]*)\))?.*?description=(.*?)(?= state=|\n)", x, re.S)
    for at, code, why, sub, text in ends:
        if (at, code) in seen: continue
        seen.add((at, code)); say("  ended:", at, why, sub, text[:120])
        # 4 crash, 5 native crash, 6 ANR, 7 never got ready, 9 used too much
        if code in ("4", "5", "6", "7", "9") or "emory" in text: bad.append((where, "Android's own record", f"{at} {why} {sub} {text}")); say(mark + "ENDED BADLY in", where, why, text[:200])


def sees():
    """A crash made on purpose: a walk that would not notice it says nothing with its zero."""
    n = len(bad); start(); sh(f"am crash {PKG}"); time.sleep(3)
    found = dead("the crash made on purpose"); exits(""); del bad[n:]
    if not found: sys.exit("the crash made on purpose was not seen: this walk proves nothing")
    say("(that one was made on purpose: it was seen)")


def phase(name, body):
    global where
    if name not in PHASES: return
    where = name; say("=====", name)
    n = len(bad)
    body(); dead("the end of " + name); exits()
    shot("end"); say("=====", name, "done,", len(bad) - n, "bad")


def fresh():
    install(NEW); start(); dead("the first start"); shot("first"); walk(MIN * 2)


def shapes():
    sh("settings put system accelerometer_rotation 0")
    for what, on, off in [
        ("turned", "settings put system user_rotation 1", "settings put system user_rotation 0"),
        ("dark", "cmd uimode night yes", "cmd uimode night no"),
        ("largest text", "settings put system font_scale 2.0", "settings put system font_scale 1.0"),
        ("activities thrown away", "settings put global always_finish_activities 1", "settings put global always_finish_activities 0"),
    ]:
        say("--", what); sh(on); time.sleep(2); dead(what); walk(MIN / 2, seed=len(what)); shot(what.replace(" ", "-")); sh(off); time.sleep(1); dead("back from " + what)


def kill():
    for i in range(5):
        start(); walk(.4, seed=20 + i); sh("input keyevent 3"); time.sleep(2)
        sh(f"am kill {PKG}"); time.sleep(1)
        say("killed, pid now:", sh(f"pidof {PKG}").strip() or "none")
        sh(f"monkey -p {PKG} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1"); time.sleep(4); dead("coming back after the process was killed")
    for extra in ("-a com.xlollx.songport.SYNC_ALL", "-a com.xlollx.songport.NEW_SYNC",
                  "-a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT https://open.spotify.com/playlist/0000000000000000000000",
                  "-a android.intent.action.VIEW -d https://trackhop.org/join#x"):
        sh(f"am force-stop {PKG}"); start(extra); time.sleep(3); dead("opened with " + extra); sh("input keyevent 4")


def jobs():
    start(); time.sleep(3); sh("input keyevent 3")
    for round_ in range(3):
        d = sh(f"dumpsys jobscheduler {PKG}")
        ids = sorted(set(re.findall(r"JOB (?:@?(\S+?)@)?#?[^\n/]*/(\d+):", d)))
        nums = sorted({i for _, i in ids})
        say("jobs", nums)
        for i in nums:
            for ns in ("-n androidx.work.systemjobscheduler", ""):
                say("  job", i, sh(f"cmd jobscheduler run -f {ns} {PKG} {i}").strip()[:100])
            time.sleep(2); dead("job " + i)
    adb("root"); time.sleep(3); adb("wait-for-device")
    for a in ("BOOT_COMPLETED", "MY_PACKAGE_REPLACED", "TIME_SET", "TIMEZONE_CHANGED"):
        sh(f"am force-stop {PKG}")
        say(a, sh(f"am broadcast -a android.intent.action.{a} --include-stopped-packages -p {PKG}").strip()[-80:]); time.sleep(4); dead(a)


def memory():
    start()
    for l in ("RUNNING_MODERATE", "RUNNING_LOW", "RUNNING_CRITICAL", "HIDDEN", "BACKGROUND", "MODERATE", "COMPLETE"):
        if l == "HIDDEN": sh("input keyevent 3")
        sh(f"am send-trim-memory {PKG} {l}"); time.sleep(2); dead("trim " + l)
    time.sleep(5); start(); dead("back after trims"); say(sh(f"dumpsys meminfo {PKG} | grep -E 'TOTAL PSS|Java Heap|Native Heap' | head -4"))


def monkey():
    for seed in (250, 209, 17):
        start()
        o = sh(f"monkey -p {PKG} -s {seed} --throttle 40 --pct-syskeys 0 --pct-anyevent 0 --ignore-security-exceptions --ignore-crashes --ignore-timeouts --monitor-native-crashes 6000", t=900)
        say("monkey", seed, [l for l in o.splitlines() if "CRASH" in l or "NOT RESPONDING" in l or "injected" in l][:6]); dead(f"monkey {seed}")


def update():
    if not OLD: return
    adb("uninstall", PKG); install(OLD); start(); walk(MIN, seed=5); sh("input keyevent 3")
    install(NEW); time.sleep(3); dead("the update itself"); start(); dead("the first start after the update"); walk(MIN, seed=6)
    for _ in range(3): sh(f"am force-stop {PKG}"); start(); dead("another start")


def seed(path):
    """The saved state of a test (an older version's store) as this phone's own: syncs, reports, extra accounts, none signed in."""
    d = json.load(open(path)); d = d.get("store", d)
    d["settings"].update(appLock=False, onboardingDone=True)
    here = os.path.join(OUT, "store.json")
    json.dump(d, open(here, "w"))
    sh(f"am force-stop {PKG}"); adb("push", here, "/data/local/tmp/store.json")
    home = f"/data/user/0/{PKG}/files"
    say("seed", os.path.basename(path), sh(f"mkdir -p {home}; cp /data/local/tmp/store.json {home}/store.json; chown -R $(stat -c %u:%g /data/user/0/{PKG}) {home}; restorecon -R {home}; ls -l {home}").strip()[-300:])


def syncs():
    for name in ("store-2.4.6.json", "multi-2.4.6.json"):
        seed(os.path.join("android/core/src/test/resources/invisible", name)); start(); dead("the first start with " + name); shot("first"); walk(MIN * 1.5, seed=len(name))
    jobs()


def unreachable():
    """Connected, as far as the phone knows, and no name can be resolved: nothing outside is ever reached."""
    sh("settings put global private_dns_specifier dns.invalid; settings put global private_dns_mode hostname; cmd connectivity airplane-mode disable; svc wifi enable; svc data enable"); time.sleep(12)
    answer = sh("ping -c1 -W2 example.com").strip()
    say("network", answer[:80])
    if "PING" in answer: sh("cmd connectivity airplane-mode enable; svc wifi disable; svc data disable"); say("names still resolve: left out"); return
    sh(f"am force-stop {PKG}"); start(); dead("the first start with no answers"); walk(MIN * 2, seed=99); jobs()


adb("root"); time.sleep(3); adb("wait-for-device")
sh(f"setprop persist.sys.locale {TAG}; stop; sleep 2; start", t=90); time.sleep(8)
for _ in range(60):
    if sh("getprop init.svc.bootanim").strip() == "stopped" and "Physical" in sh("wm size"): break
    time.sleep(2)
sh("cmd connectivity airplane-mode enable; svc wifi disable; svc data disable")
sh("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0")
sh("settings put global hide_error_dialogs 1; settings put global show_first_crash_dialog 0; settings put secure immersive_mode_confirmations confirmed; svc power stayon true; input keyevent 82")
adb("logcat", "-G", "8M"); adb("logcat", "-b", "all", "-c")
say("Android", sh("getprop ro.build.version.release; getprop ro.build.version.sdk_full; getprop persist.sys.locale; getprop ro.build.fingerprint").split())
if "fresh" not in PHASES: install(NEW); start(); dead("the first start")
for n, b in (("fresh", fresh), ("shapes", shapes), ("kill", kill), ("jobs", jobs), ("memory", memory), ("monkey", monkey), ("update", update), ("syncs", syncs), ("unreachable", unreachable)): phase(n, b)
sees()
with open(os.path.join(OUT, "logcat.txt"), "w") as f: f.write(adb("logcat", "-d", "-b", "main,system,crash,events", t=180))
sh("true"); adb("pull", "/data/tombstones", os.path.join(OUT, "tombstones"))
os.path.exists(KEY) and os.remove(KEY)
say(len(bad), "bad")
with open(os.path.join(OUT, "bad.txt"), "w") as f:
    for w, d, s in bad: f.write(f"##### {w}: {d}\n{s}\n")
sys.exit(1 if bad else 0)
