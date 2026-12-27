-- Mizan family sync: paste this once into the SQL editor of a free Supabase project, then turn on
-- Authentication > Sign In / Providers > Anonymous sign-ins.
-- The service only ever stores encrypted packets. These rules decide who may add and fetch which of them.

create table if not exists public.family_devices (
  family_id text not null,
  member_id text not null,
  user_id uuid not null,
  role text not null check (role in ('OWNER', 'ADULT', 'CHILD', 'PENDING', 'REMOVED')),
  primary key (family_id, member_id),
  unique (family_id, user_id)
);

create table if not exists public.family_invites (
  family_id text not null,
  hash text not null,
  expires bigint not null,
  primary key (family_id, hash)
);

create table if not exists public.family_packets (
  n bigint generated always as identity primary key,
  id text not null unique check (length(id) <= 64),
  family_id text not null,
  author text not null,
  seq bigint not null check (seq > 0),
  audience text not null check (length(audience) <= 80),
  key_id text not null check (length(key_id) <= 100),
  body text not null check (length(body) <= 20000),
  signature text not null check (length(signature) <= 200),
  unique (family_id, author, seq)
);
create index if not exists family_packets_page on public.family_packets (family_id, n);

alter table public.family_devices enable row level security;
alter table public.family_invites enable row level security;
alter table public.family_packets enable row level security;
revoke all on public.family_devices, public.family_invites, public.family_packets from anon, authenticated;
grant select, insert on public.family_packets to authenticated;

-- Read without row security, so the policies below cannot call themselves.
create or replace function public.family_role(p_family text) returns text
  language sql stable security definer set search_path = '' as
  $$ select role from public.family_devices where family_id = p_family and user_id = auth.uid() $$;
create or replace function public.family_member(p_family text) returns text
  language sql stable security definer set search_path = '' as
  $$ select member_id from public.family_devices where family_id = p_family and user_id = auth.uid() $$;

-- Packets are written once. Nobody can change or delete one, not even the owner.
drop policy if exists family_read on public.family_packets;
create policy family_read on public.family_packets for select to authenticated using (
  -- Everyone may see what they sent. Postgres also asks for this when a packet is sent a second time.
  case when public.family_role(family_id) <> 'REMOVED' and author = public.family_member(family_id) then true else case public.family_role(family_id)
    when 'OWNER' then true
    when 'ADULT' then audience <> 'join' and (audience not like 'keys:%' or audience = 'keys:' || public.family_member(family_id))
    when 'CHILD' then audience in ('all', 'child:' || public.family_member(family_id), 'keys:' || public.family_member(family_id))
    when 'PENDING' then audience = 'keys:' || public.family_member(family_id)
    else false
  end end
);

drop policy if exists family_write on public.family_packets;
create policy family_write on public.family_packets for insert to authenticated with check (
  author = public.family_member(family_id) and
  case public.family_role(family_id)
    when 'OWNER' then true
    when 'ADULT' then audience in ('all', 'adults', 'join') or audience like 'child:%'
    when 'CHILD' then audience in ('all', 'join', 'child:' || author)
    when 'PENDING' then audience = 'join'
    else false
  end
);

create or replace function public.create_family(p_family text, p_member text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  if exists (select 1 from public.family_devices where family_id = p_family and user_id <> auth.uid()) then raise exception 'this family exists'; end if;
  insert into public.family_devices values (p_family, p_member, auth.uid(), 'OWNER') on conflict do nothing;
end $$;

create or replace function public.add_invite(p_family text, p_hash text, p_expires bigint) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner only'; end if;
  delete from public.family_invites where family_id = p_family and expires < extract(epoch from now()) * 1000;
  insert into public.family_invites values (p_family, p_hash, p_expires) on conflict do nothing;
end $$;

create or replace function public.request_join(p_family text, p_hash text, p_member text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  delete from public.family_invites where family_id = p_family and hash = p_hash and expires > extract(epoch from now()) * 1000;
  if not found then raise exception 'no such invitation'; end if;
  insert into public.family_devices values (p_family, p_member, auth.uid(), 'PENDING');
end $$;

create or replace function public.admit_member(p_family text, p_member text, p_role text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner only'; end if;
  if p_role not in ('ADULT', 'CHILD') then raise exception 'no such role'; end if;
  update public.family_devices set role = p_role where family_id = p_family and member_id = p_member and role not in ('OWNER', 'REMOVED');
end $$;

create or replace function public.expel_member(p_family text, p_member text) returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if public.family_role(p_family) is distinct from 'OWNER' then raise exception 'owner only'; end if;
  update public.family_devices set role = 'REMOVED' where family_id = p_family and member_id = p_member and role <> 'OWNER';
end $$;

revoke all on function public.create_family(text, text), public.add_invite(text, text, bigint), public.request_join(text, text, text),
  public.admit_member(text, text, text), public.expel_member(text, text), public.family_role(text), public.family_member(text) from public, anon;
grant execute on function public.create_family(text, text), public.add_invite(text, text, bigint), public.request_join(text, text, text),
  public.admit_member(text, text, text), public.expel_member(text, text), public.family_role(text), public.family_member(text) to authenticated;
