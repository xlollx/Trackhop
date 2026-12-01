#!/bin/sh
# Deletes Trackhop Desktop's data on Linux and macOS: syncs, sign-ins, settings, files, log. Quit Trackhop
# first. It touches ONE folder only (printed before it asks) and wants the word DELETE typed.
# The program is removed the usual way (docs/guide/desktop.md, "Remove it"); this does not do that.
#   sh remove-trackhop-data.sh            # asks, then deletes
#   sh remove-trackhop-data.sh --dry-run  # only says what it would delete
set -eu

case "$(uname -s)" in
  Darwin) dir="$HOME/Library/Application Support/Trackhop" ;;
  *) dir="${XDG_DATA_HOME:-$HOME/.local/share}/trackhop" ;;
esac
# A data folder moved with SONGPORT_DATA is not guessed: delete that one by hand.
[ -n "${SONGPORT_DATA:-}" ] && { echo "SONGPORT_DATA is set ($SONGPORT_DATA): delete that folder by hand."; exit 1; }
[ -n "${HOME:-}" ] && [ "$HOME" != "/" ] || { echo "HOME is not set: nothing deleted." >&2; exit 1; }
case "$dir" in */[Tt]rackhop) ;; *) echo "Unexpected folder: $dir. Nothing deleted." >&2; exit 1 ;; esac
[ -L "$dir" ] && { echo "$dir is a link: delete it by hand if you mean it. Nothing deleted." >&2; exit 1; }
[ -d "$dir" ] || { echo "Nothing to delete: $dir does not exist."; exit 0; }
[ -e "$dir/store.json" ] || [ -e "$dir/tokens.json" ] || [ -e "$dir/cli.json" ] || [ -e "$dir/songport.log" ] \
  || { echo "$dir does not look like Trackhop's data (no store.json): nothing deleted." >&2; exit 1; }

echo "This deletes, for good: $dir"
echo "(your syncs and history, settings, every sign-in and key, saved matches, files, the log)."
echo "Not touched: your playlists on the services, any backup folder you chose, the program."
[ "${1:-}" = "--dry-run" ] && { echo "Dry run: nothing deleted."; exit 0; }
printf 'Type DELETE to go on: '
read -r answer
[ "$answer" = "DELETE" ] || { echo "Nothing deleted."; exit 1; }
rm -rf -- "$dir"
rm -f -- "${XDG_CONFIG_HOME:-$HOME/.config}/autostart/trackhop.desktop" 2> /dev/null || true
echo "Deleted $dir"
