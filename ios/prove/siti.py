"""Made-up sites of the services whose sign-in is their own page: a page to sign in, what it leaves behind, the page the engine opens afterwards,
and just enough of each one's answers for the check that follows. Nobody's account, no real address, invented values only."""
import base64, json, threading, time

b64 = lambda s: base64.urlsafe_b64encode(s.encode()).decode().rstrip("=")
def of(host, site): return host == site or host.endswith("." + site)
def jwt(**claims): return "%s.%s.%s" % (b64('{"alg":"ES256","typ":"JWT"}'), b64(json.dumps(claims)), "made-up-signature")
def hex3(s): return "".join("%03x" % ord(c) for c in s)
def key(v): return hex3('function decodeFromHex(str) {var str    = "%s";var returnVal = "";return returnVal;}' % hex3(v))

APPLE_USER = "MADEUP" + "a" * 90; APPLE_DEV = jwt(iss="MADEUPTEAM", exp=4102444800)
SC = "2-000000-1234567-madeupmadeupma"; GAANA = "ab" * 20; QOBUZ = "madeup" + "q" * 60; SID = "i7:madeup12:" + "S" * 50
LIVE = jwt(accountId=77, ati="a1", exp=4102444800)
# What a page's script does once signed in: the browser's own cookies, its storage, and the site's calls.
KEEP = {"spotify_bridge": ["sp_dc=madeup-dc", "sp_t=madeup-device"], "ytm": ["SAPISID=madeup-sapisid", "SID=madeup-sid"], "deezer_bridge": ["arl=" + "a" * 64], "apple_bridge": ["media-user-token=" + APPLE_USER],
        "soundcloud": ["oauth_token=" + SC, "datadome=madeup"], "audiomack_web": ["otoken=" + "5" * 32, "osecret=" + "6" * 32], "tunefind_web": ["tf_session=madeup"], "amazon": ["at-acbit=Atza|" + "x" * 40, "session-id=262-1"]}
STORE = {"liveone_web": ("slackerUser", json.dumps({"id": "77", "refresh_token": LIVE})), "gaana_web": ("uToken", GAANA)}
CALLS = {
    "apple_bridge": "fetch('/as/amp-api.music.apple.com/v1/me/library',{headers:{Authorization:'Bearer %s'}})" % APPLE_DEV,
    "spotify_bridge": "fetch('/as/open.spotify.com/api/token?reason=init')",
    "qobuz_web": "var x=new XMLHttpRequest();x.open('GET','/as/www.qobuz.com/api.json/0.2/favorite/getUserFavorites');x.setRequestHeader('X-App-Id','123456789');x.setRequestHeader('X-User-Auth-Token','%s');x.send()" % QOBUZ,
    "anghami_web": "fetch('/as/api.anghami.com/gateway.php?type=GETplaylists&sid=%s')" % SID.replace(":", "%3A"),
    "amazon": "fetch('https://gql.music.amazon.it/',{method:'POST',headers:{'csrf-token':'page-csrf','csrf-rnd':'1','csrf-ts':'2','x-api-key':'k'},body:'{}'}).catch(function(){})",
}
CSS = """<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content="width=device-width"><title>Made up</title><style>body{font:17px -apple-system,sans-serif;background:#111;color:#fff;text-align:center;
padding:12vh 24px}a,button{display:block;width:100%;box-sizing:border-box;border:0;font:inherit;background:#fff;color:#111;border-radius:24px;padding:14px;margin-top:32px;text-decoration:none;font-weight:600}</style>"""
# A made-up MusicKit: Apple's sign-in opens in a window of its own, and the token comes back from it.
KIT = """window.MusicKit={configure:function(c){window.__dt=c.developerToken;return Promise.resolve()},getInstance:function(){return {authorize:function(){return new Promise(function(ok,no){
if(!isSecureContext)return no('the page is not a secure context');if(!crypto.subtle)return no('no crypto.subtle');
var w=open('AT/site/apple/ask','apple');if(!w)return no('no window opened');addEventListener('message',function(e){if(e.data&&e.data.token)ok(e.data.token)})})}}}};
document.dispatchEvent(new Event('musickitloaded'))"""
lock = threading.Lock(); refused = {}; seen = []; stale = []; blocked = []


