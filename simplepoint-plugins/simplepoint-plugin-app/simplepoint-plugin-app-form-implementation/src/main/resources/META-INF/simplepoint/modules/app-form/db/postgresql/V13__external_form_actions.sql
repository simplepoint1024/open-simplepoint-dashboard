ALTER TABLE simpoint_app_form_approval_executions
    DROP CONSTRAINT ck_app_approval_execution_kind,
    DROP CONSTRAINT ck_app_approval_execution_state,
    ADD CONSTRAINT ck_app_approval_execution_kind
        CHECK (kind IN ('CREATE_RECEIPT', 'REQUEST_EXTERNAL_RESULT')),
    ADD CONSTRAINT ck_app_approval_execution_state CHECK (
        state IN ('PENDING', 'PROCESSING', 'ATTENTION')
        OR (kind = 'CREATE_RECEIPT' AND state IN ('SUCCEEDED', 'SKIPPED'))
        OR (kind = 'REQUEST_EXTERNAL_RESULT' AND state IN ('WAITING_RESULT', 'SUCCEEDED', 'REJECTED', 'SKIPPED'))
    );

CREATE TABLE simpoint_app_external_form_inputs (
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
CREATE INDEX idx_app_external_inputs_due ON simpoint_app_external_form_inputs (next_attempt_at, id);
