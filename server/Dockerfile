# Trackhop server: the sync engine of the Android app behind a small web page, for a server or a NAS.
# Build from the repository root:  docker build -f server/Dockerfile -t trackhop .
# Guide: docs/guide/docker.md (https://trackhop.org/guide/docker)

# The build stage runs on the builder's own platform: its output is JVM bytecode, the same for every
# architecture, so a multi-platform image (amd64, arm64 for a NAS or a Raspberry Pi) compiles once.
FROM --platform=$BUILDPLATFORM gradle:8.14.3-jdk17@sha256:ce50078d456e497bc86b76d386503e84aa45416d85069ad66bc072bf07566b25 AS build
# The libraries first, some 130 files, in a layer that a change of code or of version does not make again: the same build
# from the build files alone, on one empty class for each module. Maven Central refuses for a while an address that asks
# too much (429 "Too Many Requests", GitHub's machines at times): asked again after 1, 3 and 5 minutes.
WORKDIR /libraries
COPY server/build.gradle server/settings.gradle server/gradle.properties server/
COPY android/core/build.gradle android/core/
COPY android/ytm/build.gradle android/ytm/
COPY android/yandex/build.gradle android/yandex/
RUN mkdir -p android/app && touch android/app/build.gradle && echo 0 > server/VERSION \
    && for module in server android/core android/ytm android/yandex; do \
         mkdir -p $module/src/main/kotlin && echo 'class Empty' > $module/src/main/kotlin/Empty.kt; done
RUN for wait in 60 180 300; do gradle -p server installDist --no-daemon --quiet && exit; sleep $wait; done; \
    gradle -p server installDist --no-daemon --quiet

WORKDIR /src
# Only what the server build reads: the engine, the YouTube Music client, the Yandex Music
# connector, the Spotify and Deezer web clients (server/build.gradle picks them out of :bridge's
# sources), the app's texts and version, the server itself.
COPY android/core android/core
COPY android/ytm android/ytm
COPY android/yandex android/yandex
COPY android/bridge/src/main/java android/bridge/src/main/java
COPY android/app/build.gradle android/app/build.gradle
COPY android/app/src/main/res android/app/src/main/res
# The texts of the tools the store builds do not have.
COPY android/app/src/full/res android/app/src/full/res
COPY server server
RUN gradle -p server installDist --no-daemon --quiet

# What both images below take from here, at the paths it has in them: so the browser image can take it from
# a published release instead (--build-context files=docker-image://…, .github/workflows/browser-image.yml),
# and be made again every week with the browser's updates and the very same Trackhop.
FROM scratch AS files
COPY --from=build /src/server/build/install/songport-server /opt/songport
COPY --chmod=755 server/docker-entrypoint.sh /usr/local/bin/trackhop-entrypoint
COPY --chmod=755 server/docker-cli.sh /usr/local/bin/trackhop

# The `browser` image (--target browser; the tags `browser` and `<version>-browser`): the same server and,
# beside it, an ordinary Chromium on a virtual display, so that people sign in to the web players inside
# Trackhop's own page (docs/desktop-webengine.md). As one container it is the whole server; started with
# the command `browser` it is only the browser, for a second container next to the plain image.
# Debian: its Chromium is a package with quick security updates, on amd64 and arm64 (Ubuntu's is a Snap).
FROM eclipse-temurin:17-jre@sha256:7b3f930567d8ba7b2abb76dda6a57a4ee8d626e561358e59913dd10a86284acf AS java
# By digest like the others; its packages are brought up to date below each time it is made, Chromium with them.
FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979 AS browser
LABEL org.opencontainers.image.title="Trackhop server with a browser" \
      org.opencontainers.image.description="Trackhop server, and the browser its web connectors sign in with" \
      org.opencontainers.image.source="https://github.com/xlollx/Trackhop" \
      org.opencontainers.image.licenses="AGPL-3.0-only"
