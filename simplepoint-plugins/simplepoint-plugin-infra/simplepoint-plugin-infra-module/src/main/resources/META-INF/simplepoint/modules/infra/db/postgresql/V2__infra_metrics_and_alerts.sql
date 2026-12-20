create table if not exists simpoint_infra_metric_snapshots (
    id varchar(64) primary key,
    captured_at timestamp with time zone not null,
    services_total integer not null default 0,
    services_up integer not null default 0,
    services_degraded integer not null default 0,
    services_down integer not null default 0,
    route_count integer not null default 0,
    route_error_rate double precision not null default 0,
    mq_queues_total integer not null default 0,
    mq_messages_ready bigint not null default 0,
    mq_messages_unacked bigint not null default 0,
    mq_dlq_messages bigint not null default 0,
    outbox_pending bigint not null default 0,
    outbox_dead bigint not null default 0,
    payload_json text
);

create index if not exists idx_infra_metric_snap_captured
    on simpoint_infra_metric_snapshots (captured_at);

create table if not exists simpoint_infra_alert_rules (
    id varchar(64) primary key,
    code varchar(64) not null,
    name varchar(128) not null,
    metric_key varchar(64) not null,
    operator varchar(16) not null,
    threshold_value double precision not null,
    severity varchar(16) not null,
    cooldown_minutes integer not null default 15,
    notify_channels_json text,
    webhook_url varchar(512),
    enabled boolean not null default true,
    last_triggered_at timestamp with time zone,
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    deleted_at timestamp with time zone,
    constraint uk_infra_alert_rule_code unique (code)
);

create index if not exists idx_infra_alert_rule_enabled
    on simpoint_infra_alert_rules (enabled, deleted_at);

create table if not exists simpoint_infra_alert_events (
    id varchar(64) primary key,
    rule_id varchar(64) not null,
    rule_code varchar(64) not null,
    rule_name varchar(128) not null,
    metric_key varchar(64) not null,
    metric_value double precision not null,
    threshold_value double precision not null,
    severity varchar(16) not null,
    status varchar(32) not null,
    message varchar(512) not null,
    triggered_at timestamp with time zone not null,
    resolved_at timestamp with time zone,
    acknowledged_by varchar(128),
    acknowledged_at timestamp with time zone
);

create index if not exists idx_infra_alert_evt_rule_status
    on simpoint_infra_alert_events (rule_id, status, triggered_at);

create index if not exists idx_infra_alert_evt_triggered
    on simpoint_infra_alert_events (triggered_at);
