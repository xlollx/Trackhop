#!/usr/bin/env python3
"""Proof that NewPipe itself takes the file Trackhop's "Playlists for NewPipe" makes.

Run by .github/workflows/newpipe-import.yml inside an emulator (rooted image, airplane mode), for a
small and a large backup, everything in them invented:

  1. a database with playlists, history, subscriptions and the rest goes into NewPipe through its own
     Settings > Backup and restore > Import database, and comes out through its own Export database:
     that file is a real NewPipe export;
  2. Trackhop's own command (`trackhop newpipe`, against its server) adds File playlists to a copy;
  3. the copy goes into NewPipe the same way, with the system's file picker;
  4. NewPipe's database is taken from the phone and compared with the export's: every row that was
     there is there, with the same values; the new playlists have their songs in their order; SQLite
     finds nothing wrong. Then NewPipe's own screens are read: the playlists, and the songs in order.

Usage: newpipe-import.py <apk> <server's bin folder> <output folder>
       newpipe-import.py --without-phone <server's bin folder> <output folder>   (steps 2 and 4 alone)
"""
import csv, hashlib, json, os, re, shutil, sqlite3, subprocess, sys, time, urllib.request, zipfile
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SCHEMA = os.path.join(ROOT, "android/core/src/test/resources/newpipe/9.sql")
APP = "org.schabi.newpipe"
PORT = "18099"
NEW_ROWS_IN = {"streams", "playlists", "playlist_stream_join"}


