"""The invitation to try the iPhone alpha (scripts/iphone_alpha.py): on or off everywhere, in every language of the site.

    python3 -m unittest discover -s scripts/tests
"""
import json
import re
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import iphone_alpha as ia  # noqa: E402


class IphoneAlpha(unittest.TestCase):
    def test_the_site_its_pages_the_readme_and_the_form_agree(self):
        self.assertEqual(1, len(set(ia.state().values())), ia.state())

    def copy(self, root, released=True):
        """The files the switch turns, and a source with a version in it as "iPhone release" writes it."""
        form = ia.PARKED if (ia.ROOT / ia.PARKED).exists() else ia.FORM
        for name in (ia.DATA, ia.README, *ia.PAGES, form, ia.PARKED, ia.FORM):
            (root / name).parent.mkdir(parents=True, exist_ok=True)
        for name in (ia.DATA, ia.README, *ia.PAGES, form):
            shutil.copy(ia.ROOT / name, root / name)
        if released:
            (root / ia.SOURCE).write_text(json.dumps({"apps": [{"versions": [{"version": "0.1.0"}]}]}), encoding="utf-8")
        ia.turn(False, root)
        return lambda: {p.relative_to(root).as_posix(): p.read_text(encoding="utf-8") for p in root.rglob("*") if p.is_file()}

    def test_without_a_released_ipa_it_stays_off(self):
        with tempfile.TemporaryDirectory() as folder:
            files = self.copy(Path(folder), released=False)
            off = files()
            with self.assertRaisesRegex(ValueError, "no .ipa is out yet"):
                ia.turn(True, Path(folder))
            self.assertEqual(off, files())

    def test_on_and_off_again_leaves_every_file_as_it_was(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            files = self.copy(root)
            off = files()
            shown = lambda: "trackhop-for-iphone.webp" in re.sub(r"<!--.*?-->", "", (root / ia.README).read_text(encoding="utf-8"), flags=re.S)
            self.assertFalse(shown())
            ia.turn(True, root)
            self.assertEqual({True}, set(ia.state(root).values()))
            self.assertTrue(shown())
            for page in ia.PAGES:
                self.assertRegex((root / page).read_text(encoding="utf-8"), r"\A---\ntitle: ", page)
            ia.turn(True, root)  # twice is once
            ia.turn(False, root)
            self.assertEqual(off, files())

    def test_every_language_of_the_site_has_all_the_words(self):
        words = {}
        for line in (ia.ROOT / ia.DATA).read_text(encoding="utf-8").partition("\ntext:\n")[2].splitlines():
            if m := re.fullmatch(r"  (\w\w):", line):
                words[m[1]] = set()
            elif m := re.match(r'    (\w+): "[^"]+"$', line):
                words[list(words)[-1]].add(m[1])
        self.assertNotIn("LocalDevVPN", str((ia.ROOT / ia.DATA).read_text(encoding="utf-8")), "no longer in the App Store")
        self.assertEqual({p.stem for p in (ia.ROOT / "docs/_data/home").glob("*.yml")}, set(words))
        for lang, keys in words.items():
            self.assertEqual({"title", "text", "before", "more", "go", "tell", "close", "app", "note"}, keys, lang)


if __name__ == "__main__":
    unittest.main()
