# Backups: what they hold, and older versions

- What Trackhop keeps, and what a backup does with each thing, is the table of
  `android/core/src/test/kotlin/com/xlollx/songport/data/KeptDataTest.kt`. A new field, setting, small store or
  file fails that test until it is in the table.
- The monthly copies of the servers' play counts (`sync/PlayHistory`) go in the file as `playCounts`: the first of
  each year and the latest of every account, 2 MB in all.
- The versions "Unplayable tracks" put in the place of dead songs (`sync/PutIn`) go in the file as `putIn`: song ids only.
- A field an older version does not know is skipped by it; a new value of an enum is not (`ReleasedBackupTest`).

## An older version reads what this one writes

Before a release, for who goes back a version:

1. Here: `./gradlew :core:test --tests '*KeptDataTest'`. It writes the fullest files there are in
   `android/core/build/backup-now` (`setup.trackhop`, `setup-encrypted.trackhop`, the same two as the app and the
   server write them, `setup-whole.trackhop` and `setup-encrypted-whole.trackhop`, and `store.json`).
2. In a worktree at the older tag, a test that reads them with that version's own `ConfigBackup.read`/`import`,
   `EncryptedBackup.unwrap`/`restore` and `FileStore`, and looks at the syncs, matches, lists, File playlists and
   sign-ins that came in.

## The encrypted file, a piece at a time

AES-GCM is AES in counter mode plus a tag over the sealed bytes. The platform's `AES/GCM/NoPadding` gives nothing
back until it has seen the tag, so it holds the whole text in memory. `EncryptedPieces` does the two halves itself:
the platform's `AES/CTR` for the text, GHASH for the tag. The bytes are those the platform writes
(`EncryptedPiecesTest` checks both ways, with a published vector too), so the format and its version are the same as
in 2.4.6. When reading, the tag is checked over the whole file first and only then is anything decrypted: never read
the text before `matches`.
