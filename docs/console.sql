-- Mizan: what the developer gets, and how to look at it. Run it once in the SQL editor, after account.sql. Running it again is harmless.
--
-- Phones can only add, through one function. No client can read, change or list anything here, not even what it sent itself: row-level
-- security is on, there is no policy, and every right is taken from anon and authenticated. Only the dashboard and the service key read it.
-- Who somebody is comes from their login and never from what the phone says. Without a login it is the random number of the installation.
-- Nothing of the IDs Vault, no photos of documents, no passwords, tokens or keys: the app does not send them, and a body with such a
-- field is refused here as well.
create schema if not exists mizan;

create table if not exists mizan.telemetry_events (
  id uuid primary key, "createdAt" timestamptz not null, "receivedAt" timestamptz not null default now(), "userKey" text not null, "userId" uuid references auth.users on delete cascade, install uuid not null,
  type text not null check (type in ('CRASH', 'NON_FATAL', 'ANR', 'EVENT')), name text not null, "appVersion" text not null, "buildCode" int not null, screen text not null, "themeId" text not null,
  "deviceModel" text not null, "androidApi" int not null, locale text not null, "isOnline" boolean not null, "errorSignature" text not null, "stackTrace" text not null, steps jsonb not null default '[]'
);
create table if not exists mizan.bug_reports (
  id uuid primary key, "createdAt" timestamptz not null, "receivedAt" timestamptz not null default now(), "userKey" text not null, "userId" uuid references auth.users on delete cascade, install uuid not null,
  "appVersion" text not null, "buildCode" int not null, category text not null check (category in ('CRASH', 'MATH', 'SYNC', 'LOOK', 'ASSISTANT', 'OTHER')), message text not null,
  "lastScreen" text not null, "recentErrorTrace" text not null, "deviceInfo" text not null, screenshot text,
  status text not null default 'OPEN' check (status in ('OPEN', 'IN_PROGRESS', 'RESOLVED')), notes text not null default ''
);
-- One row for each person: the newest state only.
create table if not exists mizan.beta_app_snapshots (
  "userId" uuid primary key references auth.users on delete cascade, "userKey" text not null, install uuid not null, "createdAt" timestamptz not null default now(), "appVersion" text not null, "buildCode" int not null,
  accounts jsonb not null, categories jsonb not null, limits jsonb not null, transactions jsonb not null, subscriptions jsonb not null, installments jsonb not null, goals jsonb not null, preferences jsonb not null
);
create index if not exists telemetry_signature on mizan.telemetry_events ("errorSignature", "createdAt" desc) where type <> 'EVENT';
create index if not exists telemetry_version on mizan.telemetry_events ("appVersion", type);
create index if not exists telemetry_person on mizan.telemetry_events ("userKey", "createdAt" desc);
create index if not exists telemetry_install on mizan.telemetry_events (install, "receivedAt");
create index if not exists telemetry_user on mizan.telemetry_events ("userId");
create index if not exists bugs_person on mizan.bug_reports ("userKey", "createdAt" desc);
create index if not exists bugs_status on mizan.bug_reports (status, "createdAt" desc);
create index if not exists bugs_install on mizan.bug_reports (install, "receivedAt");
create index if not exists bugs_user on mizan.bug_reports ("userId");

alter table mizan.telemetry_events enable row level security;
alter table mizan.bug_reports enable row level security;
alter table mizan.beta_app_snapshots enable row level security;
revoke all on mizan.telemetry_events, mizan.bug_reports, mizan.beta_app_snapshots from public, anon, authenticated;

-- True when no field at any depth has a name that must never arrive.
create or replace function mizan.harmless(x jsonb) returns boolean
  language plpgsql immutable set search_path = '' as $$
declare k text; v jsonb;
begin
  if jsonb_typeof(x) = 'object' then
    for k, v in select * from jsonb_each(x) loop
      if replace(k, '_', '') ~* 'vault|passw|token|secret|^pin$|recovery|sealed|key$|session|cardtail|cardnumber|document|passport|licen[cs]e|iban|^front$|^back$|photo|payee|^notes?$|email|phone' or not mizan.harmless(v) then return false; end if;
    end loop;
  elsif jsonb_typeof(x) = 'array' then
    for v in select * from jsonb_array_elements(x) loop
      if jsonb_typeof(v) in ('object', 'array') and not mizan.harmless(v) then return false; end if;
    end loop;
  end if;
  return true;
end $$;

-- A time from a phone whose clock may be wrong.
create or replace function mizan.moment(ms text) returns timestamptz
  language sql stable set search_path = '' as $$
  select case when ms ~ '^[0-9]{12,14}$' and to_timestamp(ms::numeric / 1000) between now() - interval '60 days' and now() + interval '1 day' then to_timestamp(ms::numeric / 1000) else now() end
