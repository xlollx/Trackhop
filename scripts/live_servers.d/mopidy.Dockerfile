# Mopidy for scripts/live_servers.sh. The project publishes no container image, only packages: the
# current ones from PyPI, every one by its hash (mopidy-requirements.txt), on a pinned Debian. With
# Mopidy-Local, the library; the M3U playlists are in Mopidy itself. (Debian 13's own mopidy-local
# 3.2.1 does not load: it needs a Python module, imghdr, that Debian 13's Python no longer has.)
FROM debian:trixie-slim@sha256:faa19aad47c2bab02ff384beff2e98af8a452d6a089015a639b502e123d48979
# PyGObject is Debian's (python3-gi): the wheel would have to be compiled.
RUN apt-get update && apt-get install -y --no-install-recommends python3-venv python3-gi gir1.2-gstreamer-1.0 \
    gir1.2-gst-plugins-base-1.0 gstreamer1.0-plugins-good && rm -rf /var/lib/apt/lists/*
COPY mopidy.conf /etc/mopidy-e2e.conf
COPY mopidy-requirements.txt /tmp/requirements.txt
RUN python3 -m venv --system-site-packages /opt/mopidy && /opt/mopidy/bin/pip install --no-cache-dir --no-deps --require-hashes -r /tmp/requirements.txt
ENV PATH=/opt/mopidy/bin:$PATH
EXPOSE 6680
CMD ["sh", "-c", "mopidy --config /etc/mopidy-e2e.conf local scan && exec mopidy --config /etc/mopidy-e2e.conf"]
