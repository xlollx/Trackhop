"""What the release scripts decide, with a stand-in for docker and gh on the PATH (no network):

    python3 -m unittest discover -s scripts/tests
"""
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent
A, B, C = ("sha256:" + c * 64 for c in "abc")
GHCR, OLD, HUB = "ghcr.io/x/trackhop", "ghcr.io/x/songport", "docker.io/x/trackhop"

# "docker buildx imagetools inspect|create" on a registry kept in a JSON file: {"tags": {ref: digest}, "down": [image]}.
DOCKER = '''#!/usr/bin/env python3
import json, os, sys
path = os.environ["FAKE"]
s = json.load(open(path))
a = sys.argv[1:]
assert a[:2] == ["buildx", "imagetools"], a
ref = a[-1] if a[2] == "inspect" else a[a.index("-t") + 1]
if any(ref.startswith(d + ":") for d in s["down"]):
    sys.exit("ERROR: failed to do request: 503 Service Unavailable")
if a[2] == "inspect":
    if ref not in s["tags"]:
        sys.exit("ERROR: " + ref + ": not found")
    print(s["tags"][ref], end="")
else:
    source = a[-1]
    assert "@" in source and source.split("@")[1] in s["tags"].values(), source
    s["tags"][ref] = source.split("@")[1]
    s["log"].append(ref)
    json.dump(s, open(path, "w"))
'''

# "gh release view|create|upload|edit": {"release": null | {"draft", "target", "assets"}, "error": null | text}.
GH = '''#!/usr/bin/env python3
import json, os, sys
path = os.environ["FAKE"]
s = json.load(open(path))
a = sys.argv[1:]
assert a[0] == "release", a
s["log"].append(a[1])
names = [os.path.basename(x) for x in a[3:] if x.startswith(os.environ["DIST"])]
if s["error"]:
    sys.exit(s["error"])
r = s["release"]
if a[1] == "view":
    if r is None:
        sys.exit("release not found")
    print("\\n".join(r["assets"]) if "assets" in a else ("true" if r["draft"] else "false") + " " + r["target"])
elif a[1] == "create":
    s["release"] = {"draft": False, "target": a[a.index("--target") + 1], "assets": names}
elif a[1] == "upload":
    assert "--clobber" in a or not set(names) & set(r["assets"]), "replaced"
    r["assets"] = sorted(set(r["assets"]) | set(names))
    s["uploaded"] = s.get("uploaded", []) + names
elif a[1] == "edit":
    r["draft"] = "--draft=false" not in a
    r["target"] = a[a.index("--target") + 1]
json.dump(s, open(path, "w"))
'''


