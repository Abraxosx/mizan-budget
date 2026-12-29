-- Finding a friend who has an account, by email address or by a name of their own, to hand them an invitation.
-- Run it after account.sql and family.sql. Running it twice does no harm.
-- Nobody can be found who has not switched it on, nobody can read the list, and an invitation is locked with the key of its
-- receiver: the server sees that one account wrote to another one, but not what about.

create table if not exists public.people_cards (
  user_id uuid primary key references auth.users (id) on delete cascade,
  handle text unique check (handle ~ '^[a-z0-9_.]{3,30}$'),
  -- Only a hash, and only while its owner wants to be found by it.
  email_hash text unique,
  box text not null check (length(box) between 40 and 400),
  looks int not null default 0,
  looks_from timestamptz not null default now()
);

create table if not exists public.people_inbox (
  id bigint generated always as identity primary key,
  to_user uuid not null references auth.users (id) on delete cascade,
  from_user uuid not null references auth.users (id) on delete cascade,
  body text not null check (length(body) between 1 and 4000),
  at timestamptz not null default now()
);
create index if not exists people_inbox_to on public.people_inbox (to_user, id);
create index if not exists people_inbox_from on public.people_inbox (from_user, at);

alter table public.people_cards enable row level security;
alter table public.people_inbox enable row level security;
revoke all on public.people_cards, public.people_inbox from anon, authenticated;

-- A sign-in without a name belongs to a family or an outing and has no card.
create or replace function public.people_me() returns uuid
  language plpgsql stable security definer set search_path = '' as $$
begin
  if auth.uid() is null or coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false) then raise exception 'sign_in_first'; end if;
  return auth.uid();
end $$;

-- An empty handle and [p_by_email] false make an account impossible to find again.
create or replace function public.people_publish(p_handle text, p_by_email boolean, p_box text) returns void
  language plpgsql security definer set search_path = '' as $$
declare me uuid := public.people_me(); v_handle text := nullif(lower(trim(p_handle)), ''); v_mail text;
begin
  if v_handle is null and not p_by_email then delete from public.people_cards where user_id = me; return; end if;
  if v_handle is not null and exists (select 1 from public.people_cards where handle = v_handle and user_id <> me) then raise exception 'handle_taken'; end if;
  select nullif(lower(trim(email)), '') into v_mail from auth.users where id = me;
  insert into public.people_cards (user_id, handle, email_hash, box) values (me, v_handle, case when p_by_email and v_mail is not null then public.family_hash(v_mail) end, p_box)
    on conflict (user_id) do update set handle = excluded.handle, email_hash = excluded.email_hash, box = excluded.box;
end $$;

-- Exact matches only, and 40 tries an hour. Trying out addresses gets nobody far.
create or replace function public.people_find(p_who text) returns jsonb
  language plpgsql security definer set search_path = '' as $$
declare me uuid := public.people_me(); v_who text := lower(trim(p_who)); v_looks int; c public.people_cards;
begin
  update public.people_cards set looks = case when looks_from < now() - interval '1 hour' then 1 else looks + 1 end, looks_from = case when looks_from < now() - interval '1 hour' then now() else looks_from end
    where user_id = me returning looks into v_looks;
  if not found then raise exception 'publish_first'; end if;
  if v_looks > 40 then raise exception 'too_many_looks'; end if;
  select * into c from public.people_cards where (handle = v_who or email_hash = public.family_hash(v_who)) and user_id <> me;
  if not found then return null; end if;
  return jsonb_build_object('id', c.user_id, 'box', c.box);
end $$;

create or replace function public.people_send(p_to uuid, p_body text) returns void
  language plpgsql security definer set search_path = '' as $$
declare me uuid := public.people_me();
begin
  if not exists (select 1 from public.people_cards where user_id = p_to) then raise exception 'not_found'; end if;
  delete from public.people_inbox where to_user = p_to and at < now() - interval '14 days';
  if (select count(*) from public.people_inbox where from_user = me and at > now() - interval '1 day') >= 100 or (select count(*) from public.people_inbox where to_user = p_to) >= 100 then raise exception 'too_many_letters'; end if;
  insert into public.people_inbox (to_user, from_user, body) values (p_to, me, p_body);
end $$;

create or replace function public.people_letters() returns jsonb
  language plpgsql stable security definer set search_path = '' as $$
declare me uuid := public.people_me();
begin return coalesce((select jsonb_agg(jsonb_build_object('id', id, 'body', body) order by id) from public.people_inbox where to_user = me and at > now() - interval '14 days'), '[]'::jsonb); end $$;

create or replace function public.people_read(p_until bigint) returns void
  language plpgsql security definer set search_path = '' as $$
declare me uuid := public.people_me();
begin delete from public.people_inbox where to_user = me and id <= p_until; end $$;

do $$ declare f text; begin
  foreach f in array array['people_publish(text,boolean,text)', 'people_find(text)', 'people_send(uuid,text)', 'people_letters()', 'people_read(bigint)'] loop
    execute format('revoke all on function public.%s from public, anon', f);
    execute format('grant execute on function public.%s to authenticated', f);
  end loop;
  revoke all on function public.people_me() from public, anon, authenticated;
end $$;
