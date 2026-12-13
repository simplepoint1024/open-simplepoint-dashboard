create table simpoint_app_analytics_dashboards (
    id varchar(36) not null,
    tenant_id varchar(64) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    description varchar(500),
    definition_json text not null,
    sort_order integer not null default 0,
    created_by varchar(64) not null,
    updated_by varchar(64) not null,
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    version bigint not null default 0,
    primary key (id),
    unique (tenant_id, code)
);

create index idx_app_analytics_dashboards_tenant
    on simpoint_app_analytics_dashboards (tenant_id, sort_order, updated_at desc);
