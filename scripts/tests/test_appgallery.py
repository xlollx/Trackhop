"""The AppGallery step (appgallery.yml), run against a pretend AppGallery: what a second run does with what the first left."""
import os
import pathlib
import subprocess
import tempfile
import textwrap
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]

# In curl's place: writes down every request and answers as Huawei does.
CURL = '''#!/usr/bin/env python3
import json, os, sys
args = sys.argv[1:]
if "@-" in args: sys.stdin.read()
url = next(a for a in args if a.startswith("https://"))
method = args[args.index("-X") + 1] if "-X" in args else "GET"
with open(os.environ["CALLS"], "a") as f: f.write(method + " " + url.split("?")[0].rsplit("/", 1)[-1] + "\\n")
ok = {"ret": {"code": 0, "msg": "success"}}
if "/oauth2/" in url: print(json.dumps({"access_token": "t"}))
elif "appid-list" in url: print(json.dumps({**ok, "appids": [{"key": "Trackhop", "value": "1"}]}))
elif "app-info?" in url: print(json.dumps({**ok, "appInfo": json.loads(os.environ["HAS"])}))
elif "for-obs" in url: print(json.dumps({**ok, "urlInfo": {"url": "https://files.example/put", "objectId": "o", "headers": {"A": "b"}}}))
else: print(json.dumps(ok))
'''


def step():
    """The bash of the step "Upload, notes, submit"."""
    lines = (ROOT / ".github/workflows/appgallery.yml").read_text(encoding="utf-8").splitlines()
    start = lines.index("      - name: Upload, notes, submit")
    start = next(i for i in range(start, len(lines)) if lines[i].strip() == "run: |") + 1
    body = []
    for line in lines[start:]:
        if line.strip() and not line.startswith(" " * 10):
            break
        body.append(line)
    return textwrap.dedent("\n".join(body))


class AppGalleryStepTest(unittest.TestCase):
    def go(self, has, submit="true"):
        with tempfile.TemporaryDirectory() as d:
            d = pathlib.Path(d)
            (d / "bin").mkdir()
            (d / "bin/curl").write_text(CURL)
            (d / "bin/curl").chmod(0o755)
            (d / "dist").mkdir()
            (d / "dist/Trackhop-v2.5.0-appgallery.apk").write_bytes(b"apk")
            env = {**os.environ, "PATH": f"{d}/bin:{os.environ['PATH']}", "CALLS": str(d / "calls"), "HAS": has, "SUBMIT": submit,
                   "API": "https://connect.example/api", "PACKAGE": "p", "TAG": "v2.5.0", "CODE": "209", "REMARK": "", "CLIENT_ID": "c", "CLIENT_SECRET": "s"}
            run = subprocess.run(["bash", "-e", "-c", step()], cwd=d, env=env, capture_output=True, text=True, timeout=60)
            return run.returncode, (d / "calls").read_text().split("\n"), run.stdout + run.stderr

    def test_a_new_release_is_uploaded_and_submitted(self):
        code, calls, out = self.go('{"versionNumber": "2.4.6", "releaseState": 0}')
        self.assertEqual(0, code, out)
        self.assertIn("PUT put", calls)
        self.assertIn("PUT app-file-info", calls)
        self.assertIn("POST app-submit", calls)

    def test_a_draft_left_by_an_earlier_run_is_submitted_without_a_second_upload(self):
        code, calls, out = self.go('{"versionNumber": "2.5.0", "releaseState": 7}')
        self.assertEqual(0, code, out)
        self.assertNotIn("PUT put", calls)
        self.assertNotIn("PUT app-file-info", calls)
        self.assertIn("POST app-submit", calls)

    def test_one_in_review_or_out_is_left_alone(self):
        for state in (0, 3, 4, 5):
            code, calls, out = self.go('{"versionNumber": "2.5.0", "releaseState": %d}' % state)
            self.assertEqual(0, code, out)
            self.assertNotIn("POST app-submit", calls)
            self.assertNotIn("PUT put", calls)

    def test_a_draft_that_was_asked_for_stays_one(self):
        code, calls, out = self.go('{"versionNumber": "2.5.0", "releaseState": 7}', submit="false")
        self.assertEqual(0, code, out)
        self.assertNotIn("POST app-submit", calls)


if __name__ == "__main__":
    unittest.main()
