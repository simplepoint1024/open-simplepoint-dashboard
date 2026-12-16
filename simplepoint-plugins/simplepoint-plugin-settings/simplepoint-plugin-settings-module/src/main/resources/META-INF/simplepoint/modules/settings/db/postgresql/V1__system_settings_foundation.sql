-- PostgreSQL baseline owned by settings. No cross-module backfills.

create table simpoint_system_settings (
    id varchar(64) not null,
    setting_key varchar(128) not null,
    category varchar(32) not null,
    name varchar(160) not null,
    description varchar(500),
    value_type varchar(24) not null,
    setting_value text,
    default_value text,
    options_json text,
    sensitive boolean not null default false,
    built_in boolean not null default false,
    public_readable boolean not null default false,
    sort_order integer not null default 100,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    updated_by_name varchar(128),
    version bigint,
    primary key (id),
    constraint uk_system_settings_key unique (setting_key)
);

create index idx_system_settings_category_sort
    on simpoint_system_settings (category, sort_order, setting_key);

create index idx_system_settings_public
    on simpoint_system_settings (public_readable, deleted_at);
