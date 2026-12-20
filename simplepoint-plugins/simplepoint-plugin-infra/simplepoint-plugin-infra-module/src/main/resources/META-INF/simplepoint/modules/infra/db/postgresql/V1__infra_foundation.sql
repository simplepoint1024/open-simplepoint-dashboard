create table if not exists simpoint_infra_provider_configs (
    id varchar(64) primary key,
    code varchar(64) not null,
    name varchar(128) not null,
    category varchar(32) not null,
    provider_type varchar(32) not null,
    endpoint varchar(512),
    username varchar(128),
    secret_encrypted text,
    namespace_or_vhost varchar(256),
    options_json text,
    enabled boolean not null default true,
    default_provider boolean not null default false,
    health_status varchar(32) not null default 'UNKNOWN',
    last_checked_at timestamp with time zone,
    last_error varchar(512),
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint default 0,
    constraint uk_infra_provider_code unique (code)
);

create index if not exists idx_infra_provider_cat_type
    on simpoint_infra_provider_configs (category, provider_type);

create table if not exists simpoint_infra_config_revisions (
    id varchar(64) primary key,
    provider_code varchar(64) not null,
    namespace_name varchar(128) not null,
    group_name varchar(128) not null,
    data_id varchar(256) not null,
    format varchar(32) not null,
    version_no bigint not null,
    content text,
    content_sha256 varchar(64) not null,
    action varchar(32) not null,
    change_summary varchar(512),
    operator_id varchar(128),
    operator_name varchar(128),
    created_at timestamp with time zone not null
);

create index if not exists idx_infra_cfg_rev_key_ver
    on simpoint_infra_config_revisions (provider_code, namespace_name, group_name, data_id, version_no);

create index if not exists idx_infra_cfg_rev_created
    on simpoint_infra_config_revisions (created_at);

create table if not exists simpoint_infra_operation_audits (
    id varchar(64) primary key,
    domain varchar(32) not null,
    action varchar(64) not null,
    target_key varchar(256) not null,
    summary varchar(512),
    operator_id varchar(128),
    operator_name varchar(128),
    created_at timestamp with time zone not null
);

create index if not exists idx_infra_op_audit_domain_time
    on simpoint_infra_operation_audits (domain, created_at);
