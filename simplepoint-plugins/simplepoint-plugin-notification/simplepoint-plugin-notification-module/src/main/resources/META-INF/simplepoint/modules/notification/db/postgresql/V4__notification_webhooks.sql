-- PostgreSQL & H2 PostgreSQL-mode compatible migration for outbound webhook subscriptions and delivery logs.

create table simpoint_notification_webhooks (
    id varchar(255) not null,
    scope_type varchar(16) not null check (scope_type in ('PLATFORM', 'TENANT')),
    tenant_id varchar(64),
    code varchar(64) not null,
    name varchar(120) not null,
    target_url varchar(1024) not null,
    encrypted_signing_secret text,
    event_types_json text not null,
    custom_headers_json text,
    timeout_millis integer not null,
    max_retries integer not null,
    enabled boolean not null,
    last_status varchar(24),
    last_delivered_at timestamp(6) with time zone,
    create_org_dept_id varchar(255),
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone,
    deleted_at timestamp(6) with time zone,
    primary key (id)
);

create index idx_simpoint_webhook_scope_tenant
    on simpoint_notification_webhooks (scope_type, tenant_id, deleted_at, created_at);

create index idx_simpoint_webhook_enabled_tenant
    on simpoint_notification_webhooks (tenant_id, enabled, deleted_at);

create index idx_simpoint_webhook_code
    on simpoint_notification_webhooks (scope_type, tenant_id, code, deleted_at);

create table simpoint_notification_webhook_deliveries (
    id varchar(255) not null,
    webhook_id varchar(255) not null,
    tenant_id varchar(64),
    event_type varchar(64) not null,
    event_id varchar(128) not null,
    target_url varchar(1024) not null,
    request_payload_json text not null,
    signature_header varchar(160),
    http_status integer,
    response_excerpt varchar(1000),
    attempt_count integer not null,
    status varchar(16) not null check (status in ('SUCCEEDED', 'FAILED', 'DEAD')),
    error_message varchar(1000),
    duration_millis bigint,
    delivered_at timestamp(6) with time zone,
    create_org_dept_id varchar(255),
    created_by varchar(255),
    updated_by varchar(255),
    created_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone,
    deleted_at timestamp(6) with time zone,
    primary key (id)
);

create index idx_simpoint_webhook_delivery_webhook
    on simpoint_notification_webhook_deliveries (webhook_id, created_at);

create index idx_simpoint_webhook_delivery_tenant_status
    on simpoint_notification_webhook_deliveries (tenant_id, status, created_at);

create index idx_simpoint_webhook_delivery_event
    on simpoint_notification_webhook_deliveries (event_type, created_at);
