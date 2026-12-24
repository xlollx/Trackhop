# Backups: what they hold, and older versions

- What Trackhop keeps, and what a backup does with each thing, is the table of
  `android/core/src/test/kotlin/com/xlollx/songport/data/KeptDataTest.kt`. A new field, setting, small store or
  file fails that test until it is in the table.
- The monthly copies of the servers' play counts (`sync/PlayHistory`) go in the file as `playCounts`: the first of
  each year and the latest of every account, 2 MB in all.
- A field an older version does not know is skipped by it; a new value of an enum is not (`ReleasedBackupTest`).

## An older version reads what this one writes

Before a release, for who goes back a version:

1. Here: `./gradlew :core:test --tests '*KeptDataTest'`. It writes the fullest files there are in
   `android/core/build/backup-now` (`setup.trackhop`, `setup-encrypted.trackhop`, `store.json`).
2. In a worktree at the older tag, a test that reads them with that version's own `ConfigBackup.read`/`import`,
   `EncryptedBackup.unwrap`/`restore` and `FileStore`, and looks at the syncs, matches, lists, File playlists and
   sign-ins that came in.
