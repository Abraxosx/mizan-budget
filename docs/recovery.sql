-- Mizan: a forgotten backup password. Run it once in the SQL editor, after account.sql. Running it again is harmless.
--
-- The key of somebody's copies lies next to them, sealed with a random secret. That secret is kept here and handed out only to
-- the person themselves, and only within 15 minutes after they proved again who they are: by Google, by a link in an email, or by a code.
-- A login with a password alone, or an old session, gets nothing. Whoever runs this server could open the copies of people who use
-- this. Who does not want that turns email recovery off in the app, and then nothing is kept here.
create schema if not exists mizan;
create table if not exists mizan.recovery (
  user_id uuid not null references auth.users on delete cascade,
  key_id text not null check (key_id ~ '^[0-9a-f]{12}$'),
  secret text not null check (length(secret) between 40 and 200),
  at timestamptz not null default now(),
  primary key (user_id, key_id)
);
alter table mizan.recovery enable row level security;
revoke all on mizan.recovery from public, anon, authenticated;

create or replace function mizan.person() returns uuid
  language plpgsql stable security definer set search_path = '' as $$
begin
  if auth.uid() is null or coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false) then raise exception 'sign in first'; end if;
  return auth.uid();
end $$;

create or replace function public.recovery_put(p_key_id text, p_secret text) returns void
  language plpgsql security definer set search_path = '' as $$
declare me uuid := mizan.person();
begin
  insert into mizan.recovery (user_id, key_id, secret) values (me, p_key_id, p_secret)
    on conflict (user_id, key_id) do update set secret = excluded.secret, at = now();
  -- Nobody needs more than a few: the key in use and those of copies that were put aside.
  delete from mizan.recovery r where r.user_id = me and r.key_id not in (select x.key_id from mizan.recovery x where x.user_id = me order by x.at desc limit 8);
end $$;

create or replace function public.recovery_get(p_key_id text) returns text
  language plpgsql stable security definer set search_path = '' as $$
declare me uuid := mizan.person();
begin
  if not exists (
    select 1 from jsonb_array_elements(case jsonb_typeof(auth.jwt() -> 'amr') when 'array' then auth.jwt() -> 'amr' else '[]'::jsonb end) a
    where jsonb_typeof(a) = 'object' and a ->> 'method' in ('oauth', 'otp', 'magiclink', 'recovery')
      and (a ->> 'timestamp')::bigint > extract(epoch from now()) - 900
  ) then raise exception 'verify_first'; end if;
  return (select secret from mizan.recovery where user_id = me and key_id = p_key_id);
end $$;

-- Whether it is there, without handing it out.
create or replace function public.recovery_ready(p_key_id text) returns boolean
  language sql stable security definer set search_path = '' as $$ select exists (select 1 from mizan.recovery where user_id = mizan.person() and key_id = p_key_id) $$;

-- Null removes all of them.
create or replace function public.recovery_drop(p_key_id text) returns void
  language sql security definer set search_path = '' as $$ delete from mizan.recovery where user_id = mizan.person() and (p_key_id is null or key_id = p_key_id) $$;

revoke all on function mizan.person() from public, anon, authenticated;
revoke all on function public.recovery_put(text, text), public.recovery_get(text), public.recovery_ready(text), public.recovery_drop(text) from public, anon;
grant execute on function public.recovery_put(text, text), public.recovery_get(text), public.recovery_ready(text), public.recovery_drop(text) to authenticated;
notify pgrst, 'reload schema';
