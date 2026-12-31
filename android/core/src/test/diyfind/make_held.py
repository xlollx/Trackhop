"""The cases kept aside (see held.txt), written like those of make_cases.py and not shown to the search until its rules were done."""
import hashlib


def add(m):
    case, q, NAMES = m.case, m.q, m.NAMES
    only = lambda songs: [type("S", (), dict(title=s.title, artists=[s.artist], sec=s.sec)) for s in songs]

    @case("GraphQL")
    def amazon(c):
        c.headers = ["authorization", "csrf-token", "csrf-ts", "csrf-rnd", "x-amzn-device-id", "x-amzn-session-id", "accept", "origin"]
        api = "https://gql.music.amazon.it/"
        def gql(op, v, answer, connector=False):
            c.ask(api, answer, "POST", {"operationName": op, "variables": v, "extensions": {"persistedQuery": {"version": 1, "sha256Hash": hashlib.sha256(op.encode()).hexdigest()}}}, connector=connector)
        c.page = "https://music.amazon.it/my/playlists"
        lists = [(c.uuid(), n, c.r.randrange(4, 60)) for n in NAMES[:10]]
        songs = c.songs(134); ids = ["B0" + c.code(8, "ABCDEFGHJKLMNPQRSTUVWXYZ0123456789") for _ in songs]
        lists[4] = (lists[4][0], lists[4][1], 134)
        gql("homeCarousels", {"limit": 5}, {"data": {"home": {"widgets": [{"id": c.uuid(), "title": "Playlists for you", "items": [{"__typename": "Playlist", "id": "B0" + c.code(8).upper(), "title": n, "trackCount": 50} for n in ("All Hits", "Rap Rotation", "Country Heat", "Chill Out")]}]}}})
        gql("AddToPlaylistModalUserPlaylists", {"firstLimit": 500}, {"data": {"user": {"id": "A1CUSTOMER", "playlists": {"edges": [{"node": {"__typename": "Playlist", "id": i, "title": n, "trackCount": k}} for i, n, k in lists], "pageInfo": {"hasNextPage": False, "endCursor": None}}}}}, connector=True)
        c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
        c.step, c.opened, c.page = "PLAYLIST", lists[4][0], "https://music.amazon.it/my/playlists/" + lists[4][0]
        def node(i, s): return {"__typename": "Track", "id": i, "title": s.title, "shortTitle": s.title, "duration": s.sec, "isrc": s.isrc, "album": {"id": "B0" + c.code(8).upper(), "title": s.album, "shortTitle": s.album, "images": [{"url": "https://m.media-amazon.com/images/I/" + c.code(11) + ".jpg", "width": 500}]}, "contributingArtists": {"edges": [{"role": "PRIMARY", "node": {"id": "B0" + hashlib.md5(a.encode()).hexdigest()[:8].upper(), "name": a}} for a in s.artists]}, "parentalSettings": {"hasExplicitLanguage": False}}
        cur = lambda k: f"{k}:{hashlib.md5(str(k).encode()).hexdigest()[:8]}-aaaa-4bbb-8ccc-{hashlib.md5(str(k).encode()).hexdigest()[8:20]}"
        for o in (0, 100):
            r = range(o, min(o + 100, 134))
            v = {"id": c.opened, "firstLimit": 100, "isAuthenticated": True, "includeCollaborators": False, "includePurchaseOptions": False}
            if o: v["afterCursor"] = cur(99)
            gql("playlistDetail", v, {"data": {"playlist": {"id": c.opened, "title": lists[4][1], "trackCount": 134, "curator": {"id": "A1CUSTOMER", "name": "me"}, "tracks": {"edges": [{"cursor": cur(k), "node": node(ids[k], songs[k])} for k in r], "pageInfo": {"hasNextPage": o == 0, "endCursor": cur(r[-1])}}}}}, connector=True)
        gql("similarTracks", {"playlistId": c.opened, "limit": 12}, {"data": {"playlist": {"id": c.opened, "similarTracks": {"edges": [{"node": node("B0" + c.code(8).upper(), s)} for s in c.others(12)]}}}})
        c.truth(ids, songs)

    @case("JSON")
    def apple_music_api(c):
        c.headers = ["authorization", "media-user-token", "accept", "origin"]
        api = "https://api.music.apple.com"
        c.page = "https://music.apple.com/library/all-playlists/"
        lists = [("p." + c.code(15), n) for n in NAMES[:13]]
        songs = c.songs(117); ids = [str(c.num(10)) for _ in songs]
        c.ask(api + "/v1/me/library/playlists?limit=100", {"data": [{"id": i, "type": "library-playlists", "href": f"/v1/me/library/playlists/{i}", "attributes": {"lastModifiedDate": "2026-01-02T10:00:00Z", "canEdit": True, "name": n, "isPublic": False, "hasCatalog": False, "playParams": {"id": i, "kind": "playlist", "isLibrary": True}, "dateAdded": "2025-02-02T10:00:00Z"}} for i, n in lists], "meta": {"total": 13}}, connector=True)
        c.ask(api + "/v1/me/recommendations?limit=3", {"data": [{"id": "6-27s5hU6azhJY", "type": "personal-recommendation", "attributes": {"title": {"stringForDisplay": "Made for You"}}, "relationships": {"contents": {"data": [{"id": "pl.pm-" + c.code(20), "type": "playlists", "attributes": {"name": n, "curatorName": "Apple Music", "playParams": {"id": "x", "kind": "playlist"}}} for n in ("New Music Mix", "Chill Mix", "Favourites Mix", "Get Up! Mix")]}}}]})
        c.playlists = [dict(id=i, name=n) for i, n in lists]
        c.step, c.opened, c.page = "PLAYLIST", lists[2][0], "https://music.apple.com/library/playlist/" + lists[2][0]
        def lib(i, s): return {"id": "i." + c.code(15), "type": "library-songs", "href": "/v1/me/library/songs/i.x", "attributes": {"name": s.title, "artistName": " & ".join(s.artists), "albumName": s.album, "durationInMillis": s.ms, "releaseDate": "2013-05-17", "dateAdded": "2024-02-02T10:00:00Z", "genreNames": ["Pop"], "trackNumber": s.i % 12 + 1, "hasLyrics": True, "artwork": {"url": "https://is1-ssl.mzstatic.com/x/{w}x{h}bb.jpg", "width": 1200, "height": 1200}, "playParams": {"id": "i.x", "kind": "song", "isLibrary": True, "reporting": True, "catalogId": i}}}
        base = f"/v1/me/library/playlists/{c.opened}/tracks"
        c.ask(api + base + "?limit=100", {"next": base + "?offset=100", "data": [lib(i, s) for i, s in zip(ids[:100], songs)], "meta": {"total": 117}}, connector=True)
        c.ask(api + base + "?offset=100", {"data": [lib(i, s) for i, s in zip(ids[100:], songs[100:])], "meta": {"total": 117}}, connector=True)
        c.truth(ids, only(songs))

    @case("JSON")
    def deezer_api(c):
        c.headers = ["accept"]
        api = "https://api.deezer.com"; tok = "fr" + c.code(48)
        c.page = "https://player.example/me/playlists"
        lists = [(c.num(10), n, c.r.randrange(4, 60)) for n in NAMES[:8]]
        songs = c.songs(122); ids = [c.num(9) for _ in songs]
        lists[5] = (lists[5][0], lists[5][1], 122)
        c.ask(api + "/user/me/playlists?" + q(dict(limit=100, access_token=tok)), {"data": [{"id": i, "title": n, "duration": k * 200, "public": False, "is_loved_track": False, "collaborative": False, "nb_tracks": k, "fans": 0, "link": f"https://www.deezer.com/playlist/{i}", "picture": f"https://api.deezer.com/playlist/{i}/image", "checksum": c.hex(32), "tracklist": f"https://api.deezer.com/playlist/{i}/tracks", "creation_date": "2020-01-01 10:00:00", "creator": {"id": 42, "name": "me", "tracklist": "https://api.deezer.com/user/42/flow", "type": "user"}, "type": "playlist"} for i, n, k in lists], "checksum": c.hex(32), "total": 8}, connector=True)
        c.playlists = [dict(id=str(i), name=n, count=k) for i, n, k in lists]
        c.step, c.opened, c.page = "PLAYLIST", str(lists[5][0]), "https://player.example/playlist/" + str(lists[5][0])
        def tr(i, s): return {"id": i, "readable": True, "title": s.title, "title_short": s.title, "title_version": "", "isrc": s.isrc, "link": f"https://www.deezer.com/track/{i}", "duration": s.sec, "rank": c.num(6), "explicit_lyrics": False, "preview": f"https://cdnt-preview.dzcdn.net/{c.hex(16)}.mp3", "time_add": 1700000000 + s.i, "artist": {"id": int(hashlib.md5(s.artist.encode()).hexdigest()[:6], 16), "name": s.artist, "link": "https://www.deezer.com/artist/1", "type": "artist"}, "album": {"id": c.num(8), "title": s.album, "cover": "https://api.deezer.com/album/1/image", "type": "album"}, "type": "track"}
        for o in (0, 100):
            d = {"data": [tr(i, s) for i, s in list(zip(ids, songs))[o:o + 100]], "checksum": c.hex(32), "total": 122}
            if not o: d["next"] = f"{api}/playlist/{c.opened}/tracks?" + q(dict(limit=100, access_token=tok, index=100))
            c.ask(f"{api}/playlist/{c.opened}/tracks?" + q(dict(dict(limit=100, access_token=tok), **({"index": 100} if o else {}))), d, connector=True)
        c.ask(api + "/chart/0/tracks?limit=10", {"data": [tr(c.num(9), s) for s in c.others(10)], "total": 10})
        c.truth(ids, only(songs))

    @case("JSON")
    def jiosaavn(c):
        # Public playlists only: the first step is not there.
        c.headers = ["accept"]
        tok = c.code(11); num = str(c.num(8))
        c.step, c.page, c.opened = "PLAYLIST", "https://www.jiosaavn.com/featured/road-trip/" + tok, tok
        songs = c.songs(48); ids = [c.code(8) for _ in songs]
        def tr(i, s): return {"id": i, "title": s.title, "subtitle": f"{s.artist} - {s.album}", "header_desc": "", "type": "song", "perma_url": f"https://www.jiosaavn.com/song/x/{c.code(11)}", "image": f"https://c.saavncdn.com/{c.num(3)}/x-150x150.jpg", "language": "hindi", "year": "2001", "play_count": str(c.num(6)), "explicit_content": "0", "list_count": "0", "list_type": "", "list": "", "more_info": {"music": "", "album_id": str(c.num(7)), "album": s.album, "label": "Invented Records", "origin": "playlist", "320kbps": "true", "duration": str(s.sec), "rights": {"code": "1", "cacheable": "true"}, "artistMap": {"primary_artists": [{"id": str(c.num(6)), "name": a, "role": "primary_artists", "type": "artist"} for a in s.artists], "featured_artists": [], "artists": [{"id": str(c.num(6)), "name": "Studio Hand", "role": "lyricist", "type": "artist"}]}}}
        c.ask("https://www.jiosaavn.com/api.php?" + q({"__call": "webapi.get", "token": tok, "type": "playlist", "p": 1, "n": 50, "includeMetaTags": 0, "ctx": "web6dot0", "api_version": 4, "_format": "json", "_marker": 0}), {"id": num, "title": "Road trip", "subtitle": "77.8K Fans", "header_desc": "", "type": "playlist", "perma_url": "https://www.jiosaavn.com/featured/road-trip/" + tok, "list_count": "48", "list_type": "song", "list": [tr(i, s) for i, s in zip(ids, songs)], "more_info": {"uid": "phulki_user", "fan_count": "77848", "username": "phulki_user"}}, connector=True)
        c.ask("https://www.jiosaavn.com/api.php?" + q({"__call": "reco.getPlaylistReco", "listid": num, "api_version": 4, "_format": "json", "_marker": 0, "ctx": "web6dot0"}), [{"id": str(c.num(8)), "title": n, "subtitle": "", "type": "playlist", "perma_url": "https://www.jiosaavn.com/featured/x/" + c.code(11), "more_info": {"song_count": "40", "follower_count": "1"}} for n in ("Highway hits", "Car karaoke", "Old roads")])
        c.truth(ids, songs)

    @case("HTML rows")
    def lastfm_web(c):
        c.expected = "IN_PAGE"
        c.headers = ["accept"]
        c.step, c.page, c.opened = "PLAYLIST", "https://www.last.fm/user/fixtureuser/loved", ""
        esc = lambda s: s.replace("&", "&amp;").replace('"', "&quot;").replace("<", "&lt;")
        u = lambda s: m.U.quote_plus(s)
        songs = c.songs(50)
        rows = "".join(f'''<tr class="chartlist-row chartlist-row--with-artist  js-link-block" data-scrobble-row><td class="chartlist-play"><a class="chartlist-play-button" href="#" data-track-name="{esc(s.title)}" data-artist-name="{esc(s.artist)}">Play</a></td><td class="chartlist-image"><a href="/music/{u(s.artist)}/_/{u(s.title)}"><img src="/img/x.jpg" alt="Album"></a></td><td class="chartlist-loved"><span class="chartlist-love-button">Love</span></td><td class="chartlist-name"><a href="/music/{u(s.artist)}/_/{u(s.title)}" title="{esc(s.title)}">{esc(s.title)}</a></td><td class="chartlist-artist"><a href="/music/{u(s.artist)}" title="{esc(s.artist)}">{esc(s.artist)}</a></td><td class="chartlist-timestamp"><span title="Monday 7 Dec 2026, 9:00pm">{k % 27 + 1} Dec 9:00pm</span></td></tr>''' for k, s in enumerate(songs))
        side = "".join(f'<li class="similar-items-sidebar-item"><h3 class="similar-items-sidebar-item-name"><a href="/music/{u(s.artist)}">{esc(s.artist)}</a></h3><p>{c.num(5)} listeners</p></li>' for s in c.others(5))
        c.ask("https://www.last.fm/user/fixtureuser/loved", f'''<!DOCTYPE html><html lang="en"><head><title>Loved Tracks | Last.fm</title></head><body><header class="header--user"><a class="header-title" href="/user/fixtureuser">fixtureuser</a></header><nav><ul class="navlist-items"><li class="navlist-item"><a href="/user/fixtureuser">Overview</a></li><li class="navlist-item"><a href="/user/fixtureuser/library">Library</a></li><li class="navlist-item"><a href="/user/fixtureuser/loved">Loved Tracks</a></li></ul></nav><section><table class="chartlist chartlist--with-index"><thead><tr><th>Track</th></tr></thead><tbody>{rows}</tbody></table></section><aside><ul class="similar-items-sidebar">{side}</ul></aside></body></html>''', type="text/html; charset=utf-8", connector=True)
        c.tracks = [dict(id="", title=s.title, artists=[s.artist], sec=None) for s in songs]

    @case("JSON")
    def soundcloud_api(c):
        # The public site read without a sign-in: the set with its first songs whole, the others by code.
        c.expected = "CODES_ONLY"
        c.headers = ["accept", "origin"]
        v = dict(client_id=c.code(32), app_version="1766400000", app_locale="en"); api = "https://api-v2.soundcloud.com"
        c.step, c.page = "PLAYLIST", "https://soundcloud.com/label/sets/night-bus"
        songs = c.songs(40); ids = [c.num(9) for _ in songs]; sid = c.num(9); c.opened = "night-bus"
        def tr(i, s): return {"kind": "track", "id": i, "title": s.title, "duration": 30000, "full_duration": s.ms, "permalink_url": f"https://soundcloud.com/label/song-{i}", "policy": "ALLOW", "user": {"id": 77, "username": s.artist, "permalink": "label"}, "publisher_metadata": {"artist": s.artist, "isrc": s.isrc}}
        c.ask(api + "/resolve?" + q(dict(url=c.page, **v)), {"kind": "playlist", "id": sid, "title": "Night bus", "track_count": 40, "sharing": "public", "last_modified": "2024-01-01T00:00:00Z", "permalink_url": c.page, "user": {"id": 77, "username": "Label"}, "tracks": [tr(i, s) if k < 5 else {"id": i, "kind": "track", "monetization_model": "NOT_APPLICABLE", "policy": "ALLOW"} for k, (i, s) in enumerate(zip(ids, songs))]}, connector=True)
        c.ask(api + "/tracks?" + q(dict(ids=",".join(map(str, ids[5:])), **v)), [tr(i, s) for i, s in list(zip(ids, songs))[5:]], connector=True)
        c.truth(ids, songs)

    @case("JSON (codes, details beside)")
    def tidal_api(c):
        # JSON:API: the playlist's rows are codes, the songs stand beside them in the same answer, the artists come from another call.
        c.expected = "CODES_ONLY"
        c.headers = ["authorization", "accept"]
        api = "https://openapi.tidal.com/v2"
        c.page = "https://player.example/my/playlists"
        lists = [(c.uuid(), n, c.r.randrange(4, 60)) for n in NAMES[:6]]
        songs = c.songs(20); ids = [str(c.num(9)) for _ in songs]
        lists[1] = (lists[1][0], lists[1][1], 20)
        c.ask(api + "/playlists?" + m.U.urlencode({"countryCode": "IT", "filter[owners.id]": "me", "include": "coverArt"}), {"data": [{"id": i, "type": "playlists", "attributes": {"name": n, "description": "", "bounded": True, "numberOfItems": k, "duration": "PT1H2M", "accessType": "UNLISTED", "playlistType": "USER", "createdAt": "2023-01-01T00:00:00Z", "lastModifiedAt": "2024-01-01T00:00:00Z"}, "relationships": {"owners": {"links": {"self": f"/playlists/{i}/relationships/owners"}}}} for i, n, k in lists], "links": {"self": "/playlists?countryCode=IT"}}, connector=True)
        c.playlists = [dict(id=i, name=n, count=k) for i, n, k in lists]
        c.step, c.opened, c.page = "PLAYLIST", lists[1][0], "https://player.example/my/playlist/" + lists[1][0]
        aid = lambda a: str(int(hashlib.md5(a.encode()).hexdigest()[:7], 16))
        arts = list(dict.fromkeys(a for _, s in sorted(zip(ids, songs), key=lambda x: x[0]) for a in s.artists))
        c.ask(f"{api}/playlists/{c.opened}/relationships/items?countryCode=IT&include=items", {"data": [{"id": i, "type": "tracks", "meta": {"itemId": c.uuid(), "addedAt": "2024-01-01T00:00:00Z"}} for i in ids], "included": [{"id": i, "type": "tracks", "attributes": {"title": s.title, "version": None, "isrc": s.isrc, "duration": "PT%dM%dS" % divmod(s.sec, 60), "explicit": False, "availability": ["STREAM", "DJ"], "popularity": .5}, "relationships": {"artists": {"data": [{"id": aid(a), "type": "artists"} for a in s.artists]}}} for i, s in sorted(zip(ids, songs), key=lambda x: x[0])], "links": {"self": f"/playlists/{c.opened}/relationships/items?countryCode=IT&include=items"}}, connector=True)
        c.ask(api + "/artists?" + m.U.urlencode({"countryCode": "IT", "filter[id]": ",".join(aid(a) for a in arts)}), {"data": [{"id": aid(a), "type": "artists", "attributes": {"name": a, "popularity": .4}} for a in arts]}, connector=True)
        c.truth(ids, songs)
