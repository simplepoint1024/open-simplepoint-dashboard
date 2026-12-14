-- PostgreSQL baseline owned by contacts. No cross-module backfills.

create table simpoint_contacts_member_profiles (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    user_id varchar(64) not null,
    job_title varchar(120),
    employee_no varchar(64),
    work_phone varchar(40),
    work_email varchar(128),
    work_location varchar(160),
    phone_visibility varchar(16) not null,
    email_visibility varchar(16) not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_contacts_member_profile_tenant_user unique (tenant_id, user_id)
);

create index idx_contacts_member_profile_tenant
    on simpoint_contacts_member_profiles (tenant_id, user_id);

create table simpoint_contacts_external (
    id varchar(64) not null,
    workspace varchar(160) not null,
    tenant_id varchar(64) not null,
    owner_user_id varchar(64) not null,
    scope_type varchar(16) not null,
    name varchar(120) not null,
    company varchar(160),
    department varchar(120),
    job_title varchar(120),
    phone_number varchar(40),
    email varchar(128),
    group_name varchar(80),
    address varchar(300),
    remark varchar(500),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_contacts_external_workspace_owner
    on simpoint_contacts_external (workspace, owner_user_id, deleted_at, created_at);

create index idx_contacts_external_workspace_scope
    on simpoint_contacts_external (workspace, scope_type, deleted_at, created_at);

create table simpoint_contacts_favorites (
    id varchar(64) not null,
    workspace varchar(160) not null,
    tenant_id varchar(64) not null,
    owner_user_id varchar(64) not null,
    target_type varchar(16) not null,
    target_id varchar(64) not null,
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint uk_contacts_favorite_owner_target unique (workspace, owner_user_id, target_type, target_id)
);

create index idx_contacts_favorites_owner
    on simpoint_contacts_favorites (workspace, owner_user_id, created_at);
