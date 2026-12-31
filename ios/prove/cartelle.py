#!/usr/bin/env python3
"""The folders of the settings, chosen in a window as on the phone: cartelle.py <program> <packed files>
The made-up window gives the folder named in a file. Clone Hero's songs are read from it, a game's playlists are allowed in it."""
import http.client, json, os, re, subprocess, sys, tempfile, urllib.parse as u
program, files = os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])
top = tempfile.mkdtemp(); data, asked, songs = top + "/data", top + "/asked", top + "/My songs"; os.mkdir(data)
for n in (1, 2):
    os.makedirs("%s/Set/Song %d" % (songs, n)); open("%s/Set/Song %d/song.ini" % (songs, n), "w").write("[song]\nname = Made-up %d\nartist = Nobody\nalbum = None\nsong_length = 180000\n" % n)
wrong = []
def check(ok, what): print("ok   " if ok else "WRONG", what); ok or wrong.append(what)
class App:
    def __init__(self):
        self.p = subprocess.Popen([program, data, "en-US", "0", "http://127.0.0.1:9", "full"], env=dict(os.environ, TRACKHOP_FILES=files, TRACKHOP_FOLDER=asked), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        for l in self.p.stdout:
            if l.startswith("ENTRANCE"): break
        at = u.urlsplit(l.split()[1]); self.port, self.jar = at.port, {}; self.ask("GET", at.path + "?" + at.query)
    def ask(self, m, path, form=None):
        c = http.client.HTTPConnection("127.0.0.1", self.port, timeout=30)
        c.request(m, path, u.urlencode(form) if form is not None else None, {"Cookie": "; ".join("%s=%s" % x for x in self.jar.items()), "Origin": "http://127.0.0.1:%d" % self.port, "Content-Type": "application/x-www-form-urlencoded"})
        r = c.getresponse(); t = r.read().decode()
        for k, v in r.getheaders():
            if k.lower() == "set-cookie": n, _, x = v.split(";")[0].partition("="); self.jar[n] = x
        return r.status, (r.getheader("Location") or t)
    def end(self): self.p.stdin.close(); self.ask("GET", "/"); subprocess.run(["sleep", "6"]); self.p.terminate(); self.p.wait()
a = App()
for s in ("clonehero", "beatsaver", "beatsaber", "osu", "kodi"): a.ask("POST", "/connectors/add", {"service": s})
listed = re.findall(r'href="(/connectors/(?!add")[a-z_]+)"', a.ask("GET", "/connectors")[1]); print("     in the list:", listed)
page = a.ask("GET", "/connectors/clonehero")[1]
check('data-folder="choose"' in page and "Choose a folder" in page and 'placeholder="/songs"' not in page, "Clone Hero has a button to choose the folder, no path to type")
open(asked, "w").write(""); a.ask("POST", "/folder"); check(a.ask("GET", "/folder")[1] == "none", "a window closed without a choice")
open(asked, "w").write(songs); a.ask("POST", "/folder"); got = a.ask("GET", "/folder")[1]; check(got == "at " + songs, "the chosen folder comes back")
to = a.ask("POST", "/connectors/clonehero/clonehero-folder", {"folder": got[3:]})[1]; print("    ", to[:300])
check("err=" not in to and "My%20songs" in to.replace("+", "%20") and u.quote(top) not in to, "saved, and said by its name")
page = a.ask("GET", "/connectors/clonehero")[1]; check("<b>My songs</b>" in page and 'data-folder="stop"' in page, "the page shows its name and how to stop")
lists = a.ask("GET", "/playlists/clonehero")[1]; check("2 tracks" in lists, "its songs are read")
for at in listed:
    s = at.rsplit("/", 1)[1]
    if s == "clonehero": continue
    to = a.ask("POST", at + ("/kodi-folder" if s == "kodi" else "/games-folder"), {"folder": songs})[1]; check("err=" not in to and "ok=" in to, s + ": a folder to write to")
for path in ("/tools/wanted", "/tools/backup"): check('data-folder="choose"' in a.ask("GET", path)[1], path + " has the button")
a.end(); os.rename(songs, songs + ".moved")
a = App(); page = a.ask("GET", "/connectors/clonehero")[1]; check("<b>My songs.moved</b>" in page, "moved in the meantime: found again at the next start")
a.ask("POST", "/connectors/clonehero/clonehero-folder", {"folder": ""}); check("No folder chosen" in a.ask("GET", "/connectors/clonehero")[1], "stopped"); a.end()
print("folders: " + ("all as they should be" if not wrong else "%d WRONG" % len(wrong))); sys.exit(1 if wrong else 0)
