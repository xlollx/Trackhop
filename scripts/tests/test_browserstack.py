"""The BrowserStack script against a made-up API: which phones it takes, what it prints, what it deletes."""
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import unittest
import zipfile
from http.server import BaseHTTPRequestHandler, HTTPServer

SCRIPT = os.path.join(os.path.dirname(__file__), "../../.github/scripts/browserstack.py")
PHONES = [("ios", "iPhone 12", "14"), ("ios", "iPhone 13", "15"), ("ios", "iPhone SE 2022", "15"), ("ios", "iPhone 18 Pro Max", "27"),
          ("ios", "iPhone 18 Pro", "27"), ("ios", "iPhone 16", "27"), ("ios", "iPad 9th", "15"), ("android", "Samsung Galaxy S26", "16.0"),
          ("android", "Samsung Galaxy S25", "17.0"), ("android", "Samsung Galaxy Tab S12", "17.0"), ("android", "Google Pixel 11", "17.0"),
          ("android", "Google Pixel 3", "9.0"), ("android", "Xiaomi Redmi Note 11", "11.0"),
          ("android", "OnePlus 13R", "15.0")]


class Api(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def answer(self):
        s, body = self.server, self.rfile.read(int(self.headers.get("Content-Length") or 0))
        s.calls.append(f"{self.command} {self.path}")
        code, out = 200, {"success": True}
        if self.path == "/devices.json":
            out = [{"os": o, "device": d, "os_version": v} for o, d, v in PHONES]
        elif self.path.endswith("/resultbundle"):
            packed = io.BytesIO()
            with zipfile.ZipFile(packed, "w") as z:
                z.writestr("a.xcresult/Data/data.0~x", b"\x89PNG the picture")
                z.writestr("a.xcresult/Data/data.0~y", b"the phone's id")
            out = packed.getvalue()
        elif "/builds?" in self.path:
            out = [{"id": "b1"}]
        elif self.path.endswith("/app"):
            out = {"app_url": "bs://a1"}
        elif self.path.endswith("/test-suite"):
            out = {"test_suite_url": "bs://t1"}
        elif self.path.endswith("/build"):
            s.build, out = json.loads(body), {"build_id": "b1"}
        elif "/sessions/" in self.path:
            out = {"testcases": {"data": [{"class": "x.Flow", "testcases": [{"name": "one", "status": s.result, "video": f"{s.home}/v/session#t=0,5",
                                                                                         "instrumentation_log": s.log}]}]}}
        elif self.path == "/v/log":
            out = "the-user the-key https://a.b/c java.lang.AssertionError PHONE: a code is set: false"
        elif self.path == "/v/session":
            out = "a video"
        elif self.command == "GET":
            phones = [d.rsplit("-", 1) for d in s.build["devices"]]
            out = {"status": "running" if s.running else s.result, "devices": [{"device": d, "os_version": v, "sessions": [{"id": "s1", "status": s.result}]} for d, v in phones]}
        text = out if isinstance(out, bytes) else json.dumps(out).encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(text)))
        self.end_headers()
        self.wfile.write(text)

    do_GET = do_POST = do_DELETE = answer


