-- PostgreSQL baseline owned by content. Compatible with H2 PostgreSQL mode.

create table simpoint_content_announcements (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    code varchar(64) not null,
    title varchar(240) not null,
    title_localization_json text,
    summary varchar(500),
    content_markdown text not null,
    category varchar(32) not null default 'GENERAL',
    priority varchar(24) not null default 'NORMAL',
    status varchar(24) not null default 'DRAFT',
    pinned boolean not null default false,
    popup_on_login boolean not null default false,
    require_ack boolean not null default false,
    audience_type varchar(24) not null default 'ALL',
    audience_ids_json text,
    attachments_json text,
    workflow_definition_key varchar(128),
    workflow_instance_id varchar(64),
    publish_at timestamp(6) with time zone,
    expire_at timestamp(6) with time zone,
    published_by varchar(128),
    published_by_name varchar(160),
    view_count bigint not null default 0,
    read_count bigint not null default 0,
    ack_count bigint not null default 0,
    target_user_count bigint not null default 0,
    created_by varchar(128),
    created_by_name varchar(160),
    updated_by varchar(128),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_content_ann_scope_status
    on simpoint_content_announcements (scope_type, tenant_id, status, deleted_at);

create index idx_content_ann_pin_publish
    on simpoint_content_announcements (pinned, publish_at, created_at);

create table simpoint_content_policies (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    policy_series_id varchar(64) not null,
    document_number varchar(80) not null,
    title varchar(240) not null,
    title_localization_json text,
    category varchar(32) not null default 'HR',
    issuing_department_id varchar(64),
    issuing_department_name varchar(160),
    summary varchar(500),
    content_markdown text not null,
    change_notes varchar(1000),
    version_number integer not null default 1,
    version_label varchar(32) not null default 'v1.0',
    supersedes_policy_id varchar(64),
    status varchar(24) not null default 'DRAFT',
    effective_date date,
    review_date date,
    repealed_at timestamp(6) with time zone,
    repeal_reason varchar(500),
    require_ack boolean not null default false,
    audience_type varchar(24) not null default 'ALL',
    audience_ids_json text,
    attachments_json text,
    workflow_definition_key varchar(128),
    workflow_instance_id varchar(64),
    ai_knowledge_sync_enabled boolean not null default true,
    ai_knowledge_base_id varchar(64),
    ai_knowledge_document_id varchar(64),
    ai_knowledge_sync_status varchar(24) not null default 'NOT_SYNCED',
    ai_knowledge_synced_at timestamp(6) with time zone,
    published_by varchar(128),
    published_by_name varchar(160),
    published_at timestamp(6) with time zone,
    view_count bigint not null default 0,
    ack_count bigint not null default 0,
    target_user_count bigint not null default 0,
    created_by varchar(128),
    created_by_name varchar(160),
    updated_by varchar(128),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_content_pol_scope_status
    on simpoint_content_policies (scope_type, tenant_id, status, deleted_at);

create index idx_content_pol_series
    on simpoint_content_policies (policy_series_id, version_number);

create table simpoint_content_policy_revisions (
    id varchar(64) not null,
    policy_series_id varchar(64) not null,
    policy_id varchar(64) not null,
    document_number varchar(80) not null,
    version_number integer not null,
    version_label varchar(32) not null,
    title varchar(240) not null,
    summary varchar(500),
    content_markdown text not null,
    change_notes varchar(1000),
    effective_date date,
    status varchar(24) not null,
    published_by varchar(128),
    published_by_name varchar(160),
    created_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_content_pol_rev_series
    on simpoint_content_policy_revisions (policy_series_id, version_number);

create table simpoint_content_news (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    title varchar(240) not null,
    title_localization_json text,
    channel varchar(32) not null default 'COMPANY',
    tags_json text,
    summary varchar(500),
    content_markdown text not null,
    cover_image_url varchar(512),
    attachments_json text,
    status varchar(24) not null default 'DRAFT',
    headline boolean not null default false,
    carousel_featured boolean not null default false,
    carousel_order integer not null default 100,
    allow_comments boolean not null default true,
    author_name varchar(160),
    source_department_name varchar(160),
    publish_at timestamp(6) with time zone,
    published_by varchar(128),
    published_by_name varchar(160),
    view_count bigint not null default 0,
    like_count bigint not null default 0,
    comment_count bigint not null default 0,
    created_by varchar(128),
    created_by_name varchar(160),
    updated_by varchar(128),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_content_news_scope_status
    on simpoint_content_news (scope_type, tenant_id, status, deleted_at);

create index idx_content_news_carousel
    on simpoint_content_news (carousel_featured, carousel_order, publish_at);

create table simpoint_content_receipts (
    id varchar(64) not null,
    content_type varchar(24) not null,
    content_id varchar(64) not null,
    scope_type varchar(24) not null,
    tenant_id varchar(64),
    user_id varchar(128) not null,
    user_name varchar(160),
    department_name varchar(160),
    read_at timestamp(6) with time zone not null,
    acknowledged boolean not null default false,
    acknowledged_at timestamp(6) with time zone,
    ack_remark varchar(300),
    liked boolean not null default false,
    liked_at timestamp(6) with time zone,
    primary key (id),
    constraint uk_content_receipt_item_user unique (content_type, content_id, user_id)
);

create index idx_content_receipt_lookup
    on simpoint_content_receipts (content_type, content_id, acknowledged);

create index idx_content_receipt_user
    on simpoint_content_receipts (user_id, content_type);

create table simpoint_content_comments (
    id varchar(64) not null,
    news_id varchar(64) not null,
    scope_type varchar(24) not null,
    tenant_id varchar(64),
    user_id varchar(128) not null,
    user_name varchar(160),
    body varchar(1000) not null,
    status varchar(24) not null default 'APPROVED',
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    primary key (id)
);

create index idx_content_comments_news
    on simpoint_content_comments (news_id, status, deleted_at, created_at);
