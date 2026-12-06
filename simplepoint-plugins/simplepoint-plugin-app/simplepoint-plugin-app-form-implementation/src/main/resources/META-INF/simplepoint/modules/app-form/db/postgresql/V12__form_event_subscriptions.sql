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
