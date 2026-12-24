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