def note(h, path):
    """How the last request to each made-up page presented itself: the test reads it at /seen."""
    with lock: seen.append({"path": path, "ua": h.headers.get("User-Agent", ""), "cookie": h.headers.get("Cookie", "")}); del seen[:-400]


def page(h, path, q):
    """/site/<service>/<login|home|in|…>; True when answered."""
    _, _, service, *rest = path.split("/"); what = "/".join(rest); note(h, path); at = "http://" + h.headers.get("Host", "")
    html = lambda body, **heads: (h.send(200, CSS + body, "text/html; charset=utf-8", **heads), True)[1]
    if service == "musickit" or path.endswith("musickit.js"): h.send(200, KIT.replace("AT", at), "text/javascript"); return True
    if service == "apple":
        if what == "ask": return html("<h1>A made-up Apple</h1><a id=allow href=/site/apple/yes>Allow</a>")
        return html("<h1>Signed in</h1><script>opener.postMessage({token:'%s'},'*');close()</script>" % APPLE_USER)
    if service == "ticketone": h.send(200, "", "text/plain"); return True
    if service not in KEEP and service not in STORE and service not in CALLS: return False
    known = all(c in h.headers.get("Cookie", "") for c in KEEP.get(service, []))
    if what == "home/robots.txt": h.send(200, "User-agent: *\n", "text/plain"); return True
    if what == "login": return html('<h1>A made-up %s</h1><p>For Trackhop\'s tests: nobody\'s account.</p><a id=allow href=in>Sign in</a>' % service)
    if what == "in":
        script = "localStorage.setItem('in-%s','1');" % service + ("localStorage.setItem(%s,%s);" % tuple(map(json.dumps, STORE[service])) if service in STORE else "")
        h.cookies = [c + "; Path=/; Max-Age=86400" + ("; HttpOnly" if i == 0 else "") for i, c in enumerate(KEEP.get(service, []))]
        return html("<h1>Signed in</h1><script>%slocation.replace('home')</script>" % script)
    if what == "home":
        if service == "ytm" and stale: h.cookies = ["SIDTS=fresh; Path=/; Max-Age=86400"]  # The player's own page turns the session's short-lived cookies.
        call = CALLS.get(service, "")
        return html("<h1>%s, signed in</h1><p id=who></p><script>if(%s){%s}</script>" % (service, "true" if KEEP.get(service) and known else "localStorage.getItem('in-%s')" % service, call))
    return False


