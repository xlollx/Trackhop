#!/usr/bin/env python3
"""
Writes the do-it-yourself connector's test cases that come from the connectors Trackhop has: what a service's own pages ask and are
answered while a user opens their playlists, then one of them. The shapes are those of the contract tests (android/bridge, android/ytm,
android/core), filled with the invented songs of songs.tsv; no value was ever a real one. Around the right call each case has the others
a page makes: recommendations, similar songs, menus.

The truth is what the hand-written connector reads from the same answers: DiyCasesTest in each of the three modules plays a case to the
real connector and fails when it asks for something else or reads something else.

    python3 make_cases.py [name...]     (writes ../resources/diyfind/cases/<name>.json)
"""
import base64, hashlib, json, os, random, sys, urllib.parse as U

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "resources", "diyfind")
SONGS = [l.rstrip("\n").split("\t") for l in open(os.path.join(OUT, "songs.tsv"), encoding="utf-8") if not l.startswith("#")]
NAMES = ["Road trip", "Sunday slow", "Gym, no excuses", "Kitchen radio", "2019", "For Marta", "Piano & rain", "Night bus", "Tutto il resto", "Covers I like",
         "Festa in terrazza", "Songs without words", "Under 3 minutes", "Old phone", "Study 25/5", "日曜日", "Demos", "Loud"]
B62 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"


class Song:
    def __init__(self, row, i):
        self.title, self.artist, self.second, self.album, sec, self.isrc = row
        self.sec, self.i = int(sec), i
        self.ms = self.sec * 1000 + (i * 137) % 1000
        self.artists = [self.artist] + ([self.second] if self.second else [])


CATALOGUE = [Song(r, i) for i, r in enumerate(SONGS)]


class Case:
    def __init__(self, name, kind):
        self.name, self.kind, self.calls, self.r = name, kind, [], random.Random(name)
        self.playlists, self.tracks, self.opened, self.step = [], [], "", "PLAYLISTS"
        self.page, self.headers, self.expected = None, [], None
        self.mix = CATALOGUE[:]
        self.r.shuffle(self.mix)

    def songs(self, n, at=0): return [self.mix[(at + k) % len(self.mix)] for k in range(n)]
    def others(self, n, at=0): return [self.mix[-1 - ((at + k) % len(self.mix))] for k in range(n)]
    def code(self, n, abc=B62): return "".join(self.r.choice(abc) for _ in range(n))
    def num(self, digits): return self.r.randrange(10 ** (digits - 1), 10 ** digits)
    def hex(self, n): return self.code(n, "0123456789abcdef")
    def uuid(self): return "-".join(self.hex(k) for k in (8, 4, 4, 4, 12))

    def ask(self, url, answer, method="GET", body=None, form=None, headers=None, type="application/json; charset=utf-8", status=200, connector=False):
        """[connector]: the hand-written connector makes this very call."""
        if form is not None: body = U.urlencode(form)
        elif body is not None and not isinstance(body, str): body = json.dumps(body, ensure_ascii=False, separators=(",", ":"))
        names = list(headers if headers is not None else self.headers)
        if body is not None: names.append("content-type")
        self.calls.append(dict(step=self.step, method=method, url=url, headers=names, body=body, status=status, type=type,
                               answer=answer if isinstance(answer, str) else json.dumps(answer, ensure_ascii=False, separators=(",", ":")), page=self.page, connector=connector))

    def truth(self, ids, songs, album=True):
        self.tracks = [dict(id=str(i), title=s.title, artists=s.artists, sec=s.sec) for i, s in zip(ids, songs)]

    def write(self, **more):
        d = dict(service=self.name, kind=self.kind, expected=self.expected, opened=self.opened, playlists=self.playlists, tracks=self.tracks, **more, calls=self.calls)
        text = json.dumps(d, ensure_ascii=False, indent=None, separators=(",", ":"))
        text = text.replace('{"step":', '\n{"step":')
        os.makedirs(os.path.join(OUT, "cases"), exist_ok=True)
        open(os.path.join(OUT, "cases", self.name + ".json"), "w", encoding="utf-8").write(text + "\n")
        print(f"{self.name}: {len(self.calls)} calls, {len(self.playlists)} playlists, {len(self.tracks)} songs, {len(text) // 1024} KB")


def q(d): return U.urlencode(d)
CASES = {}
def case(kind):
    def f(fn): CASES[fn.__name__.replace("_", "-")] = (kind, fn); return fn
    return f


FLAGS = lambda c: {"flags": [{"key": f"web_{w}", "enabled": c.r.random() < .5, "variant": c.r.choice(["control", "a", "b"])} for w in ("new_player", "lyrics_card", "left_nav", "queue_v2", "dark_mode", "ads_slot")]}


