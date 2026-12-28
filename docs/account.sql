-- Mizan accounts: paste this once into the SQL editor of a free Supabase project.
-- The service stores encrypted copies it cannot read. These rules let everyone reach only their own folder.

insert into storage.buckets (id, name, public, file_size_limit) values ('backups', 'backups', false, 50000000)
  on conflict (id) do update set public = false, file_size_limit = 50000000;

drop policy if exists mizan_own_read on storage.objects;
create policy mizan_own_read on storage.objects for select to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text));

drop policy if exists mizan_own_write on storage.objects;
-- Family members have a sign-in without a name. It opens their family and nothing here.
create policy mizan_own_write on storage.objects for insert to authenticated
  with check (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text) and not coalesce((select (auth.jwt() ->> 'is_anonymous')::boolean), false));

drop policy if exists mizan_own_delete on storage.objects;
create policy mizan_own_delete on storage.objects for delete to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text));

-- Login by phone number. The code arrives as a Telegram message from your own bot, which costs nothing.
-- Turn it on with:  select mizan.telegram('TOKEN_FROM_BOTFATHER');   Turn it off with:  select mizan.telegram(null);
create extension if not exists http with schema extensions;
create extension if not exists pg_cron;

-- This schema is not reachable from outside. Only the functions below use it.
create schema if not exists mizan;
revoke all on schema mizan from public, anon, authenticated;
create table if not exists mizan.bot (one boolean primary key default true check (one), token text, name text, api text not null default 'https://api.telegram.org', next_update bigint not null default 0);
create table if not exists mizan.people (phone text primary key, chat bigint not null, since timestamptz not null default now());
create table if not exists mizan.codes (phone text primary key, code text not null, at timestamptz not null default now());
alter table mizan.bot enable row level security;
alter table mizan.people enable row level security;
alter table mizan.codes enable row level security;
insert into mizan.bot (one) values (true) on conflict do nothing;

-- Everyone may delete their own account from inside the app. The app removes the copies first.
create or replace function public.delete_account() returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  delete from mizan.people p using auth.users u where u.id = auth.uid() and p.phone = regexp_replace(u.phone, '\D', '', 'g');
  delete from auth.users where id = auth.uid();
end $$;
revoke all on function public.delete_account() from public, anon;
grant execute on function public.delete_account() to authenticated;

-- One call to Telegram. It gives up quickly, because a login waits for it.
create or replace function mizan.ask(method text, body jsonb) returns jsonb
  language plpgsql security definer set search_path = '' as $$
declare b mizan.bot; r extensions.http_response;
begin
  select * into b from mizan.bot;
  if b.token is null then return null; end if;
  perform extensions.http_set_curlopt('CURLOPT_TIMEOUT_MS', '1500');
  select * into r from extensions.http(('POST', b.api || '/bot' || b.token || '/' || method, null, 'application/json', body::text)::extensions.http_request);
  if r.status <> 200 then return null; end if;
  return r.content::jsonb -> 'result';
exception when others then return null;
end $$;

create or replace function mizan.telegram(token text) returns text
  language plpgsql security definer set search_path = '' as $$
declare me jsonb;
begin
  update mizan.bot set token = telegram.token, name = null where one;
  if telegram.token is null then return 'Phone login is off.'; end if;
  me := mizan.ask('getMe', '{}');
  if me is null then update mizan.bot set token = null where one; return 'Telegram did not accept this token.'; end if;
  perform mizan.ask('deleteWebhook', '{}');
  update mizan.bot set name = me ->> 'username' where one;
  return 'Phone login is on, with @' || (me ->> 'username') || '.';
end $$;

-- Sends the waiting code when the bot already knows who has this number.
create or replace function mizan.deliver(number text) returns boolean
  language plpgsql security definer set search_path = '' as $$
declare c mizan.codes; p mizan.people;
begin
  select * into c from mizan.codes where phone = number and at > now() - interval '10 minutes';
  select * into p from mizan.people where phone = number;
  if c.phone is null or p.phone is null then return false; end if;
  if mizan.ask('sendMessage', jsonb_build_object('chat_id', p.chat, 'reply_markup', jsonb_build_object('remove_keyboard', true),
      'text', c.code || E'\n\nرمز الدخول إلى ميزان. لا تعطه لأحد.\nYour Mizan login code. Never share it.')) is null then return false; end if;
  delete from mizan.codes where phone = number;
  return true;
