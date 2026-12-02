#!/usr/bin/env python3
"""Checks the Play listing texts against Google's limits: title 30, short 80, full 4000 characters."""
import glob, os, sys
LIM = {'title.txt': 30, 'short_description.txt': 80, 'full_description.txt': 4000}
bad = 0
for d in sorted(glob.glob(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'listing', '*'))):
    row = []
    for f, m in LIM.items():
        n = len(open(os.path.join(d, f), encoding='utf-8').read().strip())
        bad += n > m
        row.append(f'{f.split("_")[0].split(".")[0]} {n}/{m}' + (' OVER' if n > m else ''))
    print(os.path.basename(d), *row)
sys.exit(1 if bad else 0)
