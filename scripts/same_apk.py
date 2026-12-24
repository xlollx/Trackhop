#!/usr/bin/env python3
"""Whether two APKs are the same bytes, leaving the signature out, for build.yml before a release.

    same_apk.py RELEASE.apk REBUILT.apk

F-Droid does the same check: it builds the tag, puts the release's signature on its own APK and publishes
only if the result verifies. Exit code 1, with the files that differ, when it would not.
"""
import sys
import zipfile


def unsigned(path):
    """The files' bytes and the zip's index, without the APK Signing Block between the two."""
    data = open(path, "rb").read()
    end = data.rfind(b"PK\x05\x06")
    if end < 0:
        sys.exit(f"{path}: not an APK")
    index = files_end = int.from_bytes(data[end + 16:end + 20], "little")
    if data[index - 16:index] == b"APK Sig Block 42":
        files_end = index - 8 - int.from_bytes(data[index - 24:index - 16], "little")
    # Signing moves the index (its offset is in the end record) and fills up to it with zeros.
    return data[:files_end].rstrip(b"\0"), data[index:end], data[end:end + 16], data[end + 20:]


def differences(a, b):
    def files(path):
        with zipfile.ZipFile(path) as z:
            return {i.filename: (i.CRC, i.file_size) for i in z.infolist()}
    fa, fb = files(a), files(b)
    return sorted(n for n in fa.keys() | fb.keys() if fa.get(n) != fb.get(n))


def main(a, b):
    if unsigned(a) == unsigned(b):
        print("The same bytes, signature aside: F-Droid can publish this APK.")
        return 0
    names = differences(a, b)
    print("Not the same APK: F-Droid would not publish it (fdroid/README.md, Signing).")
    print("Files that differ: " + (", ".join(names) or "none, only their order or how they are packed"))
    return 1


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1], sys.argv[2]))
