-- Content workflow metadata; publication remains in the catalog.
create schema if not exists content_workflow;
create table content_workflow.requests (
 id text primary key,
 catalog_item_id text not null references public.catalog_items(id),
 catalog_entry_id text references public.catalog_entries(id),
 kind text not null check (kind in ('episode','chapter','news','video')),
 expected_qualities text[] not null default '{}',
 telegram_chat_id text,
 telegram_request_message_id bigint,
 status text not null default 'pending' check (status in ('pending','collecting','approved','rejected','verified','published')),
 created_at timestamptz not null default now(),
 updated_at timestamptz not null default now(),
 unique (telegram_chat_id, telegram_request_message_id)
);
create table content_workflow.submissions (
 id text primary key,
 request_id text not null references content_workflow.requests(id),
 telegram_chat_id text not null,
 telegram_message_id bigint not null,
 quality_label text,
 file_name text,
 file_size_bytes bigint check (file_size_bytes >= 0),
 status text not null default 'pending' check (status in ('pending','approved','rejected','verified','retired')),
 created_at timestamptz not null default now(),
 unique (telegram_chat_id, telegram_message_id)
);
create table content_workflow.approvals (
 request_id text primary key references content_workflow.requests(id),
 telegram_message_id bigint not null,
 approved_at timestamptz not null default now()
);
create index submissions_request_idx on content_workflow.submissions(request_id);
