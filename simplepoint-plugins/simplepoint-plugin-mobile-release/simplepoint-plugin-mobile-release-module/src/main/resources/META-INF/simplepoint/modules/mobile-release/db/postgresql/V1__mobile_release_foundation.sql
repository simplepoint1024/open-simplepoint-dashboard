-- PostgreSQL baseline owned by mobile-release. No cross-module backfills.

create table simpoint_mobile_app_releases (
    id varchar(64) not null,
    platform varchar(16) not null,
    version_name varchar(64) not null,
    build_number bigint not null,
    status varchar(16) not null,
    force_update boolean not null default false,
    min_supported_build_number bigint,
    release_notes text,
    download_url varchar(1024),
    storage_object_id varchar(64),
    storage_tenant_id varchar(64),
    file_name varchar(255),
    file_size bigint,
    sha256 varchar(64),
    published_at timestamp(6) with time zone,
    published_by varchar(128),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_mobile_release_platform_status_build
    on simpoint_mobile_app_releases (platform, status, build_number, deleted_at);

create index idx_mobile_release_platform_build_deleted
    on simpoint_mobile_app_releases (platform, build_number, deleted_at);
