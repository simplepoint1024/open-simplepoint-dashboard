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
