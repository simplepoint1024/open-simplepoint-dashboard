-- PostgreSQL baseline owned by plugin-registry. Compatible with H2 PostgreSQL mode.

create table simpoint_plg_catalog (
    id varchar(64) not null,
    plugin_id varchar(128) not null,
    tier varchar(32) not null,
    name varchar(160) not null,
    name_localization_json text,
    summary varchar(1000),
    summary_localization_json text,
    vendor varchar(160),
    icon varchar(255),
    current_version varchar(64) not null,
    platform_status varchar(32) not null,
    scope_owner_tenant_id varchar(64),
    built_in boolean not null default false,
    module_id varchar(128),
    http_namespace varchar(128),
    remote_endpoint varchar(512),
    frontend_remote_name varchar(128),
    frontend_remote_entry varchar(512),
    frontend_remote_version varchar(64),
    min_platform_version varchar(64),
    required_modules_json text,
    scopes_json text,
    uninstall_policy_mode varchar(32) not null default 'ARCHIVE_AND_DEGRADE',
    allow_purge_after_days integer not null default 30,
    active_reference_guard boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_plg_catalog_plugin_id unique (plugin_id)
);

create index idx_plg_catalog_tier_status
    on simpoint_plg_catalog (tier, platform_status);

create index idx_plg_catalog_scope_tenant
    on simpoint_plg_catalog (scope_owner_tenant_id, platform_status);

create table simpoint_plg_versions (
    id varchar(64) not null,
    plugin_id varchar(128) not null,
    plugin_version varchar(64) not null,
    schema_version varchar(32) not null default 'sepp/v1',
    manifest_json text not null,
    bundle_json text,
    package_filename varchar(255),
    package_storage_object_id varchar(128),
    package_sha256 varchar(128),
    package_size_bytes bigint,
    checksum_verified boolean not null default false,
    active boolean not null default false,
    created_at timestamp(6) with time zone not null,
    created_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_plg_versions_plugin_version unique (plugin_id, plugin_version)
);

create index idx_plg_versions_plugin_active
    on simpoint_plg_versions (plugin_id, active);

create table simpoint_plg_extension_index (
    id varchar(64) not null,
    plugin_id varchar(128) not null,
    plugin_version varchar(64) not null,
    extension_type varchar(48) not null,
    extension_key varchar(192) not null,
    extension_version varchar(64),
    title varchar(200),
    description varchar(1000),
    required_authority varchar(192),
    remote_component varchar(255),
    descriptor_json text,
    enabled boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_plg_ext_type_key unique (extension_type, extension_key)
);

create index idx_plg_ext_plugin_enabled
    on simpoint_plg_extension_index (plugin_id, enabled);

create index idx_plg_ext_type_enabled
    on simpoint_plg_extension_index (extension_type, enabled);

create table simpoint_plg_tenant_activations (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    plugin_id varchar(128) not null,
    status varchar(32) not null,
    installed_version varchar(64) not null,
    config_json text,
    activated_at timestamp(6) with time zone,
    suspended_at timestamp(6) with time zone,
    uninstalled_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_plg_tenant_act_tenant_plugin unique (tenant_id, plugin_id)
);

create index idx_plg_tenant_act_tenant_status
    on simpoint_plg_tenant_activations (tenant_id, status);

create index idx_plg_tenant_act_plugin_status
    on simpoint_plg_tenant_activations (plugin_id, status);

create table simpoint_plg_lifecycle_audits (
    id varchar(64) not null,
    plugin_id varchar(128) not null,
    scope_type varchar(32) not null,
    tenant_id varchar(64),
    action varchar(48) not null,
    plugin_version varchar(64),
    previous_status varchar(32),
    target_status varchar(32),
    reason varchar(1000),
    preflight_snapshot_json text,
    operator_id varchar(128),
    operator_name varchar(160),
    created_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_plg_audit_plugin_created
    on simpoint_plg_lifecycle_audits (plugin_id, created_at);

create index idx_plg_audit_tenant_created
    on simpoint_plg_lifecycle_audits (tenant_id, created_at);
