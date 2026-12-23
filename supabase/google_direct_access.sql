-- Direct Google access. Only the server-designated leader can edit the catalog.
-- Existing accounts and memberships remain unchanged.
create table private.google_access_revoked (
  user_id uuid primary key references auth.users(id) on delete cascade,
  revoked_at timestamptz not null default now()
);
alter table private.google_access_revoked enable row level security;
revoke all on private.google_access_revoked from public,anon,authenticated;

-- Run for account creation and confirmed Google sign-ins. app_metadata is set by
-- Supabase Auth, unlike user_metadata which is client-editable.
create function private.enroll_google_member() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  if new.email_confirmed_at is null
     or coalesce(new.raw_app_meta_data->>'provider','') <> 'google' then
    return new;
  end if;
  -- Serialize enrollment and revocation for this particular user.
  perform pg_advisory_xact_lock(hashtextextended(new.id::text, 790620262));
  if not exists(select 1 from private.google_access_revoked where user_id=new.id) then
    insert into public.memberships(user_id,role) values(new.id,'member')
      on conflict(user_id) do nothing;
  end if;
  return new;
end $$;
revoke all on function private.enroll_google_member() from public,anon,authenticated;
create trigger vasos_enroll_google_member
after insert or update of email_confirmed_at,raw_app_meta_data,last_sign_in_at on auth.users
for each row execute function private.enroll_google_member();

-- Revocation must not be defeated by a later Google sign-in or an old invite.
create function private.reject_revoked_membership() returns trigger
language plpgsql security definer set search_path='' as $$
begin
  perform pg_advisory_xact_lock(hashtextextended(new.user_id::text, 790620262));
  if exists(select 1 from private.google_access_revoked where user_id=new.user_id) then
    raise exception 'Acesso revogado pelo líder' using errcode='42501';
  end if;
  return new;
end $$;
revoke all on function private.reject_revoked_membership() from public,anon,authenticated;
create trigger vasos_reject_revoked_membership
before insert on public.memberships
for each row execute function private.reject_revoked_membership();

create function private.revoke_group_member_direct(account uuid) returns boolean
language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  perform pg_advisory_xact_lock(hashtextextended(account::text, 790620262));
  if not exists(select 1 from public.memberships where user_id=account and role='member') then
    return false;
  end if;
  insert into private.google_access_revoked(user_id) values(account) on conflict(user_id) do nothing;
  delete from public.memberships where user_id=account and role='member';
  return found;
end $$;
revoke all on function private.revoke_group_member_direct(uuid) from public,anon,authenticated;
grant execute on function private.revoke_group_member_direct(uuid) to authenticated;

create or replace function public.revoke_group_member(account uuid) returns boolean
language sql security invoker set search_path='' as $$
  select private.revoke_group_member_direct(account)
$$;
revoke all on function public.revoke_group_member(uuid) from public,anon,authenticated;
grant execute on function public.revoke_group_member(uuid) to authenticated;
