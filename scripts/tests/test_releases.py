"""What the release scripts decide, with a stand-in for docker and gh on the PATH (no network):

    python3 -m unittest discover -s scripts/tests
"""
import hashlib
import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent.parent
COMMIT = "c0ffee" + "0" * 34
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
    s["release"] = {"draft": "--draft" in a, "target": a[a.index("--target") + 1], "assets": names}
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

    def env(self):
        return {**os.environ, "PATH": f"{self.dir / 'bin'}:{os.environ['PATH']}", "FAKE": str(self.state), "DIST": str(self.dir / "dist")}

    def run_script(self, script, *args, **env):
        return subprocess.run([str(SCRIPTS / script), *args], env={**self.env(), **env}, capture_output=True, text=True)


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

    def release(self, release=None, error=None, **env):
        self.state.write_text(json.dumps({"release": release, "error": error, "log": []}))
        r = self.run_script("desktop_release.sh", "2.0", "c0ffee", str(self.dir / "dist"), str(self.dir / "notes.md"), **env)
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

    def test_one_to_be_signed_waits_as_a_draft_with_its_checksums(self):
        r, s = self.release(SIGNED_BY_OWNER="yes")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertTrue(s["release"]["draft"])
        self.assertEqual(sorted(self.names + ["SHA256SUMS"]), sorted(s["release"]["assets"]))
        # Nothing after it runs: the stores wait for the release itself.
        self.assertNotIn("version=", r.stdout)
        sums = (self.dir / "dist" / "SHA256SUMS").read_text().splitlines()
        self.assertEqual(sorted(self.names), sorted(line.split("  ")[1] for line in sums))
        # A later run, before it is signed: the new files, still a draft.
        r, s = self.release({"draft": True, "target": "0ld", "assets": self.names + ["SHA256SUMS"]}, SIGNED_BY_OWNER="yes")
        self.assertEqual({"draft": True, "target": "c0ffee", "assets": sorted(self.names + ["SHA256SUMS"])}, s["release"])
        self.assertNotIn("version=", r.stdout)

    def test_a_draft_already_signed_is_left_to_its_owner(self):
        signed = {"draft": True, "target": "0ld", "assets": self.names + ["SHA256SUMS", "SHA256SUMS.sig"]}
        r, s = self.release(dict(signed), SIGNED_BY_OWNER="yes")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(signed, s["release"])
        self.assertEqual(["view", "view"], s["log"])
        self.assertNotIn("version=", r.stdout)

    def test_checksums_never_join_a_release_that_is_out(self):
        for name in ("SHA256SUMS", "SHA256SUMS.sig", "SHA256SUMS.sig2"):
            (self.dir / "dist" / name).write_text("x")
        for env in ({}, {"SIGNED_BY_OWNER": "yes"}):
            r, s = self.release({"draft": False, "target": "0ld", "assets": self.names}, **env)
            self.assertEqual(0, r.returncode, r.stderr)
            self.assertEqual(sorted(self.names), sorted(s["release"]["assets"]))
            self.assertNotIn("uploaded", s)

    def test_github_not_answering_is_not_a_new_version(self):
        r, s = self.release(error="HTTP 502: Bad Gateway")
        self.assertNotEqual(0, r.returncode)
        self.assertIsNone(s["release"])


# "gh api|release" for the owner's signing script: the state is {"releases": [...], "files": {id: text}, "code": text}.
# "race": a package is replaced right after the signature goes up.
GH_OWNER = '''#!/usr/bin/env python3
import hashlib, json, os, subprocess, sys
path = os.environ["FAKE"]
s = json.load(open(path))
a = sys.argv[1:]
def out(value):
    jq = a[a.index("--jq") + 1] if "--jq" in a else None
    text = json.dumps(value)
    if jq:
        text = subprocess.run(["jq", "-r", jq], input=text, capture_output=True, text=True, check=True).stdout
    print(text, end="")
if a[0] == "api":
    url = next(x for x in a[1:] if x.startswith("repos/"))
    if "/releases/assets/" in url:
        sys.stdout.write(s["files"][url.split("/")[-1]])
    elif "/releases?" in url:
        out(s["releases"])
    elif "/contents/" in url:
        sys.stdout.write(s["code"])
    elif "/commits/" in url:
        out({"commit": {"message": "Bump\\n\\nmore", "author": {"name": "someone", "date": "2026-01-02T03:04:05Z"}}})
    else:
        sys.exit("HTTP 404 " + url)
elif a[:2] == ["release", "upload"]:
    r = next(x for x in s["releases"] if x["tag_name"] == a[2])
    for f in a[3:]:
        if f.startswith("-") or "/" not in f:
            continue
        data = open(f, "rb").read()
        r["assets"] = [x for x in r["assets"] if x["name"] != os.path.basename(f)]
        r["assets"].append({"id": 900 + len(r["assets"]), "name": os.path.basename(f), "size": len(data), "digest": "sha256:" + hashlib.sha256(data).hexdigest()})
    s["uploaded"] = [os.path.basename(f) for f in a[3:] if "/" in f and not f.startswith("-") and os.path.exists(f)]
    if s.get("race"):
        r["assets"][0]["digest"] = "sha256:" + "0" * 64
elif a[:2] == ["release", "edit"]:
    assert "--draft=false" in a, a
    next(x for x in s["releases"] if x["tag_name"] == a[2])["draft"] = False
else:
    sys.exit("unexpected: " + " ".join(a))
json.dump(s, open(path, "w"))
'''


