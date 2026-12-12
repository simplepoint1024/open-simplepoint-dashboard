-- Unified Scheduler Center schema (db-scheduler queue + platform/tenant job definitions + execution history).

create table sp_scheduler_tasks (
    task_name varchar(128) not null,
    task_instance varchar(128) not null,
    task_data bytea,
    execution_time timestamp(6) with time zone not null,
    picked boolean not null,
    picked_by varchar(128),
    last_success timestamp(6) with time zone,
    last_failure timestamp(6) with time zone,
    consecutive_failures integer,
    last_heartbeat timestamp(6) with time zone,
    version bigint not null,
    priority smallint,
    primary key (task_name, task_instance)
);

create index idx_sp_scheduler_tasks_exec_time
    on sp_scheduler_tasks (execution_time, priority desc);

create index idx_sp_scheduler_tasks_heartbeat
    on sp_scheduler_tasks (last_heartbeat);

create table sp_scheduler_job_definitions (
    id varchar(64) not null,
    scope varchar(16) not null,
    tenant_id varchar(64),
    code varchar(96) not null,
    name varchar(160) not null,
    description varchar(512),
    source_module varchar(64) not null,
    business_key varchar(160),
    source_record_id varchar(64),
    handler_type varchar(40) not null,
    payload_json text,
    schedule_mode varchar(16) not null,
    cron_expression varchar(128),
    interval_seconds integer,
    fire_at timestamp(6) with time zone,
    time_zone varchar(64) not null default 'Asia/Shanghai',
    calendar_code varchar(64),
    holiday_policy varchar(24) not null default 'RUN',
    start_at timestamp(6) with time zone,
    end_at timestamp(6) with time zone,
    max_retries integer not null default 3,
    retry_backoff_seconds integer not null default 30,
    circuit_breaker_threshold integer not null default 5,
    consecutive_failures integer not null default 0,
    status varchar(24) not null,
    next_fire_at timestamp(6) with time zone,
    last_fire_at timestamp(6) with time zone,
    last_status varchar(24),
    last_error varchar(1000),
    generation bigint not null default 1,
    created_by varchar(64),
    updated_by varchar(64),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    primary key (id),
    constraint ck_sp_scheduler_job_scope check (scope in ('PLATFORM', 'TENANT')),
    constraint ck_sp_scheduler_job_mode check (schedule_mode in ('ONCE', 'CRON', 'INTERVAL')),
    constraint ck_sp_scheduler_job_holiday check (holiday_policy in ('RUN', 'SKIP', 'NEXT_WORKDAY')),
    constraint ck_sp_scheduler_job_status check (status in ('ACTIVE', 'PAUSED', 'COMPLETED', 'CANCELLED', 'CIRCUIT_OPEN'))
);

create unique index uk_sp_scheduler_job_scope_code
    on sp_scheduler_job_definitions (coalesce(tenant_id, ''), lower(code))
    where deleted_at is null;

create unique index uk_sp_scheduler_job_managed_key
    on sp_scheduler_job_definitions (coalesce(tenant_id, ''), source_module, business_key)
    where business_key is not null and deleted_at is null;

create index idx_sp_scheduler_job_scope_tenant
    on sp_scheduler_job_definitions (scope, tenant_id, status, created_at desc)
    where deleted_at is null;

create index idx_sp_scheduler_job_source_record
    on sp_scheduler_job_definitions (tenant_id, source_module, source_record_id)
    where source_record_id is not null and deleted_at is null;

create table sp_scheduler_job_executions (
    id varchar(64) not null,
    job_id varchar(64) not null,
    scope varchar(16) not null,
    tenant_id varchar(64),
    job_name varchar(160) not null,
    handler_type varchar(40) not null,
    trigger_type varchar(16) not null,
    scheduled_at timestamp(6) with time zone not null,
    started_at timestamp(6) with time zone not null,
    finished_at timestamp(6) with time zone,
    duration_ms bigint,
    attempt integer not null default 1,
    status varchar(24) not null,
    result_summary varchar(512),
    error_message varchar(1000),
    executor_node varchar(128),
    triggered_by varchar(64),
    primary key (id),
    constraint ck_sp_scheduler_exec_status check (status in ('RUNNING', 'SUCCEEDED', 'FAILED', 'SKIPPED', 'RETRYING'))
);

create index idx_sp_scheduler_exec_job_started
    on sp_scheduler_job_executions (job_id, started_at desc);

create index idx_sp_scheduler_exec_scope_started
    on sp_scheduler_job_executions (scope, tenant_id, started_at desc);
