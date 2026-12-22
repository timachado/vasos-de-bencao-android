create or replace function public.list_group_members()
returns table(member_id uuid,login_name text,member_role text)
language plpgsql security definer set search_path='' as $$
begin
  if not exists(select 1 from public.memberships where user_id=(select auth.uid()) and role='leader') then
    raise exception 'Acesso não autorizado' using errcode='42501';
  end if;
  return query select m.user_id,
    (case when u.email like '%@vasos.invalid' then split_part(u.email,'@',1) else coalesce(u.email,'Conta do grupo') end)::text,
    m.role
    from public.memberships m join auth.users u on u.id=m.user_id
    order by m.role, u.email;
end $$;

