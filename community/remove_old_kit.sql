-- Takes away the kit of 15/11 ("community/supabase.sql": two functions anybody could call, their helper, a
-- view and three tables). The matches are no longer shared through this database.
--
-- Run it whole, BEFORE schema.sql (which refuses to be applied while the functions are there). One
-- transaction: if anything goes wrong, nothing is changed. Safe to run again.
-- The functions go first and in any case. Empty tables go too; tables that hold rows (anybody could write
-- in them) are set aside as they are in the closed schema "old_matches", which nobody but the owner can
-- open. To delete those for good, whenever you like:  drop schema old_matches cascade;

begin;

drop view if exists public.matches_export;
do $$
declare f record; t text; r text; n bigint := 0; k bigint;
begin
  for f in
    select p.oid::regprocedure as sig from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
     where n.nspname = 'public' and p.proname in ('submit_matches', 'report_match', '_pair')
  loop
    execute format('drop function %s', f.sig);
  end loop;

  foreach t in array array['match_reports', 'confirmations', 'matches'] loop
    if to_regclass('public.' || t) is not null then
      execute format('select count(*) from public.%I', t) into k;
      n := n + k;
    end if;
  end loop;
  if n > 0 then
    create schema if not exists old_matches;
    revoke all on schema old_matches from public;
  end if;
  -- The two that point to "matches" before it.
  foreach t in array array['match_reports', 'confirmations', 'matches'] loop
    continue when to_regclass('public.' || t) is null;
    if n = 0 then
      execute format('drop table public.%I', t);
    else
      execute format('alter table public.%I set schema old_matches', t);
      execute format('revoke all on table old_matches.%I from public', t);
      foreach r in array array['anon', 'authenticated', 'service_role'] loop
        if exists (select 1 from pg_catalog.pg_roles where rolname = r) then execute format('revoke all on table old_matches.%I from %I', t, r); end if;
      end loop;
    end if;
  end loop;
end $$;

commit;

-- What the SQL editor shows at the end: a line that starts with "DONE".
select case when exists (select 1 from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
                          where n.nspname = 'public' and p.proname in ('submit_matches', 'report_match', '_pair'))
            then 'NOT DONE: an old function is still there'
            when to_regnamespace('old_matches') is not null then 'DONE. The old functions are gone; the old rows are set aside in the closed schema old_matches'
            else 'DONE. Nothing of the old kit is left' end as result;
