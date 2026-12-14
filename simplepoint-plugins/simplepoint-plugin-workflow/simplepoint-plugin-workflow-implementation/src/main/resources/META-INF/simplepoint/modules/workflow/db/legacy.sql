CREATE TABLE IF NOT EXISTS simpoint_workflow_definitions (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  definition_key VARCHAR(80) NOT NULL,
  name VARCHAR(160) NOT NULL,
  category VARCHAR(80),
  description VARCHAR(1000),
  status VARCHAR(20) NOT NULL,
  latest_version INTEGER NOT NULL DEFAULT 0,
  draft_revision BIGINT NOT NULL DEFAULT 1,
  draft_xml TEXT NOT NULL,
  draft_form_contract TEXT,
  published_checksum VARCHAR(64),
  created_by VARCHAR(64) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  row_version BIGINT NOT NULL DEFAULT 0,
  CONSTRAINT uk_workflow_definition_tenant_key UNIQUE (tenant_id, definition_key)
);
CREATE INDEX IF NOT EXISTS idx_workflow_definition_tenant_updated
  ON simpoint_workflow_definitions (tenant_id, updated_at);

CREATE TABLE IF NOT EXISTS simpoint_workflow_definition_versions (
  id VARCHAR(36) PRIMARY KEY,
  definition_id VARCHAR(36) NOT NULL REFERENCES simpoint_workflow_definitions(id),
  tenant_id VARCHAR(64) NOT NULL,
  version_no INTEGER NOT NULL,
  bpmn_xml TEXT NOT NULL,
  form_contract TEXT,
  definition_name VARCHAR(160),
  definition_category VARCHAR(80),
  definition_description VARCHAR(1000),
  checksum_version INTEGER,
  checksum VARCHAR(64) NOT NULL,
  comment VARCHAR(500),
  flowable_deployment_id VARCHAR(64) NOT NULL,
  flowable_process_definition_id VARCHAR(128) NOT NULL,
  published_by VARCHAR(64) NOT NULL,
  published_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_workflow_definition_version UNIQUE (definition_id, version_no),
  CONSTRAINT uk_workflow_version_process_definition UNIQUE (flowable_process_definition_id)
);
CREATE INDEX IF NOT EXISTS idx_workflow_version_tenant_definition
  ON simpoint_workflow_definition_versions (tenant_id, definition_id, version_no);

-- Additive, idempotent migration. Legacy snapshots deliberately retain checksum version 1.
ALTER TABLE simpoint_workflow_definitions ADD COLUMN IF NOT EXISTS draft_form_contract TEXT;
ALTER TABLE simpoint_workflow_definition_versions ADD COLUMN IF NOT EXISTS form_contract TEXT;
ALTER TABLE simpoint_workflow_definition_versions ADD COLUMN IF NOT EXISTS definition_name VARCHAR(160);
ALTER TABLE simpoint_workflow_definition_versions ADD COLUMN IF NOT EXISTS definition_category VARCHAR(80);
ALTER TABLE simpoint_workflow_definition_versions ADD COLUMN IF NOT EXISTS definition_description VARCHAR(1000);
ALTER TABLE simpoint_workflow_definition_versions ADD COLUMN IF NOT EXISTS checksum_version INTEGER;

CREATE TABLE IF NOT EXISTS simpoint_workflow_instances (
  process_instance_id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  definition_id VARCHAR(36) NOT NULL REFERENCES simpoint_workflow_definitions(id),
  definition_version_id VARCHAR(36) NOT NULL REFERENCES simpoint_workflow_definition_versions(id),
  definition_key VARCHAR(80) NOT NULL,
  definition_name VARCHAR(160) NOT NULL,
  definition_version INTEGER NOT NULL,
  business_key VARCHAR(160),
  title VARCHAR(240) NOT NULL,
  starter_id VARCHAR(64) NOT NULL,
  status VARCHAR(20) NOT NULL,
  started_at TIMESTAMP WITH TIME ZONE NOT NULL,
  ended_at TIMESTAMP WITH TIME ZONE,
  cancel_reason VARCHAR(500)
);
CREATE INDEX IF NOT EXISTS idx_workflow_instance_tenant_started
  ON simpoint_workflow_instances (tenant_id, started_at);