$$;

-- A list of rows out of a snapshot, holding only the named fields.
create or replace function mizan.rows(list jsonb, fields text[]) returns jsonb
  language sql immutable set search_path = '' as $$
  select coalesce(jsonb_agg((select coalesce(jsonb_object_agg(e.key, e.value), '{}') from jsonb_each(r) e where e.key = any(fields)) order by n), '[]')
  from jsonb_array_elements(case jsonb_typeof(list) when 'array' then list else '[]'::jsonb end) with ordinality t(r, n) where jsonb_typeof(r) = 'object' and n <= 3000
$$;

create or replace function public.mizan_send(p_kind text, p_install uuid, p_body jsonb) returns void
  language plpgsql security definer set search_path = '' as $$
declare
  me uuid := case when coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false) then null else auth.uid() end;
  person text; b jsonb := p_body; version text := left(coalesce(p_body ->> 'appVersion', '?'), 20); build int := case when (p_body ->> 'buildCode') ~ '^[0-9]{1,8}$' then (p_body ->> 'buildCode')::int else 0 end;
begin
  if p_install is null or jsonb_typeof(b) is distinct from 'object' then raise exception 'not valid'; end if;
  if pg_column_size(b) > (case p_kind when 'snapshot' then 3000000 when 'bug' then 600000 else 30000 end) then raise exception 'too big'; end if;
  if not mizan.harmless(b) then raise exception 'not allowed'; end if;
  if me is not null then select coalesce(nullif(u.email, ''), '+' || nullif(ltrim(u.phone, '+'), '')) into person from auth.users u where u.id = me; end if;
  person := coalesce(person, 'install:' || p_install);

  if p_kind = 'telemetry' then
    if (select count(*) from mizan.telemetry_events t where t.install = p_install and t."receivedAt" > now() - interval '1 day') >= 200
      or (select count(*) from mizan.telemetry_events t where t."receivedAt" > now() - interval '1 day') >= 20000 then return; end if;
    insert into mizan.telemetry_events (id, "createdAt", "userKey", "userId", install, type, name, "appVersion", "buildCode", screen, "themeId", "deviceModel", "androidApi", locale, "isOnline", "errorSignature", "stackTrace", steps)
    values ((b ->> 'id')::uuid, mizan.moment(b ->> 'createdAt'), person, me, p_install, b ->> 'type', left(coalesce(b ->> 'name', ''), 48), version, build, left(coalesce(b ->> 'screen', ''), 24), left(coalesce(b ->> 'themeId', ''), 40),
      left(coalesce(b ->> 'deviceModel', ''), 40), case when (b ->> 'androidApi') ~ '^[0-9]{1,3}$' then (b ->> 'androidApi')::int else 0 end, left(coalesce(b ->> 'locale', ''), 20), coalesce((b ->> 'isOnline')::boolean, true),
      left(coalesce(b ->> 'errorSignature', ''), 300), left(coalesce(b ->> 'stackTrace', ''), 8000), case jsonb_typeof(b -> 'steps') when 'array' then b -> 'steps' else '[]' end)
    on conflict (id) do nothing;
    -- The nameless count that .github/workflows/crash-reports.yml turns into issues. It is checked there once more, and may be missing.
    if found and b ->> 'type' <> 'EVENT' then
      begin
        perform public.mizan_report(jsonb_build_object('version', build, 'sdk', b -> 'androidApi', 'model', coalesce(b ->> 'deviceModel', ''), 'kind', b ->> 'name', 'steps', coalesce(b -> 'steps', '[]'),
          'types', (select coalesce(jsonb_agg(l order by n), '[]') from regexp_split_to_table(coalesce(b ->> 'stackTrace', ''), E'\n') with ordinality t(l, n) where l <> '' and l not like '  at %'),
          'frames', (select coalesce(jsonb_agg(substr(l, 6) order by n), '[]') from regexp_split_to_table(coalesce(b ->> 'stackTrace', ''), E'\n') with ordinality t(l, n) where l like '  at %')));
      exception when others then null; end;
    end if;
  elsif p_kind = 'bug' then
    if (select count(*) from mizan.bug_reports t where t.install = p_install and t."receivedAt" > now() - interval '1 day') >= 20
      or (select count(*) from mizan.bug_reports t where t."receivedAt" > now() - interval '1 day') >= 1000 then return; end if;
    insert into mizan.bug_reports (id, "createdAt", "userKey", "userId", install, "appVersion", "buildCode", category, message, "lastScreen", "recentErrorTrace", "deviceInfo", screenshot)
    values ((b ->> 'id')::uuid, mizan.moment(b ->> 'createdAt'), person, me, p_install, version, build, b ->> 'category', left(coalesce(b ->> 'message', ''), 2000), left(coalesce(b ->> 'lastScreen', ''), 24),
      left(coalesce(b ->> 'recentErrorTrace', ''), 8000), left(coalesce(b ->> 'deviceInfo', ''), 200), case when (b ->> 'screenshot') ~ '^/9j/[A-Za-z0-9+/=]+$' then b ->> 'screenshot' end)
    on conflict (id) do nothing;
  elsif p_kind = 'snapshot' then
    if me is null then raise exception 'sign in first'; end if;
    insert into mizan.beta_app_snapshots as s ("userId", "userKey", install, "appVersion", "buildCode", accounts, categories, limits, transactions, subscriptions, installments, goals, preferences)
    values (me, person, p_install, version, build,
      mizan.rows(b -> 'accounts', '{id,type,currency,openingBalance,archived,includeInSafeToSpend,savings}'), mizan.rows(b -> 'categories', '{id,parentId,kind,bucket,icon,archived}'),
      mizan.rows(b -> 'budgets', '{id,categoryIds,limitAmount,shareBps,rollover}'), mizan.rows(b -> 'transactions', '{id,type,accountId,amount,currency,date,categoryId,status,source}'),
      mizan.rows(b -> 'recurring', '{id,type,amount,categoryId,frequency,intervalCount,nextDate,autoPost,subscription,active,foreignCurrency}'), mizan.rows(b -> 'installments', '{id,total,count,paid,frequency,every,firstDue,foreignCurrency}'),
      mizan.rows(b -> 'goals', '{id,kind,target,saved,monthly,due,foreignCurrency}'), mizan.rows(jsonb_build_array(coalesce(b -> 'preferences', '{}')), '{language,currency,theme,simple,cards,bankAlerts}') -> 0)
    on conflict ("userId") do update set "userKey" = excluded."userKey", install = excluded.install, "createdAt" = now(), "appVersion" = excluded."appVersion", "buildCode" = excluded."buildCode", accounts = excluded.accounts, categories = excluded.categories,
      limits = excluded.limits, transactions = excluded.transactions, subscriptions = excluded.subscriptions, installments = excluded.installments, goals = excluded.goals, preferences = excluded.preferences;
  elsif p_kind = 'forget' then
    -- Somebody took their yes back. Reports they wrote by hand stay, because those were sent on purpose.
    if b ->> 'kind' = 'snapshot' then delete from mizan.beta_app_snapshots t where t.install = p_install or t."userId" = me;
    elsif b ->> 'kind' = 'telemetry' then delete from mizan.telemetry_events t where t.install = p_install or t."userId" = me; end if;
  else raise exception 'not valid'; end if;
