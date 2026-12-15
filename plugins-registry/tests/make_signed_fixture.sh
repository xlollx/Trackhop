#!/bin/sh
# Re-makes tests/fixtures/signed/: the files of plugins/ (plus the example app plugin of
# tests/fixtures/valid, so trust.json is not empty) built and signed exactly as the publish workflow
# does (tools/build_index.py, then openssl), with a throwaway key whose public half is kept in key.pub. The app's tests read them (PluginCatalogTest), so a change on either side that breaks the
# signature or the format fails there.
set -eu
cd "$(dirname "$0")/.."
out=tests/fixtures/signed
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/plugins"
cp plugins/*.json "$tmp/plugins/"
cp tests/fixtures/valid/app-connector.json "$tmp/plugins/org.example.bridgelike.json"
python3 -I tools/build_index.py --plugins "$tmp/plugins" --out "$out" --generated 2026-12-15T00:00:00Z
openssl genpkey -algorithm ed25519 -out "$tmp/key.pem"
openssl pkey -in "$tmp/key.pem" -pubout -outform DER | tail -c 32 | base64 > "$out/key.pub"
for f in index.json index-play.json trust.json; do
  openssl pkeyutl -sign -inkey "$tmp/key.pem" -rawin -in "$out/$f" | base64 -w0 > "$out/$f.sig"
done
