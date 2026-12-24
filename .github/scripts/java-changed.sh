#!/usr/bin/env bash
# Whether this run can change what CodeQL says about Java and Kotlin: prints "changed=true" or "changed=false"
# for $GITHUB_OUTPUT (codeql.yml). "false" only on a pull request or a push whose files are all texts, pages or
# pictures (the list in harmless). Anything else, also a run it cannot read, is "true": the analysis runs.
# EVENT: github.event_name. BEFORE: github.event.before, on a push.
set -u

harmless() {
  case "$1" in
    *.kt|*.kts|*.java|*.gradle|*.jar|*.properties|*.toml) return 1 ;;
    docs/*|docs-dev/*|fastlane/*|play/*|social/*|*.md) return 0 ;;
  esac
  return 1
}

case "${EVENT:-}" in
  # The merge commit GitHub makes: its first parent is the base (checkout with fetch-depth 2).
  pull_request) from=$(git rev-parse -q --verify 'HEAD^1^{commit}') && git rev-parse -q --verify 'HEAD^2^{commit}' > /dev/null || from="" ;;
  push)
    from=""
    if [[ "${BEFORE:-}" =~ ^[0-9a-f]{40}$ && ! "$BEFORE" =~ ^0+$ ]] && git fetch -q --depth=1 origin "$BEFORE"; then from=$BEFORE; fi ;;
  *) from="" ;;
esac

list=$(mktemp)
if [ -z "$from" ] || ! git diff --name-only --no-renames -z "$from" HEAD > "$list" || [ ! -s "$list" ]; then
  echo "Which files changed is not known here: analysed." >&2
  echo "changed=true"; exit 0
fi
while IFS= read -r -d '' file; do
  if ! harmless "$file"; then
    echo "Changed: $file" >&2
    echo "changed=true"; exit 0
  fi
done < "$list"
echo "Only texts, pages and pictures changed: Java and Kotlin are as at the last analysis." >&2
echo "changed=false"