class OwnersSignature(Fake):
    """sign_desktop_release.sh, on the owner's computer, with a throwaway key."""

    def setUp(self):
        super().setUp()
        gh = self.dir / "bin" / "gh"
        gh.write_text(GH_OWNER)
        gh.chmod(0o755)
        self.key, self.public = self.new_key("key")
        self.packages = {f"Trackhop-Desktop-v2.0-{x}": x.encode() for x in ("windows.msi", "linux.tar.gz")}
        self.sums = "".join(f"{hashlib.sha256(b).hexdigest()}  {n}\n" for n, b in self.packages.items())

    def new_key(self, name):
        key = self.dir / name
        subprocess.run(["openssl", "genpkey", "-algorithm", "ed25519", "-out", str(key)], check=True, capture_output=True)
        pub = subprocess.run(["openssl", "pkey", "-in", str(key), "-pubout"], check=True, capture_output=True, text=True).stdout
        return key, pub.splitlines()[1]

    def draft(self, sums=None, draft=True, **more):
        sums = self.sums if sums is None else sums
        assets = [{"id": i, "name": n, "size": len(b), "digest": "sha256:" + hashlib.sha256(b).hexdigest()} for i, (n, b) in enumerate(self.packages.items(), 1)]
        assets.append({"id": 50, "name": "SHA256SUMS", "size": len(sums), "digest": "sha256:" + hashlib.sha256(sums.encode()).hexdigest()})
        return {"releases": [
            {"tag_name": "v9.9", "draft": False, "target_commitish": "x", "assets": []},
            {"tag_name": "server-v2.0", "draft": draft, "target_commitish": COMMIT, "assets": assets},
            {"tag_name": "server-v1.9", "draft": False, "target_commitish": "0ld", "assets": []},
        ], "files": {"50": sums}, "code": f'val EMBEDDED: List<String> = listOf("{self.public}")', **more}

    def sign(self, state, answers="2.0\npublish\n", args=()):
        self.state.write_text(json.dumps(state))
        r = subprocess.run(["bash", str(SCRIPTS / "sign_desktop_release.sh"), "2.0", str(self.key), *args], input=answers,
                           env=self.env(), capture_output=True, text=True)
        s = json.loads(self.state.read_text())
        return r, next(x for x in s["releases"] if x["tag_name"] == "server-v2.0"), s

    def refused(self, state, text, **more):
        r, release, s = self.sign(state, **more)
        self.assertNotEqual(0, r.returncode, r.stdout)
        self.assertIn(text, r.stderr)
        self.assertNotIn("uploaded", s)
        self.assertEqual(state["releases"][1]["draft"], release["draft"])

    def test_it_shows_signs_and_only_then_publishes(self):
        r, release, s = self.sign(self.draft())
        self.assertEqual(0, r.returncode, r.stderr + r.stdout)
        for text in ("2.0", "1.9", COMMIT, "someone", *self.packages):
            self.assertIn(text, r.stdout)
        self.assertEqual(["SHA256SUMS.sig"], s["uploaded"])
        self.assertFalse(release["draft"])

    def test_signed_and_left_as_a_draft_when_not_told_to_publish(self):
        r, release, s = self.sign(self.draft(), answers="2.0\nno\n")
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(["SHA256SUMS.sig"], s["uploaded"])
        self.assertTrue(release["draft"])

    def test_nothing_is_signed_without_the_version_typed(self):
        self.refused(self.draft(), "Nothing was signed", answers="\n")
        self.refused(self.draft(), "Nothing was signed", answers="yes\n")

    def test_a_list_that_is_not_the_drafts_files_is_not_signed(self):
        name = "Trackhop-Desktop-v2.0-windows.msi"
        good = hashlib.sha256(self.packages[name]).hexdigest()
        self.refused(self.draft(self.sums.replace(good, "0" * 64)), name)
        # A line for a file that is not there, one of another version, a file that is not in the list.
        self.refused(self.draft(self.sums + "a" * 64 + "  Trackhop-Desktop-v2.0-extra.zip\n"), "extra.zip")
        self.refused(self.draft(self.sums + "a" * 64 + "  Trackhop-Desktop-v2.1-windows.msi\n"), "v2.1")
        self.refused(self.draft(self.sums.splitlines(True)[0]), "linux.tar.gz")
        self.refused(self.draft(self.sums + "something else\n"), "SHA256SUMS")
        self.refused(self.draft(""), "SHA256SUMS")

    def test_a_release_that_is_out_or_not_newer_is_not_signed(self):
        self.refused(self.draft(draft=False), "is out already")
        old = self.draft()
        old["releases"][2]["tag_name"] = "server-v2.1"
        self.refused(old, "not newer")
        none = self.draft()
        none["releases"].insert(0, {**none["releases"][1], "tag_name": "server-v2.0.1"})
        del none["releases"][2]
        self.state.write_text(json.dumps(none))
        r = subprocess.run(["bash", str(SCRIPTS / "sign_desktop_release.sh"), "2.0", str(self.key)], input="2.0\n", env=self.env(), capture_output=True, text=True)
        self.assertNotEqual(0, r.returncode)
        self.assertIn("no draft", r.stderr)

    def test_a_draft_that_is_not_of_one_commit_is_refused(self):
        state = self.draft()
        state["releases"][1]["target_commitish"] = "main"
        self.refused(state, "main")

    def test_another_key_than_the_programs_is_refused(self):
        self.key, _ = self.new_key("other")
        self.refused(self.draft(), "is not the key")

    def test_a_key_in_the_program_that_is_not_the_owners_stops_it(self):
        _, stranger = self.new_key("stranger")
        state = self.draft()
        state["code"] += stranger
        self.refused(state, "is not the key")

    def test_files_replaced_meanwhile_are_not_published(self):
        r, release, s = self.sign(self.draft(race=True))
        self.assertNotEqual(0, r.returncode)
        self.assertTrue(release["draft"])
        self.assertIn("changed", r.stderr)

    def test_a_second_key_signs_too_while_the_key_changes(self):
        second, public = self.new_key("second")
        state = self.draft()
        state["code"] += public
        r, release, s = self.sign(state, args=(str(second),))
        self.assertEqual(0, r.returncode, r.stderr)
        self.assertEqual(["SHA256SUMS.sig", "SHA256SUMS.sig2"], s["uploaded"])


