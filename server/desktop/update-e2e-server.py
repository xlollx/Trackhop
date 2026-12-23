"""A stand-in for GitHub for update-e2e.sh (desktop-update.yml), on 127.0.0.1 only.

    python3 update-e2e-server.py <dir> <port>

What Trackhop Desktop asks when SONGPORT_UPDATE_SOURCE points here (DesktopUpdater.Source):
  /api/releases                     the versions in <dir>/listed (newest first), as GitHub lists releases
  /api/releases/tags/server-v<v>    that release, published three days ago (old enough to install by itself)
  /download/server-v<v>/<file>      <dir>/releases/server-v<v>/<file>; when <file>.cut is there too, only its
                                    first half, though all of it is promised (a connection that drops)
"""
import http.server
import json
import os
import sys
import time
import urllib.parse

ROOT = os.path.abspath(sys.argv[1])
PORT = int(sys.argv[2])


class StandIn(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        path = urllib.parse.urlparse(self.path).path
        if path == "/api/releases":
            with open(os.path.join(ROOT, "listed")) as f:
                listed = f.read().split()
            body = [{"tag_name": "server-v" + v, "draft": False, "prerelease": True,
                     "html_url": "https://github.com/xlollx/Trackhop/releases/tag/server-v" + v} for v in listed]
            return self.answer(200, json.dumps(body).encode(), "application/json")
        if path.startswith("/api/releases/tags/server-v"):
            published = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(time.time() - 3 * 86400))
            body = {"tag_name": path.rsplit("/", 1)[1], "published_at": published}
            return self.answer(200, json.dumps(body).encode(), "application/json")
        parts = path.split("/")
        if len(parts) == 4 and parts[1] == "download" and parts[2].startswith("server-v") and ".." not in parts and parts[3]:
            f = os.path.join(ROOT, "releases", parts[2], parts[3])
            if os.path.isfile(f):
                with open(f, "rb") as fh:
                    body = fh.read()
                return self.answer(200, body, "application/octet-stream", len(body) // 2 if os.path.exists(f + ".cut") else None)
        self.answer(404, b"not found", "text/plain")

    def answer(self, code, body, kind, stop_at=None):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body[:stop_at])
        if stop_at is not None:
            self.close_connection = True

    def log_message(self, fmt, *args):
        sys.stderr.write("stand-in GitHub: " + (fmt % args) + "\n")


http.server.ThreadingHTTPServer(("127.0.0.1", PORT), StandIn).serve_forever()
