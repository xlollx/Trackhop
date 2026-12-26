#!/usr/bin/env bash
# Runs a Gradle command and, when it ends because a repository refused for a moment (Maven Central answers 429 "Too
# Many Requests" to an address that many builds share, and GitHub's machines share theirs), waits and runs it again:
# 1, 3 and 5 minutes. What was fetched and built before is kept. Any other failure ends at once, as without this.
#
#   .github/scripts/gradle-again.sh gradle -p server test
#
# Not more tries inside Gradle (org.gradle.internal.repository.max.tentatives, 6 in gradle.properties, half a minute
# for each file): once a day every build also asks for up to four files that do not exist (the plugins' markers), one
# after the other, and a refusal there fails nothing. With more tries a build that has all its libraries would wait
# half an hour for them.
set -u
log=$(mktemp)
trap 'rm -f "$log"' EXIT
for wait in ${WAITS:-60 180 300} end; do
  "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  [ "$status" != 0 ] && [ "$wait" != end ] || exit "$status"
  grep -qE 'Received status code (429|5[0-9][0-9]) from server' "$log" || exit "$status"
  echo "::warning::A repository refused (429 or 5xx): again in $wait seconds"
  sleep "$wait"
done
