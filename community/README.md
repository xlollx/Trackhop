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

## Setting it up, step by step

For the owner of the project, from a computer or a phone's browser. One list, in this order: the old doors
are closed before anything new goes in. Every link opens the page in the project you choose. If a page looks different or
a step does not show what is written here, **stop at that step**: nothing is half open, and going on later is fine.
About 30 minutes. Supabase may rename a button; the page and the meaning stay.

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
   matches were never switched on). It can be undone on the same page.
6. **Old functions away.** Open the [SQL Editor](https://supabase.com/dashboard/project/_/sql/new) with an empty query. Next to
   Run, the role must be `postgres`. Paste all of [`remove_old_kit.sql`](remove_old_kit.sql) and press **Run**. A warning
   about a "destructive" query is expected: confirm.
   *You should see* one line that starts with **DONE**. If it says that old rows are "set aside", that is fine too: nobody
   can open them. *If it says NOT DONE or shows an error*, nothing was changed: keep the text of the error and stop here.

**Shut what is not used**

7. **No sign-ups.** Open [Authentication › Sign In / Providers](https://supabase.com/dashboard/project/_/auth/providers). Switch
   off "Allow new users to sign up" and "Allow anonymous sign-ins", then Save.
   *You should see* both off after reloading.
8. **Only one schema open.** Open [Data API › Settings](https://supabase.com/dashboard/project/_/integrations/data_api/settings).
   In "Exposed schemas" leave only `public` (take `graphql_public` away). Switch off "Automatically expose new
   tables" if it is there. Save. Do not switch the Data API itself off.
   *You should see* `public` alone. Never add `community` or `old_matches`.
9. **Extensions.** Open [Database › Extensions](https://supabase.com/dashboard/project/_/database/extensions). Switch **off**
   `pg_graphql`; switch **on** `pg_cron`.
   *You should see* that `pg_cron` is on **before** step 13. *If you switch it on later*, just do step 13 again.
10. **Realtime.** Open [Realtime › Settings](https://supabase.com/dashboard/project/_/realtime/settings). Switch the service
    off ("Enable Realtime service"); if you cannot, switch off "Allow public access to channels". Save.
    *You should see* it off after reloading.
11. **No direct way into the database.** Open [Database › Settings](https://supabase.com/dashboard/project/_/database/settings):
    - "Reset database password": let it generate one, confirm, and **keep it nowhere** (it can always be reset again);
    - "Enforce SSL on incoming connections": on;
    - "Network Restrictions": choose to restrict **all** access, with no address allowed.

    *You should see* SSL on and no allowed address. The dashboard and the app keep working: they do not use this way.
    *If there is no Network Restrictions part*, go on: the random password already closes the way.
12. **Look, touch nothing.** [Storage](https://supabase.com/dashboard/project/_/storage/buckets) has no bucket,
    [Edge Functions](https://supabase.com/dashboard/project/_/functions) is empty, and
    [Database › Publications](https://supabase.com/dashboard/project/_/database/publications) shows no table of ours.
    *If there is something*, stop and write down what.

**Our database**

13. **The schema.** [SQL Editor](https://supabase.com/dashboard/project/_/sql/new), a new empty query, role `postgres`, nothing
    selected. Paste all of [`schema.sql`](schema.sql), from the first line to the last, and press **Run**. The
    "destructive" warning is expected here too: confirm.
    *You should see* a column "all closed: must be true" with **true**.
    *If it says NOTHING WAS APPLIED*, that is the file protecting you: the lines below say what is still open. Keep that text
    and stop. *Any other error*: nothing was applied either; the paste was probably cut: empty the box and paste again.
14. **Look again.** New query, `select * from community._doors();`, Run.
    *You should see* no rows. *If there are rows*, each says one thing that is open; the feature stays closed by itself
    until it is fixed.
15. **Who gives away what.** New query, Run, and keep the answer for the developer's tests (it holds no secret):

    ```sql
    select defaclrole::regrole, defaclnamespace::regnamespace, defaclobjtype, defaclacl from pg_default_acl;
    ```
    *You should see* a few rows. There is nothing to judge: step 14 is what decides.

Done. The project's address and its **publishable** key are public and go into `CommunityServer.BUILT`
(`android/core/src/main/kotlin/com/xlollx/songport/community/`), after the tests on the real project. The **secret** key goes
only into the private repository that reads the reports, as the Actions secret `SUPABASE_SECRET_KEY`.

### Afterwards, always

- **After a pause and restore, an upgrade of Postgres, or a new `schema.sql`**: do step 14 again (for a new file, 13 and 14).
- **Security Advisor** says "RLS enabled, no policy" for our three tables. That is how they are closed: **never** press
  a "fix" and never add a policy.
- **Never** use "Export to CSV" on the reports and never edit a cell in the Table Editor: a report is a stranger's text,
  and a spreadsheet could run it.
- **Never** a custom domain for this project, and do not delete the project: the apps write to its address.
- When you like, if step 6 set old rows aside: `drop schema old_matches cascade;` in the SQL Editor deletes them for good.
