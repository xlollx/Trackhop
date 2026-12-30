#!/usr/bin/env bash
# Self-hosted music servers in docker, all with the same 12-song library, for LiveServersIT:
#   scripts/live_servers.sh up [server...]     # prints the env to export, then
#   cd android && gradle :core:test --tests '*LiveServersIT*'
#   scripts/live_servers.sh down [server...]
# Servers: navidrome jellyfin (the default), gonic airsonic subsonic ampache jellyfin108 plex, or all;
# and, for MoreServersE2E, lyrion mopidy koel funkwhale and, only when asked for by name, emby.
# Needs docker, curl, python3 and ffmpeg. Data under $SONGPORT_IT_DIR (default /tmp/songport-it);
# containers are named $SONGPORT_IT_NAME-<server> (default songport-it), so two copies can coexist
# as long as their ports differ. Docker Hub images can come from a mirror: SONGPORT_IT_HUB=mirror.gcr.io/
#
# SONGPORT_IT_EXTRA=1 adds what the end-to-end workflow (.github/workflows/e2e-servers.yml, SelfHostedE2E)
# needs on top of the 12 songs: two files without any tags (Untagged/) and 24 tagged ones (Bulk/, enough
# for the target's size check). Images can be pinned with SONGPORT_IT_<SERVER>_IMAGE (NAVIDROME, JELLYFIN,
# JELLYFIN108, GONIC, ...), the default is latest.
#
# Lyrion, Mopidy, Koel and Funkwhale (MoreServersE2E) get a small library of their own, all invented:
# nine songs with a cover inside, under more/. They are not in "all", which is LiveServersIT's.
#
# Emby starts only with SONGPORT_IT_EMBY_TERMS=accepted, set by the person whose machine or account it is:
# "Downloading any Emby software constitutes acceptance of these terms" (https://emby.media/terms.html),
# and a script does not accept terms for anybody. Its server needs no paid key for a music library: the
# Emby Premiere feature matrix (emby.media/support) lists library organization, browsing and playback as free.
#
# Accounts: admin / songport where a script can set the password (Navidrome, Jellyfin; Ampache: it),
# the server's default admin / admin otherwise (Gonic, Airsonic-Advanced, Subsonic). Plex runs
# unclaimed, never signed in to plex.tv, with every network allowed without a token: the
# connector's X-Plex-Token is then any string.
set -euo pipefail
DIR=${SONGPORT_IT_DIR:-/tmp/songport-it}
NAME=${SONGPORT_IT_NAME:-songport-it}
HUB=${SONGPORT_IT_HUB:-}
PASS=songport
# Every server on 127.0.0.1 only; a port can be moved with SONGPORT_IT_<SERVER>_PORT.
port() { local v="SONGPORT_IT_${1}_PORT"; echo "${!v:-$2}"; }
ND_PORT=$(port NAVIDROME 4533) JF_PORT=$(port JELLYFIN 8096) GONIC_PORT=$(port GONIC 4747) AIRSONIC_PORT=$(port AIRSONIC 4040)
SUBSONIC_PORT=$(port SUBSONIC 4041) AMPACHE_PORT=$(port AMPACHE 8090) JF108_PORT=$(port JELLYFIN108 8097) PLEX_PORT=$(port PLEX 32401)
ND=http://127.0.0.1:$ND_PORT
JF=http://127.0.0.1:$JF_PORT
WANT=12; [ -z "${SONGPORT_IT_EXTRA:-}" ] || WANT=38
image() { local v="SONGPORT_IT_${1}_IMAGE"; echo "${!v:-$2}"; }
ALL="navidrome jellyfin gonic airsonic subsonic ampache jellyfin108 plex"
MORE="lyrion mopidy koel funkwhale emby"
LYRION_PORT=$(port LYRION 9000) MOPIDY_PORT=$(port MOPIDY 6680) KOEL_PORT=$(port KOEL 8091) FUNKWHALE_PORT=$(port FUNKWHALE 8092) EMBY_PORT=$(port EMBY 8098)

library() {
  # artist|album|year|ext|isrc|title — accents, "feat.", a remaster suffix, one title by two artists.
  while IFS='|' read -r artist album year ext isrc n title; do
    d="$DIR/media/$artist/$album"; mkdir -p "$d"; f="$d/$n $title.$ext"
    [ -f "$f" ] && continue
    tag=ISRC; [ "$ext" = mp3 ] && tag=TSRC
    ffmpeg -nostdin -loglevel error -f lavfi -i "sine=frequency=$((300 + 40 * 10#$n)):duration=8" -ac 1 \
      -metadata artist="$artist" -metadata album_artist="$artist" -metadata album="$album" -metadata title="$title" \
      -metadata track="$((10#$n))" -metadata date="$year" -metadata "$tag=$isrc" "$f"
  done <<'LIB'
Metallica|Master of Puppets|2020|mp3|USEE10001001|01|Battery
Metallica|Master of Puppets|2020|mp3|USEE10001002|02|Master of Puppets
Metallica|Master of Puppets|2020|mp3|USEE10001003|03|Orion (Remastered 2017)
Måneskin|Teatro d'ira|2020|mp3|ITB002100001|01|Zitti e buoni
Måneskin|Teatro d'ira|2020|mp3|ITB002100002|02|Coraline
Måneskin|Teatro d'ira|2020|mp3|ITB002100003|03|Home
Beyoncé|Renaissance|2019|flac|USSM12200001|01|Café Noir
Beyoncé|Renaissance|2019|flac|USSM12200002|02|Énergie (feat. Pharrell)
Beyoncé|Renaissance|2019|flac|USSM12200003|03|Home
Daft Punk|Discovery|2019|flac|GBDUW0000059|01|One More Time
Daft Punk|Discovery|2019|flac|GBDUW0000060|02|Digital Love
Daft Punk|Discovery|2019|flac|GBDUW0000061|03|Something About Us (feat. Romanthony)
LIB
  [ -z "${SONGPORT_IT_EXTRA:-}" ] || extras
}

