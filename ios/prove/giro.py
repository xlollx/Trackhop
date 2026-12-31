#!/usr/bin/env python3
"""The app's folder made ready for the tour of its newer pages (WholeUITests.testTour): giro.py <folder of the app's data>. Everything
in it is invented, but for the songs the made-up TIDAL has. A list of listens to choose in iOS's window of files goes to the app's place in Files."""
import json, os, sys, time
d = sys.argv[1]; now = int(time.time() * 1000); day = 86400000
for x in ("/csv", "/kv"): os.makedirs(d + x, exist_ok=True)
head = "Title,Artist,Album,Duration\n"
lists = {"Small list": "Karma Police,Radiohead,,4:21\nNo Surprises,Radiohead,,3:49\n", "Morning mix": "First light,Paper Owls,,3:01\n", "Evening mix": "Last light,Tall Grass,,3:02\n",
         "Found songs": "Glass rain,Velvet Echoes,,2:58\nNorth road,Paper Owls,,3:11\nSlow river,Northlight,,3:20\nTin roof,Tall Grass,,2:41\n"}
for n, rows in lists.items(): open("%s/csv/%s.csv" % (d, n), "w").write(head + rows)
f = d + "/store.json"; s = json.load(open(f)); g = s.setdefault("settings", {}); g["appLock"] = False
ref = lambda p, i, n: {"provider": p, "playlistId": i, "playlistName": n}
s["jobs"] = [{"id": "small", "name": "Small list", "source": ref("csv", "Small list", "Small list"), "target": ref("tidal", "pl-2", "Quiet evening")}]
g["fileFolders"] = {"Morning mix": ["On the road"], "Evening mix": ["On the road", "Nights"]}
g["aiListAt"] = now
json.dump({"updated": "2099-01-01", "artists": [{"spotify": "id1", "name": "Velvet Echoes", "src": ["cennoxx"]}, {"spotify": "id5", "name": "Northlight", "src": ["cennoxx"]}]}, open(d + "/ai-artists.json", "w"))
# The page of the playlists' news, with one thing of each kind.
t = lambda i, title, artist, **more: dict({"id": i, "title": title, "artists": [artist]}, **more)
e = lambda i, kind, **more: dict({"id": i, "kind": kind, "provider": "tidal", "playlistId": "pl-1", "name": "Road trip", "at": now - 3600000}, **more)
json.dump({"entries": [
    e("n1", "AGAIN", pairs=[{"was": t("103", "Tin roof", "Tall Grass"), "now": t("103", "Tin roof", "Tall Grass"), "index": 1}, {"was": t("104", "North road", "Paper Owls"), "now": t("105", "North road (Remastered)", "Paper Owls", album="Roads"), "index": 2}]),
    e("n2", "WATCHED", came=[t("201", "First light", "Paper Owls")], went=[t("202", "Last light", "Tall Grass")]),
    e("n3", "SWAPPED", pairs=[{"was": t("203", "Slow river", "Paper Owls"), "now": t("204", "Slow river (Live)", "Paper Owls"), "index": 3}]),
    e("n4", "GONE", went=[t("205", "Glass rain", "Tall Grass")])]}, open(d + "/playlist-notices.json", "w"))
# A Hopback of last month, with what it was made of: songs can be left out of it.
songs = [("Tin roof", "Tall Grass", 40), ("North road", "Paper Owls", 39), ("First light", "Paper Owls", 38), ("Last light", "Tall Grass", 37), ("Slow river", "Open Windows", 36)]
artists = [("Paper Owls", 77), ("Tall Grass", 77), ("Open Windows", 36)]
s["wrapped"] = [{"id": "tour", "madeAt": now, "year": 2026, "trackCount": 5, "artistCount": 3, "period": "month", "plays": 1234, "playsExact": True, "countsExact": True, "playsBefore": 1100, "topArtistBefore": "Someone Else",
                 "topArtists": [{"name": n, "tracks": 0, "plays": p} for n, p in artists], "topTracks": [{"title": a, "artist": b, "plays": p} for a, b, p in songs],
                 "services": [{"serviceId": "lastfm", "name": "Last.fm", "color": 4292153431}], "discovery": "Open Windows", "discoveries": ["Open Windows"]}]
kept = [{"id": "tour", "songs": [{"t": a, "a": [b], "p": p} for a, b, p in songs], "artists": [{"n": n, "p": p, "h": n != "Open Windows"} for n, p in artists], "told": True, "tracks": 5, "names": 3, "plays": 1234, "exact": True, "counts": True, "before": 1100, "top": "Someone Else"}]
json.dump({"songs": json.dumps(kept)}, open(d + "/kv/hopbacksongs.json", "w"))
json.dump(s, open(f, "w"))
# Updated from the release before: the sheet of what is new, once.
u = d + "/kv/ui.json"; ui = json.load(open(u)) if os.path.exists(u) else {}; ui["whatsNew"] = "2.5"; json.dump(ui, open(u, "w"))
# Listens as a service exports them, one a day.
stamp = lambda ms: time.strftime("%Y-%m-%d %H:%M", time.gmtime(ms / 1000))
plays = [{"endTime": stamp(now - k * day), "artistName": songs[k % 5][1], "trackName": songs[k % 5][0], "msPlayed": 180000} for k in range(1, 400)]
json.dump(plays, open(d + "/../../../Documents/StreamingHistory0.json", "w"))
