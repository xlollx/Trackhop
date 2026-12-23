-- Trackhop Community, "Report a problem": the Supabase side. Design and review: 22/12/2026. Tested on a
-- local PostgreSQL 16 (attack_test.py beside this file, run by CI at every build), and with the
-- publishable key on the real project on 23/12/2026.
--
-- Reports only. No contact field: the answer is read inside the app.
--
-- HOW TO APPLY IT: whole, in ONE transaction (this file opens and closes it itself). Never in
-- pieces: a piece that stops before "commit" changes nothing, which is the point. Safe to run again.
--
-- Rules of this file:
--   * No function is born callable: the default privileges go first, before anything is created.
--   * Every table lives in the schema "community", which is NOT in the Data API's exposed schemas
--     (Supabase › Settings › Data API › Exposed schemas: only "public"). No role but the owner may use it.
--   * The app, with the publishable key (role anon), can only EXECUTE four functions in "public":
--     submit, delete, status, ping. They never return a row of somebody else's and never raise an
--     error with a text.
--   * A text, a code and a key travel in the body of a POST, never in an address (addresses end up in
--     logs). PostgREST lets a GET call ANY function, in a read-only transaction: the three that take
--     them answer it at once as they answer nonsense, without looking anything up; the ping says "off".
--   * The maintainer's workflow, with the secret key (role service_role), can only EXECUTE five
--     other functions (and the ping). It cannot read a table directly, alter or drop anything.
--   * The database checks its own doors (community._acl_ok): a wrong grant CLOSES the feature.
--   * No IP address, no device or install id, no user id, no e-mail, no arrival order and no time of
--     day is stored. Limits are global budgets.
--   * Functions are SECURITY DEFINER with search_path = pg_catalog, pg_temp (the temporary schema
--     last, as PostgreSQL's manual asks); every name of ours is written with its schema.
--   * What is stored is byte for byte what was sent: a text is refused or kept, never cleaned.

begin;

-- ---------------------------------------------------------------------------------------------
-- 0. No function is born callable. Supabase gives EXECUTE on every new function of "public" to
--    anon, authenticated and service_role, and PostgreSQL gives it to PUBLIC everywhere. Taken away
--    BEFORE anything is created (Supabase's own "Hardening the Data API"); what the app and the
--    maintainer may call is granted one by one at the end.
-- ---------------------------------------------------------------------------------------------
do $$ declare r text; begin
  execute format('alter default privileges for role %I revoke execute on functions from public', current_user);
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if exists (select 1 from pg_roles where rolname = r) then
      execute format('alter default privileges for role %I in schema public revoke all on functions from %I', current_user, r);
      execute format('alter default privileges for role %I in schema public revoke all on tables from %I', current_user, r);
      execute format('alter default privileges for role %I in schema public revoke all on sequences from %I', current_user, r);
    end if;
  end loop;
end $$;

create schema if not exists community;
revoke all on schema community from public;
do $$ declare r text; begin
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if exists (select 1 from pg_roles where rolname = r) then
      execute format('revoke all on schema community from %I', r);
    end if;
  end loop;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Limits (changed by the maintainer in the SQL editor, never by a client) and budgets.
-- 30 days x report_bytes_per_day = report_bytes_total: a flood cannot fill the table and keep
-- everybody out for a month.
-- ---------------------------------------------------------------------------------------------
create table if not exists community.limits (
  name  text primary key check (name ~ '^[a-z_]{3,40}$'),
  value bigint not null check (value >= 0)
);
insert into community.limits (name, value) values
  ('report_open',          1),          -- 0 = reports refused ("closed"): the maintainer's switch
  ('report_per_hour',      20),         -- all clients together
  ('report_per_day',       100),
  ('report_max_chars',     60000),      -- the report text (300 log lines are about 45 000)
  ('report_max_bytes',     120000),
  ('report_bytes_per_day', 4000000),    -- all clients together
  ('report_bytes_total',   120000000),  -- all stored reports together (free plan: 500 MB for everything)
  ('report_days',          30),         -- retention
  ('note_max_chars',       1000)
on conflict (name) do nothing;

-- One row per bucket and time window: how much of the budget is used. Old windows are purged.
create table if not exists community.budget (
  bucket text        not null check (bucket ~ '^[a-z_:]{3,40}$'),
  win    timestamptz not null,
  used   bigint      not null default 0,
  primary key (bucket, win)
);

alter table community.limits enable row level security;
alter table community.budget enable row level security;

create or replace function community._limit(n text) returns bigint
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
  select coalesce((select value from community.limits where name = n), 0)
$$;

-- The day in UTC, whatever the session's time zone.
create or replace function community._today() returns date
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
  select (pg_catalog.now() at time zone 'UTC')::date
$$;

-- Takes "amount" from a bucket's window if it still fits under "cap". Atomic: the row lock of the
-- upsert serialises concurrent calls, so a burst cannot pass the cap. A refusal changes no value
-- (it still locks the row for an instant).
create or replace function community._take(b text, w timestamptz, cap bigint, amount bigint default 1)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare got bigint;
begin
  if cap <= 0 or amount <= 0 or amount > cap then return false; end if;
  insert into community.budget as t (bucket, win, used) values (b, w, amount)
  on conflict (bucket, win) do update set used = t.used + amount where t.used + amount <= cap
  returning t.used into got;
  return got is not null;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Characters that are never stored: what the reader (a person at a terminal, a web page, an AI
-- assistant) would not see or would obey. The app shows them as visible escapes BEFORE the person
-- reads the text, so a real report never holds one; a report that holds one comes from a hostile
-- client and is refused whole, not cleaned.
--   C0 but tab and line feed (so: no ESC, no CR), DEL, C1 (0x9B is CSI for some terminals), soft
--   hyphen, bidi marks and overrides, zero-width characters, line and paragraph separators, BOM,
--   interlinear annotation, Unicode tags (invisible ASCII: the usual carrier of hidden instructions
--   for a language model), variation selectors but U+FE0F, letters and symbols that show as nothing
--   (Hangul fillers, the blank Braille cell, U+FFFC, U+034F), the format characters of Arabic, Syriac,
--   Kaithi, hieroglyphs, shorthand and music; runs of 5 or more wide spaces, and of 5 or more combining
--   marks of any script (Unicode 15.1, categories Mn and Me). The app has the same two lists
--   (ReportText.kt, ReportMarks.kt); CommunityDatabaseTest compares them character by character.
-- ---------------------------------------------------------------------------------------------
create or replace function community._clean(t text) returns boolean
language sql immutable security definer set search_path = pg_catalog, pg_temp as $$
  select t !~ '[\x01-\x08\x0B-\x1F\x7F\u0080-\u009F\u00AD\u034F\u0600-\u0605\u061C\u06DD\u070F\u0890\u0891\u08E2\u115F\u1160\u17B4\u17B5\u180B-\u180F\u200B-\u200F\u2028-\u202E\u2060-\u206F\u2800\u3164\uFE00-\uFE0E\uFEFF\uFFA0\uFFF9-\uFFFC\U000110BD\U000110CD\U00013430-\U0001343F\U0001BCA0-\U0001BCA3\U0001D173-\U0001D17A\U000E0000-\U000E01EF]'
     and t !~ '[\u00A0\u1680\u2000-\u200A\u202F\u205F\u3000]{5,}'
     and t !~ '[\u0300-\u036F\u0483-\u0489\u0591-\u05BD\u05BF\u05C1-\u05C2\u05C4-\u05C5\u05C7\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06DC\u06DF-\u06E4\u06E7-\u06E8\u06EA-\u06ED\u0711\u0730-\u074A\u07A6-\u07B0\u07EB-\u07F3\u07FD\u0816-\u0819\u081B-\u0823\u0825-\u0827\u0829-\u082D\u0859-\u085B\u0898-\u089F\u08CA-\u08E1\u08E3-\u0902\u093A\u093C\u0941-\u0948\u094D\u0951-\u0957\u0962-\u0963\u0981\u09BC\u09C1-\u09C4\u09CD\u09E2-\u09E3\u09FE\u0A01-\u0A02\u0A3C\u0A41-\u0A42\u0A47-\u0A48\u0A4B-\u0A4D\u0A51\u0A70-\u0A71\u0A75\u0A81-\u0A82\u0ABC\u0AC1-\u0AC5\u0AC7-\u0AC8\u0ACD\u0AE2-\u0AE3\u0AFA-\u0AFF\u0B01\u0B3C\u0B3F\u0B41-\u0B44\u0B4D\u0B55-\u0B56\u0B62-\u0B63\u0B82\u0BC0\u0BCD\u0C00\u0C04\u0C3C\u0C3E-\u0C40\u0C46-\u0C48\u0C4A-\u0C4D\u0C55-\u0C56\u0C62-\u0C63\u0C81\u0CBC\u0CBF\u0CC6\u0CCC-\u0CCD\u0CE2-\u0CE3\u0D00-\u0D01\u0D3B-\u0D3C\u0D41-\u0D44\u0D4D\u0D62-\u0D63\u0D81\u0DCA\u0DD2-\u0DD4\u0DD6\u0E31\u0E34-\u0E3A\u0E47-\u0E4E\u0EB1\u0EB4-\u0EBC\u0EC8-\u0ECE\u0F18-\u0F19\u0F35\u0F37\u0F39\u0F71-\u0F7E\u0F80-\u0F84\u0F86-\u0F87\u0F8D-\u0F97\u0F99-\u0FBC\u0FC6\u102D-\u1030\u1032-\u1037\u1039-\u103A\u103D-\u103E\u1058-\u1059\u105E-\u1060\u1071-\u1074\u1082\u1085-\u1086\u108D\u109D\u135D-\u135F\u1712-\u1714\u1732-\u1733\u1752-\u1753\u1772-\u1773\u17B4-\u17B5\u17B7-\u17BD\u17C6\u17C9-\u17D3\u17DD\u180B-\u180D\u180F\u1885-\u1886\u18A9\u1920-\u1922\u1927-\u1928\u1932\u1939-\u193B\u1A17-\u1A18\u1A1B\u1A56\u1A58-\u1A5E\u1A60\u1A62\u1A65-\u1A6C\u1A73-\u1A7C\u1A7F\u1AB0-\u1ACE\u1B00-\u1B03\u1B34\u1B36-\u1B3A\u1B3C\u1B42\u1B6B-\u1B73\u1B80-\u1B81\u1BA2-\u1BA5\u1BA8-\u1BA9\u1BAB-\u1BAD\u1BE6\u1BE8-\u1BE9\u1BED\u1BEF-\u1BF1\u1C2C-\u1C33\u1C36-\u1C37\u1CD0-\u1CD2\u1CD4-\u1CE0\u1CE2-\u1CE8\u1CED\u1CF4\u1CF8-\u1CF9\u1DC0-\u1DFF\u20D0-\u20F0\u2CEF-\u2CF1\u2D7F\u2DE0-\u2DFF\u302A-\u302D\u3099-\u309A\uA66F-\uA672\uA674-\uA67D\uA69E-\uA69F\uA6F0-\uA6F1\uA802\uA806\uA80B\uA825-\uA826\uA82C\uA8C4-\uA8C5\uA8E0-\uA8F1\uA8FF\uA926-\uA92D\uA947-\uA951\uA980-\uA982\uA9B3\uA9B6-\uA9B9\uA9BC-\uA9BD\uA9E5\uAA29-\uAA2E\uAA31-\uAA32\uAA35-\uAA36\uAA43\uAA4C\uAA7C\uAAB0\uAAB2-\uAAB4\uAAB7-\uAAB8\uAABE-\uAABF\uAAC1\uAAEC-\uAAED\uAAF6\uABE5\uABE8\uABED\uFB1E\uFE00-\uFE0F\uFE20-\uFE2F\U000101FD\U000102E0\U00010376-\U0001037A\U00010A01-\U00010A03\U00010A05-\U00010A06\U00010A0C-\U00010A0F\U00010A38-\U00010A3A\U00010A3F\U00010AE5-\U00010AE6\U00010D24-\U00010D27\U00010EAB-\U00010EAC\U00010EFD-\U00010EFF\U00010F46-\U00010F50\U00010F82-\U00010F85\U00011001\U00011038-\U00011046\U00011070\U00011073-\U00011074\U0001107F-\U00011081\U000110B3-\U000110B6\U000110B9-\U000110BA\U000110C2\U00011100-\U00011102\U00011127-\U0001112B\U0001112D-\U00011134\U00011173\U00011180-\U00011181\U000111B6-\U000111BE\U000111C9-\U000111CC\U000111CF\U0001122F-\U00011231\U00011234\U00011236-\U00011237\U0001123E\U00011241\U000112DF\U000112E3-\U000112EA\U00011300-\U00011301\U0001133B-\U0001133C\U00011340\U00011366-\U0001136C\U00011370-\U00011374\U00011438-\U0001143F\U00011442-\U00011444\U00011446\U0001145E\U000114B3-\U000114B8\U000114BA\U000114BF-\U000114C0\U000114C2-\U000114C3\U000115B2-\U000115B5\U000115BC-\U000115BD\U000115BF-\U000115C0\U000115DC-\U000115DD\U00011633-\U0001163A\U0001163D\U0001163F-\U00011640\U000116AB\U000116AD\U000116B0-\U000116B5\U000116B7\U0001171D-\U0001171F\U00011722-\U00011725\U00011727-\U0001172B\U0001182F-\U00011837\U00011839-\U0001183A\U0001193B-\U0001193C\U0001193E\U00011943\U000119D4-\U000119D7\U000119DA-\U000119DB\U000119E0\U00011A01-\U00011A0A\U00011A33-\U00011A38\U00011A3B-\U00011A3E\U00011A47\U00011A51-\U00011A56\U00011A59-\U00011A5B\U00011A8A-\U00011A96\U00011A98-\U00011A99\U00011C30-\U00011C36\U00011C38-\U00011C3D\U00011C3F\U00011C92-\U00011CA7\U00011CAA-\U00011CB0\U00011CB2-\U00011CB3\U00011CB5-\U00011CB6\U00011D31-\U00011D36\U00011D3A\U00011D3C-\U00011D3D\U00011D3F-\U00011D45\U00011D47\U00011D90-\U00011D91\U00011D95\U00011D97\U00011EF3-\U00011EF4\U00011F00-\U00011F01\U00011F36-\U00011F3A\U00011F40\U00011F42\U00013440\U00013447-\U00013455\U00016AF0-\U00016AF4\U00016B30-\U00016B36\U00016F4F\U00016F8F-\U00016F92\U00016FE4\U0001BC9D-\U0001BC9E\U0001CF00-\U0001CF2D\U0001CF30-\U0001CF46\U0001D167-\U0001D169\U0001D17B-\U0001D182\U0001D185-\U0001D18B\U0001D1AA-\U0001D1AD\U0001D242-\U0001D244\U0001DA00-\U0001DA36\U0001DA3B-\U0001DA6C\U0001DA75\U0001DA84\U0001DA9B-\U0001DA9F\U0001DAA1-\U0001DAAF\U0001E000-\U0001E006\U0001E008-\U0001E018\U0001E01B-\U0001E021\U0001E023-\U0001E024\U0001E026-\U0001E02A\U0001E08F\U0001E130-\U0001E136\U0001E2AE\U0001E2EC-\U0001E2EF\U0001E4EC-\U0001E4EF\U0001E8D0-\U0001E8D6\U0001E944-\U0001E94A]{5,}'
$$;

-- A text whose first character makes a spreadsheet read it as a formula (= + - @, their wide forms), or
-- that starts with a blank, is not stored: whoever opens an export of this table opens texts. The app's
-- report starts with "Trackhop" and its note with "Note: ", so a list written with dashes is taken.
create or replace function community._first(t text) returns boolean
language sql immutable security definer set search_path = pg_catalog, pg_temp as $$
  select t !~ '^[-=+@\s\uFF0B\uFF0D\uFF1D\uFF20]'
$$;

-- ---------------------------------------------------------------------------------------------
-- Reports.
-- ---------------------------------------------------------------------------------------------
create table if not exists community.reports (
  -- What the person cites ("K7QM-2XFD", stored without the dash): made here, random, 40 bits. It is
  -- the key of the table: there is no counter, so the rows keep no order of arrival.
  code        text primary key check (code ~ '^[0-9A-HJKMNP-TV-Z]{8}$'),
  -- sha256 of a key made on the phone for this report alone. The key itself arrives only to delete
  -- the report or to read its answer.
  delete_hash text not null check (delete_hash ~ '^[0-9a-f]{64}$'),
  app         text not null check (app ~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?(-[a-z0-9.]{1,16})?$'),
  -- Every package Trackhop has or is about to have (the iPhone's too). One more is a word here, in the lines
  -- under this table, in community_report_submit and in ReportText.BUILDS of the app.
  build       text not null constraint reports_build_check check (build in
              ('play', 'appgallery', 'full', 'fdroid', 'ios', 'desktop', 'msstore', 'flatpak', 'snap', 'docker')),
  report      text not null check (char_length(report) between 20 and 60000),
  note        text check (note is null or char_length(note) between 1 and 1000),
  bytes       integer not null check (bytes > 0),
  -- The day (UTC), not the time. This does NOT hide a report from whoever holds the platform's
  -- request logs for that day (address, time, size of the request): the size still tells them apart.
  created_on  date not null default (pg_catalog.now() at time zone 'UTC')::date,
  -- The day the maintainer first pulled it.
  pulled_on   date,
  -- The answer the person reads inside the app: a state from a closed list, a version, the number
  -- of a question whose words live in the app. Never a free text. It dies with the report.
  state       text not null default 'received'
              check (state in ('received', 'looking', 'need_info', 'fixed', 'known', 'not_a_bug', 'closed')),
  fixed_in    text check (fixed_in is null or fixed_in ~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?$'),
  question    smallint check (question is null or question between 1 and 99),
  answered_on date
);
-- A table that was there already keeps the list it was made with: this puts today's in its place.
alter table community.reports drop constraint if exists reports_build_check;
alter table community.reports add constraint reports_build_check check (build in
  ('play', 'appgallery', 'full', 'fdroid', 'ios', 'desktop', 'msstore', 'flatpak', 'snap', 'docker'));
create index if not exists reports_delete_hash on community.reports (delete_hash);
create index if not exists reports_created_on on community.reports (created_on);
create index if not exists reports_unpulled on community.reports (code) where pulled_on is null;
alter table community.reports enable row level security;
-- No policy on purpose: with RLS on and no policy, a role that somehow got a grant still sees nothing.

-- How many arrived in an hour, next to rows that say only their day, would tell the hour of a report: the
-- hours that are over go after two (with every purge and every report sent). What nobody can take
-- away here: the rows lie on the disk in the order they came, for whoever holds the whole database.
create or replace function community._forget_hours() returns void
language sql volatile security definer set search_path = pg_catalog, pg_temp as $$
  delete from community.budget where bucket like '%:h' and win < pg_catalog.now() - interval '2 hours'
$$;

-- Retention: a report made on day D goes when day D + report_days begins (so it lives less than
-- report_days days), and so do old budget windows. Called by the ping (once an hour at most), by
-- every pull of the maintainer and by pg_cron where it exists: it does not depend on any one of them.
-- A paused project runs nothing: what is in it stays until the first call after it wakes.
create or replace function community._purge() returns integer
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare n integer;
begin
  delete from community.reports
   where created_on <= community._today() - greatest(community._limit('report_days'), 1)::integer;
  get diagnostics n = row_count;
  delete from community.budget where win < pg_catalog.now() - interval '8 days';
  perform community._forget_hours();
  return n;
end $$;

-- 40 random bits as 8 characters of Crockford's base32 (no I, L, O, U).
create or replace function community._code() returns text
language plpgsql volatile security definer set search_path = pg_catalog, pg_temp as $$
declare bits bigint; code_ text := ''; alphabet constant text := '0123456789ABCDEFGHJKMNPQRSTVWXYZ';
begin
  bits := ('x' || substr(replace(gen_random_uuid()::text, '-', ''), 1, 10))::bit(40)::bigint;
  for i in 0..7 loop
    code_ := code_ || substr(alphabet, ((bits >> (5 * i)) & 31)::integer + 1, 1);
  end loop;
  return code_;
end $$;

-- A code as the person writes it ("k7qm-2xfd", "K7QM 2XFD") to the form that is stored.
create or replace function community._plain(code text) returns text
language sql immutable security definer set search_path = pg_catalog, pg_temp as $$
  select upper(replace(replace(code, '-', ''), ' ', ''))
$$;

-- ---------------------------------------------------------------------------------------------
-- The database checks its own doors. community._doors() gives what is wrong, a line each, in words;
-- community._acl_ok() is true when it gives nothing. Wrong are:
--   * anything of ours that anon, authenticated or PUBLIC may execute but the app's four functions (by name and
--     arguments: another one of the same name is a stranger), or
--     a table or the schema they may touch; for service_role, the tables and the schema too;
--   * ANY other function, table, view or sequence of "public" that anon, authenticated or PUBLIC may use,
--     whoever made it (this project has nothing else to offer; what an extension brought is left out);
--   * a policy on a table of ours: with none, a grant given by mistake still shows nothing;
--   * a table of ours with row level security off;
--   * a function of ours that is not SECURITY DEFINER with search_path = pg_catalog, pg_temp;
--   * the open functions of the kit of 15/11 still in "public" (remove_old_kit.sql).
-- community_ping then answers report:false (the status file turns the feature off in every app
-- within a day) and a submit answers "closed": a mistake in a deployment closes the feature instead
-- of opening the reports. To add a door later (a new function for the app), it must be named here, with its
-- arguments.
-- ---------------------------------------------------------------------------------------------
create or replace function community._doors() returns setof text
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
  with who as (
    select rolname::text as name from pg_catalog.pg_roles where rolname in ('anon', 'authenticated')
    union all select 'public'
  ), inside as (
    select name from who union all select rolname::text from pg_catalog.pg_roles where rolname = 'service_role'
  ), allowed (fn) as (values
    ('public.community_report_submit(text,text,text,text,text)'), ('public.community_report_delete(text,text)'),
    ('public.community_report_status(text,text)'), ('public.community_ping()')
  ), fns as (
    select p.oid, p.proname, n.nspname, p.prosecdef, p.proconfig, p.oid::regprocedure::text as sig,
           n.nspname = 'community' or p.proname like 'community\_%' as ours,
           -- a trigger's function cannot be called; Supabase makes one of its own in "public"
           p.prorettype in ('trigger'::regtype, 'event_trigger'::regtype) as trig,
           exists (select 1 from pg_catalog.pg_depend d where d.classid = 'pg_catalog.pg_proc'::regclass and d.objid = p.oid and d.deptype = 'e') as ext
      from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
     where n.nspname in ('community', 'public')
  ), rels as (
    select c.oid, c.relkind, c.relrowsecurity, n.nspname, c.oid::regclass::text as sig,
           exists (select 1 from pg_catalog.pg_depend d where d.classid = 'pg_catalog.pg_class'::regclass and d.objid = c.oid and d.deptype = 'e') as ext
      from pg_catalog.pg_class c join pg_catalog.pg_namespace n on n.oid = c.relnamespace
     where n.nspname in ('community', 'public') and c.relkind in ('r', 'v', 'm', 'S', 'p', 'f')
  )
  select 'the function ' || f.sig || ' can be called by ' || w.name from fns f, who w
   where pg_catalog.has_function_privilege(w.name, f.oid, 'execute')
     and (f.ours or not f.trig and not f.ext)
     and not (w.name = 'anon' and f.sig in (select fn from allowed))
  union all
  select 'the table, view or sequence ' || r.sig || ' can be used by ' || w.name from rels r, inside w
   where (r.nspname = 'community' or w.name <> 'service_role' and not r.ext)
     and case when r.relkind = 'S' then pg_catalog.has_sequence_privilege(w.name, r.oid, 'usage, select, update')
              else pg_catalog.has_table_privilege(w.name, r.oid, 'select, insert, update, delete, truncate, references, trigger')
                or pg_catalog.has_any_column_privilege(w.name, r.oid, 'select, insert, update, references') end
  union all
  select 'the schema community is open to ' || w.name from inside w
   where pg_catalog.has_schema_privilege(w.name, 'community', 'usage, create')
  union all
  select 'row level security is off on ' || r.sig from rels r where r.nspname = 'community' and r.relkind in ('r', 'p') and not r.relrowsecurity
  union all
  select 'there is a policy, "' || p.polname || '", on ' || r.sig from pg_catalog.pg_policy p join rels r on r.oid = p.polrelid where r.nspname = 'community'
  union all
  select 'the function ' || f.sig || ' is not "security definer" with search_path = pg_catalog, pg_temp' from fns f
   where f.ours and (not f.prosecdef or f.proconfig is null or not ('search_path=pg_catalog, pg_temp' = any(f.proconfig)))
  union all
  select 'the function ' || f.sig || ' of the old kit is still there: run remove_old_kit.sql' from fns f
   where f.nspname = 'public' and f.proname in ('submit_matches', 'report_match')
$$;

create or replace function community._acl_ok() returns boolean
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
  select not exists (select 1 from community._doors())
$$;

-- ---------------------------------------------------------------------------------------------
-- The app: send a report. Answers {"ok":true,"code":"K7QM2XFD","sha256":"…","expires":"2027-01-21"}
-- or {"ok":false,"why":"invalid|busy|closed"}.
--   * nothing is changed on the way in: refused or stored as sent. "sha256" is that of the stored
--     text, which the app compares with the text it showed;
--   * "expires" is the day the report is deleted by itself, as this database counts it;
--   * "busy" does not say which budget is used up, but whoever sends until it comes learns how many
--     others had sent that hour or that day (20 or 100 less their own). Known and accepted: numbers only;
--   * a refusal for lack of budget uses up nothing of the other budgets, and is counted (bucket
--     "report_refused", per day) so that the maintainer sees a flood.
-- ---------------------------------------------------------------------------------------------
drop function if exists public.community_report_submit(text, text, text, text, text, text);
create or replace function public.community_report_submit(report text, delete_hash text, app text, build text, note text default null)
returns jsonb language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare
  code_ text; size_ integer; tries integer := 0;
  today timestamptz := date_trunc('day', pg_catalog.now(), 'UTC');
begin
  if current_setting('transaction_read_only') = 'on' then      -- a GET: see the rules at the top
    return jsonb_build_object('ok', false, 'why', 'invalid');
  end if;
  if community._limit('report_open') <> 1 or not community._acl_ok() then
    return jsonb_build_object('ok', false, 'why', 'closed');
  end if;
  if report is null or delete_hash is null or app is null or build is null
     or octet_length(report) > community._limit('report_max_bytes')
     or char_length(report) not between 20 and community._limit('report_max_chars')
     or delete_hash !~ '^[0-9a-f]{64}$'
     or app !~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?(-[a-z0-9.]{1,16})?$'
     or build not in ('play', 'appgallery', 'full', 'fdroid', 'ios', 'desktop', 'msstore', 'flatpak', 'snap', 'docker')
     or (note is not null and (char_length(note) not between 1 and community._limit('note_max_chars') or note <> btrim(note)))
     or report !~ '[^[:space:]]{3}'
     or not community._clean(report) or not community._clean(coalesce(note, ''))
     or not community._first(report) or not community._first(coalesce(note, 'none')) then
    return jsonb_build_object('ok', false, 'why', 'invalid');
  end if;
  size_ := octet_length(report) + octet_length(coalesce(note, ''));
  perform community._forget_hours();

  begin
    if not community._take('report:h', date_trunc('hour', pg_catalog.now()), community._limit('report_per_hour'), 1)
       or not community._take('report:d', today, community._limit('report_per_day'), 1)
       or not community._take('report_bytes:d', today, community._limit('report_bytes_per_day'), size_)
       or (select coalesce(sum(t.bytes), 0) from community.reports t
            where t.created_on > community._today() - greatest(community._limit('report_days'), 1)::integer) + size_
          > community._limit('report_bytes_total') then
      raise exception using errcode = 'TH001';
    end if;
  exception when sqlstate 'TH001' then      -- the takes above are undone: a refusal costs the others nothing
    perform community._take('report_refused', today, 1000000, 1);
    return jsonb_build_object('ok', false, 'why', 'busy');
  end;

  loop
    tries := tries + 1;
    code_ := community._code();
    begin
      insert into community.reports (code, delete_hash, app, build, report, note, bytes)
      values (code_, delete_hash, app, build, report, note, size_);
      return jsonb_build_object('ok', true, 'code', code_,
                                'sha256', encode(sha256(convert_to(report, 'UTF8')), 'hex'),
                                'expires', community._today() + greatest(community._limit('report_days'), 1)::integer);
    exception when unique_violation then
      if tries >= 5 then return jsonb_build_object('ok', false, 'why', 'busy'); end if;
    end;
  end loop;
exception when others then
  return jsonb_build_object('ok', false, 'why', 'invalid');
end $$;

-- The app: delete my report. Needs the code AND the key whose sha256 came with the report.
-- No budget: a key of 128 bits is not guessed, and a shared budget would let anybody stop every
-- deletion. A wrong call is one index read and writes nothing. The row is found by the hash of the
-- key, then the code is compared: the answer and its time are the same whether the code exists or
-- not. Always {"deleted":true|false}.
-- With an EMPTY code the key alone is enough (it is made for one report, and longer than any code): for a
-- report whose answer never came back to the phone, which then does not know its code.
create or replace function public.community_report_delete(code text, delete_key text)
returns jsonb language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare n integer;
begin
  if current_setting('transaction_read_only') = 'on'
     or code is null or delete_key is null or char_length(code) > 16 or char_length(delete_key) not between 16 and 128 then
    return jsonb_build_object('deleted', false);
  end if;
  -- $1 and $2: a bare "code" would be ambiguous with the column, and the handler below would hide it
  delete from community.reports t
   where t.delete_hash = encode(sha256(convert_to($2, 'UTF8')), 'hex') and ($1 = '' or t.code = community._plain($1));
  get diagnostics n = row_count;
  return jsonb_build_object('deleted', n > 0);
exception when others then
  return jsonb_build_object('deleted', false);
end $$;

-- The app: the answer to ONE report, when the person opens it in the history. Code and key, as for
-- a deletion. It never writes and never counts (nothing to use up), returns nothing of the report's
-- text, and says the same {"found":false} for a wrong code, a wrong key, a deleted and an expired report.
-- With an EMPTY code (see the deletion) it also gives what the lost answer of the submit said: "code" and "sha256".
-- VOLATILE on purpose: PostgREST runs a POST to a STABLE function read-only too, and then a POST could not
-- be told from a GET, which is refused.
create or replace function public.community_report_status(code text, delete_key text)
returns jsonb language plpgsql volatile security definer set search_path = pg_catalog, pg_temp as $$
declare r record;
begin
  if current_setting('transaction_read_only') = 'on'
     or code is null or delete_key is null or char_length(code) > 16 or char_length(delete_key) not between 16 and 128 then
    return jsonb_build_object('found', false);
  end if;
  select t.code as code_, t.report as text_, t.state, t.fixed_in, t.question, t.answered_on,
         t.created_on + greatest(community._limit('report_days'), 1)::integer as expires into r
    from community.reports t
   where t.delete_hash = encode(sha256(convert_to($2, 'UTF8')), 'hex') and ($1 = '' or t.code = community._plain($1))
     and t.created_on > community._today() - greatest(community._limit('report_days'), 1)::integer;
  if not found then return jsonb_build_object('found', false); end if;
  return jsonb_build_object('found', true, 'state', r.state, 'fixed_in', r.fixed_in, 'question', r.question,
                            'answered_on', r.answered_on, 'expires', r.expires)
         || case when $1 = '' then jsonb_build_object('code', r.code_, 'sha256', encode(sha256(convert_to(r.text_, 'UTF8')), 'hex')) else '{}'::jsonb end;
exception when others then
  return jsonb_build_object('found', false);
end $$;

-- Is the feature on? What the status workflow publishes as a static file, so that no app ever has
-- to ask this database before drawing a screen. It is also the real database activity that keeps a
-- free project awake (one small write, at most once an hour whoever calls it) and the net under
-- the retention (the purge, at most once an hour).
create or replace function public.community_ping()
returns jsonb language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare safe boolean := community._acl_ok();
begin
  if community._take('heartbeat', date_trunc('hour', pg_catalog.now()), 1, 1) then
    perform community._purge();
  end if;
  return jsonb_build_object('report', safe and community._limit('report_open') = 1);
exception when others then
  return jsonb_build_object('report', false);
end $$;

-- ---------------------------------------------------------------------------------------------
-- The maintainer's side (secret key, the dedicated private repository). Every function that gives
-- or changes a report refuses to run while a door is wrong (community._acl_ok): even a grant given
-- by mistake on one of THESE functions returns nothing. community_stats alone always answers: with
-- numbers only, and while a door is wrong with "doors_ok": false and nothing else.
-- ---------------------------------------------------------------------------------------------
-- Reports not yet pulled, and marks them pulled; "again" true gives every stored report. In pages:
-- pass the last code received as after_code until nothing comes back. Ordered by the code, which is
-- random: the order says nothing about who sent first.
drop function if exists public.community_reports_pull(integer, boolean);
create or replace function public.community_reports_pull(max_rows integer default 200, again boolean default false, after_code text default '')
returns table (code text, app text, build text, report text, note text, state text, created_on date)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
  if not community._acl_ok() then raise exception 'closed: community._acl_ok() is false, fix the grants first'; end if;
  perform community._purge();
  return query
    with picked as (
      select t.code from community.reports t
       where (again or t.pulled_on is null) and t.code > coalesce(after_code, '')
       order by t.code limit least(greatest(max_rows, 1), 1000)
    ), marked as (
      update community.reports t set pulled_on = coalesce(t.pulled_on, community._today())
        from picked where t.code = picked.code
      returning t.code, t.app, t.build, t.report, t.note, t.state, t.created_on
    )
    select m.code, m.app, m.build, m.report, m.note, m.state, m.created_on from marked m order by m.code;
end $$;

-- The codes still stored, and nothing else: what a working copy needs to drop what was deleted or
-- has expired, without downloading every text again.
create or replace function public.community_reports_alive()
returns table (code text, created_on date)
language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
begin
  if not community._acl_ok() then raise exception 'closed: community._acl_ok() is false, fix the grants first'; end if;
  perform community._purge();
  return query select t.code, t.created_on from community.reports t order by t.code;
end $$;

-- The answer: a state from the list, a version, a question number. True when the report was there.
create or replace function public.community_report_answer(code text, state text, fixed_in text default null, question integer default null)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare n integer;
begin
  if not community._acl_ok() then raise exception 'closed: community._acl_ok() is false, fix the grants first'; end if;
  if state is null or state not in ('received', 'looking', 'need_info', 'fixed', 'known', 'not_a_bug', 'closed')
     or (fixed_in is not null and fixed_in !~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?$')
     or (question is not null and question not between 1 and 99) then
    raise exception 'answer refused: a state of the list, a version like 2.4.7, a question from 1 to 99';
  end if;
  update community.reports t
     set state = $2, fixed_in = $3, question = $4::smallint, answered_on = community._today()
   where t.code = community._plain($1);
  get diagnostics n = row_count;
  return n > 0;
end $$;

-- The maintainer deletes a report by its code alone (a request from somebody who lost the phone; a
-- report that holds what it should not).
create or replace function public.community_report_remove(code text)
returns boolean language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare n integer;
begin
  if not community._acl_ok() then raise exception 'closed: community._acl_ok() is false, fix the grants first'; end if;
  delete from community.reports t where t.code = community._plain($1);
  get diagnostics n = row_count;
  return n > 0;
end $$;

-- Numbers only, to see a flood, a full table or a wrong grant without reading a report.
create or replace function public.community_stats()
returns jsonb language sql security definer set search_path = pg_catalog, pg_temp as $$
  select case when not community._acl_ok() then jsonb_build_object('doors_ok', false) else jsonb_build_object(
    'doors_ok', true,
    'reports', (select count(*) from community.reports),
    'reports_bytes', (select coalesce(sum(bytes), 0) from community.reports),
    'reports_unpulled', (select count(*) from community.reports where pulled_on is null),
    'oldest', (select min(created_on) from community.reports),
    'budget_today', (select coalesce(jsonb_object_agg(bucket, used), '{}'::jsonb) from community.budget
                      where win = date_trunc('day', pg_catalog.now(), 'UTC'))) end
$$;

-- ---------------------------------------------------------------------------------------------
-- Who may call what: everything taken away from everybody, then given back one by one.
-- ---------------------------------------------------------------------------------------------
do $$
declare f record; r text;
begin
  for f in
    select p.oid::regprocedure as sig from pg_proc p join pg_namespace n on n.oid = p.pronamespace
     where (n.nspname = 'public' and p.proname like 'community\_%') or n.nspname = 'community'
  loop
    execute format('alter function %s set search_path = pg_catalog, pg_temp', f.sig);
    execute format('revoke all on function %s from public', f.sig);
    foreach r in array array['anon', 'authenticated', 'service_role'] loop
      if exists (select 1 from pg_roles where rolname = r) then
        execute format('revoke all on function %s from %I', f.sig, r);
      end if;
    end loop;
  end loop;
  revoke all on all tables in schema community from public;
  foreach r in array array['anon', 'authenticated', 'service_role'] loop
    if exists (select 1 from pg_roles where rolname = r) then
      execute format('revoke all on all tables in schema community from %I', r);
      execute format('revoke all on all sequences in schema community from %I', r);
    end if;
  end loop;
  if exists (select 1 from pg_roles where rolname = 'anon') then
    grant execute on function public.community_report_submit(text, text, text, text, text) to anon;
    grant execute on function public.community_report_delete(text, text) to anon;
    grant execute on function public.community_report_status(text, text) to anon;
    grant execute on function public.community_ping() to anon;
  end if;
  if exists (select 1 from pg_roles where rolname = 'service_role') then
    grant execute on function public.community_reports_pull(integer, boolean, text) to service_role;
    grant execute on function public.community_reports_alive() to service_role;
    grant execute on function public.community_report_answer(text, text, text, integer) to service_role;
    grant execute on function public.community_report_remove(text) to service_role;
    grant execute on function public.community_stats() to service_role;
    grant execute on function public.community_ping() to service_role;
  end if;
end $$;

-- Retention every night where pg_cron is on (Supabase › Database › Extensions › pg_cron). Without
-- it the purge still runs with the ping and with every pull of the maintainer.
do $$ begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('community-purge', '23 3 * * *', 'select community._purge()');
  end if;
end $$;

-- The last word: if the doors are not as they must be, nothing of this file is kept.
do $$ declare wrong text; begin
  select string_agg('  - ' || d, E'\n') into wrong from community._doors() d;
  if wrong is not null then
    raise exception E'NOTHING WAS APPLIED. community._acl_ok() is false, because:\n%\nThe steps are in community/README.md.', wrong;
  end if;
end $$;

commit;

-- What the SQL editor shows at the end: true.
select community._acl_ok() as "all closed: must be true";