end $$;

-- ---- For looking at it. These need the dashboard or the service key.

create or replace view mizan.crashes_by_signature with (security_invoker = true) as
  select "errorSignature", type, count(*) as times, count(distinct install) as phones, array_agg(distinct "appVersion") as versions, min("createdAt") as "firstSeen", max("createdAt") as "lastSeen",
    (array_agg("stackTrace" order by "createdAt" desc))[1] as "stackTrace", (array_agg(steps order by "createdAt" desc))[1] as steps, array_agg(distinct "deviceModel") as devices, array_agg(distinct screen) as screens
  from mizan.telemetry_events where type <> 'EVENT' group by "errorSignature", type order by count(*) desc;

create or replace view mizan.bugs_by_person with (security_invoker = true) as
  select "userKey", "createdAt", status, category, message, "appVersion", "lastScreen", "deviceInfo", "recentErrorTrace", screenshot is not null as "hasScreenshot", notes, id from mizan.bug_reports order by "userKey", "createdAt" desc;

create or replace view mizan.people_overview with (security_invoker = true) as
  select k."userKey", (select count(*) from mizan.bug_reports b where b."userKey" = k."userKey") as bugs, (select count(*) from mizan.telemetry_events t where t."userKey" = k."userKey" and t.type <> 'EVENT') as problems,
    s."createdAt" as "snapshotAt", s."appVersion", jsonb_array_length(s.accounts) as accounts, jsonb_array_length(s.categories) as categories, jsonb_array_length(s.limits) as limits, jsonb_array_length(s.transactions) as transactions,
    jsonb_array_length(s.subscriptions) as subscriptions, jsonb_array_length(s.installments) as installments, s.preferences
  from (select "userKey" from mizan.bug_reports union select "userKey" from mizan.telemetry_events union select "userKey" from mizan.beta_app_snapshots) k left join mizan.beta_app_snapshots s using ("userKey") order by k."userKey";