extras() {
  local d="$DIR/media/Untagged/Nameless Album"; mkdir -p "$d"
  # No tags at all, not even the encoder's: the server names them after their folders and files.
  [ -f "$d/01 Hit The Lights.mp3" ] || ffmpeg -nostdin -loglevel error -f lavfi -i "sine=frequency=500:duration=6" -ac 1 -map_metadata -1 \
    -fflags +bitexact -flags:a +bitexact -write_id3v2 0 -write_xing 0 "$d/01 Hit The Lights.mp3"
  [ -f "$d/02 Fade To Black.flac" ] || ffmpeg -nostdin -loglevel error -f lavfi -i "sine=frequency=520:duration=6" -ac 1 -map_metadata -1 \
    -fflags +bitexact -flags:a +bitexact "$d/02 Fade To Black.flac"
  local i n; d="$DIR/media/Bulk/Bulk Band/Bulk Album"; mkdir -p "$d"
  for i in $(seq 1 24); do
    n=$(printf %02d "$i"); [ -f "$d/$n Bulk Song $n.mp3" ] && continue
    ffmpeg -nostdin -loglevel error -f lavfi -i "sine=frequency=$((600 + 10 * i)):duration=3" -ac 1 -metadata artist="Bulk Band" \
      -metadata album_artist="Bulk Band" -metadata album="Bulk Album" -metadata title="Bulk Song $n" -metadata track="$i" -metadata date=2022 "$d/$n Bulk Song $n.mp3"
  done
}

# The invented library: nine songs of 4 seconds, each file with its album's picture inside.
MORE_SONGS=9
more_library() {
  local artist album year ext isrc n title d f tag i=0; mkdir -p "$DIR/more"
  while IFS='|' read -r artist album year ext isrc n title; do
    i=$((i + 1)); d="$DIR/more/$artist/$album"; mkdir -p "$d"; f="$d/$n $title.$ext"
    [ -f "$f" ] && continue
    [ -f "$DIR/$year.png" ] || ffmpeg -nostdin -loglevel error -f lavfi -i "testsrc=size=300x300:rate=1:duration=1,hue=h=$((year % 100 * 15))" -frames:v 1 "$DIR/$year.png"
    tag=ISRC; [ "$ext" = mp3 ] && tag=TSRC
    ffmpeg -nostdin -loglevel error -f lavfi -i "sine=frequency=$((300 + 40 * i)):duration=4" -i "$DIR/$year.png" -map 0:a -map 1:v -c:v copy \
      -disposition:v attached_pic -ac 2 -ar 44100 -metadata artist="$artist" -metadata album_artist="$artist" -metadata album="$album" -metadata title="$title" \
      -metadata track="$((10#$n))" -metadata date="$year" -metadata "$tag=$isrc" "$f"
  done <<'LIB'
Paper Lantern Test|Tin Harbour|2001|mp3|QZTST0100001|01|Seven Kettles
Paper Lantern Test|Tin Harbour|2001|mp3|QZTST0100002|02|Lighthouse Counting
Paper Lantern Test|Tin Harbour|2001|mp3|QZTST0100003|03|Doorbell (Remastered 2011)
Élan Fictif|Été Imaginé|2002|flac|QZTST0200001|01|Café Zéro
Élan Fictif|Été Imaginé|2002|flac|QZTST0200002|02|Nuage à Louer (feat. Nobody Real)
Élan Fictif|Été Imaginé|2002|flac|QZTST0200003|03|Doorbell
Madeup Quartet|Square Wheels|2003|mp3|QZTST0300001|01|Square Wheels
Madeup Quartet|Square Wheels|2003|mp3|QZTST0300002|02|Umbrella Arithmetic
Madeup Quartet|Square Wheels|2003|mp3|QZTST0300003|03|Gravel & Honey
LIB
}

