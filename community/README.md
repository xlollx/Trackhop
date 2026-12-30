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
| `live_test.py` | The real project from outside, by hand: which doors are closed, and one report's way from sending to deletion, with invented text it deletes itself |

## Setting it up, step by step

For the owner of the project, from a computer or a phone's browser. One list, in this order: the old doors
are closed before anything new goes in. Every link opens the page in the project you choose. If a page looks different or
a step does not show what is written here, **stop at that step**: nothing is half open, and going on later is fine.
About 30 minutes. Supabase may rename a button; the page and the meaning stay. The two SQL files are linked
as they were when they were checked: a newer file gets a new link here.

Three rules for every step: never paste the **secret** key or the database password in a chat, a file or an issue; in the
SQL Editor paste the **whole** file with **nothing selected**; when unsure, press Cancel.

**Your account**

1. **Two-step sign-in.** Open [Account › Security](https://supabase.com/dashboard/account/security), add an authenticator
   app, keep the recovery codes in a safe place.
   *You should see* the authenticator app in the list. *Otherwise* try again: the code changes every 30 seconds.
2. **No report text to an AI.** Open your organization's Settings (from the
   [organizations page](https://supabase.com/dashboard/organizations)), General, the part about the AI Assistant's data, and
   choose **Disabled** (or "Schema only").
   *You should see* that choice after reloading the page. *Otherwise* do not use the dashboard's assistant on this project.

**Close the old doors**

3. **Old secrets on GitHub.** In the Trackhop repository: Settings › Secrets and variables › Actions. Delete `SUPABASE_URL`
   and `SUPABASE_SERVICE_KEY`.
   *You should see* neither of them in the list. The old nightly export then says "skipped", which is right.
   *If they are not there*, go on.
4. **New keys.** Open [Settings › API Keys](https://supabase.com/dashboard/project/_/settings/api-keys) and create a
   **publishable** key and a **secret** key, if they are not there yet.
   *You should see* one key that starts with `sb_publishable_` and one that starts with `sb_secret_` (hidden). Leave the secret
   one where it is: it is needed later, in one place only.
5. **Old keys off.** Same page, the tab with the legacy `anon` and `service_role` keys: press the button that disables them
   and confirm.
   *You should see* them marked as disabled. *If it warns* that apps may still use them: go on, no app does (the shared
   matches were never switched on). Leave them off from now on.
6. **Old signing secret revoked.** The two old keys are also passes signed with an old secret: switched off as keys, the database could
   still trust them until that secret is revoked. Open [Settings › JWT Keys](https://supabase.com/dashboard/project/_/settings/jwt).
   Press **Migrate JWT secret** (if the button is not there, that part is already done), then **Rotate keys**, and confirm: the
   legacy secret goes under "Previously used". Open the three dots next to it and press **Revoke**, and confirm.
   *You should see* a new key in use and the legacy secret as **revoked**. *If a button does not work yet*, wait five
   minutes and try again: Supabase leaves that time between one change and the next. *If it says that the old API keys are still
   on*, do step 5 again first. Supabase advises to wait over an hour before revoking: that is for projects with signed-in users, and
   this one has none.
7. **Old functions away.** Open the [SQL Editor](https://supabase.com/dashboard/project/_/sql/new) with an empty query. Next to
   Run, the role must be `postgres`. Paste all of [`remove_old_kit.sql`](https://github.com/xlollx/Trackhop/blob/185a363ca20cdab6344b172f5a1a78489cf89b41/community/remove_old_kit.sql) (the
   "Copy raw file" button, top right) and press **Run**. A warning
   about a "destructive" query is expected: confirm.
   *You should see* one line that starts with **DONE**. If it says that old rows are "set aside", that is fine too: nobody
   can open them. *If it says NOT DONE or shows an error*, nothing was changed: keep the text of the error and stop here.

**Shut what is not used**

8. **No sign-ups.** Open [Authentication › Sign In / Providers](https://supabase.com/dashboard/project/_/auth/providers). Switch
   off "Allow new users to sign up" and "Allow anonymous sign-ins", then Save.
   *You should see* both off after reloading.
9. **Only one schema open.** Open [Data API › Settings](https://supabase.com/dashboard/project/_/integrations/data_api/settings).
   In "Exposed schemas" leave only `public` (take `graphql_public` away). Switch off "Automatically expose new
   tables" if it is there. Save. Do not switch the Data API itself off.
   *You should see* `public` alone. Never add `community` or `old_matches`.
10. **Extensions.** Open [Database › Extensions](https://supabase.com/dashboard/project/_/database/extensions). Switch **off**
    `pg_graphql`; switch **on** `pg_cron`.
    *You should see* that `pg_cron` is on **before** step 14. *If you switch it on later*, just do step 14 again.
11. **Realtime.** Open [Realtime › Settings](https://supabase.com/dashboard/project/_/realtime/settings). Switch the service
    off ("Enable Realtime service"); if you cannot, switch off "Allow public access to channels". Save.
    *You should see* it off after reloading.
12. **No direct way into the database.** Open [Database › Settings](https://supabase.com/dashboard/project/_/database/settings):
    - "Reset database password": let it generate one, confirm, and **keep it nowhere** (it can always be reset again);
    - "Enforce SSL on incoming connections": on;
    - "Network Restrictions": choose to restrict **all** access, with no address allowed.

    *You should see* SSL on and no allowed address. The dashboard and the app keep working: they do not use this way.
    *If there is no Network Restrictions part*, go on: the random password already closes the way.
13. **Look, touch nothing.** [Storage](https://supabase.com/dashboard/project/_/storage/buckets) has no bucket,
    [Edge Functions](https://supabase.com/dashboard/project/_/functions) is empty, and
    [Database › Publications](https://supabase.com/dashboard/project/_/database/publications) shows no table at all
    (our own come at step 14 and never go there).
    *If there is something*, stop and write down what.

**Our database**

14. **The schema.** [SQL Editor](https://supabase.com/dashboard/project/_/sql/new), a new empty query, role `postgres`, nothing
    selected. Paste all of [`schema.sql`](https://github.com/xlollx/Trackhop/blob/185a363ca20cdab6344b172f5a1a78489cf89b41/community/schema.sql)
    ("Copy raw file"), from the first line to the last, and press **Run**. The
    "destructive" warning is expected here too: confirm.
    *You should see* a column "all closed: must be true" with **true**.
    *If it says NOTHING WAS APPLIED*, that is the file protecting you: the lines below say what is still open. Keep that text
    and stop. *Any other error*: nothing was applied either; the paste was probably cut: empty the box and paste again.
15. **Look again.** New query, `select * from community._doors();`, Run.
    *You should see* no rows. *If there are rows*, each says one thing that is open; the feature stays closed by itself
    until it is fixed.
16. **Who gives away what.** New query, Run, and keep the answer for the developer's tests (it holds no secret):

    ```sql
    select defaclrole::regrole, defaclnamespace::regnamespace, defaclobjtype, defaclacl from pg_default_acl;
    ```
    *You should see* a few rows. There is nothing to judge: step 15 is what decides.

Done. The project's address and its **publishable** key are public and go into `CommunityServer.BUILT`
(`android/core/src/main/kotlin/com/xlollx/songport/community/`), after the tests on the real project. The **secret** key goes
only into the private repository that reads the reports, as the Actions secret `SUPABASE_SECRET_KEY`.

### Already set up, and a newer `schema.sql`

One paste over the one that is there. Reports, answers and the limits you changed stay; doing it twice changes nothing. Last change: 23/12/2026.

1. [SQL Editor](https://supabase.com/dashboard/project/_/sql/new), a new empty query, role `postgres`, nothing selected. Paste all of
   [`schema.sql`](https://github.com/xlollx/Trackhop/blob/185a363ca20cdab6344b172f5a1a78489cf89b41/community/schema.sql) ("Copy raw file") and press **Run**. The
   "destructive" warning is expected: confirm.
   *You should see* "all closed: must be true" with **true**. *Otherwise* nothing was applied: as at step 14 above.
2. New query, this line, Run:

   ```sql
   select community._acl_ok() as closed, (select count(*) = 3 from pg_proc where prosrc like '%transaction_read_only%') and exists (select from pg_constraint where conname = 'reports_build_check' and pg_get_constraintdef(oid) like '%ios%') as new_file, (select count(*) from community.reports) as reports;
   ```
   *You should see* **true**, **true** and a number. *If `new_file` is false*, the old file was pasted: do point 1 again. *If `closed` is
   false*, run `select * from community._doors();` and keep what it says.

### Afterwards, always

- **After a pause and restore, an upgrade of Postgres, or a new `schema.sql`**: do step 15 again (for a new file, 14 and 15).
- **Security Advisor** says "RLS enabled, no policy" for our three tables. That is how they are closed: **never** press
  a "fix" and never add a policy.
- **Never** use "Export to CSV" on the reports and never edit a cell in the Table Editor: a report is a stranger's text,
  and a spreadsheet could run it.
- **Never** a custom domain for this project, and do not delete the project: the apps write to its address.
- When you like, if step 7 set old rows aside: `drop schema old_matches cascade;` in the SQL Editor deletes them for good.
