# Trackhop Community

The database behind the optional plugin "Trackhop Community" and its one function, "Report a problem":
a user reads a technical report, approves it, and it goes to a database run by Trackhop's developer
(Supabase, EU). Off and invisible until the user adds the plugin; nothing is ever sent by itself.
What the app does, and where each release condition is enforced and tested: `docs-dev/community-plugin.md`.

| File | What it is |
|---|---|
| `schema.sql` | The whole database: tables nobody can read, four functions for the app, five for the maintainer, limits, 30-day expiry. Applied whole, by hand, in one transaction |
| `remove_old_kit.sql` | Takes away the functions and tables of the first kit (shared matches, November), which is no longer used. Run it first |
| `attack_test.py` | A hostile client against `schema.sql` on a local PostgreSQL. CI runs it at every build (`.github/workflows/build.yml`) |

Setting it up (maintainer): SQL Editor › paste all of `remove_old_kit.sql`, Run; paste all of `schema.sql`,
Run; `select community._acl_ok();` must answer `true`. Then the project's address and its publishable key
go into `CommunityServer.BUILT` (`android/core/src/main/kotlin/com/xlollx/songport/community/`), and nowhere
else. The secret key never goes into this repository, the app or a chat.