class BrowserStack(unittest.TestCase):
    def setUp(self):
        self.api = HTTPServer(("127.0.0.1", 0), Api)
        self.api.calls, self.api.result, self.api.build, self.api.running = [], "passed", None, False
        threading.Thread(target=self.api.serve_forever, daemon=True).start()
        self.api.log = "https://elsewhere/log"
        self.api.home = f"http://127.0.0.1:{self.api.server_port}"
        self.dir = tempfile.TemporaryDirectory()
        self.file = os.path.join(self.dir.name, "x.ipa")
        open(self.file, "w").close()

    def tearDown(self):
        self.api.shutdown()
        self.api.server_close()
        self.dir.cleanup()

    def script(self, *args, key="the-key", **more):
        env = {"PATH": os.environ["PATH"], "RUNNER_TEMP": self.dir.name, "BROWSERSTACK_API": self.api.home, "OUT": os.path.join(self.dir.name, "out"),
               "BROWSERSTACK_EVERY": "0", "BROWSERSTACK_WAITS": "0", "BROWSERSTACK_USERNAME": "the-user", "BROWSERSTACK_ACCESS_KEY": key, "no_proxy": "127.0.0.1", **more}
        done = subprocess.run([sys.executable, SCRIPT, *args], env=env, capture_output=True, text=True)
        said = done.stdout + done.stderr
        self.assertIsNone(re.search(r"the-user|the-key|\w+://", said), said)
        return done.returncode, said

    def test_without_the_secrets_nothing_is_sent(self):
        code, said = self.script("check", key="")
        self.assertEqual(1, code)
        self.assertIn("BROWSERSTACK_ACCESS_KEY", said)
        self.assertEqual([], self.api.calls)

    def test_iphones(self):
        code, said = self.script("iphone", self.file, self.file, "PhoneUITests/one, PhoneUITests/two")
        # The made-up phones run only "one": a test that nobody ran is not a green run.
        self.assertEqual(1, code)
        self.assertIn("| iPhone SE 2022, 15 | PhoneUITests.two | never ran | |", said)
        self.assertEqual(0, self.script("iphone", self.file, self.file, "PhoneUITests/one")[0])
        self.assertEqual(["iPhone SE 2022-15", "iPhone 18 Pro-27"], self.api.build["devices"])
        self.assertEqual(["PhoneUITests/one"], self.api.build["only-testing"])
        self.script("clean")
        self.assertEqual({"DELETE /xcuitest/v2/apps/a1", "DELETE /xcuitest/v2/test-suites/t1"}, set(self.api.calls[-2:]))

    def test_the_newest_run_is_read_again_without_starting_one(self):
        self.api.build = {"devices": ["iPhone 16-18"]}
        code, said = self.script("iphone", self.file, self.file, "PhoneUITests", DEVICES="last")
        self.assertEqual(0, code)
        self.assertIn("| iPhone 16, 18 | Flow.one | passed |", said)
        # Of Xcode's bundle only the pictures come out.
        self.assertEqual(["picture-01.png", "video.mp4"], sorted(os.listdir(os.path.join(self.dir.name, "out", "iPhone-16-18"))))
        self.assertEqual([], [c for c in self.api.calls if c.startswith("POST")])

    def test_a_run_too_long_is_stopped_and_told(self):
        self.api.running = True
        code, said = self.script("iphone", self.file, self.file, "PhoneUITests", BROWSERSTACK_LONGEST="1", BROWSERSTACK_EVERY="0.2")
        self.assertEqual(1, code)
        self.assertIn("POST /xcuitest/v2/builds/b1/stop", self.api.calls)
        self.assertIn("| iPhone SE 2022, 15 | Flow.one | passed |", said)

    def test_the_log_is_kept_without_the_login(self):
        self.api.result, self.api.log = "failed", self.api.home + "/v/log"
        self.assertIn("Google Pixel 11, 17.0: a code is set: false", self.script("android", self.file, self.file, "ChromeFlowTest")[1])
        with open(os.path.join(self.dir.name, "out", "Google-Pixel-11-17-0", "one.txt")) as f:
            self.assertEqual('"… … … java.lang.AssertionError PHONE: a code is set: false"', f.read())

    def test_android_phones_and_a_failure(self):
        self.api.result = "failed"
        self.assertEqual(1, self.script("android", self.file, self.file, "ChromeFlowTest")[0])
        self.assertEqual(["Google Pixel 3-9.0", "Google Pixel 11-17.0", "Samsung Galaxy S26-16.0", "Xiaomi Redmi Note 11-11.0"], self.api.build["devices"])
        self.assertEqual(["com.xlollx.songport.flows.ChromeFlowTest"], self.api.build["class"])
        # The video is kept; the log was not on BrowserStack's own address, and nobody else gets the login.
        self.assertEqual(["video.mp4"], os.listdir(os.path.join(self.dir.name, "out", "Google-Pixel-3-9-0")))


if __name__ == "__main__":
    unittest.main()