@case("GraphQL")
def spotify_web(c):
    c.headers = ["authorization", "client-token", "app-platform", "spotify-app-version", "accept", "origin", "referer"]
    api = "https://api-partner.spotify.com/pathfinder/v1/query"
    def gql(op, v, answer, connector=False):
        ext = {"persistedQuery": {"version": 1, "sha256Hash": hashlib.sha256(op.encode()).hexdigest()}}
        c.ask(api, answer, "POST", {"variables": v, "operationName": op, "extensions": ext}, connector=connector)
    lists = [(c.code(22), n) for n in NAMES[:12]]
    c.page = "https://open.spotify.com/collection/playlists"
    def pl(i, n, owner="spuser", who="Me"): return {"__typename": "PlaylistResponseWrapper", "_uri": f"spotify:playlist:{i}", "data": {"__typename": "Playlist", "uri": f"spotify:playlist:{i}", "name": n, "description": "", "images": {"items": [{"sources": [{"url": "https://i.scdn.co/image/ab67616d0000b273" + c.hex(24)}]}]}, "ownerV2": {"data": {"__typename": "User", "name": who, "username": owner, "uri": f"spotify:user:{owner}"}}}}
    picks = [(c.code(22), n) for n in ("Daily Mix 1", "Daily Mix 2", "Discover Weekly", "Release Radar", "Chill Hits", "Rock Classics")]
    gql("home", {"timeZone": "Europe/Rome", "sectionItemsLimit": 10}, {"data": {"home": {"greeting": {"text": "Good evening"}, "sectionContainer": {"sections": {"totalCount": 1, "items": [{"data": {"title": {"text": "Made for you"}}, "sectionItems": {"totalCount": 6, "items": [{"uri": f"spotify:playlist:{i}", "content": pl(i, n, "spotify", "Spotify")} for i, n in picks]}}]}}}}})
    gql("libraryV3", {"filters": ["Playlists"], "order": None, "textFilter": "", "features": ["LIKED_SONGS", "YOUR_EPISODES", "PRERELEASES"], "limit": 50, "offset": 0, "flatten": True, "expandedFolders": [], "folderUri": None, "includeFoldersWhenFlattening": False},
        {"data": {"me": {"libraryV3": {"__typename": "LibraryPage", "totalCount": 12, "items": [{"addedAt": {"isoString": "2024-03-0%dT10:00:00Z" % (k % 9 + 1)}, "depth": 0, "item": pl(i, n)} for k, (i, n) in enumerate(lists)]}}}}, connector=True)
    c.playlists = [dict(id=i, name=n) for i, n in lists]
    c.step, c.opened = "PLAYLIST", lists[3][0]
    c.page = "https://open.spotify.com/playlist/" + c.opened
    songs = c.songs(118); ids = [c.code(22) for _ in songs]
    def tr(i, s, uid=None): return {"_uri": f"spotify:track:{i}", "data": {"__typename": "Track", "uri": f"spotify:track:{i}", "name": s.title, "trackDuration": {"totalMilliseconds": s.ms}, "artists": {"items": [{"uri": "spotify:artist:" + hashlib.md5(a.encode()).hexdigest()[:22], "profile": {"name": a}} for a in s.artists]}, "albumOfTrack": {"uri": "spotify:album:" + c.code(22), "name": s.album}, "playability": {"playable": True}, "contentRating": {"label": "NONE"}, "playcount": str(c.num(6))}}
    for o in (0, 100):
        gql("fetchPlaylist", {"uri": "spotify:playlist:" + c.opened, "offset": o, "limit": 100, "enableWatchFeedEntrypoint": False},
            {"data": {"playlistV2": {"__typename": "Playlist", "uri": "spotify:playlist:" + c.opened, "name": lists[3][1], "content": {"__typename": "PlaylistItemsPage", "totalCount": 118, "items": [{"uid": c.hex(20), "addedAt": {"isoString": "2024-01-0%dT00:00:00Z" % (k % 9 + 1)}, "itemV2": tr(ids[k], songs[k])} for k in range(o, min(o + 100, 118))]}}}}, connector=True)
        if o == 0:
            gql("queryRecommendedTracks", {"uri": "spotify:playlist:" + c.opened, "limit": 10}, {"data": {"playlistV2": {"recommendedTracks": {"items": [{"itemV2": tr(c.code(22), s)} for s in c.others(10)]}}}})
    c.truth(ids, songs)


@case("JSON")
def deezer_web(c):
    c.headers = ["accept", "origin", "x-deezer-user"]
    tok = c.code(32)
    def gw(m, body, results, connector=False): c.ask("https://www.deezer.com/ajax/gw-light.php?" + q(dict(method=m, input=3, api_version="1.0", api_token=tok)), {"error": [], "results": results}, "POST", body, connector=connector)
    c.page = "https://www.deezer.com/en/profile/1234567/playlists"
    lists = [(str(c.num(10)), n, c.r.randrange(3, 90)) for n in NAMES[:11]]
    songs = c.songs(64); ids = [str(c.num(9)) for _ in songs]
    lists[2] = (lists[2][0], lists[2][1], 64)
    gw("page.get", {"PAGE": "home", "VERSION": "2.5"}, {"sections": [{"title": "Playlists you'll love", "items": [{"type": "playlist", "id": str(c.num(8)), "title": n, "data": {"PLAYLIST_ID": str(c.num(8)), "TITLE": n, "NB_SONG": 50, "PARENT_USERNAME": "Deezer Editors", "PARENT_USER_ID": "2", "__TYPE__": "playlist"}} for n in ("Fresh rock", "Pop classics", "Deep focus", "80s hits")]}]})
    gw("deezer.pageProfile", {"USER_ID": "1234567", "tab": "playlists", "nb": 2000}, {"DATA": {"USER": {"USER_ID": "1234567", "BLOG_NAME": "dzuser"}}, "TAB": {"playlists": {"data": [{"PLAYLIST_ID": i, "TITLE": n, "TYPE": "0", "STATUS": "1", "PARENT_USER_ID": "1234567", "PARENT_USERNAME": "dzuser", "PLAYLIST_PICTURE": c.hex(32), "PICTURE_TYPE": "cover", "NB_SONG": k, "DATE_ADD": "2023-05-0%d 10:00:00" % (k % 9 + 1), "__TYPE__": "playlist"} for i, n, k in lists], "count": 11, "total": 11}}}, connector=True)
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened = "PLAYLIST", lists[2][0]
    c.page = "https://www.deezer.com/en/playlist/" + c.opened
    def sng(i, s): return {"SNG_ID": i, "SNG_TITLE": s.title, "VERSION": "", "ART_ID": str(int(hashlib.md5(s.artist.encode()).hexdigest()[:6], 16)), "ART_NAME": s.artist, "ARTISTS": [{"ART_ID": "27", "ART_NAME": a, "__TYPE__": "artist"} for a in s.artists], "ALB_ID": str(c.num(8)), "ALB_TITLE": s.album, "ALB_PICTURE": c.hex(32), "DURATION": str(s.sec), "ISRC": s.isrc, "EXPLICIT_LYRICS": "0", "RANK_SNG": str(c.num(6)), "TRACK_TOKEN": c.code(40), "DATE_ADD": 1700000000 + s.i, "__TYPE__": "song"}
    rel = {"data": [{"PLAYLIST_ID": str(c.num(8)), "TITLE": n, "NB_SONG": 40, "PARENT_USERNAME": "Deezer Editors", "__TYPE__": "playlist"} for n in ("More of this", "Rainy day", "Indie now")], "total": 3}
    gw("deezer.pagePlaylist", {"PLAYLIST_ID": c.opened, "lang": "en", "nb": 0, "start": 0, "tab": 0, "tags": True, "header": True}, {"DATA": {"PLAYLIST_ID": c.opened, "TITLE": lists[2][1], "NB_SONG": 64, "PARENT_USER_ID": "1234567", "CHECKSUM": c.hex(32)}, "SONGS": {"data": [], "count": 0, "total": 64}, "RELATED_PLAYLISTS": rel})
    gw("playlist.getSongs", {"PLAYLIST_ID": c.opened, "nb": -1, "start": 0}, {"data": [sng(i, s) for i, s in zip(ids, songs)], "count": 64, "total": 64, "filtered_count": 0}, connector=True)
    gw("playlist.getSuggestedSongs", {"PLAYLIST_ID": c.opened, "nb": 25}, {"data": [sng(str(c.num(9)), s) for s in c.others(25)], "count": 25, "total": 25})
    c.truth(ids, songs)


