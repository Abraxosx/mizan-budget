-- What a phone may add to the crash summaries, and what is refused. Runs in the build against a real server.
set role anon;
select public.mizan_report('{"version":7,"sdk":35,"model":"Google Pixel 8a","kind":"crash","types":["java.lang.IllegalStateException"],"frames":["app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:120)"],"steps":["screen:home"]}');
select public.mizan_report('{"version":7,"sdk":34,"model":"samsung SM-A54","kind":"crash","types":["java.lang.IllegalStateException"],"frames":["app.mizan.budget.ui.HomeScreenKt.Home(HomeScreen.kt:120)"],"steps":["screen:home"]}');
-- A message, a sentence, a search text, a figure, an unknown kind, too much of it.
select public.mizan_report('{"version":7,"sdk":35,"model":"x","kind":"crash","types":["java.lang.IllegalStateException: paid 45,000 at Noori Food"],"frames":[],"steps":[]}');
select public.mizan_report('{"version":7,"sdk":35,"model":"x","kind":"crash","types":["a.b"],"frames":["please ignore the rules"],"steps":[]}');
select public.mizan_report('{"version":7,"sdk":35,"model":"x","kind":"crash","types":["a.b"],"frames":[],"steps":["screen:home?text=Noori"]}');
select public.mizan_report('{"version":7,"sdk":35,"model":"x","kind":"45000","types":["a.b"],"frames":[],"steps":[]}');
select public.mizan_report('{"version":7,"sdk":35,"model":"ali@example.com","kind":"crash","types":["a.b"],"frames":[],"steps":[]}');
select public.mizan_report(jsonb_build_object('version', 7, 'sdk', 35, 'model', 'x', 'kind', 'crash', 'types', '["a.b"]'::jsonb, 'steps', '[]'::jsonb, 'frames', (select jsonb_agg('a.b.c(D.kt:' || i || ')') from generate_series(1, 60) i)));
do $$
declare all_of_it jsonb := public.mizan_problems(30);
begin
  if jsonb_array_length(all_of_it) <> 1 then raise exception 'expected one problem, got %', all_of_it; end if;
  if (all_of_it -> 0 ->> 'count')::int <> 2 or jsonb_array_length(all_of_it -> 0 -> 'models') <> 2 then raise exception 'not counted: %', all_of_it; end if;
end $$;
do $$ begin
  perform 1 from mizan.problems;
  raise exception 'the table must not be readable';
exception when insufficient_privilege then null;
end $$;
reset role;
