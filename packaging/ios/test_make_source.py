"""python3 -m unittest discover packaging/ios"""
import hashlib
import json
import plistlib
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from make_source import Problem, make  # noqa: E402

LOCAL = "Trackhop talks to the music server you add."


def program(cpu=0x0100000C, commands=((0x19, 72),)):
    body = b"".join(struct.pack("<II", c, size) + bytes(size - 8) for c, size in commands)
    return struct.pack("<IIIIIIII", 0xFEEDFACF, cpu, 0, 2, len(commands), len(body), 0, 0) + body


class Source(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)

    def ipa(self, extra=(), code=None, mode=0o755, folder="Payload/Trackhop.app/", **info):
        plist = {"CFBundleIdentifier": "com.xlollx.trackhop.whole", "CFBundleDisplayName": "Trackhop", "CFBundleExecutable": "Trackhop",
                 "CFBundleShortVersionString": "0.1.0", "CFBundleVersion": "1", "MinimumOSVersion": "15.0",
                 "CFBundleSupportedPlatforms": ["iPhoneOS"], "NSLocalNetworkUsageDescription": LOCAL, **info}
        path = self.dir / "Trackhop-iphone-0.1.0.ipa"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr(folder + "Info.plist", plistlib.dumps(plist, fmt=plistlib.FMT_BINARY))
            exe = zipfile.ZipInfo(folder + "Trackhop")
            exe.external_attr = (0o100000 | mode) << 16
            z.writestr(exe, program() if code is None else code)
            for name in extra:
                z.writestr(folder + name, b"x")
        return path

    def refused(self, words, ipa, **more):
        with self.assertRaisesRegex(Problem, words):
            make(ipa, "First.", **more)

    def test_the_version_is_filled_from_the_ipa(self):
        ipa = self.ipa()
        app = make(ipa, " First. ", date="2026-12-31")["apps"][0]
        self.assertEqual(app["versions"], [{
            "version": "0.1.0", "date": "2026-12-31", "localizedDescription": "First.",
            "downloadURL": "https://github.com/xlollx/Trackhop/releases/download/ios-v0.1.0/Trackhop-iphone-0.1.0.ipa",
            "size": ipa.stat().st_size, "sha256": hashlib.sha256(ipa.read_bytes()).hexdigest(), "minOSVersion": "15.0"}])
        self.assertEqual(app["appPermissions"], {"entitlements": [], "privacy": {"NSLocalNetworkUsageDescription": LOCAL}})

    def test_every_field_the_stores_require_is_there(self):
        source = make(self.ipa(), "First.")
        self.assertLessEqual({"name", "apps", "news"}, set(source))
        app = source["apps"][0]
        self.assertLessEqual({"name", "bundleIdentifier", "developerName", "localizedDescription", "iconURL", "versions", "appPermissions"}, set(app))
        self.assertTrue(app["name"].isascii())

    def test_one_source_is_good_for_sidestore_and_for_altstore_classic(self):
        """The rules of the two makers' pages (links in README.md) that a wrong word in the template would break in silence."""
        ipa = self.ipa()
        source = make(ipa, "First.", date="2026-12-31")
        app = source["apps"][0]
        # SideStore: with one of these it takes the source for one of Apple's notarized ones, and refuses it.
        for field in ("marketplaceID", "buildVersion", "build", "Build"):
            self.assertNotIn(f'"{field}"', json.dumps(source))
        # AltStore: refuses an app whose permissions are not the .ipa's: all of them, and only them. Unsigned, it has no entitlements.
        with zipfile.ZipFile(ipa) as z:
            info = plistlib.loads(z.read("Payload/Trackhop.app/Info.plist"))
        self.assertEqual({k: v for k, v in info.items() if k.endswith("UsageDescription")}, app["appPermissions"]["privacy"])
        self.assertEqual([], app["appPermissions"]["entitlements"])
        for v in app["versions"]:
            self.assertLessEqual({"version", "date", "downloadURL", "size"}, set(v))
            self.assertRegex(v["date"], r"^\d{4}-\d\d-\d\d$")
            self.assertIs(int, type(v["size"]))
        # The values AltStore's page allows.
        self.assertIn(app["category"], {"developer", "entertainment", "games", "lifestyle", "other", "photo-video", "social", "utilities"})
        for place in (source, app):
            self.assertRegex(place["tintColor"], r"^#[0-9A-Fa-f]{6}$")
            self.assertRegex(place["iconURL"], r"^https://trackhop\.org/.+\.png$")
        self.assertEqual([app["bundleIdentifier"]], source["featuredApps"])
        # Its pictures are files of the site.
        docs = HERE.parents[1] / "docs"
        for url in [source["iconURL"], app["iconURL"], *app["screenshots"]]:
            self.assertTrue((docs / url.removeprefix("https://trackhop.org/")).is_file(), url)

    def test_a_new_version_goes_first_and_keeps_the_old_ones(self):
        old = self.dir / "old.json"
        old.write_text(json.dumps(make(self.ipa(), "First.")))
        versions = make(self.ipa(CFBundleShortVersionString="0.1.10"), "Second.", previous=old)["apps"][0]["versions"]
        self.assertEqual([v["version"] for v in versions], ["0.1.10", "0.1.0"])
        old.write_text(json.dumps(make(self.ipa(CFBundleShortVersionString="0.1.10"), "Second.")))
        self.refused("not higher", self.ipa(CFBundleShortVersionString="0.1.9"), previous=old)
        self.refused("not higher", self.ipa(CFBundleShortVersionString="0.1.10", CFBundleVersion="2"), previous=old)

    def test_an_app_that_would_not_install_is_refused(self):
        self.refused("another id", self.ipa(CFBundleIdentifier="com.xlollx.trackhop"))
        self.refused("plain letters", self.ipa(CFBundleDisplayName="Trackhop α"))
        self.refused("three numbers", self.ipa(CFBundleShortVersionString="0.1.0-alpha"))
        self.refused("real iPhone", self.ipa(CFBundleSupportedPlatforms=["iPhoneSimulator"]))
        self.refused("privacy text", self.ipa(NSLocalNetworkUsageDescription=" "))
        self.refused("extensions", self.ipa(extra=["PlugIns/Widget.appex/Info.plist"]))
        self.refused("must be unsigned", self.ipa(extra=["_CodeSignature/CodeResources"]))
        self.refused("must be unsigned", self.ipa(extra=["embedded.mobileprovision"]))
        self.refused("is signed", self.ipa(code=program(commands=((0x19, 72), (0x1D, 16)))))
        self.refused("not for iPhone", self.ipa(code=program(cpu=0x01000007)))
        self.refused("cut short", self.ipa(code=program()[:32]))
        self.refused("executable", self.ipa(mode=0o644))
        self.refused("one app", self.ipa(folder="Trackhop.app/"))

    def test_a_file_that_is_no_ipa_and_bad_arguments_are_refused(self):
        bad = self.dir / "bad.ipa"
        bad.write_bytes(b"not a zip")
        self.refused("not a good", bad)
        self.refused("https", self.ipa(), url="http://trackhop.org/a.ipa")
        self.refused("date", self.ipa(), date="31/12/2026")

    def test_the_command_writes_the_file_only_when_all_is_well(self):
        def run(ipa):
            out = self.dir / "source.json"
            out.unlink(missing_ok=True)
            r = subprocess.run([sys.executable, str(HERE / "make_source.py"), str(ipa), "--notes", "First.", "--out", str(out)], capture_output=True, text=True)
            return r, out
        r, out = run(self.ipa())
        self.assertEqual((r.returncode, json.loads(out.read_text())["apps"][0]["versions"][0]["version"]), (0, "0.1.0"))
        r, out = run(self.ipa(CFBundleDisplayName="Trackhop α"))
        self.assertEqual((r.returncode, out.exists()), (1, False))
        self.assertIn("Not written", r.stderr)


if __name__ == "__main__":
    unittest.main()