-- The share of starts that did not end in a crash, for each version.
create or replace view mizan.crash_free_sessions with (security_invoker = true) as
  select "appVersion", count(*) filter (where name = 'app_started') as sessions, count(*) filter (where type = 'CRASH') as crashes, count(*) filter (where type = 'ANR') as "notResponding",
    round(100.0 * greatest(count(*) filter (where name = 'app_started') - count(*) filter (where type = 'CRASH'), 0) / nullif(count(*) filter (where name = 'app_started'), 0), 2) as "crashFreePercent"
  from mizan.telemetry_events group by "appVersion" order by max("createdAt") desc;
revoke all on mizan.crashes_by_signature, mizan.bugs_by_person, mizan.people_overview, mizan.crash_free_sessions from public, anon, authenticated;

-- select mizan.export_json('2.7.0', 'somebody@example.com', 30);   Every part may be null.
create or replace function mizan.export_json(p_version text default null, p_person text default null, p_days int default 30) returns jsonb
  language sql stable set search_path = '' as $$
  select jsonb_build_object(
    'problems', (select coalesce(jsonb_agg(to_jsonb(t) - 'userId' - 'install' order by t."createdAt" desc), '[]') from mizan.telemetry_events t where t.type <> 'EVENT' and (p_version is null or t."appVersion" = p_version) and (p_person is null or t."userKey" = p_person) and t."createdAt" > now() - make_interval(days => p_days)),
    'reports', (select coalesce(jsonb_agg(to_jsonb(b) - 'userId' - 'install' - 'screenshot' order by b."createdAt" desc), '[]') from mizan.bug_reports b where (p_version is null or b."appVersion" = p_version) and (p_person is null or b."userKey" = p_person) and b."createdAt" > now() - make_interval(days => p_days)),
    'sessions', (select coalesce(jsonb_agg(to_jsonb(c)), '[]') from mizan.crash_free_sessions c where p_version is null or c."appVersion" = p_version))
$$;

create or replace function mizan.export_markdown(p_version text default null, p_person text default null, p_days int default 30) returns text
  language sql stable set search_path = '' as $$
  with x as (select mizan.export_json(p_version, p_person, p_days) j),
  r as (select string_agg(format(E'### %s · %s · %s\n\n%s\n\n- From: %s\n- App: %s (%s)\n- Screen: %s\n- Device: %s\n%s', e ->> 'category', e ->> 'status', left(e ->> 'createdAt', 16), '> ' || replace(e ->> 'message', E'\n', E'\n> '), e ->> 'userKey', e ->> 'appVersion', e ->> 'buildCode', e ->> 'lastScreen', e ->> 'deviceInfo',
      case when e ->> 'recentErrorTrace' = '' then '' else E'\n```\n' || (e ->> 'recentErrorTrace') || E'\n```\n' end), E'\n' order by n) t from x, jsonb_array_elements(j -> 'reports') with ordinality a(e, n)),
  g as (select e ->> 'errorSignature' s, count(*) c, max(e ->> 'createdAt') l, (array_agg(e order by n))[1] e from x, jsonb_array_elements(j -> 'problems') with ordinality a(e, n) group by 1),
  p as (select string_agg(format(E'### %s\n\n- Type: %s\n- Times: %s\n- App: %s\n- Screen: %s\n- Device: %s, Android %s\n- Last: %s\n\n```\n%s\n```\n', s, e ->> 'type', c, e ->> 'appVersion', e ->> 'screen', e ->> 'deviceModel', e ->> 'androidApi', left(l, 16), e ->> 'stackTrace'), E'\n' order by c desc, l desc) t from g)
  select E'# Mizan\n\n## Reports\n\n' || coalesce((select t from r), E'None.\n') || E'\n## Problems\n\n' || coalesce((select t from p), E'None.\n')
$$;

revoke all on function mizan.harmless(jsonb), mizan.moment(text), mizan.rows(jsonb, text[]), mizan.export_json(text, text, int), mizan.export_markdown(text, text, int) from public, anon, authenticated;
revoke all on function public.mizan_send(text, uuid, jsonb) from public;
grant execute on function public.mizan_send(text, uuid, jsonb) to anon, authenticated;

-- Old records leave by themselves.
do $$ begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('mizan-console', '40 3 * * *', $c$ delete from mizan.telemetry_events where "receivedAt" < now() - interval '180 days'; delete from mizan.bug_reports where status = 'RESOLVED' and "receivedAt" < now() - interval '365 days' $c$);
  end if;
end $$;
notify pgrst, 'reload schema';
