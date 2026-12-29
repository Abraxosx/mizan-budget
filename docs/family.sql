-- Mizan family sync: run this once in the SQL editor of a free Supabase project, then turn on
-- Authentication > Sign In / Providers > Allow anonymous sign-ins.
-- The service stores encrypted packets it cannot read. These rules decide who may add and fetch which of them.
-- Running it again is harmless.

create table if not exists public.family_spaces (
  id text primary key check (id ~ '^f[A-Za-z0-9_-]{22}$'),
  -- Number of the newest packet. Counting here keeps the packets of a family in the order in which they became visible.
  last_n bigint not null default 0,
  created_at timestamptz not null default now()
);

create table if not exists public.family_devices (
  family_id text not null references public.family_spaces (id) on delete cascade,
  member_id text not null check (member_id ~ '^m[A-Za-z0-9_-]{22}$'),
  user_id uuid not null,
  role text not null check (role in ('OWNER', 'ADULT', 'CHILD', 'REMOVED')),
  -- Hash of a secret only this member's phone has. It lets the phone back in after its sign-in was lost.
  secret text not null,
  joined_at timestamptz not null default now(),
  primary key (family_id, member_id),
  unique (family_id, user_id)
);
create index if not exists family_devices_user on public.family_devices (user_id);

create table if not exists public.family_invites (
  family_id text not null references public.family_spaces (id) on delete cascade,
  hash text not null check (length(hash) = 64),
  role text not null check (role in ('ADULT', 'CHILD')),
  -- The family keys, locked with a key that stands only in the QR code.
  wrapped text not null check (length(wrapped) <= 40000),
  expires bigint not null,
  used_by text,
  -- How many people may still come in with it. A family lets one in with each code, a table at the restaurant scans a single one.
  uses int not null default 1,
  primary key (family_id, hash)
);
do $$ begin
  if not exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'family_invites' and column_name = 'uses') then
    alter table public.family_invites add column uses int not null default 1;
    update public.family_invites set uses = 0 where used_by is not null;
  end if;
end $$;

create table if not exists public.family_packets (
  family_id text not null references public.family_spaces (id) on delete cascade,
  n bigint not null default 0,
  id text not null check (length(id) between 1 and 64),
  author text not null,
  seq bigint not null check (seq > 0),
  audience text not null check (length(audience) <= 80),
  key_id text not null check (length(key_id) <= 100),
  body text not null check (length(body) <= 40000),
  signature text not null check (length(signature) <= 200),
  at timestamptz not null default now(),
  primary key (family_id, id),
  unique (family_id, n),
  unique (family_id, author, seq)
);

alter table public.family_spaces enable row level security;
alter table public.family_devices enable row level security;
alter table public.family_invites enable row level security;
alter table public.family_packets enable row level security;
revoke all on public.family_spaces, public.family_devices, public.family_invites, public.family_packets from anon, authenticated;
grant select, insert on public.family_packets to authenticated;

-- Read without row security, so the policies below cannot call themselves.
create or replace function public.family_role(p_family text) returns text
  language sql stable security definer set search_path = '' as
  $$ select role from public.family_devices where family_id = p_family and user_id = (select auth.uid()) $$;
create or replace function public.family_member(p_family text) returns text
  language sql stable security definer set search_path = '' as
  $$ select member_id from public.family_devices where family_id = p_family and user_id = (select auth.uid()) $$;

-- Every packet gets the next number of its family. The lock on the family row makes sure that a phone which has seen
-- number 7 can never miss a number 6 that was still being written.
create or replace function public.family_number() returns trigger
  language plpgsql security definer set search_path = '' as $$
begin
  update public.family_spaces set last_n = last_n + 1 where id = new.family_id returning last_n into new.n;
  if new.n is null then raise exception 'family_unknown'; end if;
  if new.n > 200000 then raise exception 'family_full'; end if;
  new.at := now();
  return new;
end $$;
drop trigger if exists family_number on public.family_packets;
create trigger family_number before insert on public.family_packets for each row execute function public.family_number();

