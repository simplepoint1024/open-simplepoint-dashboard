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
