-- PostgreSQL migration V2 owned by plugin-registry. Compatible with H2 PostgreSQL mode.
-- Replaces global extension uniqueness with owner-scoped uniqueness so tenants cannot squat
-- another tenant's extension keys while platform keys remain globally reserved.

alter table simpoint_plg_extension_index
    add column scope_owner_key varchar(64) not null default '__PLATFORM__';

update simpoint_plg_extension_index e
   set scope_owner_key = coalesce(
       (select c.scope_owner_tenant_id
          from simpoint_plg_catalog c
         where c.plugin_id = e.plugin_id),
       '__PLATFORM__');

alter table simpoint_plg_extension_index
    drop constraint uk_plg_ext_type_key;

alter table simpoint_plg_extension_index
    add constraint uk_plg_ext_scope_type_key
        unique (scope_owner_key, extension_type, extension_key);

create index idx_plg_ext_scope_type_key
    on simpoint_plg_extension_index (scope_owner_key, extension_type, extension_key);
