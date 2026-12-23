"""What the workflows may write in a run that has not been through a review: a pull request's, or one started by hand.

    python3 -m unittest discover -s scripts/tests
"""
import unittest
from pathlib import Path

import yaml

WORKFLOWS = Path(__file__).resolve().parents[2] / ".github" / "workflows"
# What a pull request's run must never hold: a release, a tag, a package or the site.
KEPT = {"contents", "packages", "pages"}


def triggers(w):
    return w.get("on", w.get(True)) or {}  # YAML 1.1 reads a bare "on" as true


def gated(jobs, name):
    """The job has a condition of its own, or waits for one that has."""
    job = jobs[name]
    needs = job.get("needs", [])
    return "if" in job or any(gated(jobs, n) for n in ([needs] if isinstance(needs, str) else needs))


def writes(w, job):
    p = job.get("permissions", w.get("permissions", "write-all"))
    if isinstance(p, str):
        return KEPT if p == "write-all" else set()
    return {k for k, v in p.items() if v == "write"} & KEPT


class PermissionsTest(unittest.TestCase):
    def test_a_pull_request_run_cannot_write(self):
        for f in sorted(WORKFLOWS.glob("*.yml")):
            w = yaml.safe_load(f.read_text())
            if "pull_request" not in triggers(w):
                continue
            for name, job in w["jobs"].items():
                if not gated(w["jobs"], name):
                    self.assertEqual(set(), writes(w, job), f"{f.name}: {name}")

    def test_the_server_image_is_published_from_main_only(self):
        w = yaml.safe_load((WORKFLOWS / "server.yml").read_text())
        for name, job in w["jobs"].items():
            text = yaml.safe_dump(job)
            if writes(w, job) or "secrets." in text or "push: true" in text or "outputs.new" in text:
                self.assertIn("github.event_name == 'push' && github.ref == 'refs/heads/main'", job.get("if", ""), name)
                self.assertEqual("server", job["needs"], name)


if __name__ == "__main__":
    unittest.main()
