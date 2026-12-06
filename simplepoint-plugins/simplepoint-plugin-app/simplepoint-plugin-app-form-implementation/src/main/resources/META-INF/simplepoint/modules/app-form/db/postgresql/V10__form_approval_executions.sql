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
