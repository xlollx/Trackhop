"""Chocolatey's and Scoop's install scripts stop a Trackhop that did not close, by its own path. Tried for real on Windows in desktop.yml."""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
TOOLS = ROOT / "packaging/chocolatey/trackhop/tools"


class StopTrackhop(unittest.TestCase):
    def setUp(self):
        text = (TOOLS / "stop-trackhop.ps1").read_text(encoding="utf-8")
        self.functions = text[text.index("function Test-"):].strip()
        self.scoop = "\n".join(json.loads((ROOT / "packaging/scoop/trackhop.json").read_text(encoding="utf-8"))["pre_install"])

    def test_both_installers_have_the_same_functions(self):
        self.assertIn(self.functions, self.scoop)

    def test_quit_is_asked_before_the_stop(self):
        for script, stop in ((TOOLS / "chocolateyinstall.ps1").read_text(encoding="utf-8"), "Stop-Trackhop -Root (Join-Path $env:LOCALAPPDATA 'Trackhop')"), (self.scoop, "Stop-Trackhop -Root (Split-Path $dir)"):
            self.assertEqual(1, script.count(stop))
            self.assertLess(script.index("/quit'"), script.index(stop))
        install = (TOOLS / "chocolateyinstall.ps1").read_text(encoding="utf-8")
        self.assertLess(install.index("Stop-Trackhop"), install.index("Install-ChocolateyPackage @"))

    def test_nothing_is_stopped_by_name(self):
        self.assertNotRegex(self.functions, r"(?i)taskkill|(Stop|Get)-Process\s+-Name|Stop-Process\s+-Id\s+\d")

    def test_the_words_looked_for_are_the_command_lines(self):
        cli = (ROOT / "server/src/main/kotlin/com/xlollx/songport/server/CliCommands.kt").read_text(encoding="utf-8")
        self.assertIn('syncs, ${if (running == 0) "none running" else "$running running"}, last run', cli)
        looked = re.search(r"-match '([^']+)'", self.functions).group(1)
        for said, syncing in (("7 syncs, 1 running, last run x", True), ("7 syncs, 12 running, last run x", True), ("7 syncs, none running, last run x", False), ("", False)):
            self.assertEqual(syncing, re.search(looked, said) is not None, said)


if __name__ == "__main__":
    unittest.main()