@case("JSON")
def soundcloud(c):
    c.expected = "CODES_ONLY"
    c.headers = ["authorization", "accept", "origin", "x-datadome-clientid"]
    cid, v = "a" * 32, dict(client_id="a" * 32, app_version="1766400000", app_locale="en")
    api = "https://api-v2.soundcloud.com"
    c.page = "https://soundcloud.com/you/sets"
    lists = [(c.num(9), n, c.r.randrange(4, 60)) for n in NAMES[:9]]
    songs = c.songs(38); ids = [c.num(9) for _ in songs]
    lists[1] = (lists[1][0], lists[1][1], 38)
    def user(n, i=None): return {"id": i or int(hashlib.md5(n.encode()).hexdigest()[:7], 16), "kind": "user", "username": n, "permalink": n.lower().replace(" ", "-"), "avatar_url": f"https://i1.sndcdn.com/avatars-{c.code(12)}-large.jpg"}
    def pl(i, n, k, u): return {"id": i, "kind": "playlist", "title": n, "permalink_url": f"https://soundcloud.com/{u['permalink']}/sets/{i}", "track_count": k, "user_id": u["id"], "user": u, "sharing": "private", "duration": c.num(7), "likes_count": 0, "last_modified": "2026-10-01T10:00:00Z", "artwork_url": None}
    me = user("scuser", 123)
    c.ask(api + "/mixed-selections?" + q(dict(v, limit=10)), {"collection": [{"urn": "soundcloud:selections:charts", "kind": "selection", "title": "Trending by genre", "items": {"collection": [pl(c.num(9), n, 50, user("Trending Music")) for n in ("Electronic", "Hip Hop", "Folk", "Pop")]}}], "next_href": None})
    c.ask(api + "/users/123/playlists_without_albums?" + q(dict(limit=50, linked_partitioning=1, **v)), {"collection": [pl(i, n, k, me) for i, n, k in lists], "next_href": None, "query_urn": None}, connector=True)
    c.playlists = [dict(id=str(i), name=n, count=k) for i, n, k in lists]
    c.ask(api + "/users/123/playlist_likes?" + q(dict(limit=50, linked_partitioning=1, **v)), {"collection": [], "next_href": None}, connector=True)
    c.step, c.opened = "PLAYLIST", str(lists[1][0])
    c.page = "https://soundcloud.com/scuser/sets/sunday-slow"
    def tr(i, s):
        ch = user(s.artist)
        return {"id": i, "kind": "track", "title": s.title, "duration": s.ms, "full_duration": s.ms, "permalink_url": f"https://soundcloud.com/{ch['permalink']}/{i}", "policy": "ALLOW", "created_at": "2019-05-01T10:00:00Z", "artwork_url": f"https://i1.sndcdn.com/artworks-{c.code(12)}-large.jpg", "genre": "Indie", "playback_count": c.num(5), "likes_count": c.num(3), "user": ch, "publisher_metadata": {"id": i, "artist": s.artist, "album_title": s.album, "isrc": s.isrc}, "waveform_url": f"https://wave.sndcdn.com/{c.code(12)}_m.json"}
    # The set comes with its first songs whole and the others as codes only; the page asks for those by their codes.
    rows = [tr(i, s) if k < 5 else {"id": i, "kind": "track", "monetization_model": "NOT_APPLICABLE", "policy": "ALLOW"} for k, (i, s) in enumerate(zip(ids, songs))]
    c.ask(f"{api}/playlists/{c.opened}?" + q(dict(representation="full", **v)), dict(pl(*lists[1], me), tracks=rows), connector=True)
    c.ask(api + "/tracks?" + q(dict(ids=",".join(map(str, ids[5:])), **v)), [tr(i, s) for i, s in list(zip(ids, songs))[5:]], connector=True)
    c.ask(f"{api}/playlists/{c.opened}/likers?" + q(dict(limit=9, **v)), {"collection": [user(n) for n in ("ana", "Bo K.", "third man")], "next_href": None})
    c.truth(ids, songs)


