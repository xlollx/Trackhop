"""When CodeQL may leave Java and Kotlin out (.github/scripts/java-changed.sh), on small repositories made here:

    python3 -m unittest discover -s scripts/tests
"""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[2] / ".github/scripts/java-changed.sh"
ENV = {"PATH": os.environ["PATH"], "HOME": "/nonexistent", "GIT_CONFIG_NOSYSTEM": "1",
       **{f"GIT_{who}_{what}": "x@example.org" for who in ("AUTHOR", "COMMITTER") for what in ("NAME", "EMAIL")}}


class JavaChanged(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.origin, self.clone = Path(tmp.name, "origin"), Path(tmp.name, "clone")
        self.git("init", "-q", "-b", "main", str(self.origin), at=tmp.name)
        self.commit({"android/A.kt": "a", "docs/index.md": "a"})

    def git(self, *args, at=None):
        return subprocess.run(["git", *args], cwd=at or self.origin, env=ENV, check=True, capture_output=True, text=True).stdout.strip()

    def commit(self, files, remove=()):
        for name, text in files.items():
            path = self.origin / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
        for name in remove:
            (self.origin / name).unlink()
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", "x")
        return self.git("rev-parse", "HEAD")

    def pull_request(self, files, remove=(), depth=2):
        """What actions/checkout leaves for a pull request: GitHub's merge commit, two commits deep."""
        self.git("checkout", "-q", "-b", "topic")
        for name, text in files.items():
            self.commit({name: text})  # one commit a file: every commit counts, not the last one
        if remove:
            self.commit({}, remove)
        self.git("checkout", "-q", "main")
        self.commit({"android/Main.kt": "main moved on"})  # not the pull request's: must not count
        self.git("-c", "merge.directoryRenames=false", "merge", "-q", "--no-ff", "-m", "merge", "topic")
        return self.answer(depth, EVENT="pull_request")

    def answer(self, depth, **env):
        self.git("clone", "-q", "--depth", str(depth), f"file://{self.origin}", str(self.clone))
        r = subprocess.run([str(SCRIPT)], cwd=self.clone, env={**ENV, **env}, capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn(r.stdout, ("changed=true\n", "changed=false\n"))
        return r.stdout == "changed=true\n"

    def test_pull_request_of_pages_only(self):
        self.assertFalse(self.pull_request({"docs/index.md": "b", "docs/a b è.html": "x", "README.md": "x", "fastlane/x/1.txt": "x"}))

    def test_pull_request_with_code_in_an_earlier_commit(self):
        self.assertTrue(self.pull_request({"android/A.kt": "b", "docs/index.md": "b"}))

    def test_anything_not_known_as_harmless_is_code(self):
        self.assertTrue(self.pull_request({"docs/index.md": "b", "brand-new-folder/x": "x"}))

    def test_code_in_a_folder_of_pages(self):
        self.assertTrue(self.pull_request({"docs/Sample.kt": "x"}))

    def test_code_removed(self):
        self.assertTrue(self.pull_request({"docs/index.md": "b"}, remove=["android/A.kt"]))

    def test_code_moved_into_the_pages(self):
        self.assertTrue(self.pull_request({"docs/A.txt": "a"}, remove=["android/A.kt"]))

    def test_the_workflows_themselves(self):
        self.assertTrue(self.pull_request({".github/workflows/codeql.yml": "x"}))

    def test_checkout_too_shallow_to_tell(self):
        self.assertTrue(self.pull_request({"docs/index.md": "b"}, depth=1))

    def test_push(self):
        before = self.git("rev-parse", "HEAD")
        self.commit({"docs/index.md": "b"})
        self.commit({"docs/index.md": "c"})
        self.assertFalse(self.answer(1, EVENT="push", BEFORE=before))

    def test_push_of_several_commits_the_last_of_pages(self):
        before = self.git("rev-parse", "HEAD")
        self.commit({"server/B.kt": "b"})
        self.commit({"docs/index.md": "b"})
        self.assertTrue(self.answer(1, EVENT="push", BEFORE=before))

    def test_push_without_a_known_start(self):
        self.commit({"docs/index.md": "b"})
        for n, before in enumerate(("", "0" * 40, "f" * 40, "main; echo")):
            self.clone = self.clone.with_name(f"clone{n}")
            self.assertTrue(self.answer(1, EVENT="push", BEFORE=before), before)

    def test_every_other_event(self):
        for n, event in enumerate(("schedule", "workflow_dispatch", "")):
            self.clone = self.clone.with_name(f"clone{n}")
            self.assertTrue(self.answer(2, EVENT=event), event)


if __name__ == "__main__":
    unittest.main()
