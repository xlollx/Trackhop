import contextlib
import io
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import same_apk


def apk(path, files):
    with zipfile.ZipFile(path, "w") as z:
        for name, text in files:
            z.writestr(zipfile.ZipInfo(name), text)
    return str(path)


def sign(path, out):
    """An APK Signing Block put where apksigner puts it: before the zip's index, on a 4096 byte boundary."""
    data = Path(path).read_bytes()
    end = data.rfind(b"PK\x05\x06")
    index = int.from_bytes(data[end + 16:end + 20], "little")
    files = data[:index] + b"\0" * (-index % 4096)
    body = b"signature" * 9
    size = (len(body) + 24).to_bytes(8, "little")
    block = size + body + size + b"APK Sig Block 42"
    moved = (len(files) + len(block)).to_bytes(4, "little")
    Path(out).write_bytes(files + block + data[index:end + 16] + moved + data[end + 20:])
    return str(out)


class SameApk(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.rebuilt = apk(self.dir / "rebuilt.apk", [("classes.dex", "one"), ("res", "x")])

    def compare(self, files):
        signed = sign(apk(self.dir / "plain.apk", files), self.dir / "signed.apk")
        with contextlib.redirect_stdout(io.StringIO()) as out:
            code = same_apk.main(signed, self.rebuilt)
        return code, out.getvalue()

    def test_the_signature_is_left_out(self):
        self.assertEqual(0, self.compare([("classes.dex", "one"), ("res", "x")])[0])

    def test_another_dex_is_named(self):
        code, out = self.compare([("classes.dex", "two"), ("res", "x")])
        self.assertEqual(1, code)
        self.assertIn("Files that differ: classes.dex\n", out)

    def test_another_order_is_not_the_same(self):
        code, out = self.compare([("res", "x"), ("classes.dex", "one")])
        self.assertEqual(1, code)
        self.assertIn("only their order", out)


if __name__ == "__main__":
    unittest.main()
