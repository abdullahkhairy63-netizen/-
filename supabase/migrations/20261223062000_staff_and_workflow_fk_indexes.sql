create index if not exists requests_catalog_item_idx on content_workflow.requests(catalog_item_id);
create index if not exists requests_catalog_entry_idx on content_workflow.requests(catalog_entry_id) where catalog_entry_id is not null;
create index if not exists staff_accounts_created_by_idx on public.staff_accounts(created_by) where created_by is not null;
create index if not exists staff_access_requests_decided_by_idx on public.staff_access_requests(decided_by) where decided_by is not null;
