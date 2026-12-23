"""The files in packaging/ that name a version, moved to a new one (channel_versions.py)."""
import re
import subprocess
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent


def run(script, *args):
    return subprocess.run([sys.executable, str(ROOT / "scripts" / script), *args], capture_output=True, text=True)


class ChannelVersions(unittest.TestCase):
    def test_every_file_that_names_the_image_by_version_is_moved(self):
        r = run("channel_versions.py", "999.0.0", "--check")
        self.assertEqual(r.returncode, 1, r.stderr)
        named = [f for f in sorted((ROOT / "packaging").rglob("*.yml")) if re.search(r"xlollx/trackhop:\d", f.read_text(encoding="utf-8"))]
        self.assertIn(ROOT / "packaging/grafana/docker-compose.yml", named)
        for f in named:
            self.assertIn(f"{f}: behind", r.stdout)


if __name__ == "__main__":
    unittest.main()