end $$;

-- Reads what people wrote to the bot. It runs every two seconds while a code waits, and stops by itself.
create or replace function mizan.listen() returns void
  language plpgsql security definer set search_path = '' as $$
declare u jsonb; m jsonb; number text; who bigint;
begin
  delete from mizan.codes where at < now() - interval '10 minutes';
  if not exists (select 1 from mizan.codes) then
    perform cron.unschedule(jobname) from cron.job where jobname = 'mizan-telegram';
    delete from cron.job_run_details where command = 'select mizan.listen()' and end_time < now() - interval '1 day';
    return;
  end if;
  perform mizan.deliver(phone) from mizan.codes where phone in (select phone from mizan.people);
  for u in select * from jsonb_array_elements(coalesce(mizan.ask('getUpdates', jsonb_build_object('offset', (select next_update from mizan.bot), 'limit', 20, 'allowed_updates', array['message'])), '[]')) loop
    update mizan.bot set next_update = (u ->> 'update_id')::bigint + 1 where one;
    m := u -> 'message';
    if m is null or m #>> '{chat,type}' is distinct from 'private' then continue; end if;
    begin -- One strange message must not hold up everybody else.
    who := (m #>> '{chat,id}')::bigint;
    -- Telegram fills in the sender. A forwarded contact of somebody else has another user_id and proves nothing.
    if m ? 'contact' and m #>> '{contact,user_id}' = m #>> '{from,id}' then
      number := regexp_replace(m #>> '{contact,phone_number}', '\D', '', 'g');
      insert into mizan.people (phone, chat) values (number, who) on conflict (phone) do update set chat = excluded.chat, since = now();
      if not mizan.deliver(number) then
        perform mizan.ask('sendMessage', jsonb_build_object('chat_id', who, 'reply_markup', jsonb_build_object('remove_keyboard', true), 'text', E'لا يوجد رمز لهذا الرقم. تأكد من الرقم في ميزان.\nNo code is waiting for this number. Check the number in Mizan.'));
      end if;
    else
      perform mizan.ask('sendMessage', jsonb_build_object('chat_id', who, 'text', E'اضغط الزر أدناه لتأكيد رقمك، ثم يصلك الرمز هنا.\nTap the button below to confirm your number. The code follows here.',
        'reply_markup', jsonb_build_object('resize_keyboard', true, 'one_time_keyboard', true, 'keyboard', jsonb_build_array(jsonb_build_array(jsonb_build_object('text', 'مشاركة رقمي / Share my number', 'request_contact', true))))));
    end if;
    exception when others then raise warning 'mizan.listen: %', sqlerrm;
    end;
  end loop;
end $$;

-- Supabase calls this with every new code (Authentication > Hooks > Send SMS).
create or replace function public.mizan_send_code(event jsonb) returns jsonb
  language plpgsql security definer set search_path = '' as $$
declare number text := regexp_replace(event #>> '{user,phone}', '\D', '', 'g');
begin
  if (select name from mizan.bot) is null then
    return jsonb_build_object('error', jsonb_build_object('http_code', 422, 'message', 'phone_provider_disabled'));
  end if;
  insert into mizan.codes (phone, code) values (number, event #>> '{sms,otp}') on conflict (phone) do update set code = excluded.code, at = now();
  if not mizan.deliver(number) then perform cron.schedule('mizan-telegram', '2 seconds', 'select mizan.listen()'); end if;
  return '{}';
end $$;
revoke all on function public.mizan_send_code(jsonb) from public, anon, authenticated;
grant execute on function public.mizan_send_code(jsonb) to supabase_auth_admin;

-- The app asks for the bot's name, to offer phone login only where it works and to open the right chat.
create or replace function public.mizan_phone_bot() returns text
  language sql stable security definer set search_path = '' as $$ select name from mizan.bot $$;
revoke all on function public.mizan_phone_bot() from public;
grant execute on function public.mizan_phone_bot() to anon, authenticated;
revoke all on all functions in schema mizan from public, anon, authenticated;