# Fonts for the twelve languages, Mesa for the pages that draw with WebGL, tini to clear away the
# processes a closed browser leaves.
# Not chromium-sandbox: a program with root's rights that the containers' rules keep from working anyway.
RUN apt-get update && apt-get upgrade -y && apt-get install -y --no-install-recommends \
        chromium tigervnc-standalone-server xkb-data x11-xkb-utils libgl1-mesa-dri libegl1 \
        fonts-liberation fonts-dejavu-core fonts-noto-cjk fonts-noto-color-emoji ca-certificates curl tini tzdata \
    && rm -rf /var/lib/apt/lists/* /usr/share/doc /usr/share/man
RUN groupadd --system songport && useradd --system --gid songport --home-dir /data songport \
    && groupadd --system browser && useradd --system --gid browser --home-dir /browser browser \
    && mkdir -p /data /browser && chown songport:songport /data && chown browser:browser /browser && chmod 700 /browser
COPY --from=java /opt/java/openjdk /opt/java/openjdk
COPY server/browser-policies.json /etc/chromium/policies/managed/trackhop.json
COPY --from=files /opt/songport /opt/songport
COPY --from=files /usr/local/bin/trackhop-entrypoint /usr/local/bin/trackhop /usr/local/bin/
ENV JAVA_HOME=/opt/java/openjdk SONGPORT_DATA=/data SONGPORT_PORT=8080 LANG=C.UTF-8 LC_ALL=C.UTF-8 PATH="/usr/local/bin:/opt/songport/bin:/opt/java/openjdk/bin:${PATH}"
ENV SONGPORT_SERVER_OPTS="-XX:+ExitOnOutOfMemoryError" TRACKHOP_WITH_BROWSER=1
# Two pools of native memory for all threads, not eight for each core: 25 to 43 MB less in use, with as many syncs (measured over three hours, 209-264 MB against 242-307, on the plain image).
ENV MALLOC_ARENA_MAX=2
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=60s --timeout=5s --start-period=60s --retries=3 \
    CMD if [ -e /tmp/trackhop-only-browser ]; then bash -c ': < /dev/tcp/127.0.0.1/9333'; else curl -fsS -o /dev/null "http://127.0.0.1:${SONGPORT_PORT:-8080}/health"; fi || exit 1
ENTRYPOINT ["/usr/bin/tini", "--", "/usr/local/bin/trackhop-entrypoint"]

# The server's own image, the one built when no target is named.
# By digest, so that an image is only made of what was tried: Dependabot proposes the newer one each week, with its security fixes.
FROM eclipse-temurin:17-jre@sha256:7b3f930567d8ba7b2abb76dda6a57a4ee8d626e561358e59913dd10a86284acf
LABEL org.opencontainers.image.title="Trackhop server" \
      org.opencontainers.image.description="Keeps playlists in sync between music services, on your own server" \
      org.opencontainers.image.source="https://github.com/xlollx/Trackhop" \
      org.opencontainers.image.licenses="AGPL-3.0-only"
# The system user, the install path and the SONGPORT_* variables keep their names from before the
# rename to Trackhop: existing data volumes and compose files rely on them.
RUN groupadd --system songport && useradd --system --gid songport --home-dir /data songport \
    && mkdir -p /data && chown songport:songport /data
COPY --from=files / /
# No USER: the entrypoint starts as root only to give /data to the songport user (or PUID/PGID), then
# runs the server as that user (server/docker-entrypoint.sh).
# UTF-8 file names (a playlist file "Città.csv").
# `docker exec <container> trackhop …` is the command line (Cli.kt), through /usr/local/bin/trackhop
# (server/docker-cli.sh: as the server's user); bin/ on the PATH after it.
ENV SONGPORT_DATA=/data SONGPORT_PORT=8080 LANG=C.UTF-8 LC_ALL=C.UTF-8 PATH="/usr/local/bin:/opt/songport/bin:${PATH}"
# Out of memory, the JVM ends instead of going on half-broken (threads of the store or the network
# gone): the container stops, its restart policy starts it again, and the next start says which runs
# were cut short (RunMarks). In the start script's own variable, so a JAVA_OPTS of the user's (-Xmx)
# adds to it instead of replacing it.
ENV SONGPORT_SERVER_OPTS="-XX:+ExitOnOutOfMemoryError"
# Two pools of native memory for all threads, not eight for each core: 25 to 43 MB less in use, with as many syncs (measured over three hours, 209-264 MB against 242-307).
ENV MALLOC_ARENA_MAX=2
VOLUME /data
EXPOSE 8080
# Unhealthy when the server does not answer, or when /health says its minute loop has stopped
# (Runner.lastTick): Docker, Portainer, Unraid and monitors see it. curl, else wget.
HEALTHCHECK --interval=60s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS -o /dev/null "http://127.0.0.1:${SONGPORT_PORT:-8080}/health" || wget -q -O /dev/null "http://127.0.0.1:${SONGPORT_PORT:-8080}/health" || exit 1
ENTRYPOINT ["/usr/local/bin/trackhop-entrypoint"]