def log(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


# ---------------------------------------------------------------- the invented backup

def video(i): return "vid%08d" % i
def url(v): return "https://www.youtube.com/watch?v=" + v


def make_backup(path, videos, lists):
    """A NewPipe database (its published schema) with something in every table, in a zip."""
    db = path + ".db"
    for f in (db, path):
        if os.path.exists(f): os.remove(f)
    c = sqlite3.connect(db)
    for line in open(SCHEMA, encoding="utf-8"):
        if line.strip() and not line.startswith("--"): c.execute(line)
    c.execute("PRAGMA user_version=9")
    c.executemany("INSERT INTO subscriptions (service_id,url,name,avatar_url,subscriber_count,description,notification_mode) VALUES (0,?,?,NULL,?,?,0)",
                  [("https://www.youtube.com/channel/UCinvented%04d" % i, "Invented channel %d" % i, 100 * i, "Nothing real: è, ü, 音" if i % 2 else None) for i in range(1, 7)])
    c.executemany("INSERT INTO search_history (creation_date,service_id,search) VALUES (?,0,?)", [(1700000000000 + i * 1000, "invented search %d" % i) for i in range(12)])
    c.executemany("INSERT INTO streams (service_id,url,title,stream_type,duration,uploader,uploader_url,thumbnail_url,view_count,textual_upload_date,upload_date,is_upload_date_approximation) "
                  "VALUES (0,?,?,'VIDEO_STREAM',?,?,?,?,?,?,?,?)",
                  [(url(video(i)), "Invented video %d%s" % (i, " – più lungo, 長い" if i % 7 == 0 else ""), 60 + i % 600, "Invented channel %d" % (i % 6 + 1),
                    "https://www.youtube.com/channel/UCinvented%04d" % (i % 6 + 1), "https://i.ytimg.com/vi/%s/hqdefault.jpg" % video(i), i * 13,
                    "2 years ago" if i % 3 else None, 1600000000000 + i if i % 3 else None, 1 if i % 3 else None) for i in range(1, videos + 1)])
    c.executemany("INSERT INTO stream_history VALUES (?,?,?)", [(i, 1700000000000 + i * 60000, 1 + i % 4) for i in range(1, videos + 1)])
    c.executemany("INSERT INTO stream_state VALUES (?,?)", [(i, 30000 + i) for i in range(1, videos + 1, 3)])
    for n, (name, ids) in enumerate(lists, 1):
        c.execute("INSERT INTO playlists (name,is_thumbnail_permanent,thumbnail_stream_id,display_index) VALUES (?,?,?,?)", (name, n % 2, ids[0], n))
        c.executemany("INSERT INTO playlist_stream_join VALUES (?,?,?)", [(n, s, i) for i, s in enumerate(ids)])
    c.execute("INSERT INTO remote_playlists (service_id,name,url,thumbnail_url,uploader,display_index,stream_count) VALUES (0,'Invented remote list','https://www.youtube.com/playlist?list=PLinvented0001',NULL,'Invented channel 1',0,33)")
    c.execute("INSERT INTO feed_group (name,icon_id,sort_order) VALUES ('Invented group',3,0)")
    c.executemany("INSERT INTO feed_group_subscription_join VALUES (1,?)", [(1,), (4,)])
    c.executemany("INSERT INTO feed VALUES (?,?)", [(i, i % 6 + 1) for i in range(1, 30)])
    c.executemany("INSERT INTO feed_last_updated VALUES (?,?)", [(i, 1700000000 + i) for i in range(1, 7)])
    c.commit(); c.close()
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z: z.write(db, "newpipe.db")


# ---------------------------------------------------------------- Trackhop

class Trackhop:
    """The server on a folder of its own, and the `trackhop` command beside it."""

    def __init__(self, bin_dir, data):
        self.bin, self.data, self.process = bin_dir, data, None
        os.makedirs(os.path.join(data, "csv"))
        self.env = dict(os.environ, SONGPORT_DATA=data, SONGPORT_PORT=PORT)

    def start(self):
        self.process = subprocess.Popen([os.path.join(self.bin, "songport-server")], env=self.env, stdout=open(self.data + ".log", "a"), stderr=subprocess.STDOUT)
        for _ in range(60):
            try:
                with urllib.request.build_opener(urllib.request.ProxyHandler({})).open("http://127.0.0.1:%s/health" % PORT, timeout=2) as r:
                    if r.read().strip() == b"ok": return
            except OSError: time.sleep(1)
        raise SystemExit("Trackhop did not start: " + open(self.data + ".log").read()[-2000:])

    def stop(self):
        self.process.terminate(); self.process.wait(30)

    def run(self, *args):
        p = subprocess.run([os.path.join(self.bin, "trackhop"), *args], env=self.env, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        if p.returncode: raise SystemExit("trackhop %s: %d\n%s\n%s" % (args, p.returncode, p.stdout[-2000:], p.stderr[-2000:]))
        return p.stdout

    def playlists(self, lists):
        """File playlists, and what a sync or a search would have found on YouTube for each song: no network here."""
        for name, songs in lists:
            with open(os.path.join(self.data, "csv", name + ".csv"), "w", encoding="utf-8", newline="") as f:
                w = csv.writer(f); w.writerow(["title", "artist"]); w.writerows([(t, a) for t, a, _ in songs])
        self.start()
        ids = {}
        for name, songs in lists:
            tracks = json.loads(self.run("tracks", "csv", name, "--json"))
            tracks = tracks if isinstance(tracks, list) else tracks["tracks"]
            if len(tracks) != len(songs): raise SystemExit("%s: %d tracks of %d" % (name, len(tracks), len(songs)))
            for t, (title, _, v) in zip(tracks, songs):
                if t["title"] != title: raise SystemExit("another order: %s, %s" % (t["title"], title))
                ids["csv:%s>youtube" % t["id"]] = v
        self.stop()
        store = os.path.join(self.data, "store.json")
        d = json.load(open(store, encoding="utf-8")) if os.path.exists(store) else {}
        d.setdefault("matchCache", {}).update(ids)
        json.dump(d, open(store, "w", encoding="utf-8"))
        if os.path.exists(store + ".bak"): os.remove(store + ".bak")
        self.start()


# ---------------------------------------------------------------- the comparison

def rows(c, table, columns): return [tuple(r) for r in c.execute("SELECT %s FROM `%s`" % (",".join("`%s`" % x for x in columns), table))]


def compare(before, after, added, say):
    """[after] has all [before] had, as it was, and [added] (name in NewPipe, videos in order); a list of what is wrong."""
    wrong = []
    a, b = sqlite3.connect(before), sqlite3.connect(after)
    for what in ("integrity_check", "foreign_key_check"):
        r = [x for x in b.execute("PRAGMA " + what)]
        if r not in ([("ok",)], []): wrong.append("%s: %s" % (what, r[:5]))
    for q in ("PRAGMA user_version", "SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name<>'android_metadata' ORDER BY type,name"):
        if a.execute(q).fetchall() != b.execute(q).fetchall(): wrong.append("not the same: " + q)
    for (t,) in a.execute("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name<>'android_metadata' ORDER BY name").fetchall():
        columns = [x[1] for x in a.execute("PRAGMA table_info(`%s`)" % t)]
        old, new = rows(a, t, columns), rows(b, t, columns)
        lost, more = set(old) - set(new), set(new) - set(old)
        say("  %-32s %6d rows, %6d after: %d lost, %d new" % (t, len(old), len(new), len(lost), len(more)))
        if lost: wrong.append("%s: %d rows changed or lost, such as %s" % (t, len(lost), sorted(lost, key=str)[:2]))
        if more and t not in NEW_ROWS_IN: wrong.append("%s: %d rows nobody asked for" % (t, len(more)))
        if t == "playlists" and len(more) != len(added): wrong.append("%d new playlists, not %d" % (len(more), len(added)))
    for name, videos in added:
        got = [r[0] for r in b.execute("SELECT s.url FROM playlists p JOIN playlist_stream_join j ON j.playlist_id=p.uid JOIN streams s ON s.uid=j.stream_id WHERE p.name=? ORDER BY p.uid, j.join_index", (name,))]
        say("  playlist %r: %d songs, %s" % (name, len(got), "in their order" if got == [url(v) for v in videos] else "NOT AS ASKED"))
        if got != [url(v) for v in videos]: wrong.append("%r has %d songs, or another order: %s" % (name, len(got), got[:5]))
    a.close(); b.close()
    return wrong


def unzip_db(zipped, to):
    with zipfile.ZipFile(zipped) as z:
        open(to, "wb").write(z.read("newpipe.db"))
        return {n: hashlib.sha256(z.read(n)).hexdigest() for n in z.namelist() if n != "newpipe.db"}


# ---------------------------------------------------------------- the phone

class Phone:
    def __init__(self, out): self.out, self.n = out, 0

    def adb(self, *a, check=True, binary=False, timeout=180):
        p = subprocess.run(["adb", *a], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        if check and p.returncode: raise RuntimeError("adb %s: %s" % (" ".join(a), p.stdout.decode(errors="replace")[-600:]))
        return p.stdout if binary else p.stdout.decode(errors="replace")

    def sh(self, cmd, **k): return self.adb("shell", cmd, **k)

    def picture(self, name):
        self.n += 1
        p = subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=subprocess.PIPE, timeout=60)
        open(os.path.join(self.out, "%02d-%s.png" % (self.n, name)), "wb").write(p.stdout)

    def nodes(self):
        """What is on the screen, as UiAutomator reads it: (text, description, id without the package, middle, node)."""
        for _ in range(8):
            said = self.sh("rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml", check=False)
            x = subprocess.run(["adb", "exec-out", "cat", "/sdcard/w.xml"], stdout=subprocess.PIPE, timeout=60).stdout
            try: root = ET.fromstring(x.decode("utf-8", "replace"))
            except ET.ParseError: log("  no reading of the screen:", said.strip()[-120:]); time.sleep(2); continue
            out = []
            for e in root.iter("node"):
                b = [int(v) for v in re.findall(r"-?\d+", e.get("bounds", ""))]
                if len(b) == 4 and b[2] > b[0] and b[3] > b[1]:
                    out.append((e.get("text", ""), e.get("content-desc", ""), e.get("resource-id", "").split("/")[-1], ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2), e))
            return out
        raise RuntimeError("the screen cannot be read")

    def find(self, *wanted):
        """The first node whose text, description or id is one of [wanted] (upper or lower case)."""
        w = [x.lower() for x in wanted]; now = self.nodes()
        for k in w:
            for n in now:
                if k in (n[0].lower(), n[1].lower(), n[2].lower()): return n
        return None

    def tap(self, *wanted, wait=30, scroll=False):
        end = time.time() + wait
        while time.time() < end:
            n = self.find(*wanted)
            if n:
                self.sh("input tap %d %d" % n[3]); time.sleep(1.2); return n
            if scroll: self.swipe()
            time.sleep(0.7)
        raise RuntimeError("not on the screen: %s; there is: %s" % (wanted, [x[0] or x[1] for x in self.nodes() if x[0] or x[1]][:60]))

    def swipe(self): self.sh("input swipe 540 1700 540 900 700"); time.sleep(0.8)

    def calm(self, seconds=6):
        """Answers what NewPipe asks at its start: its call to keep Android open, and whether to look for updates (no: there is no network)."""
        end = time.time() + seconds
        while time.time() < end:
            texts = {n[0].lower() for n in self.nodes()}
            if "keep android open" in texts: self.tap("ok")
            elif "check for updates" in texts and "no" in texts: self.tap("no")
            elif any("isn't responding" in t for t in texts): self.tap("wait")
            else: time.sleep(1); continue
            end = time.time() + seconds

    def launch(self):
        self.sh("am start -W -n %s/.MainActivity" % APP); time.sleep(3); self.calm()

    def settings(self):
        self.sh("am force-stop " + APP); self.launch()
        self.tap("Open Drawer"); self.tap("Settings", scroll=True); self.tap("Backup and restore", scroll=True)

    def import_file(self, local, settings_too, name):
        """Import database, the file chosen in the system's own picker."""
        file = os.path.basename(local)
        self.adb("push", local, "/sdcard/Download/" + file)
        self.sh("content call --uri content://media --method scan_volume --arg external_primary", check=False); time.sleep(2)
        self.settings(); self.picture(name + "-settings")
        self.tap("Import database"); time.sleep(2)
        if not self.find(file):
            self.tap("Show roots"); self.tap("Downloads"); time.sleep(1.5)
        self.picture(name + "-picker")
        self.tap(file, scroll=True); time.sleep(1.5)
        if not self.find("This will override your current setup."): raise RuntimeError("NewPipe does not ask before it imports")
        self.picture(name + "-asks"); pid = self.sh("pidof " + APP, check=False).strip()
        self.tap("ok")
        # A backup with settings: whether to take those too. NewPipe then starts again by itself.
        end = time.time() + 90
        while time.time() < end:
            now = {n[0].lower() for n in self.nodes()}
            if "do you want to also import settings?" in now:
                self.picture(name + "-asks-settings"); self.tap("ok" if settings_too else "cancel"); time.sleep(3); break
            # Started again: imported. Its first page then says "Network error", which is no refusal.
            if self.sh("pidof " + APP, check=False).strip() not in ("", pid): break
            if any("could not import" in t or "no valid zip" in t or "went wrong" in t for t in now):
                self.picture(name + "-refused"); raise RuntimeError("NewPipe refuses it: %s" % sorted(now))
            time.sleep(1)
        time.sleep(4); self.calm(); self.picture(name + "-imported")
        if "MainActivity" not in self.sh("dumpsys activity activities | grep -m1 -i ResumedActivity", check=False): raise RuntimeError("NewPipe did not start again")

    def export_file(self, to, name):
        self.sh("rm -f /sdcard/Download/NewPipeData-*.zip"); self.settings()
        self.tap("Export database"); time.sleep(2); self.picture(name + "-export-picker")
        if self.find("Show roots") and not self.find("Downloads"): self.tap("Show roots"); self.tap("Downloads"); time.sleep(1)
        self.tap("save"); time.sleep(5)
        made = self.sh("ls /sdcard/Download/ | grep NewPipeData", check=False).split()
        if not made: self.picture(name + "-no-export"); raise RuntimeError("NewPipe exported nothing")
        self.adb("pull", "/sdcard/Download/" + made[0], to)

    def database(self, to):
        """NewPipe's own database as it is on the phone, with what its log still holds."""
        self.sh("am force-stop " + APP); time.sleep(1)
        shutil.rmtree(to, ignore_errors=True)
        self.adb("pull", "/data/data/%s/databases" % APP, to)
        db = os.path.join(to, "newpipe.db"); c = sqlite3.connect(db); c.execute("PRAGMA wal_checkpoint(TRUNCATE)"); c.close()
        return db

    def read_list(self, item, most):
        """The texts of [item], from the top down, over as many screens as it takes to have [most]."""
        got = []
        for _ in range(12):
            now = [n[0] for n in self.nodes() if n[2] == item]
            # The end of what is known and the start of this screen are the same rows.
            k = next((k for k in range(min(len(now), len(got)), 0, -1) if got[-k:] == now[:k]), 0)
            got += now[k:]
            if len(got) >= most or (k and k == len(now)): break
            self.sh("input swipe 540 1700 540 1100 900"); time.sleep(1)
        return got


# ---------------------------------------------------------------- the two cases

def cases():
    def songs(n, own, first):
        """[n] songs in an order that is not that of their numbers; every [own]th is a video NewPipe already has."""
        return [("Invented song %s%05d" % (first, i), "Invented band %d" % (i % 9), video(3 * i + 1) if i % own == 0 else "%snw%07d" % (first, i)) for i in sorted(range(1, n + 1), key=lambda i: (i * 7919) % 10007)]
    small = [("Road trip", songs(14, 4, "aa")), ("Città d'estate", songs(5, 3, "bb"))]
    large = [("Big road trip", songs(2500, 5, "cc")), ("Mine", songs(300, 6, "dd"))]
    return [
        ("small", 60, [("Mine", [5, 3, 9, 1]), ("Café, 朝の歌", list(range(20, 45))), ("One", [60])], small, {}, True),
        ("large", 9000, [("Mine", list(range(400, 0, -1))), ("All of them", list(range(1, 9001, 3)))], large, {"Mine": "Mine (2)"}, False),
    ]


def main():
    alone = sys.argv[1] == "--without-phone"
    apk, bin_dir, out = sys.argv[1:4]
    os.makedirs(out, exist_ok=True)
    work = os.path.join(out, "files"); shutil.rmtree(work, ignore_errors=True); os.makedirs(work)
    report = []
    def say(s): log(s); report.append(s)
    phone = None if alone else Phone(out)
    failed = []
    if phone:
        phone.adb("root"); time.sleep(4); phone.adb("wait-for-device")
        phone.sh("settings put global hide_error_dialogs 1"); phone.sh("cmd connectivity airplane-mode enable", check=False)
        phone.sh("svc wifi disable", check=False); phone.sh("svc data disable", check=False)
        phone.adb("install", "-r", apk); phone.sh("pm grant %s android.permission.POST_NOTIFICATIONS" % APP, check=False)
        say(re.search(r"versionName=\S+", phone.sh("dumpsys package " + APP)).group(0) + ", Android " + phone.sh("getprop ro.build.version.release").strip())
    for name, videos, lists, ours, renamed, settings_too in cases():
        try:
            say("== %s: %d videos, %d playlists in NewPipe; %s to add" % (name, videos, len(lists), ", ".join("%r (%d)" % (n, len(s)) for n, s in ours)))
            invented, export = os.path.join(work, name + "-invented.zip"), os.path.join(work, name + "-export.zip")
            make_backup(invented, videos, lists)
            if phone:
                phone.import_file(invented, False, name + "-0-invented"); phone.export_file(export, name + "-1")
            else: shutil.copy(invented, export)
            others = unzip_db(export, os.path.join(work, name + "-export.db"))
            say("NewPipe's export: %d bytes, with %s" % (os.path.getsize(export), ", ".join(sorted(others)) or "nothing else"))
            say("the invented backup against NewPipe's export of it:")
            wrong = compare(invented + ".db", os.path.join(work, name + "-export.db"), [], say)
            hash_before = hashlib.sha256(open(export, "rb").read()).hexdigest()

            t = Trackhop(bin_dir, os.path.join(work, name + "-trackhop")); t.playlists(ours)
            made = os.path.join(work, name + "-Trackhop.zip")
            say(t.run("newpipe", export, "csv", *[n for n, _ in ours], "--save-as", made).strip()); t.stop()
            if hashlib.sha256(open(export, "rb").read()).hexdigest() != hash_before: wrong.append("the export was changed")
            if unzip_db(made, os.path.join(work, name + "-made.db")) != others: wrong.append("the other files of the zip are not the same")
            added = [(renamed.get(n, n), [v for _, _, v in s]) for n, s in ours]
            if phone:
                phone.import_file(made, settings_too, name + "-2-ours")
                db = phone.database(os.path.join(work, name + "-phone"))
            else: db = os.path.join(work, name + "-made.db")
            say("NewPipe's export against its database after our file:")
            wrong += compare(os.path.join(work, name + "-export.db"), db, added, say)

            if phone:
                phone.launch(); phone.tap("Bookmarked Playlists"); time.sleep(2); phone.picture(name + "-3-playlists")
                seen = phone.read_list("itemTitleView", len(lists) + len(ours) + 1)
                say("on NewPipe's screen: %s" % seen)
                for n in [n for n, _ in lists] + [n for n, _ in added] + ["Invented remote list"]:
                    if n not in seen: wrong.append("NewPipe's list of playlists lacks %r" % n)
                for (n, songs), (shown, _) in zip(ours, added):
                    phone.sh("am force-stop " + APP); phone.launch(); phone.tap("Bookmarked Playlists"); phone.tap(shown, scroll=True); time.sleep(3)
                    phone.picture("%s-4-%s" % (name, re.sub(r"\W+", "-", shown)))
                    want = [t for t, _, v in songs]
                    # A video NewPipe had keeps the title it had there.
                    want = ["Invented video %d%s" % (int(v[3:]), " – più lungo, 長い" if int(v[3:]) % 7 == 0 else "") if v.startswith("vid") else t for t, _, v in songs]
                    got = phone.read_list("itemVideoTitleView", min(len(want), 20))
                    ok = len(got) >= min(len(want), 20) and got == want[:len(got)]
                    say("%r on its screen: the first %d songs %s" % (shown, len(got), "in their order" if ok else "NOT AS ASKED: %s, not %s" % (got[:20], want[:20])))
                    if not ok: wrong.append("%r on the screen" % shown)
                say("NewPipe's database after its own screens were used:")
                c = sqlite3.connect(phone.database(os.path.join(work, name + "-phone-after"))); r = c.execute("PRAGMA integrity_check").fetchall(); c.close()
                say("  integrity_check: %s" % r)
                if r != [("ok",)]: wrong.append("the database after use: %s" % r[:3])
            for w in wrong: say("WRONG: " + w)
            say("%s: %s" % (name, "FAILED" if wrong else "ok"))
            if wrong: failed.append(name)
        except Exception as e:
            import traceback; traceback.print_exc()
            say("%s: FAILED, %s" % (name, e)); failed.append(name)
            if phone:
                try:
                    phone.picture(name + "-failed")
                    subprocess.run("adb exec-out cat /sdcard/w.xml > '%s'" % os.path.join(out, name + "-failed.xml"), shell=True)
                    subprocess.run("adb logcat -d -t 3000 > '%s'" % os.path.join(out, name + "-logcat.txt"), shell=True, timeout=60)
                except Exception as e2: log("no picture:", e2)
            subprocess.run(["pkill", "-f", "songport-server"])
    open(os.path.join(out, "report.txt"), "w", encoding="utf-8").write("\n".join(report) + "\n")
    sys.exit(1 if failed else 0)


if __name__ == "__main__": main()
