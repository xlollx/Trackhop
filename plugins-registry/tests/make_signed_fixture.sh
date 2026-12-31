#!/bin/sh
# Re-makes tests/fixtures/signed/: a list with the demo plugin, built and signed exactly as the publish workflow
# does (tools/build_index.py and build_notices.py, then openssl), with a throwaway key whose public half is kept in key.pub. The app's tests read them (PluginCatalogTest, SiteNoticesTest), so a change on either side that breaks the
# signature or the format fails there.
set -eu
cd "$(dirname "$0")/.."
out=tests/fixtures/signed
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/plugins"
cp examples/demo-source/org.trackhop.demo.json "$tmp/plugins/"
python3 -I tools/build_index.py --plugins "$tmp/plugins" --out "$out" --generated 2026-12-15T00:00:00Z
cat > "$tmp/notices.json" <<'EOT'
[{"id": "example-1", "services": ["example"], "from": "2.6.0", "to": "2.6.0", "until": "2027-01-31", "in": ["app", "store", "server"],
  "text": {"en": "Example changed something: syncs to it fail. A fix is on its way.", "it": "Example ha cambiato qualcosa: le sincronizzazioni verso Example non riescono. La correzione è in arrivo."},
  "link": "https://trackhop.org/whats-new"}]
EOT
python3 -I tools/build_notices.py --file "$tmp/notices.json" --out "$out" --generated 2026-12-15T00:00:00Z
openssl genpkey -algorithm ed25519 -out "$tmp/key.pem"
openssl pkey -in "$tmp/key.pem" -pubout -outform DER | tail -c 32 | base64 > "$out/key.pub"
for f in index.json index-play.json; do
  openssl pkeyutl -sign -inkey "$tmp/key.pem" -rawin -in "$out/$f" | base64 -w0 > "$out/$f.sig"
done
# With their own first line, as in publish.yml.
{ printf 'trackhop-notices-v1\n'; cat "$out/notices.json"; } > "$tmp/notices.txt"
openssl pkeyutl -sign -inkey "$tmp/key.pem" -rawin -in "$tmp/notices.txt" | base64 -w0 > "$out/notices.json.sig"