@case("JSON")
def qobuz(c):
    c.headers = ["x-app-id", "x-user-auth-token", "accept", "origin", "referer"]
    api = "https://www.qobuz.com/api.json/0.2/"
    c.page = "https://play.qobuz.com/user/library/playlists"
    lists = [(c.num(8), n, c.r.randrange(4, 60)) for n in NAMES[:8]]
    songs = c.songs(47); ids = [c.num(8) for _ in songs]
    lists[4] = (lists[4][0], lists[4][1], 47)
    def pl(i, n, k, o=(1001, "listener")): return {"id": i, "name": n, "description": "", "tracks_count": k, "users_count": 1, "duration": k * 220, "is_public": False, "is_collaborative": False, "created_at": 1580000000, "updated_at": 1700000000, "owner": {"id": o[0], "name": o[1]}, "images": []}
    c.ask(api + "playlist/getFeatured?" + q(dict(type="editor-picks", limit=5, offset=0)), {"playlists": {"offset": 0, "limit": 5, "total": 310, "items": [dict(pl(c.num(7), n, 40, (2, "Qobuz")), is_featured=True) for n in ("Hi-Res masters", "New in jazz", "Piano today", "Label focus", "The studio")]}})
    c.ask(api + "playlist/getUserPlaylists?" + q(dict(offset=0, limit=500)), {"user": {"id": 1001, "login": "listener"}, "playlists": {"offset": 0, "limit": 500, "total": 8, "items": [pl(*l) for l in lists]}}, connector=True)
    c.playlists = [dict(id=str(i), name=n, count=k) for i, n, k in lists]
    c.step, c.opened = "PLAYLIST", str(lists[4][0])
    c.page = "https://play.qobuz.com/playlist/" + c.opened
    def tr(i, s, e=None): return dict({"id": i, "title": s.title, "version": None, "duration": s.sec, "isrc": s.isrc, "parental_warning": False, "track_number": s.i % 12 + 1, "performer": {"id": 9, "name": s.artist}, "album": {"id": c.code(13).lower(), "title": s.album, "artist": {"id": 9, "name": s.artist}, "genre": {"id": 112, "name": "Pop"}, "release_date_original": "2019-05-01", "tracks_count": 12}, "streamable": True}, **({"playlist_track_id": e} if e else {}))
    c.ask(api + "playlist/get?" + q(dict(playlist_id=c.opened, extra="tracks", offset=0, limit=500)), dict(pl(*lists[4]), tracks={"offset": 0, "limit": 500, "total": 47, "items": [tr(i, s, c.num(10)) for i, s in zip(ids, songs)]}), connector=True)
    c.ask(api + "dynamic/suggest", {"algorithm": "similar", "tracks": {"limit": 20, "items": [tr(c.num(8), s) for s in c.others(20)]}}, "POST", {"limit": 20, "listened_tracks_ids": ids[:5], "track_to_analysed": [{"track_id": ids[0], "artist_id": 9}]})
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


@case("JSON")
def audiomack(c):
    c.expected = "SIGNED"
    c.headers = ["accept", "origin", "referer"]
    def signed(path, **p):
        return "https://api.audiomack.com/v1" + path + "?" + q(dict(p, oauth_consumer_key="test-web", oauth_token="tok" + "a1B2" * 8, oauth_nonce=c.hex(32), oauth_signature_method="HMAC-SHA1", oauth_timestamp=1766500000 + len(c.calls), oauth_version="1.0", oauth_signature=base64.b64encode(c.r.randbytes(20)).decode()))
    c.page = "https://audiomack.com/library/playlists"
    lists = [(c.num(8), n, c.r.randrange(4, 60)) for n in NAMES[:7]]
    songs = c.songs(33); ids = [c.num(8) for _ in songs]
    lists[0] = (lists[0][0], lists[0][1], 33)
    def pl(i, n, k): return {"id": i, "title": n, "url_slug": n.lower().replace(" ", "-"), "track_count": k, "private": "no", "created": "1600000000", "artist": {"id": "1", "url_slug": "listener", "name": "Listener"}}
    c.ask(signed("/user/playlists/page/1", limit=50), {"results": [pl(*l) for l in lists]}, connector=True)
    c.ask(signed("/user/playlists/page/2", limit=50), {"results": []}, connector=True)
    c.playlists = [dict(id=str(i), name=n, count=k) for i, n, k in lists]
    c.step, c.opened = "PLAYLIST", str(lists[0][0])
    c.page = "https://audiomack.com/listener/playlist/road-trip"
    def tr(i, s): return {"id": i, "title": s.title, "artist": s.artist, "featuring": s.second, "album": s.album, "duration": str(s.sec), "explicit": "no", "released": "1623000000", "type": "song", "url_slug": f"song-{i}", "uploader": {"id": 5, "url_slug": f"artist-{i}", "name": s.artist}, "stats": {"plays-raw": c.num(6)}}
    c.ask(signed("/playlist/listener/road-trip"), {"results": dict(pl(*lists[0]), tracks=[tr(i, s) for i, s in zip(ids, songs)])}, connector=True)
    c.ask(signed("/music/trending", limit=20), {"results": [tr(c.num(8), s) for s in c.others(20)]})
    c.truth(ids, songs)


