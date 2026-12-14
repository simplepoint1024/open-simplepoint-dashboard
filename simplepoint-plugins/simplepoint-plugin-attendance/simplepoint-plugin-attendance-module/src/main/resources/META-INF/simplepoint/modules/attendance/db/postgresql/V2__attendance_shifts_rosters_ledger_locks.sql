-- PostgreSQL V2 migration owned by attendance: multi-shifts, per-day rosters, adjustments,
-- daily settlement ledger, and monthly period locks.

alter table simpoint_attendance_groups
    add column if not exists work_calendar_code varchar(64),
    add column if not exists default_shift_id varchar(64),
    add column if not exists scheduling_mode varchar(24) not null default 'FIXED',
    add column if not exists department_ids_json text not null default '[]',
    add column if not exists member_user_ids_json text not null default '[]',
    add column if not exists excluded_user_ids_json text not null default '[]',
    add column if not exists is_default boolean not null default false,
    add column if not exists reminder_before_minutes integer not null default 10,
    add column if not exists reminder_after_minutes integer not null default 15;

create table simpoint_attendance_shifts (
    id varchar(64) not null,
    workspace varchar(160) not null,
    code varchar(48) not null,
    name varchar(120) not null,
    shift_type varchar(24) not null,
    start_time varchar(16) not null,
    end_time varchar(16) not null,
    cross_day boolean not null default false,
    break_start_time varchar(16),
    break_end_time varchar(16),
    break_minutes integer not null default 60,
    standard_work_minutes integer not null default 480,
    grace_minutes integer not null default 5,
    early_grace_minutes integer not null default 0,
    flex_minutes integer not null default 0,
    color varchar(24),
    enabled boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_attendance_shift_code unique (workspace, code)
);

create index idx_attendance_shifts_workspace
    on simpoint_attendance_shifts (workspace, enabled, created_at);

create table simpoint_attendance_rosters (
    id varchar(64) not null,
    workspace varchar(160) not null,
    group_id varchar(64),
    user_id varchar(64) not null,
    work_date varchar(16) not null,
    shift_id varchar(64),
    is_rest_day boolean not null default false,
    remark varchar(300),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_attendance_roster_user_date unique (workspace, user_id, work_date)
);

create index idx_attendance_rosters_workspace_date
    on simpoint_attendance_rosters (workspace, work_date, user_id);

create table simpoint_attendance_adjustments (
    id varchar(64) not null,
    workspace varchar(160) not null,
    user_id varchar(64) not null,
    work_date varchar(16) not null,
    adjustment_type varchar(32) not null,
    leave_type varchar(64),
    duration_hours numeric(8, 2),
    duration_days numeric(8, 2),
    effective_time varchar(16),
    source_type varchar(48) not null,
    source_id varchar(128),
    operation_id varchar(160) not null,
    status varchar(24) not null,
    remark varchar(500),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_attendance_adjustment_op unique (workspace, operation_id)
);

create index idx_attendance_adjustments_user_date
    on simpoint_attendance_adjustments (workspace, user_id, work_date, status);

create index idx_attendance_adjustments_source
    on simpoint_attendance_adjustments (workspace, source_id);

create table simpoint_attendance_daily_ledger (
    id varchar(64) not null,
    workspace varchar(160) not null,
    user_id varchar(64) not null,
    group_id varchar(64),
    shift_id varchar(64),
    shift_name varchar(120),
    work_date varchar(16) not null,
    day_type varchar(24) not null,
    status varchar(32) not null,
    check_in_at timestamp(6) with time zone,
    check_out_at timestamp(6) with time zone,
    late_minutes integer not null default 0,
    early_leave_minutes integer not null default 0,
    work_minutes integer not null default 0,
    overtime_minutes integer not null default 0,
    leave_days numeric(6, 2) not null default 0,
    trip_days numeric(6, 2) not null default 0,
    field_work_count integer not null default 0,
    missing_punch_count integer not null default 0,
    abnormal boolean not null default false,
    summary_note varchar(500),
    recalculated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_attendance_daily_user_date unique (workspace, user_id, work_date)
);

create index idx_attendance_daily_workspace_date
    on simpoint_attendance_daily_ledger (workspace, work_date, status);

create index idx_attendance_daily_workspace_user
    on simpoint_attendance_daily_ledger (workspace, user_id, work_date);

create table simpoint_attendance_period_locks (
    id varchar(64) not null,
    workspace varchar(160) not null,
    year_month varchar(16) not null,
    status varchar(24) not null,
    locked_by varchar(128),
    locked_at timestamp(6) with time zone,
    unlock_reason varchar(500),
    source_submission_id varchar(128),
    snapshot_json text,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_attendance_period_lock unique (workspace, year_month)
);