# Until the URL answers JSON: Jellyfin serves a "starting up" page first.
wait_for() { for _ in $(seq 240); do curl -sf -H 'Accept: application/json' "$1" | python3 -c 'import json,sys; json.load(sys.stdin)' 2>/dev/null && return; sleep 1; done; echo "timeout: $1" >&2; exit 1; }
json() { python3 -c "import json,sys; print(json.load(sys.stdin)$1)"; }
# Polls $1 until it prints $WANT, 12 (songs indexed), running $2 now and then to ask for a scan. Prints the last count.
until_12() { local n=0; for i in $(seq 150); do n=$(eval "$1" 2>/dev/null || echo 0); [ "${n:-0}" -ge "$WANT" ] 2>/dev/null && break; if [ $((i % 10)) = 5 ]; then eval "${2:-true}" >/dev/null 2>&1 || true; fi; sleep 2; done; echo "$n"; }
# Subsonic API, plain password: these scripted calls are not what is tested.
sub() { curl -s "$1/rest/$2?u=$3&p=$4&v=1.13.0&c=it&f=json${5:-}"; }
sub_songs() { sub "$1" getRandomSongs "$2" "$3" '&size=50' | json '["subsonic-response"].get("randomSongs",{}).get("song",[]).__len__()'; }
run() { local c=$1; shift; docker rm -f "$NAME-$c" >/dev/null 2>&1 || true; docker run -d --name "$NAME-$c" "$@" >/dev/null; }

# ------------------------------------------------------------------ Navidrome
up_navidrome() {
  mkdir -p "$DIR/nd"
  run nd -p "127.0.0.1:$ND_PORT:4533" -e ND_SCANSCHEDULE=1m ${SONGPORT_IT_EXTRA:+-e ND_SCANNER_PURGEMISSING=always} -v "$DIR/media:/music:ro" -v "$DIR/nd:/data" "${HUB}$(image NAVIDROME deluan/navidrome:latest)"
  wait_for "$ND/rest/ping?f=json"
  curl -s -o /dev/null -H 'Content-Type: application/json' -X POST "$ND/auth/createAdmin" -d "{\"username\":\"admin\",\"password\":\"$PASS\"}" || true
  local n; n=$(until_12 "sub $ND search3 admin $PASS '&query=&songCount=50' | json '[\"subsonic-response\"].get(\"searchResult3\",{}).get(\"song\",[]).__len__()'")
  echo "Navidrome $(sub $ND ping admin $PASS | json '["subsonic-response"].get("serverVersion")') ($n songs)" >&2
  echo "export SONGPORT_IT_NAVIDROME_URL=$ND SONGPORT_IT_NAVIDROME_USER=admin SONGPORT_IT_NAVIDROME_PASS=$PASS"
}

# ------------------------------------------------------------------ Jellyfin: latest on the host network, 10.8 on a port
jellyfin_setup() { # url container envprefix
  local url=$1 c=$2
  # Jellyfin answers, then restarts its listener while it loads: trust its own health check first.
  for _ in $(seq 180); do [ "$(docker inspect -f '{{.State.Health.Status}}' "$c")" = healthy ] && break; sleep 1; done
  wait_for "$url/System/Info/Public"
  local auth='MediaBrowser Client="songport-it", Device="it", DeviceId="songport-it", Version="1"' wizard=None
  # The wizard state shows once the server has loaded; the startup calls fail before that.
  for _ in $(seq 60); do
    wizard=$(curl -s "$url/System/Info/Public" | json '.get("StartupWizardCompleted")' 2>/dev/null || echo None)
    [ "$wizard" != None ] && break; sleep 1
  done
  sleep 2
  if [ "$wizard" != True ]; then
    curl -sf -H "Authorization: $auth" -H 'Content-Type: application/json' -X POST "$url/Startup/Configuration" -d '{"UICulture":"en-US","MetadataCountryCode":"US","PreferredMetadataLanguage":"en"}'
    curl -sf -H "Authorization: $auth" "$url/Startup/User" >/dev/null
    curl -sf -H "Authorization: $auth" -H 'Content-Type: application/json' -X POST "$url/Startup/User" -d "{\"Name\":\"admin\",\"Password\":\"$PASS\"}"
    curl -sf -H "Authorization: $auth" -X POST "$url/Startup/Complete"
  fi
  local tok
  tok=$(curl -sf -H "Authorization: $auth" -H 'Content-Type: application/json' -X POST "$url/Users/AuthenticateByName" -d "{\"Username\":\"admin\",\"Pw\":\"$PASS\"}" | json '["AccessToken"]')
  auth="$auth, Token=\"$tok\""
  if ! curl -sf -H "Authorization: $auth" "$url/Library/VirtualFolders" | grep -q '"/music"'; then
    curl -sf -H "Authorization: $auth" -H 'Content-Type: application/json' -X POST \
      "$url/Library/VirtualFolders?name=Music&collectionType=music&paths=%2Fmusic&refreshLibrary=true" -d '{"LibraryOptions":{}}'
  fi
  # The first scan can run before the folder is readable and find nothing: ask again now and then.
  local n
  n=$(until_12 "curl -s -H 'Authorization: $auth' '$url/Items?IncludeItemTypes=Audio&Recursive=true&Limit=0' | json '[\"TotalRecordCount\"]'" \
    "curl -s -o /dev/null -H 'Authorization: $auth' -X POST '$url/Library/Refresh'")
  echo "Jellyfin $(curl -s "$url/System/Info/Public" | json '["Version"]') ($n songs)" >&2
  echo "export SONGPORT_IT_$3_URL=$url SONGPORT_IT_$3_USER=admin SONGPORT_IT_$3_PASS=$PASS"
}
up_jellyfin() {
  mkdir -p "$DIR/jf/config" "$DIR/jf/cache"
  run jf -p "127.0.0.1:$JF_PORT:8096" -v "$DIR/media:/music:ro" -v "$DIR/jf/config:/config" -v "$DIR/jf/cache:/cache" "${HUB}$(image JELLYFIN jellyfin/jellyfin:latest)"
  jellyfin_setup "$JF" "$NAME-jf" JELLYFIN
}
# 10.8 gives each copy of a song in a playlist its own entry id (10.9 shares them): the other removal path.
up_jellyfin108() {
  mkdir -p "$DIR/jf108/config" "$DIR/jf108/cache"
  run jf108 -p "127.0.0.1:$JF108_PORT:8096" -v "$DIR/media:/music:ro" -v "$DIR/jf108/config:/config" -v "$DIR/jf108/cache:/cache" "${HUB}$(image JELLYFIN108 jellyfin/jellyfin:10.8.13)"
  jellyfin_setup "http://127.0.0.1:$JF108_PORT" "$NAME-jf108" JELLYFIN108
}