CREATE INDEX IF NOT EXISTS idx_workflow_instance_starter_started
  ON simpoint_workflow_instances (tenant_id, starter_id, started_at);
CREATE INDEX IF NOT EXISTS idx_workflow_instance_business_key
  ON simpoint_workflow_instances (tenant_id, business_key);

-- Resubmission is a new instance, never an update of the original decision history.
ALTER TABLE simpoint_workflow_instances ADD COLUMN IF NOT EXISTS previous_instance_id VARCHAR(64)
  REFERENCES simpoint_workflow_instances(process_instance_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_workflow_instance_successor
  ON simpoint_workflow_instances (previous_instance_id);

CREATE TABLE IF NOT EXISTS simpoint_workflow_instance_watchers (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  process_instance_id VARCHAR(64) NOT NULL REFERENCES simpoint_workflow_instances(process_instance_id),
  user_id VARCHAR(64) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_workflow_watcher_instance_user UNIQUE (process_instance_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_workflow_watcher_user_created
  ON simpoint_workflow_instance_watchers (tenant_id, user_id, created_at);

CREATE TABLE IF NOT EXISTS simpoint_workflow_notification_outbox (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  event_key VARCHAR(200) NOT NULL,
  target_user_id VARCHAR(64) NOT NULL,
  title VARCHAR(200) NOT NULL,
  content VARCHAR(2000) NOT NULL,
  link_url VARCHAR(1024) NOT NULL,
  status VARCHAR(16) NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  sent_at TIMESTAMP WITH TIME ZONE,
  last_error VARCHAR(1000),
  CONSTRAINT uk_workflow_outbox_event UNIQUE (event_key)
);
CREATE INDEX IF NOT EXISTS idx_workflow_outbox_delivery
  ON simpoint_workflow_notification_outbox (status, next_attempt_at);

-- Business outcomes are independent of engine completion/deletion reasons. Never backfill
-- an unrecorded historical actor or approval decision from an instance's final status.
CREATE TABLE IF NOT EXISTS simpoint_workflow_actions (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  process_instance_id VARCHAR(64) NOT NULL REFERENCES simpoint_workflow_instances(process_instance_id),
  task_id VARCHAR(64),
  task_definition_key VARCHAR(255),
  decision_task_id VARCHAR(64),
  terminal_instance_id VARCHAR(64),
  action_type VARCHAR(20) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  comment VARCHAR(2000),
  occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_workflow_action_task_decision UNIQUE (decision_task_id),
  CONSTRAINT uk_workflow_action_instance_terminal UNIQUE (terminal_instance_id)
);
CREATE INDEX IF NOT EXISTS idx_workflow_action_actor_time
  ON simpoint_workflow_actions (tenant_id, actor_id, occurred_at);
CREATE INDEX IF NOT EXISTS idx_workflow_action_instance_time
  ON simpoint_workflow_actions (tenant_id, process_instance_id, occurred_at);

-- Engine callbacks append here in the native transaction. Consumers take platform locks only
-- after that transaction commits, avoiding engine/platform lock-order inversion.
CREATE TABLE IF NOT EXISTS simpoint_workflow_engine_signals (
  id VARCHAR(36) PRIMARY KEY,
  process_instance_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(80) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  last_error VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS idx_workflow_signal_ready
  ON simpoint_workflow_engine_signals (next_attempt_at, created_at);

-- Durable confirmations share the workflow engine transaction; no business field values are stored here.
CREATE TABLE IF NOT EXISTS simpoint_workflow_operation_receipts (
  id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  request_fingerprint VARCHAR(64) NOT NULL,
  result_json TEXT NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_workflow_receipt_tenant_created
  ON simpoint_workflow_operation_receipts (tenant_id, created_at);

-- One immutable business submission can create one workflow instance even with another client operation key.
CREATE TABLE IF NOT EXISTS simpoint_workflow_business_links (
  id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  provider VARCHAR(80) NOT NULL,
  business_key VARCHAR(160) NOT NULL,
  process_instance_id VARCHAR(64) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_workflow_business_process ON simpoint_workflow_business_links(tenant_id, process_instance_id);

CREATE TABLE IF NOT EXISTS simpoint_workflow_form_bindings (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  definition_id VARCHAR(36) NOT NULL,
  definition_version INTEGER NOT NULL,
  provider VARCHAR(80) NOT NULL,
  form_id VARCHAR(160) NOT NULL,
  form_version INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_workflow_bound_form ON simpoint_workflow_form_bindings(tenant_id, provider, form_id, form_version);

-- Workflow-owned display projection. It never contains account credentials or grants.
create table if not exists simpoint_workflow_member_label_state (
  tenant_id varchar(255) primary key,
  active_generation varchar(36),
  source_epoch varchar(36),
  source_revision bigint check (source_revision >= 0),
  tenant_active boolean,
  observed_epoch varchar(36),
  observed_revision bigint check (observed_revision >= 0),
  build_generation varchar(36),
  build_epoch varchar(36),
  build_revision bigint check (build_revision >= 0),
  build_cursor varchar(255),
  build_pages integer not null default 0 check (build_pages >= 0),
  build_rows bigint not null default 0 check (build_rows >= 0),
  build_complete boolean not null default false,
  build_tenant_active boolean,
  lease_owner varchar(36),
  lease_until timestamp with time zone,
  updated_at timestamp with time zone not null default current_timestamp,
  constraint ck_workflow_member_labels_observed check (
    (observed_epoch is null and observed_revision is null)
    or (observed_epoch is not null and observed_revision is not null)),
  constraint ck_workflow_member_labels_active check (
    (active_generation is null and source_epoch is null and source_revision is null and tenant_active is null)
    or (active_generation is not null and source_epoch is not null and source_revision is not null and tenant_active is not null)),
  constraint ck_workflow_member_labels_build check (
    (build_generation is null and build_epoch is null and build_revision is null and build_cursor is null
      and build_pages=0 and build_rows=0 and not build_complete and build_tenant_active is null)
    or (build_generation is not null and build_epoch is not null and build_revision is not null
      and ((build_pages=0 and build_rows=0 and build_cursor is null and not build_complete and build_tenant_active is null)
        or (build_pages>0 and build_tenant_active is not null
          and ((build_complete and build_cursor is null) or (not build_complete and build_cursor is not null)))))),
  constraint ck_workflow_member_labels_lease check (
    (lease_owner is null and lease_until is null)
    or (lease_owner is not null and lease_until is not null and build_generation is not null)),
  constraint ck_workflow_member_labels_generations check (
    active_generation is null or build_generation is null or active_generation <> build_generation)
);

create table if not exists simpoint_workflow_member_labels (
  tenant_id varchar(255) not null,
  generation varchar(36) not null,
  user_id varchar(255) not null,
  name varchar(767),
  primary key (tenant_id, generation, user_id),
  constraint fk_workflow_member_label_tenant foreign key (tenant_id)
    references simpoint_workflow_member_label_state(tenant_id)
);

-- Refresh intent is durable and independent of both staging-generation and event-delivery leases.
create table if not exists simpoint_workflow_member_label_refresh (
  tenant_id varchar(255) primary key references simpoint_workflow_member_label_state(tenant_id) on delete cascade,
  generation bigint not null default 0 check (generation >= 0),
  due_at timestamptz not null default now(),
  lease_token varchar(36),
  lease_until timestamptz,
  failures integer not null default 0 check (failures between 0 and 20),
  last_error varchar(64),
  checked_at timestamptz,
  check ((lease_token is null and lease_until is null)
      or (lease_token is not null and lease_until is not null))
);
create index if not exists idx_workflow_member_label_refresh_due
  on simpoint_workflow_member_label_refresh(due_at, tenant_id);
insert into simpoint_workflow_member_label_refresh(tenant_id)
  select tenant_id from simpoint_workflow_member_label_state on conflict do nothing;

create or replace function simplepoint_track_member_label_refresh() returns trigger
language plpgsql as '
begin
  execute format(''insert into %I.simpoint_workflow_member_label_refresh(tenant_id)''
    || '' values ($1) on conflict do nothing'', TG_TABLE_SCHEMA) using NEW.tenant_id;
  return NEW;
end;
';
create or replace trigger simplepoint_member_labels_track_refresh
  after insert on simpoint_workflow_member_label_state
  for each row execute function simplepoint_track_member_label_refresh();

CREATE TABLE IF NOT EXISTS simpoint_workflow_personal_archive (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  list_name VARCHAR(16) NOT NULL,
  entry_id VARCHAR(128) NOT NULL,
  process_instance_id VARCHAR(64) NOT NULL
    REFERENCES simpoint_workflow_instances(process_instance_id) ON DELETE CASCADE,
  archived_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_workflow_personal_archive_entry UNIQUE (tenant_id, user_id, list_name, entry_id)
);

CREATE INDEX IF NOT EXISTS idx_workflow_personal_archive_process
  ON simpoint_workflow_personal_archive (process_instance_id);

CREATE TABLE IF NOT EXISTS simpoint_workflow_history_removal_batches (batch_key VARCHAR(64) PRIMARY KEY);
CREATE TABLE IF NOT EXISTS simpoint_workflow_history_removals (
  instance_id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  operation_id VARCHAR(36) NOT NULL UNIQUE,
  batch_id VARCHAR(36) NOT NULL,
  definition_version INTEGER NOT NULL,
  ended_at TIMESTAMP WITH TIME ZONE NOT NULL,
  requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
  app_completed BOOLEAN NOT NULL DEFAULT FALSE,
  personal_completed BOOLEAN NOT NULL DEFAULT FALSE,
  completed_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX IF NOT EXISTS idx_workflow_history_removals_batch
  ON simpoint_workflow_history_removals (tenant_id, batch_id);

ALTER TABLE simpoint_workflow_operation_receipts ADD COLUMN IF NOT EXISTS process_instance_id VARCHAR(64);
ALTER TABLE simpoint_workflow_operation_receipts ADD COLUMN IF NOT EXISTS purged BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE simpoint_workflow_operation_receipts
SET process_instance_id = CAST(result_json AS jsonb) ->> 'id'
WHERE process_instance_id IS NULL AND NOT purged;
CREATE INDEX IF NOT EXISTS idx_workflow_receipt_process
  ON simpoint_workflow_operation_receipts (tenant_id, process_instance_id);

CREATE TABLE IF NOT EXISTS simpoint_workflow_submission_requests (
    id varchar(64) PRIMARY KEY,
    tenant_id varchar(64) NOT NULL,
    definition_version integer NOT NULL,
    instance_id varchar(64),
    error_code varchar(60),
    next_attempt_at timestamp with time zone,
    attempts integer NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_workflow_submission_due
    ON simpoint_workflow_submission_requests (next_attempt_at, id);

ALTER TABLE simpoint_workflow_submission_requests ADD COLUMN IF NOT EXISTS automation_nodes text;

CREATE TABLE IF NOT EXISTS simpoint_workflow_delegations (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  delegator_id VARCHAR(64) NOT NULL,
  delegate_id VARCHAR(64) NOT NULL,
  definition_key VARCHAR(80),
  start_at TIMESTAMP WITH TIME ZONE NOT NULL,
  end_at TIMESTAMP WITH TIME ZONE NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  reason VARCHAR(500),
  created_by VARCHAR(64) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT ck_workflow_delegation_distinct_users CHECK (delegator_id <> delegate_id),
  CONSTRAINT ck_workflow_delegation_window CHECK (end_at > start_at)
);
CREATE INDEX IF NOT EXISTS idx_workflow_delegation_tenant_delegator
  ON simpoint_workflow_delegations (tenant_id, delegator_id, enabled, start_at, end_at);
CREATE INDEX IF NOT EXISTS idx_workflow_delegation_tenant_delegate
  ON simpoint_workflow_delegations (tenant_id, delegate_id, enabled);