class Fake(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.dir = Path(self.tmp.name)
        self.state = self.dir / "state.json"
        for name, body in (("docker", DOCKER), ("gh", GH)):
            f = self.dir / "bin" / name
            f.parent.mkdir(exist_ok=True)
            f.write_text(body)
            f.chmod(0o755)

    def run_script(self, script, *args):
        env = {**os.environ, "PATH": f"{self.dir / 'bin'}:{os.environ['PATH']}", "FAKE": str(self.state), "DIST": str(self.dir / "dist")}
        return subprocess.run([str(SCRIPTS / script), *args], env=env, capture_output=True, text=True)


class ImageTags(Fake):
    def registry(self, tags, down=()):
        self.state.write_text(json.dumps({"tags": tags, "down": list(down), "log": []}))

    def saved(self):
        return json.loads(self.state.read_text())

    def new(self, version="2.0"):
        return self.run_script("image_release.sh", "new", version, GHCR, OLD, HUB)

    def complete(self, latest="true", version="2.0"):
        return self.run_script("image_release.sh", "complete", version, latest, GHCR, OLD, HUB)

    @staticmethod
    def everywhere(version, digest):
        return {f"{i}:{version}": digest for i in (GHCR, OLD, HUB)}

    def test_a_version_nobody_has_is_new(self):
        self.registry(self.everywhere("latest", A))
        self.assertEqual("true", self.new().stdout.strip())

    def test_a_version_out_anywhere_is_not_built_again(self):
        self.registry({f"{HUB}:2.0": B})
        self.assertEqual("false", self.new().stdout.strip())

    def test_a_registry_that_does_not_answer_stops_the_run(self):
        self.registry(self.everywhere("latest", A), down=[HUB])
        r = self.new()
        self.assertNotEqual(0, r.returncode)
        self.assertEqual("", r.stdout.strip())
        self.registry({**self.everywhere("latest", A), f"{GHCR}:2.0": B}, down=[HUB])
        self.assertNotEqual(0, self.complete().returncode)

    def test_a_push_that_stopped_half_way_is_completed_with_the_same_image(self):
        # ghcr.io took the version and not "latest"; the other two took nothing.
        self.registry({**self.everywhere("latest", A), f"{GHCR}:2.0": B})
        r = self.complete()
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual({**self.everywhere("latest", B), **self.everywhere("2.0", B)}, self.saved()["tags"])
        # "latest" moves only once the version is everywhere.
        self.assertEqual([f"{OLD}:2.0", f"{HUB}:2.0", f"{GHCR}:latest", f"{OLD}:latest", f"{HUB}:latest"], self.saved()["log"])

    def test_nothing_is_written_when_everything_is_out(self):
        self.registry({**self.everywhere("latest", B), **self.everywhere("2.0", B)})
        self.assertEqual(0, self.complete().returncode)
        self.assertEqual([], self.saved()["log"])

    def test_an_old_run_started_again_leaves_latest_alone(self):
        self.registry({**self.everywhere("latest", C), f"{GHCR}:2.0": B})
        self.assertEqual(0, self.complete(latest="false").returncode)
        self.assertEqual({**self.everywhere("latest", C), **self.everywhere("2.0", B)}, self.saved()["tags"])

    def test_a_version_already_out_is_never_replaced(self):
        self.registry({**self.everywhere("latest", A), f"{GHCR}:2.0": B, f"{HUB}:2.0": C})
        self.assertNotEqual(0, self.complete().returncode)
        self.assertEqual(C, self.saved()["tags"][f"{HUB}:2.0"])
        self.assertEqual(A, self.saved()["tags"][f"{GHCR}:latest"])

    def test_a_version_that_is_nowhere_is_an_error(self):
        self.registry(self.everywhere("latest", A))
        self.assertNotEqual(0, self.complete().returncode)


class DesktopRelease(Fake):
    SUFFIXES = ["windows.msi", "windows.zip", "windows.msix", "macos-arm64.dmg", "macos-x64.dmg", "linux.deb", "linux.tar.gz", "linux-arm64.deb", "linux-arm64.tar.gz"]

    def setUp(self):
        super().setUp()
        (self.dir / "dist").mkdir()
        self.names = [f"Trackhop-Desktop-v2.0-{s}" for s in self.SUFFIXES]
        for n in self.names:
            (self.dir / "dist" / n).write_text(n)
        (self.dir / "notes.md").write_text("notes")

    def release(self, release=None, error=None):
        self.state.write_text(json.dumps({"release": release, "error": error, "log": []}))
        r = self.run_script("desktop_release.sh", "2.0", "c0ffee", str(self.dir / "dist"), str(self.dir / "notes.md"))
        return r, json.loads(self.state.read_text())

    def test_a_new_version_is_released_with_every_file(self):
        r, s = self.release()
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(sorted(self.names), sorted(s["release"]["assets"]))
        self.assertEqual("version=2.0", r.stdout.strip().splitlines()[-1])

    def test_a_missing_file_stops_it_before_anything_is_published(self):
        (self.dir / "dist" / self.names[3]).unlink()
        r, s = self.release()
        self.assertNotEqual(0, r.returncode)
        self.assertIn(self.names[3], r.stderr)
        self.assertEqual([], s["log"])

    def test_a_draft_left_half_way_is_completed_and_published(self):
        r, s = self.release({"draft": True, "target": "0ld", "assets": self.names[:2]})
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual({"draft": False, "target": "c0ffee", "assets": sorted(self.names)}, s["release"])
        self.assertEqual(sorted(self.names), sorted(s["uploaded"]))
        self.assertIn("version=2.0", r.stdout)

    def test_a_release_that_is_out_gets_only_what_it_is_missing(self):
        flatpak = "Trackhop-Desktop-v2.0-linux.flatpak"
        (self.dir / "dist" / flatpak).write_text("x")
        r, s = self.release({"draft": False, "target": "0ld", "assets": self.names})
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual([flatpak], s["uploaded"])
        self.assertNotIn("version=", r.stdout)
        # Out since this very commit (a re-run): the stores still get it.
        r, s = self.release({"draft": False, "target": "c0ffee", "assets": self.names + [flatpak]})
        self.assertNotIn("uploaded", s)
        self.assertIn("version=2.0", r.stdout)

    def test_github_not_answering_is_not_a_new_version(self):
        r, s = self.release(error="HTTP 502: Bad Gateway")
        self.assertNotEqual(0, r.returncode)
        self.assertIsNone(s["release"])


if __name__ == "__main__":
    unittest.main()
