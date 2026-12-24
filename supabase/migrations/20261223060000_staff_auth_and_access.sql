-- Staff authentication and access requests.
-- Passwords are held only by Supabase Auth; no password hash or plaintext is stored here.
create table if not exists public.staff_accounts (
  id uuid primary key references auth.users(id) on delete cascade,
  username text not null,
  username_normalized text not null unique,
  role text not null default 'viewer' check (role in ('owner','administrator','editor','moderator','viewer')),
  active boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  created_by uuid references auth.users(id) on delete set null
);
create unique index if not exists staff_accounts_single_owner
  on public.staff_accounts ((role)) where role = 'owner';
create unique index if not exists staff_accounts_single_administrator
  on public.staff_accounts ((role)) where role = 'administrator';
create index if not exists staff_accounts_active_role_idx
  on public.staff_accounts (active, role);

create table if not exists public.staff_access_requests (
  id uuid primary key default gen_random_uuid(),
  auth_user_id uuid not null unique references auth.users(id) on delete cascade,
  username text not null,
  username_normalized text not null unique,
  status text not null default 'pending' check (status in ('pending','approved','rejected')),
  requested_at timestamptz not null default now(),
  decided_at timestamptz,
  decided_by uuid references auth.users(id) on delete set null,
  assigned_role text check (assigned_role is null or assigned_role in ('administrator','editor','moderator','viewer'))
);
create index if not exists staff_access_requests_status_time_idx
  on public.staff_access_requests (status, requested_at, id);

alter table public.staff_accounts enable row level security;
alter table public.staff_access_requests enable row level security;
revoke all on public.staff_accounts from anon, authenticated;
revoke all on public.staff_access_requests from anon, authenticated;
grant all on public.staff_accounts to service_role;
grant all on public.staff_access_requests to service_role;