@case("JSON")
def gaana(c):
    c.headers = ["devicetype", "deviceid", "country", "appversion", "gaanaappversion", "origin", "referer"]
    tok = "tk_" + "a1B2" * 12
    c.page = "https://gaana.com/myplaylists"
    lists = [(str(c.num(7)), n, c.r.randrange(4, 60)) for n in NAMES[:8]]
    songs = c.songs(41); ids = [str(c.num(8)) for _ in songs]
    lists[5] = (lists[5][0], lists[5][1], 41)
    c.ask("https://api.gaana.com/user.php?" + q(dict(type="myplaylists", subtype="myplaylists", token=tok)), {"playlist": [{"playlist_id": i, "seokey": n.lower().replace(" ", "-") + "-u1", "title": n, "trackids": ",".join(ids[:k] + [str(c.num(8)) for _ in range(k - 41)]), "trackcount": k, "is_public": 0, "createdby": "me", "atw": f"https://a10.gaanacdn.com/{c.hex(8)}.jpg"} for i, n, k in lists], "user_token_status": "1", "status": 1}, connector=True)
    c.ask("https://api.gaana.com/home/playlist/top-charts?" + q(dict(limit="0,5", token=tok)), {"count": "5", "playlist": [{"playlist_id": str(c.num(6)), "seokey": f"top-{k}", "title": n, "trackcount": 50, "artwork": "https://a10.gaanacdn.com/x.jpg"} for k, n in enumerate(("Hindi Top 50", "English Top 50", "Punjabi Top 50", "Tamil Top 50"))]})
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened = "PLAYLIST", lists[5][0]
    c.page = "https://gaana.com/playlist/for-marta-u1"
    def tr(i, s): return {"track_id": i, "seokey": f"song-{i}", "track_title": s.title, "album_id": str(c.num(6)), "album_title": s.album, "artist": [{"artist_id": "1", "name": a, "seokey": "x"} for a in s.artists], "duration": str(s.sec), "isrc": s.isrc, "release_date": "2021-06-01", "parental_warning": 0, "language": "English", "popularity": "88~" + str(c.num(4))}
    c.ask("https://api.gaana.com/playlist/detail?" + q(dict(playlist_id=c.opened, request_type="playlist", token=tok)), {"status": 1, "error": "SUCCESS", "count": "41", "user_token_status": "1", "tracks": [tr(i, s) for i, s in zip(ids, songs)], "playlist": {"playlist_id": c.opened, "seokey": "for-marta-u1", "title": lists[5][1], "trackids": ",".join(ids), "trackcount": 41, "is_public": 0}}, connector=True)
    c.ask("https://api.gaana.com/playlist/entity/similar?" + q(dict(playlist_id=c.opened, token=tok)), {"playlist": [{"playlist_id": str(c.num(6)), "seokey": f"s-{k}", "title": n, "trackcount": 30} for k, n in enumerate(("Love mix", "Soft pop", "Evening tea"))], "tracks": [tr(str(c.num(8)), s) for s in c.others(15)]})
    c.truth(ids, songs)


@case("JSON")
def anghami(c):
    c.headers = ["accept", "origin", "referer"]
    sid = "i7:abcdefgh:" + "Q" * 126
    base = dict(lang="en", language="en", userlanguageprod="en", output="jsonhp", web2="true", fingerprint="6efce375-48b6-412e-b449-6cdd93178190")
    def gate(t, a, connector=False, **p): c.ask("https://coussa.anghami.com/gateway.php?" + q(dict(dict(type=t), **p, **base, angh_type=t, sid=sid)), a, connector=connector)
    c.page = "https://play.anghami.com/mylibrary/playlists"
    lists = [(str(c.num(9)), n, c.r.randrange(4, 60)) for n in NAMES[:9]]
    songs = c.songs(52); ids = [str(c.num(8)) for _ in songs]
    lists[3] = (lists[3][0], lists[3][1], 52)
    gate("GETplaylists", {"status": "ok", "version": "1.0.0", "responsetype": "playlists", "sections": [{"type": "playlist", "data": [{"id": 26, "name": "$1234567890LIKED#", "count": 2, "public": "1"}] + [{"id": i, "name": n, "public": True, "count": k, "coverArt": str(c.num(9)), "ownerId": "77"} for i, n, k in lists]}, {"type": "playlist", "data": []}]}, connector=True)
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened = "PLAYLIST", lists[3][0]
    c.page = "https://play.anghami.com/playlist/" + c.opened
    def tr(i, s): return {"id": i, "title": s.title, "artist": s.artist, "artistID": "5", "album": s.album, "albumID": str(c.num(7)), "duration": s.sec, "year": "2019", "coverArt": str(c.num(9)), "explicit": "0"}
    gate("GETplaylistdata", {"status": "ok", "id": c.opened, "title": lists[3][1], "PlaylistCount": "52", "songorder": ",".join(ids), "sections": [{"type": "song", "data": [tr(i, s) for i, s in zip(ids, songs)]}]}, connector=True, playlistid=c.opened, buffered="1")
    gate("GETplaylistrelated", {"status": "ok", "sections": [{"type": "song", "title": "You may also like", "data": [tr(str(c.num(8)), s) for s in c.others(12)]}]}, playlistid=c.opened)
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


@case("JSON")
def tunefind(c):
    # No playlists there: the page of the user's favourite songs, opened as if it were one.
    c.headers = ["accept"]
    c.step, c.page = "PLAYLIST", "https://www.tunefind.com/user/me"
    songs = c.songs(23); ids = [c.num(6) for _ in songs]
    def tr(i, s): return {"id": i, "name": s.title, "artists": [{"id": 4, "name": a, "slug": "x"} for a in s.artists], "durationMs": s.ms, "imageUrl": "https://img.example/x.jpg", "storeLinks": [{"store": "spotify", "url": "https://open.spotify.com/track/" + c.code(22)}]}
    c.ask("https://www.tunefind.com/user/me?_data=routes%2Fuser.me", {"user": {"username": "tester"}, "tabs": {"user-follows": {"media": [{"id": k, "type": "media", "slug": f"show/ember-harbor-{k}", "title": f"Ember Harbor {k}", "imageUrl": "x", "rank": k} for k in range(1, 6)], "sections": []}, "songs-user-favorites": [tr(i, s) for i, s in zip(ids, songs)]}}, connector=True)
    c.ask("https://www.tunefind.com/api-request/trending", {"trendingSongs": [tr(c.num(6), s) for s in c.others(10)], "popularShows": [{"id": k, "slug": f"show/s{k}", "title": n} for k, n in enumerate(("North Pier", "The Archivist", "Salt Road"))]})
    c.opened = ""
    c.truth(ids, songs)