-- Packets are written once. Nobody can change or delete one, not even the owner.
drop policy if exists family_read on public.family_packets;
create policy family_read on public.family_packets for select to authenticated using (
  case public.family_role(family_id)
    when 'OWNER' then true
    when 'ADULT' then audience not like 'keys:%' or author = public.family_member(family_id) or audience = 'keys:' || public.family_member(family_id)
    when 'CHILD' then audience in ('all', 'child:' || public.family_member(family_id), 'keys:' || public.family_member(family_id))
    else false
  end
);

drop policy if exists family_write on public.family_packets;
create policy family_write on public.family_packets for insert to authenticated with check (
  author = public.family_member(family_id) and
  case public.family_role(family_id)
    when 'OWNER' then true
    when 'ADULT' then audience in ('all', 'adults') or audience like 'child:%'
    when 'CHILD' then audience in ('all', 'child:' || author)
    else false
  end
);

create or replace function public.family_hash(p_text text) returns text
  language sql immutable set search_path = '' as $$ select encode(sha256(convert_to(p_text, 'UTF8')), 'hex') $$;

create or replace function public.family_create(p_family text, p_member text, p_secret text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'sign_in_first'; end if;
  if length(p_secret) < 20 then raise exception 'secret_too_short'; end if;
  if (select count(*) from public.family_devices where user_id = auth.uid() and role = 'OWNER' and family_id <> p_family) >= 5 then raise exception 'too_many_families'; end if;
  insert into public.family_spaces (id) values (p_family) on conflict do nothing;
  if found then
    insert into public.family_devices (family_id, member_id, user_id, role, secret) values (p_family, p_member, auth.uid(), 'OWNER', public.family_hash(p_secret));
  else
    -- The answer to the first try got lost on the way.
    update public.family_devices set user_id = auth.uid() where family_id = p_family and member_id = p_member and role = 'OWNER' and secret = public.family_hash(p_secret);
    if not found then raise exception 'family_taken'; end if;
  end if;
end $$;

drop function if exists public.family_invite(text, text, text, text, bigint);
create or replace function public.family_invite(p_family text, p_hash text, p_role text, p_wrapped text, p_expires bigint, p_uses int default 1) returns void
  language plpgsql security definer set search_path = '' as $$
declare v_now bigint := extract(epoch from now()) * 1000;
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner_only'; end if;
  -- Old ones stay for a week, so that whoever comes too late hears why.
  delete from public.family_invites where family_id = p_family and expires < v_now - 604800000;
  if (select count(*) from public.family_invites where family_id = p_family) >= 200 then raise exception 'too_many_invites'; end if;
  insert into public.family_invites (family_id, hash, role, wrapped, expires, uses) values (p_family, p_hash, p_role, p_wrapped, least(p_expires, v_now + 604800000), least(greatest(p_uses, 1), 50))
    on conflict (family_id, hash) do update set wrapped = excluded.wrapped where family_invites.uses > 0;
end $$;

-- Every open invitation of the family stops working at once.
create or replace function public.family_revoke(p_family text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner_only'; end if;
  update public.family_invites set expires = 0, wrapped = '' where family_id = p_family and uses > 0;
end $$;

-- One tap: a valid token makes its bearer a member with the role the owner chose, and hands out the locked family keys.
create or replace function public.family_join(p_family text, p_token text, p_member text, p_secret text) returns jsonb
  language plpgsql security definer set search_path = '' as $$
declare i public.family_invites; v_role text;
begin
  if auth.uid() is null then raise exception 'sign_in_first'; end if;
  if length(p_secret) < 20 then raise exception 'secret_too_short'; end if;
  select * into i from public.family_invites where family_id = p_family and hash = public.family_hash(p_token) for update;
  if not found then raise exception 'invite_unknown'; end if;
  if i.used_by is not null and i.wrapped <> '' then
    -- The same phone asks again because the first answer got lost.
    update public.family_devices set user_id = auth.uid() where family_id = p_family and member_id = p_member and role <> 'REMOVED' and secret = public.family_hash(p_secret) returning role into v_role;
    if found then return jsonb_build_object('role', v_role, 'wrapped', i.wrapped); end if;
  end if;
  if i.uses < 1 then raise exception 'invite_used'; end if;
  if i.expires < extract(epoch from now()) * 1000 then raise exception 'invite_expired'; end if;
  if (select count(*) from public.family_devices where family_id = p_family and role <> 'REMOVED') >= 50 then raise exception 'family_full'; end if;
  if exists (select 1 from public.family_devices where family_id = p_family and member_id = p_member) then raise exception 'invite_used'; end if;
  insert into public.family_devices (family_id, member_id, user_id, role, secret) values (p_family, p_member, auth.uid(), i.role, public.family_hash(p_secret));
  update public.family_invites set used_by = p_member, uses = uses - 1 where family_id = p_family and hash = i.hash;
  return jsonb_build_object('role', i.role, 'wrapped', i.wrapped);
end $$;

-- A phone whose sign-in was lost gets its place back with the secret only it has.
create or replace function public.family_reclaim(p_family text, p_member text, p_secret text) returns text
  language plpgsql security definer set search_path = '' as $$
declare v_role text;
begin
  if auth.uid() is null then raise exception 'sign_in_first'; end if;
  update public.family_devices set user_id = auth.uid() where family_id = p_family and member_id = p_member and secret = public.family_hash(p_secret) returning role into v_role;
  return v_role;
end $$;

create or replace function public.family_set_role(p_family text, p_member text, p_role text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner_only'; end if;
  if p_role not in ('ADULT', 'CHILD') then raise exception 'no_such_role'; end if;
  update public.family_devices set role = p_role where family_id = p_family and member_id = p_member and role not in ('OWNER', 'REMOVED');
end $$;

create or replace function public.family_remove(p_family text, p_member text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner_only'; end if;
  update public.family_devices set role = 'REMOVED' where family_id = p_family and member_id = p_member and role <> 'OWNER';
end $$;

-- A member who leaves loses access. When the owner leaves, the family and everything in it is deleted.
create or replace function public.family_leave(p_family text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) = 'OWNER' then delete from public.family_spaces where id = p_family;
  else update public.family_devices set role = 'REMOVED' where family_id = p_family and user_id = auth.uid(); end if;
end $$;

-- What is new since packet [p_after]. The rules above still choose the rows. [role] is null once the family is gone.
create or replace function public.family_pull(p_family text, p_after bigint, p_limit int default 500) returns jsonb
  language sql stable security invoker set search_path = '' as $$
  select jsonb_build_object('role', public.family_role(p_family), 'packets', coalesce((select jsonb_agg(to_jsonb(p) - 'at' order by p.n) from
    (select * from public.family_packets where family_id = p_family and n > p_after order by n limit least(greatest(p_limit, 1), 1000)) p), '[]'::jsonb))
$$;

do $$ declare f text; begin
  foreach f in array array['family_role(text)', 'family_member(text)', 'family_create(text,text,text)', 'family_invite(text,text,text,text,bigint,int)', 'family_revoke(text)', 'family_join(text,text,text,text)',
    'family_reclaim(text,text,text)', 'family_set_role(text,text,text)', 'family_remove(text,text)', 'family_leave(text)', 'family_pull(text,bigint,int)'] loop
    execute format('revoke all on function public.%s from public, anon', f);
    execute format('grant execute on function public.%s to authenticated', f);
  end loop;
  revoke all on function public.family_number() from public, anon, authenticated;
  revoke all on function public.family_hash(text) from public, anon, authenticated;
  -- New packets are announced to the other phones at once.
  if exists (select 1 from pg_publication where pubname = 'supabase_realtime') and not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'family_packets') then
    alter publication supabase_realtime add table public.family_packets;
  end if;
  -- Sign-ins without a name that never became part of a family are cleaned up.
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('mizan-family-cleanup', '17 3 * * *', $job$ delete from auth.users u where u.is_anonymous and u.created_at < now() - interval '30 days' and not exists (select 1 from public.family_devices d where d.user_id = u.id) $job$);
  end if;
end $$;
