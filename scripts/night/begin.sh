#!/usr/bin/env bash
# Starts the driver by itself, so that the workflow can look at it while it runs (look.sh). usage: begin.sh   (after the .env.sh)
set -eu
rm -f ended summary.md; date +%s > begun
nohup sh -c 'python3 -u night.py; echo $? > ended.part; mv ended.part ended' > night.out 2>&1 < /dev/null &
