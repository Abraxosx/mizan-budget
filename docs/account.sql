-- Mizan accounts: paste this once into the SQL editor of a free Supabase project.
-- The service stores encrypted copies it cannot read. These rules let everyone reach only their own folder.

insert into storage.buckets (id, name, public, file_size_limit) values ('backups', 'backups', false, 50000000)
  on conflict (id) do update set public = false, file_size_limit = 50000000;

drop policy if exists mizan_own_read on storage.objects;
create policy mizan_own_read on storage.objects for select to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text));

drop policy if exists mizan_own_write on storage.objects;
create policy mizan_own_write on storage.objects for insert to authenticated
  with check (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text));

drop policy if exists mizan_own_delete on storage.objects;
create policy mizan_own_delete on storage.objects for delete to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = (select auth.uid()::text));

-- Everyone may delete their own account from inside the app. The app removes the copies first.
create or replace function public.delete_account() returns void
  language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  delete from auth.users where id = auth.uid();
end $$;
revoke all on function public.delete_account() from public, anon;
grant execute on function public.delete_account() to authenticated;
