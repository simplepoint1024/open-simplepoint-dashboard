-- PostgreSQL migration v2 for ai-core: workspace/API-key/model budget quotas and hard/soft limits.

CREATE TABLE simpoint_ai_billing_quotas (
    id character varying(36) NOT NULL,
    scope_type character varying(16) NOT NULL,
    tenant_id character varying(64),
    name character varying(128) NOT NULL,
    target_type character varying(24) NOT NULL,
    target_ref character varying(256),
    period character varying(16) NOT NULL,
    token_limit bigint,
    cost_limit numeric(24,6),
    currency character varying(3) DEFAULT 'USD' NOT NULL,
    action_mode character varying(16) DEFAULT 'BLOCK' NOT NULL,
    enabled boolean DEFAULT true NOT NULL,
    description character varying(512),
    created_by character varying(255),
    updated_by character varying(255),
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    deleted_at timestamp(6) with time zone,
    CONSTRAINT simpoint_ai_billing_quotas_pkey PRIMARY KEY (id),
    CONSTRAINT ck_ai_billing_quota_scope CHECK (scope_type IN ('SYSTEM', 'TENANT')),
    CONSTRAINT ck_ai_billing_quota_target CHECK (target_type IN ('WORKSPACE', 'API_KEY', 'MODEL')),
    CONSTRAINT ck_ai_billing_quota_period CHECK (period IN ('DAILY', 'MONTHLY')),
    CONSTRAINT ck_ai_billing_quota_action CHECK (action_mode IN ('WARN', 'BLOCK'))
);

CREATE INDEX idx_simpoint_ai_billing_quota_scope
    ON simpoint_ai_billing_quotas (scope_type, tenant_id, enabled);
