-- Removes the kit of 15/11/2026 for shared matches (community/supabase.sql of the branch
-- plugins-24): two functions that anybody with the public key could call (submit_matches,
-- report_match), a helper, a view for the export, three tables. Shared matches were dropped on
-- 22/12/2026: nothing of this is used by any released version of the app.
--
-- Run it whole, ONCE, BEFORE schema.sql (which refuses to be applied while the two functions are
-- there). One transaction: if anything goes wrong, nothing is removed. Safe to run again.
-- It refuses to go on if a table holds rows: look at them first, then empty them by hand.

begin;

do $$
declare f record; t text; n bigint;
begin
  foreach t in array array['match_reports', 'confirmations', 'matches'] loop
    if to_regclass('public.' || t) is not null then
      execute format('select count(*) from public.%I', t) into n;
      if n > 0 then
        raise exception 'public.% holds % rows: nothing was removed. Look at them, then "truncate public.%" and run this again.', t, n, t;
      end if;
    end if;
  end loop;

  drop view if exists public.matches_export;
  for f in
    select p.oid::regprocedure as sig from pg_catalog.pg_proc p join pg_catalog.pg_namespace n on n.oid = p.pronamespace
     where n.nspname = 'public' and p.proname in ('submit_matches', 'report_match', '_pair')
  loop
    execute format('drop function %s', f.sig);
  end loop;
  drop table if exists public.match_reports;
  drop table if exists public.confirmations;
  drop table if exists public.matches;
end $$;

commit;

-- To check by hand (expected: 0):
--   select count(*) from pg_proc p join pg_namespace n on n.oid = p.pronamespace
--    where n.nspname = 'public' and p.proname in ('submit_matches', 'report_match', '_pair');
