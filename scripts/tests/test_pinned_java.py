"""What is published is made with a Java, and on images, known by their hash (.github/scripts/pinned-jdk.sh, server/Dockerfile)."""
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / ".github/scripts/pinned-jdk.sh"
# The jobs whose files are published, or that decide whether they are.
JOBS = {"build.yml": ["release-store", "release-direct", "fdroid-rebuild"], "desktop.yml": ["package"]}


class PinnedJavaTest(unittest.TestCase):
    def run_script(self, major, system, arch, body):
        """The script with a curl that writes `body`: its result, its output file, what is left in the folder."""
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "bin").mkdir()
            (d / "temp").mkdir()
            curl = d / "bin/curl"
            curl.write_text('#!/bin/sh\nwhile [ "$1" != -o ]; do shift; done\nprintf %s "' + body + '" > "$2"\n')
            curl.chmod(0o755)
            out = d / "out"
            out.touch()
            env = dict(os.environ, PATH=f"{d}/bin:{os.environ['PATH']}", RUNNER_OS=system, RUNNER_ARCH=arch,
                       RUNNER_TEMP=str(d / "temp"), GITHUB_OUTPUT=str(out))
            r = subprocess.run(["bash", str(SCRIPT), major], env=env, capture_output=True, text=True)
            return r, out.read_text(), list((d / "temp").iterdir())

    def test_a_file_with_another_hash_stops_the_job(self):
        for major, system, arch in [("17", "Linux", "X64"), ("21", "Linux", "X64"), ("21", "Linux", "ARM64"),
                                    ("21", "macOS", "X64"), ("21", "macOS", "ARM64"), ("21", "Windows", "X64")]:
            with self.subTest(major=major, system=system, arch=arch):
                r, out, left = self.run_script(major, system, arch, "not a JDK")
                self.assertNotEqual(0, r.returncode)
                self.assertIn("is not the file we know", r.stderr)
                self.assertEqual("", out)
                self.assertEqual([], left)

    def test_a_system_without_a_known_file_stops_the_job(self):
        r, out, _ = self.run_script("17", "Windows", "ARM64", "x")
        self.assertNotEqual(0, r.returncode)
        self.assertIn("No pinned JDK 17", r.stderr)
        self.assertEqual("", out)

    def test_the_jobs_that_publish_take_only_that_file(self):
        for name, jobs in JOBS.items():
            w = yaml.safe_load((ROOT / ".github/workflows" / name).read_text(encoding="utf-8"))
            for job in jobs:
                with self.subTest(workflow=name, job=job):
                    steps = w["jobs"][job]["steps"]
                    java = [s["with"] for s in steps if s.get("uses", "").startswith("actions/setup-java@")]
                    self.assertEqual(1, len(java))
                    self.assertEqual("jdkfile", java[0]["distribution"])
                    self.assertEqual("${{ steps.jdk.outputs.file }}", java[0]["jdk-file"])
                    self.assertIs(True, java[0]["force-download"])
                    pinned = [s for s in steps if s.get("id") == "jdk"]
                    self.assertEqual(1, len(pinned))
                    major = java[0]["java-version"].split(".")[0]
                    self.assertEqual(f".github/scripts/pinned-jdk.sh {major}", pinned[0]["run"])

    def test_the_docker_image_is_made_from_known_images(self):
        images = [l for l in (ROOT / "server/Dockerfile").read_text(encoding="utf-8").splitlines() if l.startswith("FROM ") and not l.startswith("FROM scratch ")]
        # The build, the browser image's Java and Debian, the server's own.
        self.assertEqual(4, len(images))
        for line in images:
            self.assertRegex(line, r"@sha256:[0-9a-f]{64}( AS \w+)?$")


if __name__ == "__main__":
    unittest.main()
