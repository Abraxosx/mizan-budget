-- What a phone may send to the developer, and that it can never read any of it. Runs in the build against a real server.
do $$ begin perform set_config('request.jwt.claims', '{"role":"anon"}', false); end $$;
set role anon;
select public.mizan_send('telemetry', '00000000-0000-4000-8000-000000000001', '{"id":"10000000-0000-4000-8000-000000000001","type":"EVENT","name":"app_started","appVersion":"2.7.0","buildCode":22,"screen":"home","themeId":"oled","deviceModel":"Google Pixel 8a","androidApi":35,"locale":"en-US","isOnline":true,"errorSignature":"app_started","stackTrace":"","steps":[]}');
select public.mizan_send('telemetry', '00000000-0000-4000-8000-000000000001', '{"id":"10000000-0000-4000-8000-000000000002","type":"EVENT","name":"app_started","appVersion":"2.7.0","buildCode":22,"steps":[]}');
select public.mizan_send('telemetry', '00000000-0000-4000-8000-000000000001', '{"id":"10000000-0000-4000-8000-000000000003","type":"CRASH","name":"crash","appVersion":"2.7.0","buildCode":22,"screen":"insights","androidApi":35,"deviceModel":"Pixel","errorSignature":"crash:X@a","stackTrace":"a.X\n  at a.b(C.kt:1)","steps":["screen:home"]}');
-- The same one twice counts once.
select public.mizan_send('telemetry', '00000000-0000-4000-8000-000000000001', '{"id":"10000000-0000-4000-8000-000000000003","type":"CRASH","name":"crash","appVersion":"2.7.0","buildCode":22,"steps":[]}');
select public.mizan_send('bug', '00000000-0000-4000-8000-000000000001', '{"id":"20000000-0000-4000-8000-000000000001","category":"MATH","message":"The total is wrong","appVersion":"2.7.0","buildCode":22,"lastScreen":"home","recentErrorTrace":"","deviceInfo":"Pixel"}');
do $$
declare bad jsonb; t text;
begin
  -- Fields that must never arrive, at any depth.
  foreach bad in array array['{"id":"20000000-0000-4000-8000-000000000002","category":"MATH","password":"x"}', '{"x":[{"recovery_key":"x"}]}', '{"id_vault_items":[]}', '{"a":{"front":"x"}}', '{"a":{"document_number":"x"}}', '{"auth_token":"x"}', '{"userKey":"somebody@else.example"}']::jsonb[] loop
    begin perform public.mizan_send('bug', '00000000-0000-4000-8000-000000000001', bad); exception when others then if sqlerrm = 'not allowed' then continue; end if; raise; end;
    raise exception 'accepted: %', bad;
  end loop;
  foreach t in array array['telemetry_events', 'bug_reports', 'beta_app_snapshots', 'crashes_by_signature', 'bugs_by_person', 'people_overview', 'crash_free_sessions'] loop
    begin execute 'select 1 from mizan.' || t; exception when insufficient_privilege then continue; end;
    raise exception '% can be read by a phone', t;
  end loop;
  begin insert into mizan.bug_reports (id) values (gen_random_uuid()); exception when insufficient_privilege then t := 'refused'; end;
  if t <> 'refused' then raise exception 'a phone could write around the function'; end if;
  begin perform mizan.export_json(); exception when insufficient_privilege then t := 'no export'; end;
  if t <> 'no export' then raise exception 'a phone could export'; end if;
  begin perform public.mizan_send('snapshot', '00000000-0000-4000-8000-000000000001', '{}'); exception when others then t := sqlerrm; end;
  if t <> 'sign in first' then raise exception 'figures without a login'; end if;
end $$;
reset role;

insert into auth.users (id, email) values ('30000000-0000-4000-8000-000000000001', 'beta@example.com') on conflict do nothing;
do $$ begin perform set_config('request.jwt.claims', '{"role":"authenticated","sub":"30000000-0000-4000-8000-000000000001"}', false); end $$;
set role authenticated;
select public.mizan_send('snapshot', '00000000-0000-4000-8000-000000000002', '{"appVersion":"2.7.0","buildCode":22,"accounts":[{"id":1,"type":"CASH","name":"My wallet"}],"transactions":[{"id":1,"amount":500,"extra":"Noori"}],"preferences":{"language":"en","other":"x"}}');
select public.mizan_send('bug', '00000000-0000-4000-8000-000000000002', '{"id":"20000000-0000-4000-8000-000000000003","category":"OTHER","message":"Hello","appVersion":"2.7.0","buildCode":22}');
reset role;
do $$
declare r record; s text;
begin
  select * into r from mizan.crash_free_sessions where "appVersion" = '2.7.0';
  if r.sessions <> 2 or r.crashes <> 1 or r."crashFreePercent" <> 50 then raise exception 'sessions: %', r; end if;
  select * into r from mizan.crashes_by_signature; if r.times <> 1 or r.phones <> 1 then raise exception 'crashes: %', r; end if;
  if not exists (select 1 from mizan.problems where version = 22 and kind = 'crash' and types = '{a.X}' and frames = '{a.b(C.kt:1)}' and count = 1) then raise exception 'not counted'; end if;
  if (select "userKey" from mizan.bug_reports where message = 'The total is wrong') <> 'install:00000000-0000-4000-8000-000000000001' then raise exception 'a phone chose who it is'; end if;
  if (select "userKey" from mizan.bug_reports where message = 'Hello') <> 'beta@example.com' then raise exception 'login not named'; end if;
  select accounts::text || transactions::text || preferences::text into s from mizan.beta_app_snapshots;
  if s like '%wallet%' or s like '%Noori%' or s like '%other%' or s not like '%CASH%' then raise exception 'too much kept: %', s; end if;
  if jsonb_array_length(mizan.export_json('2.7.0', 'beta@example.com') -> 'reports') <> 1 then raise exception 'json'; end if;
  s := mizan.export_markdown(); if s not like '%> The total is wrong%' or s not like '%crash:X@a%' then raise exception 'markdown: %', s; end if;
end $$;
set role authenticated;
select public.mizan_send('forget', '00000000-0000-4000-8000-000000000002', '{"kind":"snapshot"}');
reset role;
do $$ begin if exists (select 1 from mizan.beta_app_snapshots) then raise exception 'not forgotten'; end if; perform set_config('request.jwt.claims', '', false); end $$;
delete from mizan.telemetry_events; delete from mizan.bug_reports; delete from mizan.problems where version = 22; delete from auth.users where id = '30000000-0000-4000-8000-000000000001';
