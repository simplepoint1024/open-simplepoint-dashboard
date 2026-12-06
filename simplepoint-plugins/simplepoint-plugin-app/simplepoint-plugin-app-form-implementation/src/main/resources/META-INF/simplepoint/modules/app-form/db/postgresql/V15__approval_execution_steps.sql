ALTER TABLE simpoint_app_form_submissions ADD COLUMN execution_plan boolean NOT NULL DEFAULT false;

CREATE INDEX idx_app_submission_approval_attempt
    ON simpoint_app_form_submissions (tenant_id, form_id, record_id, record_version DESC)
    WHERE record_id IS NOT NULL;

ALTER TABLE simpoint_app_form_approval_executions
    ADD COLUMN plan_step varchar(64),
    ADD COLUMN trigger_json text,
    ADD COLUMN triggered_at timestamptz,
    ADD COLUMN completed_at timestamptz,
    ADD COLUMN writeback_json text,
    ADD COLUMN external_output_json text,
    DROP CONSTRAINT uq_app_approval_submission_kind,
    DROP CONSTRAINT ck_app_approval_execution_kind,
    DROP CONSTRAINT ck_app_approval_execution_state,
    ADD CONSTRAINT ck_app_approval_execution_plan_step
        CHECK ((plan_step IS NULL) = (trigger_json IS NULL) AND (plan_step IS NULL) = (triggered_at IS NULL)),
    ADD CONSTRAINT ck_app_approval_execution_kind
        CHECK (kind IN ('CREATE_RECEIPT', 'UPDATE_ORIGINAL', 'REQUEST_EXTERNAL_RESULT')),
    ADD CONSTRAINT ck_app_approval_execution_state CHECK (
        state IN ('PENDING', 'PROCESSING', 'ATTENTION')
        OR (kind IN ('CREATE_RECEIPT', 'UPDATE_ORIGINAL') AND state IN ('SUCCEEDED', 'SKIPPED', 'REJECTED'))
        OR (kind = 'REQUEST_EXTERNAL_RESULT' AND state IN ('WAITING_RESULT', 'SUCCEEDED', 'REJECTED', 'SKIPPED'))
    );

CREATE UNIQUE INDEX uq_app_approval_submission_kind
    ON simpoint_app_form_approval_executions (submission_id, kind) WHERE plan_step IS NULL;

CREATE INDEX idx_app_approval_plan_history
    ON simpoint_app_form_approval_executions (tenant_id, submission_id, triggered_at DESC, id DESC)
    WHERE plan_step IS NOT NULL;
