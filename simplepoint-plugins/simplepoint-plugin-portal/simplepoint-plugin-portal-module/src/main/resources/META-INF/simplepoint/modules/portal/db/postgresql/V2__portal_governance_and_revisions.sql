-- PostgreSQL V2 migration owned by portal: scheduled effective windows and immutable publish revisions.

alter table simpoint_portal_definitions
    add column effective_from timestamp(6) with time zone,
    add column effective_to timestamp(6) with time zone;

create table simpoint_portal_revisions (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    portal_id varchar(64) not null,
    revision_number integer not null,
    summary varchar(240),
    priority integer not null,
    allow_user_customization boolean not null default true,
    audience_json text not null,
    document_json text not null,
    effective_from timestamp(6) with time zone,
    effective_to timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    created_by varchar(128),
    primary key (id),
    constraint uk_portal_revision_portal_number unique (portal_id, revision_number)
);

create index idx_portal_revision_tenant_portal
    on simpoint_portal_revisions (tenant_id, portal_id, revision_number desc);