def api(h, host, path, q, raw):
    """The answers of the services themselves; None: not one of these."""
    ok = lambda o, code=200, kind="application/json": (h.send(code, o, kind), True)[1]
    cookie = h.headers.get("Cookie", ""); auth = h.headers.get("Authorization", "")
    if path.startswith("/youtubei/") or host == "music.youtube.com":  # From the page itself (no X-Host), or by HTTP.
        if path == "/passed": blocked.clear(); return ok(CSS + "<h1>YouTube Music</h1>", kind="text/html")
        if blocked and path.startswith("/youtubei/"): return ok("<title>Sorry...</title><h1>A made-up block</h1><a id=allow href=http://%s/as/music.youtube.com/passed>Go on</a>" % blocked[0], 429, "text/html")
        if "SAPISID=madeup-sapisid" not in cookie or stale and "SIDTS=fresh" not in cookie: return ok({"error": {"code": 401}}, 401)
        if host == "": h.log_page = True
        if path.endswith("/browse"): return ok({"contents": {"items": [{"musicTwoRowItemRenderer": {"navigationEndpoint": {"browseEndpoint": {"browseId": "VLpl-1"}}, "title": {"runs": [{"text": "Made-up mix"}]}, "subtitle": {"runs": [{"text": "3 songs"}]}}}]}})
        own = "onBehalfOfUser" not in (raw or "")
        if path.endswith("/account/account_menu"): return ok({"accountName": {"runs": [{"text": "yt tester" if own else "yt band"}]}})
        if path.endswith("/account/accounts_list"):  # The account's own profile, and a brand account's.
            return ok({"contents": [{"accountItem": {"accountName": {"simpleText": n}, "isSelected": not page, "hasChannel": True, **({"serviceEndpoint": {"pageIdToken": {"pageId": page}}} if page else {})}} for n, page in (("yt tester", ""), ("yt band", "112233"))]})
        return ok("<script>ytcfg.set({\"INNERTUBE_CLIENT_VERSION\":\"1.20261201.01.00\"})</script>", kind="text/html")
    if host == "www.setlist.fm":
        note(h, "setlist.fm " + path)
        if not path.startswith("/setlist/"): return ok(CSS + "<h1>A made-up setlist site</h1><p>%s</p><a id=allow href=/as/www.setlist.fm/setlist/the-made-ups/2026/made-up-arena-milan-italy-3f00ab1.html>The Made Ups, Milan</a>" % q.get("query", ""), kind="text/html")
        return ok(CSS + '<meta property="og:title" content="The Made Ups Setlist at Made-up Arena, Milan, Italy on November 8, 2026"><h1>The Made Ups</h1><span class="month">Nov</span> <span class="day">8</span> <span class="year">2026</span><ol><li><span class="songLabel">First made-up song</span><li><span class="songLabel">Second made-up song</span></ol>', kind="text/html")
    if host == "www.ticketone.it":
        note(h, "ticketone " + path)
        if "Nobody" in h.path: return ok(CSS + "<h1>Access denied</h1>", kind="text/html")
        day = "%d-06-04T21:00:00+02:00" % (time.gmtime().tm_year + 1)
        event = json.dumps({"@context": "https://schema.org", "@type": "MusicEvent", "name": "The Made Ups", "startDate": day, "url": "https://www.ticketone.it/event/the-made-ups-live-1/",
                            "performer": {"@type": "MusicGroup", "name": "The Made Ups"}, "location": {"@type": "Place", "name": "Made-up Arena", "address": {"@type": "PostalAddress", "addressLocality": "MILANO", "addressCountry": "IT"}}})
        # Behind a cookie banner first; "only necessary" shows the dates.
        return ok(CSS + """<h1>Search</h1><div id=onetrust-banner-sdk style="padding:9px"><button id=onetrust-accept-btn-handler onclick="document.title='all'">Accept all</button><button id=onetrust-reject-all-handler>Only necessary</button></div>
<script>document.getElementById('onetrust-reject-all-handler').onclick=function(){fetch('/site/ticketone/necessary');this.parentNode.remove();var s=document.createElement('script');s.type='application/ld+json';s.textContent=%s;document.body.appendChild(s)}</script>""" % json.dumps(event), kind="text/html")
    if host == "music.apple.com": return ok("<script src=\"/assets/index-madeup.js\"></script>" if path in ("/", "/us/browse") else "no token here", kind="text/html")  # Only the player's own calls have it.
    if host in ("amp-api.music.apple.com", "api.music.apple.com"):
        if auth != "Bearer " + APPLE_DEV and not auth.startswith("Bearer eyJ"): return ok({}, 401)
        if h.headers.get("Music-User-Token") != APPLE_USER: return ok({}, 403)
        return ok({"data": [{"id": "it", "type": "storefronts"}] if path.endswith("/storefront") else []})
    if host == "open.spotify.com":
        if path == "/api/token": return ok({"accessToken": "BQ-made-up", "accessTokenExpirationTimestampMs": int(time.time() * 1000) + 3600000, "isAnonymous": "sp_dc=madeup-dc" not in cookie})
        return ok("<html><script>var v=\"1.2.75.312.g5c3ea2d9\";</script></html>", kind="text/html")
    if host == "clienttoken.spotify.com": return ok({"response_type": "RESPONSE_GRANTED_TOKEN_RESPONSE", "granted_token": {"token": "CT-1", "expires_after_seconds": 1209600, "refresh_after_seconds": 1209600}})
    if host == "www.spotify.com": return ok({"profile": {"username": "spuser", "name": "sp tester"}})
    if of(host, "spotify.com"): return ok({"data": {"me": {"profile": {"username": "spuser", "name": "sp tester"}, "libraryV3": {"__typename": "LibraryPage", "totalCount": 0, "items": []}}}})
    if of(host, "soundcloud.com"):
        if host == "soundcloud.com": return ok('<script crossorigin src="https://a-v2.sndcdn.com/assets/0-abc.js"></script>', kind="text/html")
        if path == "/me" and SC in auth: return ok({"id": 7, "username": "sc tester", "likes_count": 1})
        if "collection" in path or path.startswith("/users/"): return ok({"collection": []})
        return ok({}, 401) if path == "/me" else ok("<html></html>", kind="text/html")
    if host == "a-v2.sndcdn.com": return ok('x={client_id:"abcdefghijklmnopqrstuvwxyz012345"}', kind="text/javascript")
    if host == "audiomack.com": return ok('<script src="/_next/static/chunks/7919-x.js"></script>' if path == "/" else 'let o={API_CONSUMER_SECRET:"stub-consumer-secret-0123",API_CONSUMER_KEY:"stub-web"};', kind="text/html")
    if host == "api.audiomack.com": return ok({"results": {"id": "42", "name": "am tester", "url_slug": "listener"}} if path == "/v1/user" else {"results": []})
    if host == "www.tunefind.com": return ok({"authenticated": "tf_session=madeup" in cookie, "userName": "tf tester"} if path == "/api-request/me" else {"tabs": {}})
    if host == "www.liveone.com": return ok('<script src="https://cdn.liveone.com/s=4.0.1426/js/concat.js"></script><a href="/x?av=8.4.0.1426">', kind="text/html")
    if host == "cdn.liveone.com": return ok('x={client:1,tokenClientId:45,K:"%s",z:2,OAUTH_K:"%s"};' % (key("sign-key"), key("oauth-key-123")), kind="text/javascript")
    if of(host, "liveone.com") or of(host, "slacker.com"):
        if "<" not in raw and "refresh_token" in raw: return ok({"access_token": jwt(accountId=77), "refresh_token": LIVE, "accountId": "77"})
        return ok({"content": []}) if "/presets/" in path else ok("<Session><WSToken>ws-made-up</WSToken></Session>", kind="text/xml")
    if of(host, "gaana.com"):
        if q.get("token") != GAANA: return ok({"msg": "Login Needed!", "user_token_status": 0})
        return ok({"playlist": [], "user_token_status": 1, "username": "ga tester", "user_data": {"username": "ga tester"}})
    if host == "www.qobuz.com":
        if h.headers.get("X-User-Auth-Token") != QOBUZ: return ok({"status": "error", "code": 401, "message": "User authentication is required."}, 401)
        return ok({"user": {"id": 5, "login": "qo tester"}, "playlists": {"offset": 0, "limit": 50, "total": 0, "items": []}})
    if of(host, "anghami.com"): return ok({"status": "ok", "sections": [{"type": "playlist", "data": []}]} if SID in __import__("urllib.parse").parse.unquote(h.path) else {"error": {"code": "111", "message": "Please login again", "logoff": "true"}})
    if host.startswith("music.amazon."): return ok('<script>amznMusic.appConfig = {"accessToken":"Atna|tok","customerId":"A1","customerName":"az tester","marketplaceId":"APJ6JRA9NG5V4","deviceId":"137","deviceType":"A16","csrf":{"token":"t=","ts":"1","rnd":"2"}};</script>', kind="text/html")
    if host.endswith(".music.amazon.it"): return ok({"data": {"user": {"playlists": {"edges": [], "pageInfo": {"hasNextPage": False}}}}})
    return None
