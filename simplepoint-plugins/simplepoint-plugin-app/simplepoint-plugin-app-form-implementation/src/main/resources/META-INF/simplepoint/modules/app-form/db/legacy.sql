CREATE TABLE IF NOT EXISTS simpoint_app_definitions (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  name VARCHAR(120) NOT NULL,
  description VARCHAR(500),
  icon VARCHAR(60),
  status VARCHAR(20) NOT NULL,
  main_page_id VARCHAR(36) NOT NULL,
  created_by VARCHAR(64),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_simpoint_app_definition_tenant_id UNIQUE (tenant_id, id)
);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_tenant_updated
  ON simpoint_app_definitions (tenant_id, updated_at);

ALTER TABLE simpoint_app_definitions
  ADD COLUMN IF NOT EXISTS navigation_group BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS simpoint_app_pages (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL REFERENCES simpoint_app_definitions(id),
  kind VARCHAR(12) NOT NULL,
  name VARCHAR(120) NOT NULL,
  description VARCHAR(500),
  sort_order INTEGER NOT NULL,
  status VARCHAR(20) NOT NULL,
  resource_id VARCHAR(64),
  resource_code VARCHAR(160),
  form_id VARCHAR(36),
  form_version INTEGER,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT chk_simpoint_app_page_kind CHECK (kind IN ('MAIN', 'ATTACHED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_simpoint_app_page_tenant_app_id
  ON simpoint_app_pages (tenant_id, application_id, id);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_page_tenant_app
  ON simpoint_app_pages (tenant_id, application_id, sort_order);

CREATE TABLE IF NOT EXISTS simpoint_app_forms (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL,
  code VARCHAR(64) NOT NULL,
  name VARCHAR(120) NOT NULL,
  description VARCHAR(500),
  status VARCHAR(20) NOT NULL,
  draft_revision BIGINT NOT NULL DEFAULT 0,
  latest_version INTEGER NOT NULL DEFAULT 0,
  published_version INTEGER,
  write_policy_version BIGINT NOT NULL DEFAULT 0,
  physical_model_id VARCHAR(64),
  lock_version BIGINT NOT NULL DEFAULT 0,
  created_by VARCHAR(64),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_simpoint_app_form_tenant_id UNIQUE (tenant_id, id),
  CONSTRAINT uk_simpoint_app_form_code UNIQUE (tenant_id, application_id, code),
  CONSTRAINT fk_simpoint_app_form_application
    FOREIGN KEY (tenant_id, application_id)
    REFERENCES simpoint_app_definitions (tenant_id, id),
  CONSTRAINT chk_app_form_write_policy CHECK (write_policy_version >= 0),
  CONSTRAINT chk_simpoint_app_form_status
    CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED'))
);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_app
  ON simpoint_app_forms (tenant_id, application_id, created_at);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_status
  ON simpoint_app_forms (tenant_id, status, updated_at);

CREATE TABLE IF NOT EXISTS simpoint_app_form_drafts (
  form_id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  revision BIGINT NOT NULL DEFAULT 0,
  document_json TEXT NOT NULL,
  checksum VARCHAR(64) NOT NULL,
  lock_version BIGINT NOT NULL DEFAULT 0,
  updated_by VARCHAR(64),
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT fk_simpoint_app_form_draft_form
    FOREIGN KEY (tenant_id, form_id)
    REFERENCES simpoint_app_forms (tenant_id, id)
);

CREATE TABLE IF NOT EXISTS simpoint_app_form_versions (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  form_id VARCHAR(36) NOT NULL,
  version_number INTEGER NOT NULL,
  document_json TEXT NOT NULL,
  checksum VARCHAR(64) NOT NULL,
  storage_schema_json TEXT NOT NULL,
  storage_checksum VARCHAR(64) NOT NULL,
  physical_model_version INTEGER,
  renderer_version VARCHAR(16) NOT NULL,
  created_by VARCHAR(64),
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_simpoint_app_form_version
    UNIQUE (tenant_id, form_id, version_number),
  CONSTRAINT fk_simpoint_app_form_version_form
    FOREIGN KEY (tenant_id, form_id)
    REFERENCES simpoint_app_forms (tenant_id, id)
);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_version_lookup
  ON simpoint_app_form_versions (tenant_id, form_id, version_number);

CREATE TABLE IF NOT EXISTS simpoint_app_form_publications (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  form_id VARCHAR(36) NOT NULL,
  form_version INTEGER NOT NULL,
  idempotency_key VARCHAR(80) NOT NULL,
  status VARCHAR(24) NOT NULL,
  step VARCHAR(40) NOT NULL,
  migration_id VARCHAR(64),
  error_code VARCHAR(80),
  attempt INTEGER NOT NULL DEFAULT 0,
  execution_token VARCHAR(36),
  lease_until TIMESTAMP WITH TIME ZONE,
  lock_version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_simpoint_app_form_publication_key
    UNIQUE (tenant_id, idempotency_key),
  CONSTRAINT uk_simpoint_app_form_publication_version
    UNIQUE (tenant_id, form_id, form_version),
  CONSTRAINT fk_simpoint_app_form_publication_form
    FOREIGN KEY (tenant_id, form_id)
    REFERENCES simpoint_app_forms (tenant_id, id),
  CONSTRAINT chk_simpoint_app_form_publication_status CHECK (status IN (
    'VALIDATING', 'VERSION_FROZEN', 'DATA_PREPARING', 'DATA_READY',
    'RESOURCE_BINDING', 'ACTIVATING', 'ACTIVE', 'RETIRED', 'FAILED', 'RETRYING'
  ))
);
ALTER TABLE simpoint_app_form_publications
  ADD COLUMN IF NOT EXISTS execution_token VARCHAR(36);
ALTER TABLE simpoint_app_form_publications
  ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP WITH TIME ZONE;
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_publication_state
  ON simpoint_app_form_publications (tenant_id, status, updated_at);

CREATE TABLE IF NOT EXISTS simpoint_app_form_page_bindings (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL,
  page_id VARCHAR(36) NOT NULL,
  form_id VARCHAR(36) NOT NULL,
  form_version INTEGER NOT NULL,
  scene_id VARCHAR(80) NOT NULL,
  idempotency_key VARCHAR(80) NOT NULL,
  status VARCHAR(24) NOT NULL,
  generation BIGINT NOT NULL CHECK (generation > 0),
  policy_protocol_version integer NOT NULL DEFAULT 0 CHECK (policy_protocol_version IN (0, 1)),
  resource_managed_key VARCHAR(160) NOT NULL,
  resource_id VARCHAR(64),
  resource_code VARCHAR(160),
  runtime_path VARCHAR(200),
  error_code VARCHAR(80),
  attempt INTEGER NOT NULL DEFAULT 0,
  execution_token VARCHAR(36),
  lease_until TIMESTAMP WITH TIME ZONE,
  activated_at TIMESTAMP WITH TIME ZONE,
  lock_version BIGINT NOT NULL DEFAULT 0,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_simpoint_app_form_page_binding_key
    UNIQUE (tenant_id, idempotency_key),
  CONSTRAINT fk_simpoint_app_form_page_binding_page
    FOREIGN KEY (tenant_id, application_id, page_id)
    REFERENCES simpoint_app_pages (tenant_id, application_id, id),
  CONSTRAINT fk_simpoint_app_form_page_binding_form
    FOREIGN KEY (tenant_id, form_id)
    REFERENCES simpoint_app_forms (tenant_id, id),
  CONSTRAINT fk_simpoint_app_form_page_binding_version
    FOREIGN KEY (tenant_id, form_id, form_version)
    REFERENCES simpoint_app_form_versions (tenant_id, form_id, version_number),
  CONSTRAINT chk_simpoint_app_form_page_binding_status CHECK (status IN (
    'DATA_PREPARING', 'RESOURCE_PREPARING', 'RESOURCE_READY', 'ACTIVATING',
    'ACTIVE', 'RETIRED', 'CANCELLED', 'FAILED'
  ))
);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_page_binding_page
  ON simpoint_app_form_page_bindings (tenant_id, page_id, status, updated_at);
CREATE INDEX IF NOT EXISTS idx_simpoint_app_form_page_binding_form
  ON simpoint_app_form_page_bindings (tenant_id, form_id, form_version);
CREATE UNIQUE INDEX IF NOT EXISTS uk_simpoint_app_form_page_binding_active
  ON simpoint_app_form_page_bindings (tenant_id, page_id)
  WHERE status = 'ACTIVE';

CREATE UNIQUE INDEX IF NOT EXISTS uk_app_page_binding_generation
  ON simpoint_app_form_page_bindings (tenant_id, page_id, generation);

CREATE UNIQUE INDEX IF NOT EXISTS uk_app_page_binding_live_target
  ON simpoint_app_form_page_bindings (tenant_id, page_id, form_id, form_version)
  WHERE status NOT IN ('RETIRED', 'CANCELLED');
CREATE UNIQUE INDEX IF NOT EXISTS uk_app_page_binding_tenant_id
  ON simpoint_app_form_page_bindings (tenant_id, id);
CREATE TABLE IF NOT EXISTS simpoint_app_form_release_keys (
  id varchar(36) PRIMARY KEY,
  tenant_id varchar(64) NOT NULL,
  request_key varchar(80) NOT NULL,
  binding_id varchar(36) NOT NULL,
  created_at timestamptz NOT NULL,
  CONSTRAINT uk_app_release_request_key UNIQUE (tenant_id, request_key),
  CONSTRAINT fk_app_release_request_binding FOREIGN KEY (tenant_id, binding_id)
    REFERENCES simpoint_app_form_page_bindings (tenant_id, id)
);

-- Durable form-wide policy publication coordination.
CREATE UNIQUE INDEX IF NOT EXISTS uk_app_page_binding_policy_owner
  ON simpoint_app_form_page_bindings (tenant_id, application_id, form_id, page_id, id);
CREATE TABLE IF NOT EXISTS simpoint_app_form_policy_publications (
  id varchar(36) PRIMARY KEY,
  tenant_id varchar(64) NOT NULL,
  application_id varchar(36) NOT NULL,
  form_id varchar(36) NOT NULL,
  page_id varchar(36) NOT NULL,
  binding_id varchar(36) NOT NULL,
  governing_version integer NOT NULL,
  expected_version bigint NOT NULL,
  target_version bigint NOT NULL,
  command_json text NOT NULL,
  status varchar(24) NOT NULL,
  target_fingerprint varchar(64),
  inspection_json text,
  cancellation_json text,
  recovery_actor_id varchar(64),
  recovery_role_id varchar(64),
  recovery_not_before timestamptz,
  recovery_error varchar(64),
  recovery_failures integer NOT NULL DEFAULT 0,
  created_by varchar(64),
  created_at timestamptz NOT NULL,
  updated_at timestamptz NOT NULL,
  lock_version bigint NOT NULL DEFAULT 0,
  CONSTRAINT uk_app_policy_binding UNIQUE (tenant_id, binding_id),
  CONSTRAINT uk_app_policy_version UNIQUE (tenant_id, form_id, target_version),
  CONSTRAINT fk_app_policy_binding FOREIGN KEY (tenant_id, application_id, form_id, page_id, binding_id)
    REFERENCES simpoint_app_form_page_bindings (tenant_id, application_id, form_id, page_id, id),
  CONSTRAINT fk_app_policy_governing_version FOREIGN KEY (tenant_id, form_id, governing_version)
    REFERENCES simpoint_app_form_versions (tenant_id, form_id, version_number),
  CONSTRAINT chk_app_policy_versions CHECK (expected_version >= 0 AND target_version > expected_version),
  CONSTRAINT chk_app_policy_status CHECK (status IN ('PREPARED', 'CANCELLING', 'CANCELLED', 'TARGET_READY', 'ACTIVE')),
  CONSTRAINT chk_app_policy_acknowledgement CHECK (
  (status = 'PREPARED' AND target_fingerprint IS NULL AND cancellation_json IS NULL) OR
  (status = 'CANCELLING' AND target_fingerprint IS NULL AND (cancellation_json IS NULL OR COALESCE(
    jsonb_typeof(cancellation_json::jsonb) = 'object'
    AND cancellation_json::jsonb -> 'cancelled' = 'false'::jsonb
    AND (cancellation_json::jsonb ->> 'version')::bigint = expected_version
    AND cancellation_json::jsonb ->> 'publicationFingerprint' ~ '^[a-f0-9]{64}$'
    AND COALESCE(cancellation_json::jsonb -> 'targetFingerprint', 'null'::jsonb) = 'null'::jsonb
    AND cancellation_json::jsonb #>> '{progress,phase}' = 'RESTORING'
    AND cancellation_json::jsonb #>> '{progress,contractVersion}' = '1'
    AND (cancellation_json::jsonb #>> '{progress,sequence}')::bigint > 0
    AND (cancellation_json::jsonb #>> '{progress,completedRecords}')::bigint >= 0
    AND (cancellation_json::jsonb #>> '{progress,totalRecords}')::bigint
      >= (cancellation_json::jsonb #>> '{progress,completedRecords}')::bigint, false))) OR
  (status IN ('TARGET_READY', 'ACTIVE', 'CANCELLED') AND target_fingerprint IS NOT NULL
    AND target_fingerprint ~ '^[a-f0-9]{64}$' AND inspection_json IS NULL
    AND ((status = 'CANCELLED' AND cancellation_json IS NOT NULL) OR
      (status IN ('TARGET_READY', 'ACTIVE') AND cancellation_json IS NULL))))
);
CREATE INDEX IF NOT EXISTS idx_app_policy_pending
  ON simpoint_app_form_policy_publications (tenant_id, form_id, status);
CREATE UNIQUE INDEX IF NOT EXISTS uk_app_policy_form_open
  ON simpoint_app_form_policy_publications (tenant_id, form_id) WHERE status NOT IN ('ACTIVE', 'CANCELLED');
CREATE UNIQUE INDEX IF NOT EXISTS uk_app_policy_page_open
  ON simpoint_app_form_policy_publications (tenant_id, page_id) WHERE status NOT IN ('ACTIVE', 'CANCELLED');

-- Durable APP business submissions; no existing business tables are rewritten.
CREATE TABLE IF NOT EXISTS simpoint_app_form_submissions (
  id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL,
  page_id VARCHAR(36) NOT NULL,
  form_id VARCHAR(36) NOT NULL,
  form_version INTEGER NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  request_fingerprint VARCHAR(64) NOT NULL,
  intent_json TEXT NOT NULL,
  title VARCHAR(240) NOT NULL,
  definition_id VARCHAR(64) NOT NULL,
  definition_version INTEGER NOT NULL,
  previous_submission_id VARCHAR(64),
  record_id VARCHAR(64),
  record_version BIGINT,
  snapshot_json TEXT,
  process_instance_id VARCHAR(64),
  process_status VARCHAR(24),
  status VARCHAR(24) NOT NULL,
  step VARCHAR(24) NOT NULL,
  error_code VARCHAR(80),
  attempt INTEGER NOT NULL DEFAULT 0,
  execution_token VARCHAR(36),
  lease_until TIMESTAMP WITH TIME ZONE,
  next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  lock_version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_app_submission_recovery ON simpoint_app_form_submissions(step, next_attempt_at, lease_until);
CREATE INDEX IF NOT EXISTS idx_app_submission_page ON simpoint_app_form_submissions(tenant_id, application_id, page_id, created_at);
CREATE INDEX IF NOT EXISTS idx_app_submission_process ON simpoint_app_form_submissions(tenant_id, process_instance_id);
CREATE INDEX IF NOT EXISTS idx_app_submission_record ON simpoint_app_form_submissions(tenant_id, form_id, record_id, created_at);

-- APP control database, PostgreSQL. Apply before enabling MQ lifecycle actions.
CREATE TABLE IF NOT EXISTS simpoint_app_resource_offline (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL,
  page_id VARCHAR(36) NOT NULL,
  form_id VARCHAR(36) NOT NULL,
  binding_id VARCHAR(36) NOT NULL,
  resource_id VARCHAR(64) NOT NULL,
  generation BIGINT NOT NULL,
  state VARCHAR(16) NOT NULL,
  request_event_id VARCHAR(36) NOT NULL,
  required_participants VARCHAR(160) NOT NULL,
  completed_participants VARCHAR(160) NOT NULL,
  retry_request_id VARCHAR(36),
  retry_actor VARCHAR(64),
  retry_at TIMESTAMP WITH TIME ZONE,
  retries INTEGER NOT NULL DEFAULT 0,
  created_by VARCHAR(64) NOT NULL,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL,
  updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  CONSTRAINT uk_app_resource_offline_generation UNIQUE (tenant_id, page_id, generation),
  CONSTRAINT chk_app_resource_offline_state CHECK (state IN ('OFFLINING', 'OFFLINE'))
);
CREATE INDEX IF NOT EXISTS ix_app_resource_offline_page
  ON simpoint_app_resource_offline (tenant_id, page_id, state);

-- Existing installations receive the same additive recovery migration.
-- Identity references only. Historical operations require explicit authorized adoption.
ALTER TABLE simpoint_app_form_policy_publications
  ADD COLUMN IF NOT EXISTS recovery_actor_id varchar(64),
  ADD COLUMN IF NOT EXISTS recovery_role_id varchar(64),
  ADD COLUMN IF NOT EXISTS recovery_not_before timestamptz,
  ADD COLUMN IF NOT EXISTS recovery_error varchar(64),
  ADD COLUMN IF NOT EXISTS recovery_failures integer NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS idx_app_policy_recovery
  ON simpoint_app_form_policy_publications (recovery_not_before, id)
  WHERE recovery_actor_id IS NOT NULL AND status IN ('PREPARED', 'CANCELLING', 'TARGET_READY');

-- Complete the previously external additive detail migration for new and existing hosts.
-- Immutable per-version owned-model identities. Existing forms retain NULL (no children).
ALTER TABLE simpoint_app_form_versions
  ADD COLUMN IF NOT EXISTS detail_bindings_json TEXT;

-- Match the additive V3 contract for original-host initialization.
ALTER TABLE simpoint_app_form_versions
  ADD COLUMN IF NOT EXISTS relation_bindings_json TEXT,
  ADD COLUMN IF NOT EXISTS collection_bindings_json TEXT;

-- Keep original-host initialization aligned with the already published V2 navigation contract.
ALTER TABLE simpoint_app_definitions ADD COLUMN IF NOT EXISTS name_localization TEXT;
ALTER TABLE simpoint_app_pages ADD COLUMN IF NOT EXISTS name_localization TEXT;
ALTER TABLE simpoint_app_definitions ADD COLUMN IF NOT EXISTS navigation_definition TEXT;
ALTER TABLE simpoint_app_definitions ADD COLUMN IF NOT EXISTS navigation_pending TEXT;
ALTER TABLE simpoint_app_definitions ADD COLUMN IF NOT EXISTS navigation_revision BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS simpoint_app_removed_submissions (
  id VARCHAR(64) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  process_instance_id VARCHAR(64) NOT NULL,
  operation_id VARCHAR(36) NOT NULL
);

CREATE TABLE IF NOT EXISTS simpoint_app_form_removals (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL,
  form_id VARCHAR(36) NOT NULL UNIQUE,
  form_version INTEGER NOT NULL,
  draft_revision BIGINT,
  requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
  completed_at TIMESTAMP WITH TIME ZONE
);

ALTER TABLE simpoint_app_pages ADD COLUMN IF NOT EXISTS publication_generation BIGINT NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS simpoint_app_catalog_removals (
  id VARCHAR(36) PRIMARY KEY,
  tenant_id VARCHAR(64) NOT NULL,
  application_id VARCHAR(36) NOT NULL UNIQUE,
  application_updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
  navigation_revision BIGINT NOT NULL,
  requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
  catalog_requested_at TIMESTAMP WITH TIME ZONE,
  completed_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX IF NOT EXISTS idx_app_catalog_removal_pending ON simpoint_app_catalog_removals
  (requested_at, id) WHERE catalog_requested_at IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_app_submission_tenant_identity
    ON simpoint_app_form_submissions (tenant_id, id);

CREATE TABLE IF NOT EXISTS simpoint_app_form_approval_executions (
    id varchar(64) PRIMARY KEY,
    submission_id varchar(64) NOT NULL,
    tenant_id varchar(64) NOT NULL,
    kind varchar(24) NOT NULL,
    state varchar(24) NOT NULL,
    next_attempt_at timestamp with time zone,
    execution_token varchar(36),
    attempts integer NOT NULL,
    command_json text,
    result_record_id varchar(64),
    error_code varchar(80),
    CONSTRAINT uq_app_approval_submission_kind UNIQUE (submission_id, kind),
    CONSTRAINT ck_app_approval_execution_kind CHECK (kind IN ('CREATE_RECEIPT')),
    CONSTRAINT ck_app_approval_execution_state CHECK (
        state IN ('PENDING', 'PROCESSING', 'ATTENTION')
        OR (kind = 'CREATE_RECEIPT' AND state IN ('SUCCEEDED', 'SKIPPED'))
    ),
    CONSTRAINT fk_app_approval_submission FOREIGN KEY (tenant_id, submission_id)
        REFERENCES simpoint_app_form_submissions (tenant_id, id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_app_approval_due
    ON simpoint_app_form_approval_executions (next_attempt_at, id);

CREATE TABLE IF NOT EXISTS simpoint_app_form_execution_rules (
    id varchar(64) PRIMARY KEY,
    binding_id varchar(64) NOT NULL,
    tenant_id varchar(64) NOT NULL,
    application_id varchar(36) NOT NULL,
    page_id varchar(36) NOT NULL,
    form_id varchar(36) NOT NULL,
    version_number integer NOT NULL CHECK (version_number >= 0),
    draft_revision bigint NOT NULL CHECK (draft_revision > 0),
    spec_json text NOT NULL,
    modified_at timestamp with time zone NOT NULL,
    modified_by varchar(64) NOT NULL,
    CONSTRAINT uq_app_execution_rule_version UNIQUE (binding_id, version_number),
    CONSTRAINT fk_app_execution_rule_form FOREIGN KEY (tenant_id, form_id)
        REFERENCES simpoint_app_forms (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_app_execution_rule_page FOREIGN KEY (tenant_id, application_id, page_id)
        REFERENCES simpoint_app_pages (tenant_id, application_id, id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_app_execution_rule_graph
    ON simpoint_app_form_execution_rules (tenant_id, application_id, binding_id, version_number);

CREATE TABLE IF NOT EXISTS simpoint_app_form_event_subscriptions (
    id varchar(64) PRIMARY KEY,
    tenant_id varchar(64) NOT NULL,
    client_id varchar(100) NOT NULL,
    application_id varchar(36) NOT NULL,
    page_id varchar(36) NOT NULL,
    form_id varchar(36) NOT NULL,
    form_version integer NOT NULL,
    revision bigint NOT NULL CHECK (revision > 0),
    grant_json text,
    selection_json text,
    changed_at timestamp with time zone NOT NULL,
    CONSTRAINT uq_app_form_event_subscription_scope UNIQUE (tenant_id, client_id, page_id, form_id, form_version),
    CONSTRAINT uq_app_form_event_subscription_tenant UNIQUE (tenant_id, id),
    CONSTRAINT ck_app_form_event_subscription_selected CHECK (grant_json IS NOT NULL OR selection_json IS NULL),
    CONSTRAINT fk_app_form_event_subscription_page FOREIGN KEY (tenant_id, application_id, page_id)
        REFERENCES simpoint_app_pages (tenant_id, application_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_app_form_event_subscription_version FOREIGN KEY (tenant_id, form_id, form_version)
        REFERENCES simpoint_app_form_versions (tenant_id, form_id, version_number) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_app_form_event_subscription_match
    ON simpoint_app_form_event_subscriptions (tenant_id, page_id, form_id, form_version)
    WHERE selection_json IS NOT NULL;

CREATE TABLE IF NOT EXISTS simpoint_app_form_event_deliveries (
    id varchar(64) PRIMARY KEY,
    tenant_id varchar(64) NOT NULL,
    subscription_id varchar(64) NOT NULL,
    subscription_revision bigint NOT NULL,
    submission_id varchar(64) NOT NULL,
    fact varchar(16) NOT NULL CHECK (fact IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    audience varchar(96) NOT NULL,
    state varchar(16) NOT NULL CHECK (state IN ('QUEUED', 'SUPPRESSED', 'CONFIRMED')),
    wire_mode varchar(16) CHECK (wire_mode IN ('REFERENCE', 'INLINE')),
    wire_fingerprint varchar(64),
    confirmed_at timestamp with time zone,
    CONSTRAINT ck_app_form_event_delivery_wire CHECK ((wire_mode IS NULL) = (wire_fingerprint IS NULL)),
    CONSTRAINT uq_app_form_event_delivery_fact UNIQUE (subscription_id, subscription_revision, submission_id, fact),
    CONSTRAINT fk_app_form_event_delivery_subscription FOREIGN KEY (tenant_id, subscription_id)
        REFERENCES simpoint_app_form_event_subscriptions (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_app_form_event_delivery_submission FOREIGN KEY (tenant_id, submission_id)
        REFERENCES simpoint_app_form_submissions (tenant_id, id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_app_form_event_delivery_submission
    ON simpoint_app_form_event_deliveries (tenant_id, submission_id);

CREATE TABLE IF NOT EXISTS simpoint_app_external_form_inputs (
    id varchar(64) PRIMARY KEY,
    tenant_id varchar(64) NOT NULL,
    producer varchar(64) NOT NULL,
    client_id varchar(100) NOT NULL,
    request_id varchar(96) NOT NULL,
    grant_id varchar(64) NOT NULL,
    grant_revision bigint NOT NULL CHECK (grant_revision > 0),
    page_id varchar(36) NOT NULL,
    fingerprint varchar(64) NOT NULL,
    command_json text,
    state varchar(16) NOT NULL CHECK (state IN ('PENDING', 'PROCESSING', 'ATTENTION', 'CREATED', 'ACCEPTED', 'REJECTED')),
    attempts integer NOT NULL CHECK (attempts >= 0),
    write_started boolean NOT NULL,
    next_attempt_at timestamp with time zone,
    execution_token varchar(36),
    received_at timestamp with time zone NOT NULL,
    receipt_reference varchar(64),
    error_code varchar(80)
);
CREATE INDEX IF NOT EXISTS idx_app_external_inputs_due ON simpoint_app_external_form_inputs (next_attempt_at, id);

CREATE INDEX IF NOT EXISTS idx_app_submission_actor_history
    ON simpoint_app_form_submissions (tenant_id, application_id, page_id, actor_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_app_submission_record_history
    ON simpoint_app_form_submissions (tenant_id, application_id, page_id, record_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_app_event_delivery_progress
    ON simpoint_app_form_event_deliveries (tenant_id, subscription_id, state) INCLUDE (confirmed_at);

CREATE INDEX IF NOT EXISTS idx_app_external_invocation_progress
    ON simpoint_app_external_form_inputs (tenant_id, page_id, client_id, state) INCLUDE (received_at);

ALTER TABLE simpoint_app_form_submissions ADD COLUMN IF NOT EXISTS execution_plan boolean NOT NULL DEFAULT false;

CREATE INDEX IF NOT EXISTS idx_app_submission_approval_attempt
    ON simpoint_app_form_submissions (tenant_id, form_id, record_id, record_version DESC)
    WHERE record_id IS NOT NULL;

ALTER TABLE simpoint_app_form_approval_executions
    ADD COLUMN IF NOT EXISTS plan_step varchar(64),
    ADD COLUMN IF NOT EXISTS trigger_json text,
    ADD COLUMN IF NOT EXISTS triggered_at timestamptz,
    ADD COLUMN IF NOT EXISTS completed_at timestamptz,
    ADD COLUMN IF NOT EXISTS writeback_json text,
    ADD COLUMN IF NOT EXISTS external_output_json text,
    DROP CONSTRAINT IF EXISTS uq_app_approval_submission_kind,
    DROP CONSTRAINT IF EXISTS ck_app_approval_execution_kind,
    DROP CONSTRAINT IF EXISTS ck_app_approval_execution_state,
    DROP CONSTRAINT IF EXISTS ck_app_approval_execution_plan_step,
    ADD CONSTRAINT ck_app_approval_execution_plan_step
        CHECK ((plan_step IS NULL) = (trigger_json IS NULL) AND (plan_step IS NULL) = (triggered_at IS NULL)),
    ADD CONSTRAINT ck_app_approval_execution_kind
        CHECK (kind IN ('CREATE_RECEIPT', 'UPDATE_ORIGINAL', 'REQUEST_EXTERNAL_RESULT')),
    ADD CONSTRAINT ck_app_approval_execution_state CHECK (
        state IN ('PENDING', 'PROCESSING', 'ATTENTION')
        OR (kind IN ('CREATE_RECEIPT', 'UPDATE_ORIGINAL') AND state IN ('SUCCEEDED', 'SKIPPED', 'REJECTED'))
        OR (kind = 'REQUEST_EXTERNAL_RESULT' AND state IN ('WAITING_RESULT', 'SUCCEEDED', 'REJECTED', 'SKIPPED'))
    );

CREATE UNIQUE INDEX IF NOT EXISTS uq_app_approval_submission_kind
    ON simpoint_app_form_approval_executions (submission_id, kind) WHERE plan_step IS NULL;

CREATE INDEX IF NOT EXISTS idx_app_approval_plan_history
    ON simpoint_app_form_approval_executions (tenant_id, submission_id, triggered_at DESC, id DESC)
    WHERE plan_step IS NOT NULL;

create table if not exists simpoint_app_form_freezes (
    tenant_id varchar(64) not null,
    form_id varchar(36) not null,
    draft_revision bigint not null,
    version_number integer not null,
    primary key (tenant_id, form_id, draft_revision),
    foreign key (tenant_id, form_id, version_number)
        references simpoint_app_form_versions (tenant_id, form_id, version_number) on delete cascade
);

create table if not exists simpoint_app_analytics_dashboards (
    id varchar(36) not null,
    tenant_id varchar(64) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    description varchar(500),
    definition_json text not null,
    sort_order integer not null default 0,
    status varchar(16) not null default 'PUBLISHED',
    resource_id varchar(64),
    resource_code varchar(128),
    managed_key varchar(128),
    lifecycle_generation bigint not null default 0,
    nav_directory_id varchar(64),
    created_by varchar(64) not null,
    updated_by varchar(64) not null,
    created_at timestamp with time zone not null,
    updated_at timestamp with time zone not null,
    version bigint not null default 0,
    primary key (id),
    unique (tenant_id, code)
);

alter table simpoint_app_analytics_dashboards
    add column if not exists status varchar(16) not null default 'PUBLISHED',
    add column if not exists resource_id varchar(64),
    add column if not exists resource_code varchar(128),
    add column if not exists managed_key varchar(128),
    add column if not exists lifecycle_generation bigint not null default 0,
    add column if not exists nav_directory_id varchar(64);

create index if not exists idx_app_analytics_dashboards_tenant
    on simpoint_app_analytics_dashboards (tenant_id, sort_order, updated_at desc);

create index if not exists idx_app_analytics_dashboards_tenant_status
    on simpoint_app_analytics_dashboards (tenant_id, status, sort_order, updated_at desc);

create table if not exists simpoint_app_analytics_nav_directories (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    parent_id varchar(64),
    code varchar(64) not null,
    name varchar(100) not null,
    name_localization text,
    icon varchar(64),
    sort_order integer not null default 0,
    managed_key varchar(128) not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    primary key (id),
    constraint uk_app_analytics_nav_dir_tenant_code unique (tenant_id, code)
);

create index if not exists idx_app_analytics_nav_dir_tenant_parent_sort
    on simpoint_app_analytics_nav_directories (tenant_id, parent_id, sort_order);

create table if not exists simpoint_app_analytics_nav_state (
    tenant_id varchar(64) not null,
    root_name varchar(100) not null default '经营分析驾驶舱',
    root_name_localization text,
    root_icon varchar(64),
    tenant_parent_code varchar(128),
    navigation_revision bigint not null default 0,
    updated_at timestamp(6) with time zone not null,
    updated_by varchar(128),
    primary key (tenant_id)
);
