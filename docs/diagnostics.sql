-- Crash summaries for Mizan: paste this once into the SQL editor of the free Supabase project of the accounts.
-- Phones whose owner allowed it may add one count to a problem. Nobody is recorded: no user, no phone number, no address, no time of day.
-- What arrives has to look exactly like code (types, code lines, names of screens). Everything else is refused.

create schema if not exists mizan;
revoke all on schema mizan from public, anon, authenticated;

create table if not exists mizan.problems (
  mark text not null, version int not null, kind text not null, types text[] not null, frames text[] not null, steps text[] not null,
  models text[] not null default '{}', sdks int[] not null default '{}', count int not null default 1, first_on date not null default current_date, last_on date not null default current_date,
  primary key (mark, version)
);
alter table mizan.problems enable row level security;

-- All entries of a list, if every one of them has the right form and there are not too many. Otherwise null.
create or replace function mizan.lines(list jsonb, form text, most int) returns text[]
  language sql immutable set search_path = '' as $$
  select case when jsonb_typeof(list) = 'array' and jsonb_array_length(list) <= most
      and not exists (select 1 from jsonb_array_elements(list) x where jsonb_typeof(x) <> 'string' or length(x #>> '{}') > 180 or (x #>> '{}') !~ form)
    then array(select x #>> '{}' from jsonb_array_elements(list) with ordinality t(x, n) order by n) end
$$;

create or replace function public.mizan_report(problem jsonb) returns void
  language plpgsql security definer set search_path = '' as $$
declare
  k text := problem ->> 'kind'; v int; s int; m text := coalesce(problem ->> 'model', '');
  t text[] := mizan.lines(problem -> 'types', '^([A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$][A-Za-z0-9_$]*$', 5);
  f text[] := mizan.lines(problem -> 'frames', '^([A-Za-z_$][A-Za-z0-9_$]*\.)+[A-Za-z_$<][A-Za-z0-9_$<>-]*\((SourceFile|Native|[A-Za-z_$][A-Za-z0-9_$]*\.(kt|java))(:[0-9]{1,6})?\)$', 24);
  c text[] := mizan.lines(problem -> 'steps', '^(screen|action):[a-z_]{2,48}$', 12);
  key text;
begin
  if length(problem::text) > 9000 or t is null or f is null or c is null or cardinality(t) + cardinality(f) = 0 then return; end if;
  if k not in ('crash', 'native_crash', 'anr', 'database', 'csv_parse_failed', 'ocr_failed', 'assistant_failed', 'drive_sync_failed', 'account_sync_failed', 'family_sync_failed', 'backup_failed', 'rates_failed', 'other') then return; end if;
  if (problem ->> 'version') !~ '^[0-9]{1,6}$' or (problem ->> 'sdk') !~ '^[0-9]{1,3}$' or m !~ '^[A-Za-z0-9 ._()+-]{0,40}$' then return; end if;
  v := (problem ->> 'version')::int; s := (problem ->> 'sdk')::int;
  -- The same type at the same place is one problem.
  key := md5(k || array_to_string(t, ',') || array_to_string(f[1:4], ','));
  if not exists (select 1 from mizan.problems p where p.mark = key and p.version = v)
     and (select count(*) from mizan.problems p where p.first_on = current_date) >= 200 then return; end if;
  insert into mizan.problems as p (mark, version, kind, types, frames, steps, models, sdks) values (key, v, k, t, f, c, array[m], array[s])
    on conflict (mark, version) do update set count = least(p.count + 1, 1000000), last_on = current_date,
      models = case when m = any(p.models) or cardinality(p.models) >= 12 then p.models else p.models || m end,
      sdks = case when s = any(p.sdks) or cardinality(p.sdks) >= 12 then p.sdks else p.sdks || s end;
end $$;

-- The list is no secret: it holds nothing but lines of an open program and how often they failed.
create or replace function public.mizan_problems(days int default 30) returns jsonb
  language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(to_jsonb(x) order by x.count desc), '[]') from (
    select mark, version, kind, types, frames, steps, models, sdks, count, first_on, last_on from mizan.problems
    where last_on >= current_date - least(greatest(days, 1), 365) order by count desc limit 100) x
$$;

revoke all on function mizan.lines(jsonb, text, int) from public, anon, authenticated;
revoke all on function public.mizan_report(jsonb), public.mizan_problems(int) from public;
grant execute on function public.mizan_report(jsonb), public.mizan_problems(int) to anon, authenticated;

-- Old problems leave by themselves.
do $$ begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('mizan-old-problems', '17 3 * * *', $q$delete from mizan.problems where last_on < current_date - 180$q$);
  end if;
end $$;
