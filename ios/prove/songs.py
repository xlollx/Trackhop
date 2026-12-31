#!/usr/bin/env python3
"""Two small libraries of silent, tagged MP3 files for the tests' servers: songs.py <folder>. Python alone, no ffmpeg.

Library a: ten songs, the ones of songs.csv that must be found. Library b: other files of six of them, so that a sync
from server a to server b has something to find and something not to.
"""
import pathlib, sys

A = [
    ("Radiohead", "OK Computer", "Karma Police", 261), ("Radiohead", "OK Computer", "No Surprises", 229),
    ("Björk", "Homogenic", "Jóga", 305), ("Björk", "Homogenic", "Bachelorette", 312),
    ("Daft Punk", "Discovery", "One More Time", 320), ("Daft Punk", "Discovery", "Digital Love", 301),
    ("Måneskin", "Teatro d'ira", "Zitti e buoni", 194), ("Nina Simone", "Pastel Blues", "Sinnerman", 622),
    ("Kraftwerk", "Computerwelt", "Computerliebe", 435), ("The Beatles", "Abbey Road", "Here Comes the Sun", 185),
]
B = A[:6]
# Many songs, for a run long enough to be stopped half way.
MANY = [("The Testers", "Many Songs", f"Test Song Number {n}", 120 + n) for n in range(1, 301)]

FRAME = bytes([0xFF, 0xFB, 0x10, 0xC4]) + bytes(100)  # MPEG 1 layer III, 32 kbit/s, 44.1 kHz, mono: 104 bytes, 26 ms of silence.

def frame(name, text):
    body = b"\x03" + text.encode()
    return name.encode() + bytes([(len(body) >> s) & 0x7F for s in (21, 14, 7, 0)]) + b"\0\0" + body

def write(root, artist, album, title, seconds, track):
    tags = b"".join(frame(k, v) for k, v in (("TPE1", artist), ("TPE2", artist), ("TALB", album), ("TIT2", title), ("TRCK", str(track))))
    head = b"ID3\x04\0\0" + bytes([(len(tags) >> s) & 0x7F for s in (21, 14, 7, 0)])
    f = root / artist / album / f"{track:02d} {title}.mp3"
    f.parent.mkdir(parents=True, exist_ok=True)
    f.write_bytes(head + tags + FRAME * round(seconds * 44100 / 1152))

root = pathlib.Path(sys.argv[1])
for name, songs in (("a", A), ("b", B)):
    for n, s in enumerate(songs, 1): write(root / name, *s, n)
# Three seconds each: only their names count.
for n, (artist, album, title, _) in enumerate(MANY, 1): write(root / "b", artist, album, title, 3, n)
