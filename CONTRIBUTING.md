# Contributing to Trackhop

Thanks for helping. Issues and pull requests are welcome, from anyone.

## Before you start

- **A bug or a small fix:** open the pull request directly.
- **A new feature or a new service:** open an issue first, so we agree on the approach before you write the code.
- **A question, or an idea to talk over first:** [Discussions](https://github.com/xlollx/Trackhop/discussions).
- **A security problem:** never in a public issue. See [SECURITY.md](SECURITY.md).

## Building and testing

Requirements: JDK 17, Android SDK with platform 36. From `android/`:

```bash
./gradlew :core:test :ytm:test :yandex:test testFullDebugUnitTest :bridge:testDebugUnitTest   # what CI runs
./gradlew assembleFullDebug                                                      # GitHub build
```

The Docker/Desktop server, from the repository root: `gradle -p server test`.

Without API keys the OAuth services show as "Not configured"; files and personal servers always work.

## Pull requests

- A new pull request opens with a short [template](.github/pull_request_template.md): what changes, how it was
  tested, and a checklist. Fill it in; delete what does not apply.
- Keep each pull request to one change, with a test in `src/test` when the change has logic.
- Strings shown to users go in all 12 languages (`android/app/src/main/res/values*/strings.xml`).
  A rough translation is fine: say so in the pull request and it gets checked.
- A new service: implement `MusicProvider` (or extend `OAuthProvider` / `CredentialsProvider`) and
  register it in `Providers.configure`.
- The `play` and `appgallery` builds call official APIs only and never link to payments outside the store.
- Never commit keys, tokens, cookies or traffic captures, not even test ones.
- CI runs on your pull request after a maintainer approves it (every first contribution needs that).
  Pull requests are merged with squash, with you as the author.

## Automation: Helper

- **Helper** (`.github/workflows/helper.yml`) lets free AI models do mechanical work (translations of new
  strings into the 11 other languages, notes, small code edits) on a working branch, never on `main`.
  The result is a normal commit that is reviewed and tested like any change.
- **Helper triage** (`.github/workflows/triage.yml`) takes a first look at each new issue from outside
  contributors and prepares a short reply asking for what is missing (version, technical details report,
  steps). By default it is only a draft in the run summary; it is posted, as an automatic message from
  `github-actions[bot]`, only if the repository variable `HELPER_TRIAGE_POST` is `true`. It never closes,
  labels or edits anything; labels are only suggested in the text. The issue text is treated as untrusted:
  the model has no tools and no GitHub token, and the reply is built from fixed sentences.
  Try it with a manual run (always a draft). `DRY_RUN=1 ISSUE_FILE=... python3 .github/scripts/triage.py`
  tests the script without a model.

## License

Trackhop is under AGPL-3.0-only with the additional terms in [NOTICE](NOTICE). By opening a pull request
you agree that your contribution is released under the same license.

You keep the copyright of what you write. You also allow the maintainer (xlollx) to distribute it as
part of Trackhop under other terms when an app store requires them. The source code stays public under
AGPL-3.0-only.
