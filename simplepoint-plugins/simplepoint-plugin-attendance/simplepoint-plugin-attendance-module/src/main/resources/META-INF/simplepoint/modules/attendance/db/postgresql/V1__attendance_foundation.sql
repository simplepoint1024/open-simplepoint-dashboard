-- PostgreSQL baseline owned by attendance. No cross-module backfills.

create table simpoint_attendance_groups (
    id varchar(64) not null,
    workspace varchar(160) not null,
    name varchar(120) not null,
    time_zone varchar(64) not null,
    shift_start_time varchar(16) not null,
    shift_end_time varchar(16) not null,
    grace_minutes integer not null,
    allow_field_work boolean not null,
    require_field_work_photo boolean not null,
    reject_mock_location boolean not null,
    geofences_json text not null,
    wifi_whitelist_json text not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_attendance_groups_workspace
    on simpoint_attendance_groups (workspace, created_at);

create table simpoint_attendance_punches (
    id varchar(64) not null,
    workspace varchar(160) not null,
    user_id varchar(64) not null,
    group_id varchar(64),
    work_date varchar(16) not null,
    punch_type varchar(24) not null,
    status varchar(24) not null,
    punched_at timestamp(6) with time zone not null,
    latitude double precision,
    longitude double precision,
    accuracy_meters double precision,
    coordinate_system varchar(16),
    distance_meters double precision,
    matched_site_name varchar(120),
    matched_wifi_ssid varchar(120),
    address varchar(300),
    field_work boolean not null,
    field_work_reason varchar(500),
    photo_attachment_id varchar(128),
    mock_detected boolean not null,
    device_id varchar(128),
    idempotency_key varchar(128) not null,
    nonce varchar(128),
    created_at timestamp(6) with time zone not null,
    primary key (id),
    constraint uk_attendance_punch_idempotency unique (workspace, user_id, idempotency_key)
);

create index idx_attendance_punches_user_date
    on simpoint_attendance_punches (workspace, user_id, work_date, punched_at);

create index idx_attendance_punches_nonce
    on simpoint_attendance_punches (workspace, user_id, nonce);