# ------------------------------------------------------------------ other Subsonic API servers
up_gonic() {
  local u=http://127.0.0.1:$GONIC_PORT; mkdir -p "$DIR/gonic/data" "$DIR/gonic/cache" "$DIR/gonic/podcasts" "$DIR/gonic/playlists"
  run gonic -p "127.0.0.1:$GONIC_PORT:80" -e GONIC_MUSIC_PATH=/music -e GONIC_PODCAST_PATH=/podcasts -e GONIC_PLAYLISTS_PATH=/playlists \
    -e GONIC_CACHE_PATH=/cache -e GONIC_DB_PATH=/data/gonic.db -e GONIC_SCAN_AT_START_ENABLED=true \
    -v "$DIR/media:/music:ro" -v "$DIR/gonic/data:/data" -v "$DIR/gonic/cache:/cache" -v "$DIR/gonic/podcasts:/podcasts" -v "$DIR/gonic/playlists:/playlists" \
    "${HUB}$(image GONIC sentriz/gonic:latest)"
  wait_for "$u/rest/ping?f=json"
  local n; n=$(until_12 "sub_songs $u admin admin" "sub $u startScan admin admin")
  echo "Gonic $(sub "$u" ping admin admin | json '["subsonic-response"].get("serverVersion")') ($n songs)" >&2
  echo "export SONGPORT_IT_GONIC_URL=$u SONGPORT_IT_GONIC_USER=admin SONGPORT_IT_GONIC_PASS=admin"
}
java_subsonic() { # name port image label envprefix: Airsonic-Advanced and the original Subsonic start alike
  local c=$1 u=http://127.0.0.1:$2; mkdir -p "$DIR/$c"
  # A container removed while running leaves its HSQLDB lock behind, and the next one would not start.
  docker rm -f "$NAME-$c" >/dev/null 2>&1 || true; rm -f "$DIR/$c"/db/*.lck
  if [ "$c" = airsonic ]; then
    run "$c" -p "127.0.0.1:$2:4040" -e PUID=0 -e PGID=0 -v "$DIR/media:/music:ro" -v "$DIR/$c:/config" "$3"
  else
    run "$c" -p "127.0.0.1:$2:4040" -e APP_UID=0 -e APP_GID=0 -v "$DIR/media:/music:ro" -v "$DIR/$c:/subsonic" "$3"
  fi
  # The servlet container answers long before the API does.
  local ok=
  for _ in $(seq 240); do sub "$u" ping admin admin | grep -q '"ok"' && ok=1 && break; sleep 1; done
  [ -n "$ok" ] || { echo "timeout: $u (docker logs $NAME-$c)" >&2; exit 1; }
  local n; n=$(until_12 "sub_songs $u admin admin" "sub $u startScan admin admin")
  echo "$4, API $(sub "$u" ping admin admin | json '["subsonic-response"]["version"]') ($n songs)" >&2
  echo "export SONGPORT_IT_$5_URL=$u SONGPORT_IT_$5_USER=admin SONGPORT_IT_$5_PASS=admin"
}
up_airsonic() { java_subsonic airsonic "$AIRSONIC_PORT" lscr.io/linuxserver/airsonic-advanced:latest Airsonic-Advanced AIRSONIC; }
# Subsonic 6.1, the original server (API 1.16.0): a fresh install runs its 30-day API trial.
up_subsonic() { java_subsonic subsonic "$SUBSONIC_PORT" "${HUB}hurricane/subsonic:latest" "Subsonic 6" SUBSONIC; }

# Ampache checks a Subsonic token against a separate "Subsonic password", which its CLI sets for
# non-admin users only: the user under test is "it" (the account password works only as p=).
up_ampache() {
  local u=http://127.0.0.1:$AMPACHE_PORT c="$NAME-ampache" cli; mkdir -p "$DIR/ampache/mysql" "$DIR/ampache/config"
  run ampache -p "127.0.0.1:$AMPACHE_PORT:80" -e MYSQL_PASS=mysqlpw -e DB_NAME=ampache -e DB_HOST=localhost -e DB_USER=admin -e DB_PASSWORD=mysqlpw \
    -e AMPACHE_DB_USER=ampache -e AMPACHE_DB_PASSWORD=ampachepw -e AMPACHE_ADMIN_USER=admin -e AMPACHE_ADMIN_PASSWORD=$PASS -e AMPACHE_ADMIN_EMAIL=admin@example.invalid \
    -v "$DIR/media:/media:ro" -v "$DIR/ampache/mysql:/var/lib/mysql" -v "$DIR/ampache/config:/var/www/config" "${HUB}ampache/ampache:latest"
  # The first start installs the database, then hands over to supervisord.
  for _ in $(seq 180); do docker logs "$c" 2>&1 | grep -q "supervisord started" && break; sleep 2; done
  for _ in $(seq 60); do sub "$u" ping admin $PASS | grep -q '"ok"' && break; sleep 2; done
  cli() { docker exec -u www-data "$c" php /var/www/bin/cli "$@" >/dev/null 2>&1; }
  if [ ! -f "$DIR/ampache/config/.songport-it" ]; then
    cli run:addCatalog music /media
    cli admin:addUser it -p $PASS -e it@example.invalid -l 25
    cli admin:updateUser -p $PASS it
    touch "$DIR/ampache/config/.songport-it"
  fi
  local n; n=$(until_12 "sub_songs $u it $PASS" "cli run:updateCatalog")
  echo "Ampache $(sub "$u" ping it $PASS | json '["subsonic-response"].get("serverVersion")') ($n songs)" >&2
  echo "export SONGPORT_IT_AMPACHE_URL=$u SONGPORT_IT_AMPACHE_USER=it SONGPORT_IT_AMPACHE_PASS=$PASS"
}

# ------------------------------------------------------------------ Plex
up_plex() {
  local u=http://127.0.0.1:$PLEX_PORT; mkdir -p "$DIR/plex/config" "$DIR/plex/transcode"
  # Unclaimed (no PLEX_CLAIM): it is never signed in to plex.tv, and every client counts as local.
  run plex -p "127.0.0.1:$PLEX_PORT:32400" -e ALLOWED_NETWORKS=0.0.0.0/0 -e TZ=UTC \
    -v "$DIR/media:/music:ro" -v "$DIR/plex/config:/config" -v "$DIR/plex/transcode:/transcode" "${HUB}plexinc/pms-docker:latest"
  wait_for "$u/identity"
  # /identity answers while the plugins still load ("startState"), and a library added then is refused (400).
  for _ in $(seq 120); do curl -s -H 'Accept: application/json' "$u/identity" | grep -q startState || break; sleep 1; done
  for _ in $(seq 60); do curl -sf -o /dev/null "$u/library/sections" && break; sleep 1; done
  if ! curl -s "$u/library/sections" | grep -q 'title="Music"'; then
    # The files' own tags: nothing is fetched from Plex's metadata servers.
    curl -sf -o /dev/null -X POST "$u/library/sections?name=Music&type=artist&agent=tv.plex.agents.none&scanner=Plex%20Music&language=xn&location=%2Fmusic"
  fi
  local n; n=$(until_12 "curl -s -H 'Accept: application/json' '$u/library/sections/1/all?type=10' | json '[\"MediaContainer\"][\"size\"]'" \
    "curl -s '$u/library/sections/1/refresh'")
  echo "Plex $(curl -s -H 'Accept: application/json' "$u/identity" | json '["MediaContainer"]["version"]') ($n songs)" >&2
  echo "export SONGPORT_IT_PLEX_URL=$u SONGPORT_IT_PLEX_TOKEN=songport-it"
}

# ------------------------------------------------------------------ the servers of MoreServersE2E
# Lyrion's own command interface (JSON-RPC); the words of the command as a JSON array.
lms() { curl -s ${LMS_AUTH:+-u "$LMS_AUTH"} -H 'Content-Type: application/json' -d "{\"id\":1,\"method\":\"slim.request\",\"params\":[\"0\",$2]}" "$1/jsonrpc.js"; }
up_lyrion() {
  local u=http://127.0.0.1:$LYRION_PORT n; mkdir -p "$DIR/lyrion/config" "$DIR/lyrion/playlist"
  run lyrion -p "127.0.0.1:$LYRION_PORT:9000" -v "$DIR/more:/music:ro" -v "$DIR/lyrion/config:/config" -v "$DIR/lyrion/playlist:/playlist" \
    "${HUB}$(image LYRION lmscommunity/lyrionmusicserver:stable)"
  for _ in $(seq 120); do lms "$u" '["version","?"]' | grep -q _version && break; sleep 1; done
  # What its settings pages save: the folders, then (last) "password protection", stored as they store it, sha1 in base64.
  lms "$u" '["pref","wizardDone",1]' >/dev/null
  lms "$u" '["pref","playlistdir","/playlist"]' >/dev/null
  lms "$u" '["pref","mediadirs",["/music"]]' >/dev/null
  n=$(WANT=$MORE_SONGS until_12 "lms $u '[\"titles\",0,1]' | json '[\"result\"][\"count\"]'" "lms $u '[\"rescan\"]'")
  for _ in $(seq 60); do lms "$u" '["rescan","?"]' | grep -q '"_rescan":"\?0' && break; sleep 1; done
  # Plays, counted by the server itself: its own web stream is a player, and hears one song twice and another once.
  local player song
  curl -sN "$u/stream.mp3" -o /dev/null & player=$!
  sleep 2
  for song in '01%20Seven%20Kettles' '01%20Seven%20Kettles' '02%20Lighthouse%20Counting'; do
    lms "$u" '["players",0,1]' | json '["result"]["players_loop"][0]["playerid"]' | while read -r id; do
      curl -s -o /dev/null -d "{\"id\":1,\"method\":\"slim.request\",\"params\":[\"$id\",[\"playlist\",\"play\",\"file:///music/Paper%20Lantern%20Test/Tin%20Harbour/$song.mp3\"]]}" "$u/jsonrpc.js"
    done
    sleep 8
  done
  kill "$player" 2>/dev/null || true
  lms "$u" '["pref","username","admin"]' >/dev/null
  lms "$u" "[\"pref\",\"password\",\"$(python3 -c 'import base64,hashlib,sys; print(base64.b64encode(hashlib.sha1(sys.argv[1].encode()).digest()).decode().rstrip("="))' "$PASS")\"]" >/dev/null
  lms "$u" '["pref","authorize",1]' >/dev/null
  echo "Lyrion $(LMS_AUTH="admin:$PASS" lms "$u" '["version","?"]' | json '["result"]["_version"]') ($n songs)" >&2
  echo "export SONGPORT_IT_LYRION_URL=$u SONGPORT_IT_LYRION_USER=admin SONGPORT_IT_LYRION_PASS=$PASS"
}

# Mopidy has no container image of its own: scripts/live_servers.d builds one from its packages.
# It has no users: whoever reaches it uses it.
up_mopidy() {
  local u=http://127.0.0.1:$MOPIDY_PORT n here img; here="$(cd "$(dirname "$0")" && pwd)/live_servers.d"; img=$(image MOPIDY "$NAME-mopidy-local")
  docker image inspect "$img" >/dev/null 2>&1 || docker build -q -t "$img" -f "$here/mopidy.Dockerfile" "$here" >&2
  mkdir -p "$DIR/mopidy/playlists"
  run mopidy -p "127.0.0.1:$MOPIDY_PORT:6680" -v "$DIR/more:/music:ro" -v "$DIR/mopidy/playlists:/playlists" "$img"
  mopidy_rpc() { curl -s -H 'Content-Type: application/json' -d "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"$1\"${2:+,\"params\":$2}}" "$u/mopidy/rpc"; }
  # It scans before it listens, so the first answer already has the library.
  n=$(WANT=$MORE_SONGS until_12 "mopidy_rpc core.library.browse '{\"uri\":\"local:directory?type=track\"}' | json '[\"result\"].__len__()'")
  echo "Mopidy $(mopidy_rpc core.get_version | json '["result"]') ($n songs)" >&2
  echo "export SONGPORT_IT_MOPIDY_URL=$u"
}

# Koel in its smallest form: its image with SQLite, no database server, nothing fetched from outside. Its
# installer makes the admin account; an app signs in with that account's Subsonic API key, never the password.
up_koel() {
  local u=http://127.0.0.1:$KOEL_PORT c="$NAME-koel" n key; mkdir -p "$DIR/koel/data"
  [ -f "$DIR/koel/env" ] || printf '%s\n' APP_NAME=Koel APP_ENV=production "APP_URL=$u" APP_KEY= DB_CONNECTION=sqlite-persistent \
    DB_DATABASE=/data/koel.sqlite MEDIA_PATH=/music USE_MUSICBRAINZ=false > "$DIR/koel/env"
  [ -f "$DIR/koel/data/koel.sqlite" ] || : > "$DIR/koel/data/koel.sqlite"
  # Koel's web user writes both, whatever its number is.
  chmod 777 "$DIR/koel/data"; chmod 666 "$DIR/koel/env" "$DIR/koel/data/koel.sqlite"
  run koel -p "127.0.0.1:$KOEL_PORT:80" -v "$DIR/koel/env:/var/www/html/.env" -v "$DIR/koel/data:/data" -v "$DIR/more:/music:ro" "${HUB}$(image KOEL phanan/koel:latest)"
  wait_for "$u/rest/ping?f=json"
  docker exec -u www-data "$c" php artisan koel:scan >&2
  key=$(docker exec -u www-data "$c" php artisan koel:subsonic:apikey admin@koel.dev | tr -d '\r\n')
  n=$(WANT=$MORE_SONGS until_12 "sub $u search3 admin@koel.dev $key '&query=&songCount=50' | json '[\"subsonic-response\"][\"searchResult3\"][\"song\"].__len__()'")
  echo "Koel $(sub "$u" ping admin@koel.dev "$key" | json '["subsonic-response"].get("serverVersion")') ($n songs)" >&2
  echo "export SONGPORT_IT_KOEL_URL=$u SONGPORT_IT_KOEL_USER=admin@koel.dev SONGPORT_IT_KOEL_PASS=$key"
}

# Funkwhale: its two images (the API and the web front, which gives the Subsonic API its /rest) with the
# database and the cache they need, on a network of their own. The user is made with its command line, the
# songs imported in place, and the separate "Subsonic password" asked for as the settings page does.
up_funkwhale() {
  local u=http://127.0.0.1:$FUNKWHALE_PORT net="$NAME-funkwhale" api front lib csrf key jar n opts
  api="${HUB}$(image FUNKWHALE funkwhale/api:latest)"; front="${HUB}$(image FUNKWHALE_FRONT funkwhale/front:latest)"
  mkdir -p "$DIR/funkwhale/data"
  docker network inspect "$net" >/dev/null 2>&1 || docker network create "$net" >/dev/null
  run funkwhale-db --network "$net" --network-alias postgres -e POSTGRES_HOST_AUTH_METHOD=trust \
    "${HUB}$(image FUNKWHALE_DB postgres:15-alpine)"
  run funkwhale-redis --network "$net" --network-alias redis "${HUB}$(image FUNKWHALE_REDIS redis:7-alpine)"
  opts=(--network "$net" -v "$DIR/more:/music:ro" -v "$DIR/funkwhale/data:/srv/funkwhale/data" -e DATABASE_URL=postgresql://postgres@postgres:5432/postgres
    -e CACHE_URL=redis://redis:6379/0 -e "FUNKWHALE_HOSTNAME=127.0.0.1:$FUNKWHALE_PORT" -e FUNKWHALE_PROTOCOL=http -e FUNKWHALE_API_PORT=5000
    -e "DJANGO_SECRET_KEY=$(python3 -c 'import secrets; print(secrets.token_hex(32))')" -e THROTTLING_ENABLED=false
    -e MEDIA_ROOT=/srv/funkwhale/data/media -e STATIC_ROOT=/srv/funkwhale/data/static -e MUSIC_DIRECTORY_PATH=/music -e MUSIC_DIRECTORY_SERVE_PATH=/music)
  for _ in $(seq 60); do docker exec "$NAME-funkwhale-db" pg_isready -h 127.0.0.1 -U postgres >/dev/null 2>&1 && break; sleep 1; done
  docker run --rm "${opts[@]}" "$api" migrate 2>&1 | tail -3 >&2
  run funkwhale "${opts[@]}" --network-alias api "$api" gunicorn
  run funkwhale-front --network "$net" -p "127.0.0.1:$FUNKWHALE_PORT:80" -v "$DIR/more:/music:ro" -v "$DIR/funkwhale/data:/srv/funkwhale/data:ro" \
    -e "FUNKWHALE_HOSTNAME=127.0.0.1:$FUNKWHALE_PORT" -e FUNKWHALE_PROTOCOL=http -e NGINX_MAX_BODY_SIZE=100M \
    -e MEDIA_ROOT=/srv/funkwhale/data/media -e MUSIC_DIRECTORY_PATH=/music "$front"
  wait_for "$u/api/v1/instance/nodeinfo/2.0/"
  fw() { docker exec -e FUNKWHALE_CLI_USER_PASSWORD=$PASS "$NAME-funkwhale" funkwhale-manage "$@"; }
  fw fw users create --username listener --email listener@example.invalid >&2
  lib=$(fw create_library listener --name me --privacy-level me | grep -oE '[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}' | head -1)
  fw import_files "$lib" /music --recursive --in-place --noinput 2>&1 | tail -5 >&2
  jar="$DIR/funkwhale/cookies"
  # Its sign-in form wants a CSRF cookie and the same value in a header; the sign-in answers with new ones.
  csrf=$(python3 -c 'import secrets; print(secrets.token_hex(16))')
  curl -sf -o /dev/null -c "$jar" -H "Cookie: csrftoken=$csrf" -H "X-CSRFToken: $csrf" -H "Referer: $u/" -d username=listener -d "password=$PASS" "$u/api/v2/users/login"
  csrf=$(awk '$6 == "csrftoken" { print $7 }' "$jar")
  key=$(curl -sf -b "$jar" -H "X-CSRFToken: $csrf" -H "Referer: $u/" -X POST "$u/api/v2/users/listener/subsonic-token/" | json '["subsonic_api_token"]')
  n=$(WANT=$MORE_SONGS until_12 "sub $u search3 listener $key '&query=&songCount=50' | json '[\"subsonic-response\"][\"searchResult3\"][\"song\"].__len__()'")
  echo "Funkwhale $(sub "$u" ping listener "$key" | json '["subsonic-response"].get("funkwhaleVersion")') ($n songs)" >&2
  echo "export SONGPORT_IT_FUNKWHALE_URL=$u SONGPORT_IT_FUNKWHALE_USER=listener SONGPORT_IT_FUNKWHALE_PASS=$key"
}

# Emby, its official image. The first-start wizard's calls are the web client's own (its API reference does not
# list them); the library is the documented POST /Library/VirtualFolders, with nothing fetched from outside.
up_emby() {
  [ "${SONGPORT_IT_EMBY_TERMS:-}" = accepted ] || {
    echo "emby: read https://emby.media/terms.html; downloading Emby accepts them. If you do, set SONGPORT_IT_EMBY_TERMS=accepted" >&2; exit 3; }
  local u=http://127.0.0.1:$EMBY_PORT n tok uid auth='MediaBrowser Client="songport-it", Device="it", DeviceId="songport-it", Version="1"'
  mkdir -p "$DIR/emby/config"
  run emby -p "127.0.0.1:$EMBY_PORT:8096" -e "UID=$(id -u)" -e "GID=$(id -g)" -v "$DIR/more:/music:ro" -v "$DIR/emby/config:/config" \
    "${HUB}$(image EMBY emby/embyserver:4.9.5.0)"
  wait_for "$u/emby/System/Info/Public"
  em() { curl -s -H "X-Emby-Authorization: $auth" ${tok:+-H "X-Emby-Token: $tok"} -H 'Content-Type: application/json' -X "$1" "$u/emby$2" ${3:+-d "$3"}; }
  signin() { em POST /Users/AuthenticateByName "{\"Username\":\"admin\",\"Pw\":\"$1\"}"; }
  tok=$(signin "$PASS" | json '["AccessToken"]' 2>/dev/null || true)
  if [ -z "$tok" ]; then
    em POST /Startup/Configuration '{"UICulture":"en-US","MetadataCountryCode":"US","PreferredMetadataLanguage":"en"}' >/dev/null
    em GET /Startup/User >/dev/null
    em POST /Startup/User "{\"Name\":\"admin\",\"Password\":\"$PASS\"}" >/dev/null
    em POST /Startup/Complete >/dev/null
    tok=$(signin "$PASS" | json '["AccessToken"]' 2>/dev/null || true)
    # A wizard that ignores the password leaves the account without one: set as the documented call does.
    if [ -z "$tok" ]; then
      read -r tok uid < <(signin '' | python3 -c 'import json,sys; j=json.load(sys.stdin); print(j["AccessToken"], j["User"]["Id"])') || true
      [ -n "$tok" ] || { echo "emby: no sign-in after the first-start wizard (docker logs $NAME-emby)" >&2; exit 1; }
      em POST "/Users/$uid/Password" "{\"Id\":\"$uid\",\"CurrentPw\":\"\",\"NewPw\":\"$PASS\"}" >/dev/null
      tok=''; tok=$(signin "$PASS" | json '["AccessToken"]')
    fi
  fi
  em GET /Library/VirtualFolders/Query | grep -q '"/music"' || em POST /Library/VirtualFolders \
    '{"Name":"Music","CollectionType":"music","RefreshLibrary":true,"Paths":["/music"],"LibraryOptions":{"ContentType":"music","PathInfos":[{"Path":"/music"}],"EnableInternetProviders":false}}' >/dev/null
  n=$(WANT=$MORE_SONGS until_12 "em GET '/Items?IncludeItemTypes=Audio&Recursive=true&Limit=0' | json '[\"TotalRecordCount\"]'" "em POST /Library/Refresh")
  echo "Emby $(em GET /System/Info/Public | json '["Version"]') ($n songs)" >&2
  echo "export SONGPORT_IT_EMBY_URL=$u SONGPORT_IT_EMBY_USER=admin SONGPORT_IT_EMBY_PASS=$PASS"
}

# ------------------------------------------------------------------
container() { case $1 in navidrome) echo nd ;; jellyfin) echo jf ;; jellyfin108) echo jf108 ;; *) echo "$1" ;; esac; }
servers() {
  local s="${*:-navidrome jellyfin}" x
  [ "$s" = all ] && s=$ALL
  for x in $s; do case " $ALL $MORE " in *" $x "*) ;; *) echo "unknown server: $x" >&2; exit 2 ;; esac; done
  echo "$s"
}
up() {
  local s x lib='' more=''; s=$(servers "$@")
  for x in $s; do case " $MORE " in *" $x "*) more=1 ;; *) lib=1 ;; esac; done
  [ -z "$lib" ] || library
  [ -z "$more" ] || more_library
  for x in $s; do "up_$x"; done
}
down() { local s x; s=$(servers "${@:-all}"); for x in $s; do docker rm -f "$NAME-$(container "$x")" >/dev/null 2>&1 || true
  [ "$x" != funkwhale ] || { docker rm -f "$NAME-funkwhale-front" "$NAME-funkwhale-redis" "$NAME-funkwhale-db"; docker network rm "$NAME-funkwhale"; } >/dev/null 2>&1 || true; done; }

cmd=${1:-}; shift || true
case "$cmd" in
  up) up "$@" ;;
  down) down "$@" ;;
  *) echo "usage: $0 up|down [all | $ALL $MORE]" >&2; exit 2 ;;
esac
