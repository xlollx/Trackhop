# Contributing

New plugins and fixes are welcome, from anyone. Never made one? [Write a plugin](docs/write-a-plugin.md) goes from nothing to
a working one in half an hour.

## Listing your plugin

1. Your plugin answers at an https address of yours, as [the contract](docs/contract.md) says.
2. Write `plugins/<id>.json`: its [manifest](docs/manifest.md). The id is the reverse of a domain you control, or of
   your GitHub Pages address: `org.example.radio`, `io.github.yourname.radio`.
3. Check it and call it the way Trackhop does:

   ```sh
   pip install --require-hashes -r tools/requirements.txt
   python3 tools/validate.py
   python3 tools/conformance.py https://plugin.example.org/v1
   python3 tools/plugin_table.py        # writes the table in the README
   ```

4. Open a pull request with only that file and the README's table, and fill in its [template](.github/pull_request_template.md). Every later change of the manifest needs a higher `version`.

A pull request from a first-time contributor is checked by CI after the maintainer approves the run. The maintainer
merges, with squash, and you stay the author. The list is published a few minutes later.

## What can be listed

- **An official plugin** (`"official": true`) uses only a service's official, documented interface, or public data,
  and what its terms allow: say in the pull request where the data comes from and where its terms are. "Everybody can
  open the page" is not a permission to copy it.
- **Anything else** is `"official": false`, with a plain `notice` of what it does and what can go wrong. It is
  never offered in the store versions of Trackhop. The maintainer may still say no.
- **`"play": true`** asks for a place in the store versions too. Official plugins only, the maintainer
  decides on each, and the texts name no other store, no app to install and no service those versions do not have.
- **No passwords.** A plugin that needs an account takes a key the user pastes (`"auth": {"type": "key"}`).
- **No data about people.** Do not keep who asks, and say so in your plugin's page.
- **Never an empty or shorter playlist because something went wrong.** Answer an error: a sync that removes songs would
  take the missing ones for removed.
- **Open source**, with a public repository.
- **A way to reach you.** A plugin that stays down for a month, or that nobody answers for, is taken out.

Ids under `org.trackhop.`, and the word "Trackhop" in a name or an author, are for Trackhop's own plugins.

## Changes only the owner merges

Another address, another way to send the key, `official`, more link patterns, and anything in `off.json`: the checks
print them, old → new, and stop the pull request of anybody else. Open it all the same and say why. In
Trackhop most of them wait for each user to agree again.

## Changing the tools

`python3 -m unittest discover -s tests` runs the tests. Tools and
generators use Python's standard library, and `jsonschema` for the
manifests. The rules of `tools/validate.py` are also in the app (`PluginManifest.kt`), and the files in `tests/fixtures/valid` and
`invalid` are read by both: a rule changes in both places or in neither (`store_words` is of this list alone).

In a workflow: only actions made by GitHub, pinned to a full commit; the smallest permissions; nothing from a title,
a branch name or a manifest inside a script. `tests/test_repository.py` checks what it can of this.

## Help from an AI

Fine: say so in the pull request, and check that you understand and tested what it wrote.

## License

By opening a pull request you agree that your contribution is released under the license of this repository
([AGPL-3.0-only](LICENSE)). The plugin itself stays yours, under the license its manifest names.
