"""Every action that is not ours is named by its commit (scripts/pin_actions.py)."""
import pathlib
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "scripts"))
import pin_actions  # noqa: E402


class PinActionsTest(unittest.TestCase):
    def test_no_action_is_named_by_a_tag(self):
        files = pin_actions.files()
        self.assertGreater(len(files), 20)
        loose = [f"{f.name}:{n} {action}@{ref}" for f in files for n, action, ref in pin_actions.loose(f.read_text(encoding="utf-8"))]
        self.assertEqual([], loose, "run python3 scripts/pin_actions.py")

    def test_what_is_installed_or_built_upon_is_known_by_its_hash(self):
        for f in pin_actions.files():
            for n, line in enumerate(f.read_text(encoding="utf-8").splitlines(), 1):
                if "pip install" in line and not line.strip().startswith("#"):
                    self.assertIn("--require-hashes", line, f"{f.name}:{n}")
                self.assertNotRegex(line, r"https://\S*/(LATEST|latest)/", f"{f.name}:{n}: a tool of any version")
        images = [l for l in (ROOT / "server/Dockerfile").read_text(encoding="utf-8").splitlines() if l.startswith("FROM ") and not l.startswith("FROM scratch ")]
        # The build, the browser image's Java and Debian, the server's own.
        self.assertEqual(4, len(images))
        for line in images:
            self.assertRegex(line, r"@sha256:[0-9a-f]{64}( AS \w+)?$")

    def test_tags_and_branches_are_found_ours_and_commits_are_not(self):
        text = "\n".join([
            "      - uses: actions/checkout@v7",
            "        uses: gradle/actions/setup-gradle@main  # the newest",
            "      - uses: ./.github/actions/own",
            "      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1",
            "      # - uses: actions/cache@v4",
        ])
        self.assertEqual([(1, "actions/checkout", "v7"), (2, "gradle/actions/setup-gradle", "main")], pin_actions.loose(text))


if __name__ == "__main__":
    unittest.main()
