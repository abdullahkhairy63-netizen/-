create or replace function public.decide_staff_access_request(
  p_request_id uuid,
  p_approver_id uuid,
  p_approve boolean,
  p_role text
) returns boolean
language plpgsql
set search_path = ''
as $$
declare
  v_auth_user_id uuid;
begin
  if p_approve and p_role not in ('administrator','editor','moderator','viewer') then
    raise exception 'invalid_role' using errcode = '22023';
  end if;
  select r.auth_user_id into v_auth_user_id
  from public.staff_access_requests r
  where r.id = p_request_id and r.status = 'pending'
  for update;
  if v_auth_user_id is null then
    raise exception 'request_not_pending' using errcode = 'P0002';
  end if;
  if p_approve then
    update public.staff_accounts
    set role = p_role, active = true, created_by = p_approver_id, updated_at = now()
    where id = v_auth_user_id;
    if not found then raise exception 'staff_account_missing' using errcode = 'P0002'; end if;
  end if;
  update public.staff_access_requests
  set status = case when p_approve then 'approved' else 'rejected' end,
      assigned_role = case when p_approve then p_role else null end,
      decided_at = now(), decided_by = p_approver_id
  where id = p_request_id and status = 'pending';
  if not found then raise exception 'request_not_pending' using errcode = 'P0002'; end if;
  return true;
end;
$$;
revoke all on function public.decide_staff_access_request(uuid,uuid,boolean,text) from public, anon, authenticated;
grant execute on function public.decide_staff_access_request(uuid,uuid,boolean,text) to service_role;
