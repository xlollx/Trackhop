import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parents[2] / ".github/scripts/gradle-again.sh"
REFUSED = "Could not GET 'https://repo.example/a.pom'. Received status code 429 from server: Too Many Requests"


class GradleAgain(unittest.TestCase):
    def run_it(self, answers):
        """Runs the script on a stand-in for Gradle that gives [answers], (text, exit code), one for each time: (exit code, times, output)."""
        with tempfile.TemporaryDirectory() as tmp:
            for n, (text, code) in enumerate(answers, 1):
                pathlib.Path(tmp, str(n)).write_text(f"echo \"{text}\" >&2; exit {code}\n")
            gradle = pathlib.Path(tmp, "gradle")
            gradle.write_text('#!/bin/bash\ncd "$(dirname "$0")"; echo "$*" >> times; . "./$(wc -l < times | tr -d " ")"\n')
            gradle.chmod(0o755)
            done = subprocess.run([str(SCRIPT), str(gradle), "-p", "server", "a b"], capture_output=True, text=True,
                                  env={**os.environ, "WAITS": "0 0 0"}, timeout=60)
            times = pathlib.Path(tmp, "times").read_text().splitlines()
            self.assertEqual({"-p server a b"}, set(times))
            return done.returncode, len(times), done.stdout

    def test_a_build_that_works_runs_once(self):
        self.assertEqual((0, 1), self.run_it([("BUILD SUCCESSFUL", 0)])[:2])

    def test_a_refusal_is_asked_again(self):
        code, times, out = self.run_it([(REFUSED, 1), (REFUSED.replace("429", "503"), 1), ("BUILD SUCCESSFUL", 0)])
        self.assertEqual((0, 3), (code, times))
        self.assertIn("BUILD SUCCESSFUL", out)

    def test_a_refusal_that_does_not_end_fails(self):
        self.assertEqual((1, 4), self.run_it([(REFUSED, 1)] * 4)[:2])

    def test_any_other_failure_ends_at_once(self):
        self.assertEqual((3, 1), self.run_it([("Received status code 404 from server: Not Found", 3)])[:2])
        self.assertEqual((1, 1), self.run_it([("There were failing tests", 1)])[:2])


if __name__ == "__main__":
    unittest.main()