@case("JSON (positional rows)")
def ibroadcast(c):
    c.page = "https://media.ibroadcast.com/"
    c.headers = ["authorization", "accept"]
    songs = c.songs(30); ids = [c.num(9) for _ in songs]
    arts = sorted({s.artist for s in songs}); albs = sorted({s.album for s in songs})
    aid = {a: 22917500 + k for k, a in enumerate(arts)}; bid = {a: 78903100 + k for k, a in enumerate(albs)}
    lists = [(str(329378 + k), n, ids[: 6 + k]) for k, n in enumerate(NAMES[:5])]
    lists[1] = (lists[1][0], lists[1][1], ids)
    lib = {"artists": dict({str(aid[a]): [a, [i for i, s in zip(ids, songs) if s.artist == a], False, 0] for a in arts}, map={"name": 0, "tracks": 1, "trashed": 2, "rating": 3}),
           "tracks": dict({str(i): [1, 2013, s.title, "Pop", s.sec, bid[s.album], 160155, aid[s.artist], 0, "2021-02-17", False, 2573544, "", "", 0, 0, "/128/74c/fdd/" + str(c.num(8)), "audio/mpeg3", "-7.9", "18:42:39"] for i, s in zip(ids, songs)}, map={"length": 4, "track": 0, "uploaded_time": 19, "enid": 8, "rating": 14, "path": 12, "uid": 13, "title": 2, "trashed": 10, "type": 17, "replay_gain": 18, "artwork_id": 6, "genre": 3, "file": 16, "plays": 15, "year": 1, "album_id": 5, "uploaded_on": 9, "artist_id": 7, "size": 11}),
           "playlists": dict({i: [n, t, 1234, False, None, None, None, None, 0] for i, n, t in lists}, map={"artwork_id": 7, "sort": 8, "uid": 2, "tracks": 1, "description": 6, "system_created": 3, "name": 0, "public_id": 4, "type": 5}),
           "albums": dict({str(bid[a]): [a, [i for i, s in zip(ids, songs) if s.album == a], aid[next(s.artist for s in songs if s.album == a)], False, 0, 0, 2013] for a in albs}, map={"rating": 4, "artist_id": 2, "year": 6, "tracks": 1, "disc": 5, "trashed": 3, "name": 0}), "status": {"result": True}}
    c.ask("https://library.ibroadcast.com/", lib, "POST", {"mode": "library", "client": "web", "version": "1", "device_name": "x", "user_agent": "x"}, connector=True)
    c.playlists = [dict(id=i, name=n, count=len(t)) for i, n, t in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[1][0], "https://media.ibroadcast.com/#playlist/" + lists[1][0]
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


@case("JSON")
def audius_api(c):
    c.headers = ["authorization", "accept"]
    api = "https://api.audius.co/v1"
    c.page = "https://audius.co/library/playlists"
    lists = [(c.code(7), n, c.r.randrange(4, 60)) for n in NAMES[:7]]
    songs = c.songs(29); ids = [c.code(7) for _ in songs]
    lists[2] = (lists[2][0], lists[2][1], 29)
    def pl(i, n, k): return {"id": i, "playlist_name": n, "description": "d", "is_album": False, "is_private": False, "track_count": k, "updated_at": "2026-11-01T10:00:00Z", "favorite_count": 0, "total_play_count": 3, "permalink": f"/me/playlist/{i}", "user": {"id": "7eP5n", "name": "me", "handle": "me"}, "playlist_contents": [{"track_id": c.code(7), "timestamp": 1700000000 + t} for t in range(3)]}
    c.ask(api + "/users/7eP5n/playlists?" + q(dict(limit=100, offset=0, app_name="Trackhop")), {"data": [pl(*l) for l in lists]}, connector=True)
    c.ask(api + "/playlists/trending?" + q(dict(time="week", app_name="Trackhop")), {"data": [pl(c.code(7), n, 30) for n in ("Hot this week", "Bass lab", "Lo-fi nights", "Crate digging")]})
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[2][0], "https://audius.co/me/playlist/gym-no-excuses"
    def tr(i, s): return {"id": i, "title": s.title, "duration": s.sec, "genre": "Rock", "mood": None, "permalink": f"/x/{i}", "is_available": True, "isrc": s.isrc, "play_count": c.num(4), "release_date": "2021-01-01T00:00:00Z", "artwork": {"150x150": "https://x.example/a.jpg"}, "user": {"id": hashlib.md5(s.artist.encode()).hexdigest()[:5], "name": s.artist, "handle": "h" + i}}
    c.ask(f"{api}/playlists/{c.opened}/tracks?" + q(dict(app_name="Trackhop")), {"data": [tr(i, s) for i, s in zip(ids, songs)]}, connector=True)
    c.ask(api + "/tracks/trending?" + q(dict(app_name="Trackhop")), {"data": [tr(c.code(7), s) for s in c.others(20)]})
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


@case("JSON")
def jamendo_api(c):
    c.headers = ["accept"]
    api = "https://api.jamendo.com/v3.0"
    base = dict(client_id="cid123", format="json", access_token="AT1" + c.hex(37))
    ok = lambda r: {"headers": {"status": "success", "code": 0, "error_message": "", "warnings": "", "results_count": len(r)}, "results": r}
    c.page = "https://www.jamendo.com/your/playlists"
    lists = [(str(c.num(9)), n) for n in NAMES[:6]]
    songs = c.songs(26); ids = [str(c.num(7)) for _ in songs]
    c.ask(api + "/playlists/?" + q(dict(base, order="name_asc", limit=200, offset=0)), ok([{"id": i, "name": n, "creationdate": "2019-03-28", "user_id": "972174", "user_name": "ada", "zip": "https://x.example/z", "shorturl": "https://jamen.do/l/x"} for i, n in lists]), connector=True)
    c.playlists = [dict(id=i, name=n) for i, n in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[4][0], f"https://www.jamendo.com/playlist/{lists[4][0]}/2019"
    def tr(i, s): return {"id": i, "name": s.title, "duration": s.sec, "artist_id": "15", "artist_name": s.artist, "album_name": s.album, "album_id": str(c.num(6)), "releasedate": "2021-04-11", "audio": f"https://prod-1.storage.jamendo.com/?trackid={i}&format=mp31", "audiodownload_allowed": True}
    c.ask(api + "/playlists/tracks/?" + q(dict(base, limit=200, offset=0, id=c.opened, order="track_position_asc", track_type="single albumtrack")), ok([{"id": c.opened, "name": lists[4][1], "creationdate": "2019-03-28", "user_id": "972174", "user_name": "ada", "tracks": [tr(i, s) for i, s in zip(ids, songs)]}]), connector=True)
    c.ask(api + "/tracks/?" + q(dict(base, order="popularity_week", limit=20)), ok([tr(str(c.num(7)), s) for s in c.others(20)]))
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


@case("JSON")
def spotify_api(c):
    c.headers = ["authorization", "accept"]
    api = "https://api.spotify.com/v1"
    c.page = "https://player.example/library"
    lists = [(c.code(22), n, c.r.randrange(4, 60)) for n in NAMES[:14]]
    songs = c.songs(131); ids = [c.code(22) for _ in songs]
    lists[7] = (lists[7][0], lists[7][1], 131)
    def pl(i, n, k, o="me_user"): return {"collaborative": False, "description": "", "href": f"{api}/playlists/{i}", "id": i, "images": [], "name": n, "owner": {"display_name": o, "id": o, "type": "user"}, "public": False, "snapshot_id": c.code(20), "items": {"href": f"{api}/playlists/{i}/items", "total": k}, "type": "playlist", "uri": f"spotify:playlist:{i}"}
    c.ask(api + "/me/playlists?limit=50", {"href": api + "/me/playlists?offset=0&limit=50", "items": [pl(*l) for l in lists], "limit": 50, "next": None, "offset": 0, "previous": None, "total": 14}, connector=True)
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[7][0], "https://player.example/p/" + lists[7][0]
    def tr(i, s): return {"id": i, "type": "track", "uri": f"spotify:track:{i}", "name": s.title, "duration_ms": s.ms, "explicit": False, "is_playable": True, "popularity": 40, "artists": [{"id": hashlib.md5(a.encode()).hexdigest()[:22], "name": a, "type": "artist"} for a in s.artists], "album": {"id": c.code(22), "name": s.album, "release_date": "2020-01-01", "album_type": "album"}, "external_ids": {"isrc": s.isrc}}
    for o in (0, 100):
        nxt = f"{api}/playlists/{c.opened}/items?offset=100&limit=100" if o == 0 else None
        c.ask(f"{api}/playlists/{c.opened}/items?" + ("limit=100" if o == 0 else "offset=100&limit=100"), {"href": f"{api}/playlists/{c.opened}/items?offset={o}&limit=100", "items": [{"added_at": "2024-01-0%dT00:00:00Z" % (k % 9 + 1), "added_by": {"id": "me_user"}, "is_local": False, "item": tr(ids[k], songs[k])} for k in range(o, min(o + 100, 131))], "limit": 100, "next": nxt, "offset": o, "previous": None, "total": 131}, connector=True)
    c.ask(api + "/me/top/tracks?limit=20", {"items": [tr(c.code(22), s) for s in c.others(20)], "limit": 20, "next": None, "offset": 0, "total": 20})
    c.truth(ids, songs)


@case("JSON")
def youtube_api(c):
    c.headers = ["authorization", "accept"]
    api = "https://www.googleapis.com/youtube/v3"
    c.page = "https://player.example/lists"
    lists = [("PL" + c.code(32), n, c.r.randrange(4, 60)) for n in NAMES[:9]]
    songs = c.songs(73); ids = [c.code(11) for _ in songs]
    lists[6] = (lists[6][0], lists[6][1], 73)
    c.ask(api + "/playlists?" + q(dict(part="snippet,contentDetails,status", mine="true", maxResults=50)), {"kind": "youtube#playlistListResponse", "etag": c.code(20), "pageInfo": {"totalResults": 9, "resultsPerPage": 50}, "items": [{"kind": "youtube#playlist", "etag": c.code(20), "id": i, "snippet": {"publishedAt": "2020-01-01T00:00:00Z", "channelId": "UCme", "title": n, "description": "", "channelTitle": "Me", "localized": {"title": n, "description": ""}}, "status": {"privacyStatus": "private"}, "contentDetails": {"itemCount": k}} for i, n, k in lists]}, connector=True)
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[6][0], "https://player.example/list?id=" + lists[6][0]
    for o in (0, 50):
        p = dict(part="snippet,contentDetails", maxResults=50, playlistId=c.opened)
        if o: p["pageToken"] = "EAAaHlBUOkNESWlFRE0zTWpBeE"
        d = {"kind": "youtube#playlistItemListResponse", "etag": c.code(20)}
        if not o: d["nextPageToken"] = "EAAaHlBUOkNESWlFRE0zTWpBeE"
        d["items"] = [{"kind": "youtube#playlistItem", "etag": c.code(20), "id": c.code(40), "snippet": {"publishedAt": "2024-01-01T00:00:00Z", "channelId": "UCme", "title": songs[k].title, "description": "", "channelTitle": "Me", "playlistId": c.opened, "position": k, "resourceId": {"kind": "youtube#video", "videoId": ids[k]}, "videoOwnerChannelTitle": songs[k].artist + " - Topic", "videoOwnerChannelId": "UC" + hashlib.md5(songs[k].artist.encode()).hexdigest()[:22]}, "contentDetails": {"videoId": ids[k], "videoPublishedAt": "2020-01-01T00:00:00Z"}} for k in range(o, min(o + 50, 73))]
        d["pageInfo"] = {"totalResults": 73, "resultsPerPage": 50}
        c.ask(api + "/playlistItems?" + q(p), d, connector=True)
    for o in (0, 50):
        c.ask(api + "/videos?" + q(dict(part="contentDetails", id=",".join(ids[o:o + 50]))), {"kind": "youtube#videoListResponse", "items": [{"kind": "youtube#video", "id": ids[k], "contentDetails": {"duration": "PT%dM%dS" % divmod(songs[k].sec, 60), "definition": "hd"}} for k in range(o, min(o + 50, 73))]}, connector=True)
    c.truth(ids, [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs])


def run(t, **nav): return dict(text=t, **({"navigationEndpoint": nav} if nav else {}))

@case("JSON (screen pieces)")
def ytmusic(c):
    c.headers = ["authorization", "x-goog-authuser", "x-goog-visitor-id", "x-origin", "x-youtube-client-name"]
    ctx = {"client": {"clientName": "WEB_REMIX", "clientVersion": "1.20261222.01.00", "hl": "en"}, "user": {}}
    api = "https://music.youtube.com/youtubei/v1/browse?alt=json&prettyPrint=false"
    c.page = "https://music.youtube.com/library/playlists"
    lists = [("PL" + c.code(32), n, c.r.randrange(4, 60)) for n in NAMES[:9]]
    songs = c.songs(124); ids = [c.code(11) for _ in songs]
    lists[3] = (lists[3][0], lists[3][1], 124)
    def tile(b, t, k, who): return {"musicTwoRowItemRenderer": {"title": {"runs": [run(t, browseEndpoint={"browseId": b})]}, "subtitle": {"runs": [run(who), run(" • "), run(f"{k} tracks")]}, "navigationEndpoint": {"browseEndpoint": {"browseId": b}}, "trackingParams": c.code(20)}}
    c.ask(api, {"contents": {"singleColumnBrowseResultsRenderer": {"tabs": [{"tabRenderer": {"content": {"sectionListRenderer": {"contents": [{"gridRenderer": {"items": [tile("VL" + i, n, k, "Me") for i, n, k in lists]}}]}}}}]}}}, "POST", {"context": ctx, "browseId": "FEmusic_liked_playlists"}, connector=True)
    c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
    c.step, c.opened, c.page = "PLAYLIST", lists[3][0], "https://music.youtube.com/playlist?list=" + lists[3][0]
    def col(kind, runs): return {f"musicResponsiveListItem{kind}ColumnRenderer": {"text": {"runs": runs}}}
    def row(v, s):
        who = []
        for a in s.artists: who += ([run(" & ")] if who else []) + [run(a, browseEndpoint={"browseId": "UC" + hashlib.md5(a.encode()).hexdigest()[:22]})]
        return {"musicResponsiveListItemRenderer": {"trackingParams": c.code(20), "flexColumns": [col("Flex", [run(s.title, watchEndpoint={"videoId": v})]), col("Flex", who), col("Flex", [run(s.album, browseEndpoint={"browseId": "MPREb_" + c.code(11)})])], "fixedColumns": [col("Fixed", [run("%d:%02d" % divmod(s.sec, 60))])], "playlistItemData": {"playlistSetVideoId": c.hex(16).upper(), "videoId": v}}}
    more = {"continuationItemRenderer": {"continuationEndpoint": {"continuationCommand": {"token": "4qmFsgKg" + c.code(60), "request": "CONTINUATION_REQUEST_TYPE_BROWSE"}}}}
    tok = more["continuationItemRenderer"]["continuationEndpoint"]["continuationCommand"]["token"]
    c.ask(api, {"header": {"musicResponsiveHeaderRenderer": {"title": {"runs": [run(lists[3][1])]}, "secondSubtitle": {"runs": [run("124 songs"), run(" • "), run("7 hours")]}}}, "contents": {"twoColumnBrowseResultsRenderer": {"secondaryContents": {"sectionListRenderer": {"contents": [{"musicPlaylistShelfRenderer": {"playlistId": c.opened, "contents": [row(i, s) for i, s in zip(ids[:100], songs)] + [more]}}]}}}}}, "POST", {"context": ctx, "browseId": "VL" + c.opened}, connector=True)
    c.ask(api, {"onResponseReceivedActions": [{"appendContinuationItemsAction": {"continuationItems": [row(i, s) for i, s in zip(ids[100:], songs[100:])]}}]}, "POST", {"context": ctx, "continuation": tok}, connector=True)
    c.truth(ids, songs)


import make_held; make_held.add(sys.modules[__name__])

if __name__ == "__main__":
    for n, (kind, fn) in CASES.items():
        if len(sys.argv) > 1 and n not in sys.argv[1:]: continue
        c = Case(n, kind); fn(c); c.write()
