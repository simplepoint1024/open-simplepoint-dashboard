-- PostgreSQL baseline owned by portal. No cross-module backfills.

create table simpoint_portal_definitions (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    name_localization text,
    description varchar(500),
    description_localization text,
    icon varchar(64),
    priority integer not null default 50,
    status varchar(16) not null,
    audience_json text not null,
    draft_document_json text not null,
    published_document_json text,
    published_version integer,
    published_at timestamp(6) with time zone,
    published_by varchar(128),
    allow_user_customization boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_portal_definition_tenant_code unique (tenant_id, code)
);

create index idx_portal_definition_tenant_status_priority
    on simpoint_portal_definitions (tenant_id, status, priority, deleted_at);

create table simpoint_portal_personal_overlays (
    id varchar(64) not null,
    workspace varchar(160) not null,
    tenant_id varchar(64),
    user_id varchar(64) not null,
    portal_id varchar(64) not null,
    overlay_json text not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_portal_overlay_workspace_user_portal unique (workspace, user_id, portal_id)
);

create index idx_portal_overlay_workspace_user
    on simpoint_portal_personal_overlays (workspace, user_id);

create table simpoint_portal_user_preferences (
    id varchar(64) not null,
    workspace varchar(160) not null,
    tenant_id varchar(64),
    user_id varchar(64) not null,
    preferred_portal_id varchar(64),
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_portal_user_pref_workspace_user unique (workspace, user_id)
);
