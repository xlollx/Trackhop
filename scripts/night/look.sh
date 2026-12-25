#!/usr/bin/env bash
# usage: look.sh docker|desktop <minutes>   waits until then and puts what there is so far in early/ (nothing if the night ended before)
#        look.sh docker|desktop end         waits for the end, shows what the driver said, and ends as it did
set -eu
. "./$1.env.sh"
if [ "$2" = end ]; then
  while [ ! -f ended ]; do sleep 5; done
  cat night.out; [ ! -f summary.md ] || cat summary.md >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
  exit "$(cat ended)"
fi
until [ -f ended ] || [ $(($(date +%s) - $(cat begun))) -ge $(($2 * 60)) ]; do sleep 5; done
if [ -f ended ]; then exit 0; fi
rm -rf early; mkdir early
cp night.out samples.csv early/; cp heap-*.txt native-*.txt early/ 2> /dev/null || true
sh -c "$CMD_OUT" > early/trackhop.out || true
curl -s "$CTL_A/_ctl/dump" > early/a.json; curl -s "$CTL_B/_ctl/dump" > early/b.json; curl -s "$CTL_C/_ctl/dump" > early/c.json
echo early=true >> "${GITHUB_OUTPUT:-/dev/null}"
