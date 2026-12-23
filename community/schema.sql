-- Trackhop Community, "Report a problem": the Supabase side. Design and review: 22/12/2026. Tested on a
-- local PostgreSQL 16 (attack_test.py beside this file, run by CI at every build). Not run
-- on the real project yet.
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
--   for a language model), variation selectors but U+FE0F, and runs of 5 or more combining marks.
-- ---------------------------------------------------------------------------------------------
create or replace function community._clean(t text) returns boolean
language sql immutable security definer set search_path = pg_catalog, pg_temp as $$
  select t !~ '[\x01-\x08\x0B-\x1F\x7F\u0080-\u009F\u00AD\u061C\u180E\u200B-\u200F\u2028-\u202E\u2060-\u206F\uFE00-\uFE0E\uFEFF\uFFF9-\uFFFB\U000E0000-\U000E01EF]'
     and t !~ '[\u0300-\u036F]{5,}'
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
  build       text not null check (build in ('play', 'appgallery', 'full', 'fdroid', 'desktop', 'msstore', 'docker')),
  report      text not null check (char_length(report) between 20 and 60000),
  note        text check (note is null or char_length(note) between 1 and 1000),
  bytes       integer not null check (bytes > 0),
  -- The day (UTC), not the time. This does NOT hide a report from whoever holds the platform's
  -- request logs for that day (address, time, size of the request): the size still tells them apart.
  created_on  date not null default (pg_catalog.now() at time zone 'UTC')::date,
  pulled_at   timestamptz,
  -- The answer the person reads inside the app: a state from a closed list, a version, the number
  -- of a question whose words live in the app. Never a free text. It dies with the report.
  state       text not null default 'received'
              check (state in ('received', 'looking', 'need_info', 'fixed', 'known', 'not_a_bug', 'closed')),
  fixed_in    text check (fixed_in is null or fixed_in ~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?$'),
  question    smallint check (question is null or question between 1 and 99),
  answered_on date
);
create index if not exists reports_delete_hash on community.reports (delete_hash);
create index if not exists reports_created_on on community.reports (created_on);
create index if not exists reports_unpulled on community.reports (code) where pulled_at is null;
alter table community.reports enable row level security;
-- No policy on purpose: with RLS on and no policy, a role that somehow got a grant still sees nothing.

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
-- The database checks its own doors. False as soon as:
--   * anon, authenticated or PUBLIC may execute anything of ours but the app's four functions, or
--     touch a table or the schema;
--   * a table of ours has row level security off;
--   * a function of ours is not SECURITY DEFINER with search_path = pg_catalog, pg_temp;
--   * the open functions of the kit of 15/11 are still in "public" (remove_old_kit.sql).
-- community_ping then answers report:false (the status file turns the feature off in every app
-- within a day) and a submit answers "closed": a mistake in a deployment closes the feature instead
-- of opening the reports. To add a door later (a new function for the app), it must be named here.
-- ---------------------------------------------------------------------------------------------
create or replace function community._acl_ok() returns boolean
language sql stable security definer set search_path = pg_catalog, pg_temp as $$
  with who as (
    select rolname::text as name from pg_catalog.pg_roles where rolname in ('anon', 'authenticated')
    union all select 'public'
  ), allowed (fn) as (values
    ('community_report_submit'), ('community_report_delete'), ('community_report_status'), ('community_ping')
  ), ours as (
    select p.oid, p.proname, n.nspname, p.prosecdef, p.proconfig
      from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
     where n.nspname = 'community' or (n.nspname = 'public' and p.proname like 'community\_%')
  )
  select not exists (
      select 1 from ours, who
       where pg_catalog.has_function_privilege(who.name, ours.oid, 'execute')
         and not (who.name = 'anon' and ours.nspname = 'public' and ours.proname in (select fn from allowed)))
    and not exists (
      select 1 from ours
       where not ours.prosecdef or ours.proconfig is null or not ('search_path=pg_catalog, pg_temp' = any(ours.proconfig)))
    and not exists (
      select 1 from pg_catalog.pg_class c join pg_catalog.pg_namespace n on n.oid = c.relnamespace, who
       where n.nspname = 'community' and c.relkind in ('r', 'v', 'm', 'S', 'p')
         and (pg_catalog.has_table_privilege(who.name, c.oid, 'select') or pg_catalog.has_table_privilege(who.name, c.oid, 'update')
              or (c.relkind <> 'S' and (pg_catalog.has_table_privilege(who.name, c.oid, 'insert') or pg_catalog.has_table_privilege(who.name, c.oid, 'delete')))))
    and not exists (select 1 from who where pg_catalog.has_schema_privilege(who.name, 'community', 'usage') or pg_catalog.has_schema_privilege(who.name, 'community', 'create'))
    and not exists (select 1 from pg_catalog.pg_class c join pg_catalog.pg_namespace n on n.oid = c.relnamespace
                     where n.nspname = 'community' and c.relkind = 'r' and not c.relrowsecurity)
    and not exists (select 1 from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
                     where n.nspname = 'public' and p.proname in ('submit_matches', 'report_match'))
