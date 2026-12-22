-- Group access: invitations are opaque, single-use tokens.
-- The plain code is returned once at creation; only SHA-256 is stored.
create table public.group_invites (
  id uuid primary key default gen_random_uuid(),
  code_hash bytea unique not null,
  invited_role text not null check (invited_role in ('leader','member')),
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now()+interval '7 days'),
  claim_id uuid,
  claim_until timestamptz,
  used_by uuid references auth.users(id) on delete set null,
  used_at timestamptz,
  canceled_at timestamptz
);
alter table public.group_invites enable row level security;
revoke all on public.group_invites from public, anon, authenticated;
grant select, insert, update, delete on public.group_invites to service_role;

create function public.new_group_invite() returns text
language plpgsql security definer set search_path='' as $$
declare raw text;
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  raw:=replace(gen_random_uuid()::text,'-','');
  insert into public.group_invites(code_hash,invited_role,created_by)
    values(sha256(convert_to(raw,'UTF8')),'member',(select auth.uid()));
  return raw;
end $$;
revoke all on function public.new_group_invite() from public, anon, authenticated;
grant execute on function public.new_group_invite() to authenticated;

create function public.claim_group_invite(code_text text)
returns table(invite_id uuid,ticket uuid,member_role text)
language plpgsql security definer set search_path='' as $$
begin
  if code_text !~ '^[a-f0-9]{32}$' then return; end if;
  return query
    update public.group_invites g
    set claim_id=gen_random_uuid(),claim_until=now()+interval '5 minutes'
    where g.code_hash=sha256(convert_to(code_text,'UTF8'))
      and g.used_at is null and g.canceled_at is null and g.expires_at>now()
      and (g.claim_until is null or g.claim_until<now())
      and (g.invited_role<>'member' or exists(select 1 from public.memberships m where m.user_id=g.created_by and m.role='leader'))
      and (g.invited_role<>'leader' or not exists(select 1 from public.memberships m where m.role='leader'))
    returning g.id,g.claim_id,g.invited_role;
end $$;
revoke all on function public.claim_group_invite(text) from public, anon, authenticated;
grant execute on function public.claim_group_invite(text) to service_role;

create function public.finish_group_invite(invitation uuid,reservation uuid,account uuid)
returns boolean language plpgsql security definer set search_path='' as $$
declare row_inv public.group_invites%rowtype;
begin
  select * into row_inv from public.group_invites where id=invitation for update;
  if not found then return false; end if;
  if row_inv.used_at is not null then return coalesce(row_inv.used_by=account,false); end if;
  if row_inv.claim_id is distinct from reservation or row_inv.claim_until<=now() or row_inv.expires_at<=now() or row_inv.canceled_at is not null then return false; end if;
  if row_inv.invited_role='leader' then
    perform pg_advisory_xact_lock(790620261);
    if exists(select 1 from public.memberships where role='leader') then return false; end if;
  elsif not exists(select 1 from public.memberships where user_id=row_inv.created_by and role='leader') then return false;
  end if;
  insert into public.memberships(user_id,role) values(account,row_inv.invited_role);
  update public.group_invites set used_at=now(),used_by=account,claim_id=null,claim_until=null where id=invitation;
  return true;
end $$;
revoke all on function public.finish_group_invite(uuid,uuid,uuid) from public, anon, authenticated;
grant execute on function public.finish_group_invite(uuid,uuid,uuid) to service_role;

create function public.release_group_invite(invitation uuid,reservation uuid)
returns void language sql security definer set search_path='' as $$
  update public.group_invites set claim_id=null,claim_until=null
  where id=invitation and claim_id=reservation and used_at is null;
$$;
revoke all on function public.release_group_invite(uuid,uuid) from public, anon, authenticated;
grant execute on function public.release_group_invite(uuid,uuid) to service_role;

create function public.list_group_members()
returns table(member_id uuid,login_name text,member_role text)
language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  return query select m.user_id,
    case when u.email like '%@vasos.invalid' then split_part(u.email,'@',1) else coalesce(u.email,'Conta do grupo') end,
    m.role
    from public.memberships m join auth.users u on u.id=m.user_id
    order by m.role, u.email;
end $$;
revoke all on function public.list_group_members() from public, anon, authenticated;
grant execute on function public.list_group_members() to authenticated;

create function public.revoke_group_member(account uuid)
returns boolean language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  delete from public.memberships where user_id=account and role='member';
  return found;
end $$;
revoke all on function public.revoke_group_member(uuid) from public, anon, authenticated;
grant execute on function public.revoke_group_member(uuid) to authenticated;

create function public.cancel_group_invites()
returns integer language plpgsql security definer set search_path='' as $$
declare n integer;
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  update public.group_invites set canceled_at=now() where invited_role='member' and used_at is null and canceled_at is null and expires_at>now();
  get diagnostics n=row_count;return n;
end $$;
revoke all on function public.cancel_group_invites() from public, anon, authenticated;
grant execute on function public.cancel_group_invites() to authenticated;

