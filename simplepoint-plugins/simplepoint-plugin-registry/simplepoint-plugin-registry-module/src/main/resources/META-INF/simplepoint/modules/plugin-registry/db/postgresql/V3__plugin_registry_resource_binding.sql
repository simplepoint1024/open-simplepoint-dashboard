alter table simpoint_plg_tenant_activations add column if not exists resource_id varchar(64);
alter table simpoint_plg_tenant_activations add column if not exists resource_code varchar(120);
alter table simpoint_plg_tenant_activations add column if not exists managed_key varchar(160);
alter table simpoint_plg_tenant_activations add column if not exists lifecycle_generation bigint not null default 0;