class WhoSigns(Fake):
    """sign-release.sh who: a release that is out is never signed again."""

    def who(self, answer, code=1, key=True, **env):
        gh = self.dir / "bin" / "gh"
        gh.write_text(f"#!/bin/sh\necho '{answer}'\nexit {code}\n")
        kt = self.dir / "Signing.kt"
        kt.write_text('listOf("MCowBQYDK2VwAyEA' + "A" * 43 + '=")' if key else 'listOf("PLACEHOLDER")')
        return subprocess.run(["bash", str(SCRIPTS.parent / "server/desktop/sign-release.sh"), "who", "2.0"], capture_output=True, text=True,
                              env={**self.env(), "SIGNING_KT": str(kt), "GITHUB_REPOSITORY": "x/y", **env})

    def test_only_a_version_without_its_tag_is_signed(self):
        new = "gh: Not Found (HTTP 404)"
        self.assertEqual("owner\n", self.who(new).stdout)
        self.assertEqual("ci\n", self.who(new, DESKTOP_SIGNING="ci").stdout)
        self.assertEqual("none\n", self.who('{"ref": "refs/tags/server-v2.0"}', code=0, DESKTOP_SIGNING="ci").stdout)
        self.assertEqual("none\n", self.who(new, key=False, DESKTOP_SIGNING="ci").stdout)
        down = self.who("HTTP 502")
        self.assertNotEqual(0, down.returncode)
        self.assertEqual("", down.stdout)


class NoTestKey(Fake):
    def check(self, name, key, jar=True):
        import io, tarfile, zipfile
        data = io.BytesIO()
        with zipfile.ZipFile(data, "w") as z:
            z.writestr("x.txt", "x")
            if key is not None:
                z.writestr("desktop-update-test-key.txt", key)
        f = self.dir / name
        inside = f"Trackhop/app/{'songport-server' if jar else 'other'}-2.0.jar"
        if name.endswith(".zip"):
            with zipfile.ZipFile(f, "w") as z:
                z.writestr(inside, data.getvalue())
        else:
            with tarfile.open(f, "w:gz") as t:
                info = tarfile.TarInfo(inside)
                info.size = len(data.getvalue())
                t.addfile(info, io.BytesIO(data.getvalue()))
        return subprocess.run(["bash", str(SCRIPTS.parent / "server/desktop/no-test-key.sh"), str(f)], capture_output=True, text=True)

    def test_a_package_with_the_test_key_or_none_to_look_into_is_stopped(self):
        for name in ("a.zip", "a.tar.gz"):
            self.assertEqual(0, self.check(name, "").returncode, name)
            self.assertIn("test key", self.check(name, "MCow").stderr)
            self.assertIn("no songport-server jar", self.check(name, "", jar=False).stderr)

    def test_what_cannot_be_looked_into_does_not_pass(self):
        # Every build has the file, empty: one without it was not read, or is no build of ours.
        r = self.check("a.zip", None)
        self.assertNotEqual(0, r.returncode)
        self.assertNotIn("no test key", r.stdout)


if __name__ == "__main__":
    unittest.main()
