-- PostgreSQL migration owned by notification for native mobile push devices and sanitized outbox.

create table simpoint_notification_mobile_devices (
    created_at timestamp(6) with time zone,
    deleted_at timestamp(6) with time zone,
    last_seen_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone,
    active boolean not null,
    platform varchar(16) not null check ((platform in ('IOS','ANDROID'))),
    push_channel varchar(16) not null check ((push_channel in ('APNS','FCM','HMS','XIAOMI','OPPO','VIVO','HONOR'))),
    app_version varchar(32),
    locale varchar(32),
    os_version varchar(32),
    user_id varchar(64) not null,
    device_id varchar(128) not null,
    create_org_dept_id varchar(255),
    created_by varchar(255),
    id varchar(255) not null,
    updated_by varchar(255),
    push_token varchar(512) not null,
    primary key (id),
    constraint uk_simpoint_mobile_device_user_device unique (user_id, device_id)
);

create index idx_simpoint_mobile_device_user_active
   on simpoint_notification_mobile_devices (user_id, active);

create index idx_simpoint_mobile_device_token
   on simpoint_notification_mobile_devices (push_token);

create table simpoint_notification_mobile_push_outbox (
    attempts integer not null,
    created_at timestamp(6) with time zone,
    deleted_at timestamp(6) with time zone,
    next_attempt_at timestamp(6) with time zone not null,
    sent_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone,
    priority varchar(16) not null check ((priority in ('LOW','NORMAL','HIGH','URGENT'))),
    status varchar(16) not null check ((status in ('PENDING','RETRY','SENT','DEAD'))),
    source varchar(64) not null,
    tenant_id varchar(64),
    user_id varchar(64) not null,
    sanitized_title varchar(120) not null,
    dedupe_key varchar(128) not null,
    create_org_dept_id varchar(255),
    created_by varchar(255),
    id varchar(255) not null,
    updated_by varchar(255),
    last_error varchar(500),
    route_path varchar(512),
    primary key (id),
    constraint uk_simpoint_mobile_push_outbox_dedupe unique (dedupe_key)
);

create index idx_simpoint_mobile_push_outbox_due
   on simpoint_notification_mobile_push_outbox (status, next_attempt_at);
