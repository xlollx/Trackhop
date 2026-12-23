#!/usr/bin/env python3
"""Checks the Google Play release notes of a new versionCode, for build.yml on a pull request.

    check_play_notes.py BASE_BUILD_GRADLE

BASE_BUILD_GRADLE is android/app/build.gradle as the pull request's base has it. When the versionCode
changes, play/whatsnew/<versionCode>/ must have the twelve languages, and every text there within Play's
500 characters and naming nothing the Play build leaves out: Trackhop Bridge, plugins, "(web)"
connectors, unofficial routes, F-Droid or Ko-fi (packaging/README.md, Google Play).
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NOTES = ROOT / "play/whatsnew"
GRADLE = ROOT / "android/app/build.gradle"
LANGUAGES = "de-DE en-US es-ES fr-FR it-IT ja-JP ko-KR pl-PL pt-BR ru-RU tr-TR zh-CN".split()
LIMIT = 500
# In the twelve languages of the notes.
FORBIDDEN = re.compile("|".join((
    r"\bbridge\b",
    r"\bf-?droid\b|\bko-?fi\b",
    r"plug-?in|complemento|\bwtyczk|\beklenti|плагин|プラグイン|插件|플러그인|"
    r"\b(?:module|modules) d['’]extension|\berweiterungsmodul",
    r"[(（]\s*web\s*[)）]",
    r"\bweb[ -]*(?:connector|konnektor|player)|\b(?:connettor[ei]|conector(?:es)?|conectores|connecteurs?) web|"
    r"веб-(?:коннектор|плеер|подключени)|web bağlayıcı|konektor\w* (?:web|internet)|łącznik\w* (?:web|internet)|ウェブ・?コネクタ|웹 ?커넥터|网页连接器",
    r"unofficial|non[ -]ufficial|no oficial|não[ -]oficia|non officiel|inoffiziell|nicht offiziell|"
    r"nieoficjaln|неофициальн|resmi olmayan|gayri ?resm[iî]|非公式|非官方|비공식",
)), re.I)


def code(gradle):
    m = re.search(r"\bversionCode\s+(\d+)", gradle.read_text(encoding="utf-8"))
    if not m:
        sys.exit(f"::error::No versionCode in {gradle}")
    return m.group(1)


def problems(folder):
    # Play takes every file of the folder, so each is read, not only the twelve.
    for file in sorted({folder / f"whatsnew-{l}" for l in LANGUAGES} | set(folder.glob("*"))):
        text = file.read_text(encoding="utf-8").strip() if file.is_file() else ""
        if not text:
            yield file, "missing or empty"
            continue
        if len(text) > LIMIT:
            yield file, f"{len(text)} characters, Google Play takes {LIMIT}"
        for word in sorted({m.group(0) for m in FORBIDDEN.finditer(text)}):
            yield file, f'names "{word}", which the Play build leaves out'


if __name__ == "__main__":
    old, new = code(Path(sys.argv[1])), code(GRADLE)
    if old == new:
        print(f"versionCode {new} unchanged: nothing to check.")
        sys.exit(0)
    found = list(problems(NOTES / new))
    for file, what in found:
        print(f"::error file={file.relative_to(ROOT)}::{file.relative_to(ROOT)}: {what}")
    if found:
        sys.exit(1)
    print(f"Google Play notes of {new}: complete.")
