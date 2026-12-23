"""The files in packaging/ that name a version, moved to a new one (channel_versions.py, flatpak_release.py)."""
import re
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
METAINFO = ROOT / "packaging/flatpak/io.github.xlollx.Trackhop.metainfo.xml"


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


class FlatpakRelease(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.file = Path(self.dir.name) / "metainfo.xml"
        self.file.write_text(METAINFO.read_text(encoding="utf-8"), encoding="utf-8")

    def releases(self):
        return [(e.get("version"), e.get("date")) for e in ET.parse(self.file).getroot().iter("release")]

    def test_a_new_version_comes_first_and_only_once(self):
        before = self.releases()
        for _ in range(2):
            r = run("flatpak_release.py", "999.0.0", "2030-01-02", str(self.file))
            self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.releases(), [("999.0.0", "2030-01-02")] + before)
        self.assertIn("releases/tag/server-v999.0.0<", self.file.read_text(encoding="utf-8"))

    def test_an_older_version_sent_again_changes_nothing(self):
        before = self.file.read_text(encoding="utf-8")
        self.assertEqual(run("flatpak_release.py", "0.0.1", "2030-01-02", str(self.file)).returncode, 0)
        self.assertEqual(self.file.read_text(encoding="utf-8"), before)

    def test_a_file_without_its_list_is_an_error(self):
        self.file.write_text("<component/>", encoding="utf-8")
        self.assertNotEqual(run("flatpak_release.py", "999.0.0", "2030-01-02", str(self.file)).returncode, 0)


if __name__ == "__main__":
    unittest.main()