$$;

-- ---------------------------------------------------------------------------------------------
-- The app: send a report. Answers {"ok":true,"code":"K7QM2XFD","sha256":"…","expires":"2027-01-21"}
-- or {"ok":false,"why":"invalid|busy|closed"}.
--   * nothing is changed on the way in: refused or stored as sent. "sha256" is that of the stored
--     text, which the app compares with the text it showed;
--   * "expires" is the day the report is deleted by itself, as this database counts it;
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
  if community._limit('report_open') <> 1 or not community._acl_ok() then
    return jsonb_build_object('ok', false, 'why', 'closed');
  end if;
  if report is null or delete_hash is null or app is null or build is null
     or octet_length(report) > community._limit('report_max_bytes')
     or char_length(report) not between 20 and community._limit('report_max_chars')
     or delete_hash !~ '^[0-9a-f]{64}$'
     or app !~ '^[0-9]{1,3}\.[0-9]{1,3}(\.[0-9]{1,3})?(-[a-z0-9.]{1,16})?$'
     or build not in ('play', 'appgallery', 'full', 'fdroid', 'desktop', 'msstore', 'docker')
     or (note is not null and (char_length(note) not between 1 and community._limit('note_max_chars') or note <> btrim(note)))
     or report !~ '[^[:space:]]{3}'
     or not community._clean(report) or not community._clean(coalesce(note, '')) then
    return jsonb_build_object('ok', false, 'why', 'invalid');
  end if;
  size_ := octet_length(report) + octet_length(coalesce(note, ''));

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
create or replace function public.community_report_delete(code text, delete_key text)
returns jsonb language plpgsql security definer set search_path = pg_catalog, pg_temp as $$
declare n integer;
begin
  if code is null or delete_key is null or char_length(code) > 16 or char_length(delete_key) not between 16 and 128 then
    return jsonb_build_object('deleted', false);
  end if;
  -- $1 and $2: a bare "code" would be ambiguous with the column, and the handler below would hide it
  delete from community.reports t
   where t.delete_hash = encode(sha256(convert_to($2, 'UTF8')), 'hex') and t.code = community._plain($1);
  get diagnostics n = row_count;
  return jsonb_build_object('deleted', n > 0);
exception when others then
  return jsonb_build_object('deleted', false);
end $$;

-- The app: the answer to ONE report, when the person opens it in the history. Code and key, as for
-- a deletion. It never writes and never counts (nothing to use up), returns nothing of the report,
-- and says the same {"found":false} for a wrong code, a wrong key, a deleted and an expired report.
-- VOLATILE on purpose: PostgREST then takes it by POST only, so the code and the key travel in the
-- body and never in an address (addresses end up in the platform's logs).
create or replace function public.community_report_status(code text, delete_key text)
returns jsonb language plpgsql volatile security definer set search_path = pg_catalog, pg_temp as $$
declare r record;
begin
  if code is null or delete_key is null or char_length(code) > 16 or char_length(delete_key) not between 16 and 128 then
    return jsonb_build_object('found', false);
  end if;
  select t.state, t.fixed_in, t.question, t.answered_on,
         t.created_on + greatest(community._limit('report_days'), 1)::integer as expires into r
    from community.reports t
   where t.delete_hash = encode(sha256(convert_to($2, 'UTF8')), 'hex') and t.code = community._plain($1)
     and t.created_on > community._today() - greatest(community._limit('report_days'), 1)::integer;
  if not found then return jsonb_build_object('found', false); end if;
  return jsonb_build_object('found', true, 'state', r.state, 'fixed_in', r.fixed_in, 'question', r.question,
                            'answered_on', r.answered_on, 'expires', r.expires);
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
-- by mistake on one of THESE functions returns nothing. community_stats alone always answers, with
-- numbers only, so that the maintainer sees "doors_ok": false.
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
       where (again or t.pulled_at is null) and t.code > coalesce(after_code, '')
       order by t.code limit least(greatest(max_rows, 1), 1000)
    ), marked as (
      update community.reports t set pulled_at = coalesce(t.pulled_at, pg_catalog.now())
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
  select jsonb_build_object(
    'doors_ok', community._acl_ok(),
    'reports', (select count(*) from community.reports),
    'reports_bytes', (select coalesce(sum(bytes), 0) from community.reports),
    'reports_unpulled', (select count(*) from community.reports where pulled_at is null),
    'oldest', (select min(created_on) from community.reports),
    'budget_today', (select coalesce(jsonb_object_agg(bucket, used), '{}'::jsonb) from community.budget
                      where win = date_trunc('day', pg_catalog.now(), 'UTC')))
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
do $$ begin
  if not community._acl_ok() then
    raise exception 'community._acl_ok() is false: nothing was applied. Is remove_old_kit.sql done? Is another function named community_… in "public"?';
  end if;
end $$;

commit;

-- To check by hand after every deployment on the real project (expected: t):
--   select community._acl_ok();
