-- PostgreSQL V18 migration owned by app-form: analytics dashboard lifecycle, managed resource bindings, and custom navigation directories.

alter table simpoint_app_analytics_dashboards
    add column status varchar(16) not null default 'PUBLISHED',
    add column resource_id varchar(64),
    add column resource_code varchar(128),
    add column managed_key varchar(128),
    add column lifecycle_generation bigint not null default 0,
    add column nav_directory_id varchar(64);

create index idx_app_analytics_dashboards_tenant_status
    on simpoint_app_analytics_dashboards (tenant_id, status, sort_order, updated_at desc);

create table simpoint_app_analytics_nav_directories (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    parent_id varchar(64),
    code varchar(64) not null,
    name varchar(100) not null,
    name_localization text,
    icon varchar(64),
    sort_order integer not null default 0,
    managed_key varchar(128) not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    primary key (id),
    constraint uk_app_analytics_nav_dir_tenant_code unique (tenant_id, code)
);

create index idx_app_analytics_nav_dir_tenant_parent_sort
    on simpoint_app_analytics_nav_directories (tenant_id, parent_id, sort_order);

create table simpoint_app_analytics_nav_state (
    tenant_id varchar(64) not null,
    root_name varchar(100) not null default '经营分析驾驶舱',
    root_name_localization text,
    root_icon varchar(64),
    tenant_parent_code varchar(128),
    navigation_revision bigint not null default 0,
    updated_at timestamp(6) with time zone not null,
    updated_by varchar(128),
    primary key (tenant_id)
);
