-- PostgreSQL & H2 PostgreSQL-mode compatible migration for external enterprise directory sync connectors.

alter table simpoint_contacts_external
    add column external_source_key varchar(255);

create index idx_contacts_external_source_key
    on simpoint_contacts_external (workspace, external_source_key, deleted_at);

create table simpoint_contacts_directory_connectors (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    connector_type varchar(24) not null check (connector_type in ('WECOM', 'DINGTALK', 'FEISHU', 'LDAP')),
    endpoint_url varchar(512),
    corp_or_tenant_id varchar(160),
    app_key_or_bind_dn varchar(255),
    encrypted_secret text,
    base_dn varchar(255),
    user_filter varchar(512),
    dept_filter varchar(512),
    field_mapping_json text,
    sync_mode varchar(32) not null check (sync_mode in ('DRY_RUN', 'MERGE_EXTERNAL_CONTACTS')),
    enabled boolean not null,
    last_sync_at timestamp(6) with time zone,
    last_sync_status varchar(24),
    last_sync_summary varchar(1000),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    primary key (id)
);

create index idx_contacts_dir_connector_tenant_code
    on simpoint_contacts_directory_connectors (tenant_id, code, deleted_at);

create index idx_contacts_dir_connector_tenant_created
    on simpoint_contacts_directory_connectors (tenant_id, deleted_at, created_at);

create table simpoint_contacts_directory_sync_logs (
    id varchar(64) not null,
    connector_id varchar(64) not null,
    tenant_id varchar(64) not null,
    connector_type varchar(24) not null,
    mode varchar(32) not null,
    status varchar(24) not null check (status in ('SUCCEEDED', 'FAILED')),
    departments_fetched integer not null,
    users_fetched integer not null,
    created_count integer not null,
    updated_count integer not null,
    skipped_count integer not null,
    diff_preview_json text,
    error_message varchar(1000),
    started_at timestamp(6) with time zone not null,
    finished_at timestamp(6) with time zone not null,
    operator_id varchar(64),
    primary key (id)
);

create index idx_contacts_dir_sync_log_tenant_started
    on simpoint_contacts_directory_sync_logs (tenant_id, started_at);

create index idx_contacts_dir_sync_log_connector
    on simpoint_contacts_directory_sync_logs (connector_id, started_at);
