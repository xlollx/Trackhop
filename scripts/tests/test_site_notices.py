"""The notices' file (docs/data/notices.json) and what scripts/site_notices.py lets through."""
import base64, datetime as dt, json, subprocess, sys, unittest
from pathlib import Path
from tempfile import TemporaryDirectory

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import site_notices as sn

TODAY = dt.date(2027, 1, 10)


def doc(**change):
    n = {"id": "one", "services": ["alpha"], "from": "2.5.0", "to": "2.6.1", "until": "2027-01-20", "in": ["app", "server"], "text": {"en": "A fix is on its way."}}
    n.update(change)
    return {"format": 1, "generated": "2027-01-10T08:00:00Z", "notices": [n]}


class SiteNotices(unittest.TestCase):
    def test_the_file_of_the_site(self):
        d = json.loads(sn.FILE.read_text(encoding="utf-8"))
        # A notice that ended may stay in the file until the next one is written.
        self.assertEqual([p for p in sn.problems(d, TODAY) if "until" not in p], [])
        self.assertRegex(d["generated"], r"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$")

    def test_a_good_one(self):
        self.assertEqual(sn.problems(doc(), TODAY), [])
        self.assertEqual(sn.problems(doc(link="https://github.com/xlollx/Trackhop/issues/1"), TODAY), [])
        self.assertEqual(sn.problems(doc(**{"in": ["store"]}, link="https://trackhop.org/guide/"), TODAY), [])

    def test_what_is_refused(self):
        for change in (
            {"id": "Not An Id"}, {"until": "2027-01-09"}, {"until": "2028-01-09"}, {"until": "soon"}, {"from": "2.6"}, {"from": "2.10.0", "to": "2.9.0"},
            {"in": []}, {"in": ["everywhere"]}, {"text": {"it": "Ciao"}}, {"text": {"en": "x", "xx": "y"}}, {"text": {"en": "See https://example.org"}},
            {"text": {"en": "<b>Now</b>"}}, {"text": {"en": "x" * 301}}, {"link": "https://example.org/"}, {"link": "http://trackhop.org/"},
            {"link": "https://trackhop.org@example.org/"}, {"in": ["store"], "link": "https://github.com/xlollx/Trackhop"},
            {"in": ["store"], "text": {"en": "Update the Bridge."}}, {"html": "x"},
        ):
            self.assertTrue(sn.problems(doc(**change), TODAY), change)

    def test_the_signature_is_one_openssl_checks_with_the_public_half(self):
        with TemporaryDirectory() as t:
            key, text, sig, pub = (Path(t) / n for n in ("key.pem", "f.json", "f.sig", "pub.der"))
            self.assertEqual(sn.main(["key", str(key)]), 0)
            self.assertEqual(key.stat().st_mode & 0o077, 0)
            text.write_text("{}")
            sig.write_bytes(sn.openssl("pkeyutl", "-sign", "-rawin", "-inkey", str(key), "-in", str(text)))
            pub.write_bytes(bytes.fromhex("302a300506032b6570032100") + base64.b64decode(sn.public(key)))
            subprocess.run(["openssl", "pkeyutl", "-verify", "-pubin", "-keyform", "DER", "-inkey", str(pub), "-rawin", "-in", str(text), "-sigfile", str(sig)], check=True, capture_output=True)
        self.assertIn("inside the repository", sn.main(["key", str(sn.ROOT / "key.pem")]))


if __name__ == "__main__":
    unittest.main()
