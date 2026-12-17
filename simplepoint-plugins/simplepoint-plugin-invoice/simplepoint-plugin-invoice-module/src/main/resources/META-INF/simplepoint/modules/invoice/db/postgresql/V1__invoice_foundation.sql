-- PostgreSQL baseline owned by invoice. Compatible with H2 PostgreSQL mode.

create table simpoint_inv_entities (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    entity_name varchar(200) not null,
    tax_no varchar(64),
    taxpayer_type varchar(24) not null default 'GENERAL',
    default_budget_basis varchar(32) not null default 'GROSS',
    default_entity boolean not null default false,
    enabled boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_inv_entities_tenant_default
    on simpoint_inv_entities (tenant_id, default_entity, deleted_at);

create table simpoint_inv_invoices (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    dedup_key varchar(160) not null,
    invoice_category varchar(32) not null default 'OTHER',
    invoice_no varchar(64),
    invoice_code varchar(32),
    check_code varchar(64),
    issue_date date,
    buyer_name varchar(200),
    buyer_tax_no varchar(64),
    seller_name varchar(200),
    seller_tax_no varchar(64),
    total_amount numeric(18, 2) not null default 0.00,
    amount_excl_tax numeric(18, 2) not null default 0.00,
    tax_amount numeric(18, 2) not null default 0.00,
    reserved_gross numeric(18, 2) not null default 0.00,
    consumed_gross numeric(18, 2) not null default 0.00,
    reserved_net numeric(18, 2) not null default 0.00,
    consumed_net numeric(18, 2) not null default 0.00,
    reserved_tax numeric(18, 2) not null default 0.00,
    consumed_tax numeric(18, 2) not null default 0.00,
    usage_status varchar(24) not null default 'UNUSED',
    verify_status varchar(32) not null default 'UNVERIFIED',
    last_verified_at timestamp(6) with time zone,
    owner_user_id varchar(128) not null,
    ownership_scope varchar(24) not null default 'PRIVATE',
    storage_object_id varchar(64),
    file_name varchar(255),
    file_sha256 varchar(64),
    extraction_confidence varchar(16) not null default 'MANUAL',
    extraction_source varchar(64),
    record_status varchar(24) not null default 'ACTIVE',
    remark varchar(500),
    raw_metadata_json text,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_inv_tenant_dedup unique (tenant_id, dedup_key)
);

create index idx_inv_tenant_sha256
    on simpoint_inv_invoices (tenant_id, file_sha256);

create index idx_inv_tenant_owner_created
    on simpoint_inv_invoices (tenant_id, owner_user_id, created_at);

create index idx_inv_tenant_fuzzy
    on simpoint_inv_invoices (tenant_id, issue_date, total_amount, deleted_at);

create table simpoint_inv_invoice_lines (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    invoice_id varchar(64) not null,
    line_no integer not null,
    goods_name varchar(255) not null,
    specification varchar(128),
    unit varchar(32),
    quantity numeric(18, 4),
    unit_price numeric(18, 4),
    tax_class_code varchar(64),
    tax_rate numeric(6, 4) not null default 0.0000,
    deductible_default boolean not null default false,
    line_net numeric(18, 2) not null default 0.00,
    line_tax numeric(18, 2) not null default 0.00,
    line_gross numeric(18, 2) not null default 0.00,
    reserved_gross numeric(18, 2) not null default 0.00,
    consumed_gross numeric(18, 2) not null default 0.00,
    reserved_net numeric(18, 2) not null default 0.00,
    consumed_net numeric(18, 2) not null default 0.00,
    reserved_tax numeric(18, 2) not null default 0.00,
    consumed_tax numeric(18, 2) not null default 0.00,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id),
    constraint uk_inv_line_no unique (invoice_id, line_no)
);

create index idx_inv_lines_tenant_invoice
    on simpoint_inv_invoice_lines (tenant_id, invoice_id);

create table simpoint_inv_allocations (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    invoice_id varchar(64) not null,
    invoice_line_id varchar(64),
    idempotency_key varchar(160) not null,
    command_idempotency_key varchar(128) not null,
    split_mode varchar(24) not null,
    source_app_id varchar(64),
    source_form_id varchar(64),
    source_record_id varchar(128) not null,
    source_detail_row_id varchar(128),
    workflow_instance_id varchar(128),
    claimant_user_id varchar(128) not null,
    expense_subject_code varchar(64),
    budget_ledger_id varchar(64),
    allocated_gross numeric(18, 2) not null,
    allocated_net numeric(18, 2) not null,
    allocated_tax numeric(18, 2) not null,
    tax_deductible boolean not null default false,
    deductible_tax_amount numeric(18, 2) not null,
    budget_basis varchar(32) not null,
    expense_book_amount numeric(18, 2) not null,
    allocation_status varchar(24) not null,
    prior_status varchar(24),
    reason varchar(500),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_inv_alloc_idem unique (tenant_id, idempotency_key)
);

create index idx_inv_alloc_cmd_idem
    on simpoint_inv_allocations (tenant_id, command_idempotency_key);

create index idx_inv_alloc_tenant_record
    on simpoint_inv_allocations (tenant_id, source_record_id);

create index idx_inv_alloc_invoice_status
    on simpoint_inv_allocations (invoice_id, allocation_status);

create table simpoint_inv_allocation_events (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    allocation_id varchar(64) not null,
    invoice_id varchar(64) not null,
    event_type varchar(32) not null,
    actor_user_id varchar(128) not null,
    source_record_id varchar(128),
    workflow_instance_id varchar(128),
    delta_gross numeric(18, 2) not null,
    delta_net numeric(18, 2) not null,
    delta_tax numeric(18, 2) not null,
    before_status varchar(24),
    after_status varchar(24) not null,
    snapshot_json text,
    reason varchar(500),
    created_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_inv_alloc_events_invoice
    on simpoint_inv_allocation_events (invoice_id, created_at);

create index idx_inv_alloc_events_alloc
    on simpoint_inv_allocation_events (allocation_id, created_at);

create table simpoint_inv_share_grants (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    invoice_id varchar(64) not null,
    grant_target_type varchar(24) not null,
    grant_target_id varchar(128) not null,
    grant_target_name varchar(160),
    max_share_gross numeric(18, 2),
    grant_status varchar(16) not null default 'ACTIVE',
    granted_by varchar(128) not null,
    granted_at timestamp(6) with time zone not null,
    revoked_by varchar(128),
    revoked_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_inv_share_active
    on simpoint_inv_share_grants (tenant_id, invoice_id, grant_target_type, grant_target_id, grant_status);

create index idx_inv_share_target
    on simpoint_inv_share_grants (tenant_id, grant_target_type, grant_target_id, grant_status);

create table simpoint_inv_verifications (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    invoice_id varchar(64) not null,
    verify_stage varchar(24) not null,
    provider_id varchar(64),
    provider_code varchar(64) not null,
    provider_type varchar(64) not null,
    verify_status varchar(32) not null,
    provider_status varchar(64),
    sandbox boolean not null default false,
    message varchar(500),
    raw_payload_json text,
    verified_by varchar(128),
    verified_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_inv_verifications_invoice
    on simpoint_inv_verifications (invoice_id, verified_at);

create index idx_inv_verifications_tenant_stage
    on simpoint_inv_verifications (tenant_id, verify_stage);

create table simpoint_inv_providers (
    id varchar(64) not null,
    scope_type varchar(16) not null default 'TENANT',
    tenant_id varchar(64),
    category varchar(24) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    provider_type varchar(64) not null,
    endpoint_url varchar(500),
    app_id varchar(128),
    app_key varchar(256),
    encrypted_secret varchar(1024),
    extra_config_json text,
    timeout_ms integer not null default 8000,
    enabled boolean not null default true,
    default_provider boolean not null default false,
    last_test_status varchar(16),
    last_test_message varchar(500),
    last_tested_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_inv_providers_scope_cat_code
    on simpoint_inv_providers (scope_type, tenant_id, category, code, deleted_at);

create index idx_inv_providers_default
    on simpoint_inv_providers (scope_type, tenant_id, category, enabled, default_provider, deleted_at);

create table simpoint_inv_compliance_rules (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    buyer_match_action varchar(16) not null default 'BLOCK',
    require_verified_action varchar(16) not null default 'WARN',
    allow_sandbox_as_verified boolean not null default true,
    issue_date_max_days integer not null default 180,
    issue_date_action varchar(16) not null default 'WARN',
    cross_year_action varchar(16) not null default 'WARN',
    sensitive_goods_action varchar(16) not null default 'WARN',
    sensitive_goods_keywords_json text,
    require_original_archive_action varchar(16) not null default 'WARN',
    pre_payment_reverify_enabled boolean not null default true,
    pre_payment_reverify_min_amount numeric(18, 2) not null default 5000.00,
    pre_payment_reverify_interval_days integer not null default 7,
    allow_cross_user_share boolean not null default true,
    default_budget_basis varchar(32) not null default 'GROSS',
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_inv_compliance_tenant unique (tenant_id)
);

create table simpoint_inv_risk_alerts (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    invoice_id varchar(64) not null,
    alert_type varchar(32) not null,
    severity varchar(16) not null default 'HIGH',
    status varchar(16) not null default 'OPEN',
    title varchar(200) not null,
    description varchar(1000),
    related_invoice_id varchar(64),
    affected_record_ids_json text,
    affected_allocation_ids_json text,
    resolution_note varchar(1000),
    resolved_by varchar(128),
    resolved_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id)
);

create index idx_inv_risks_tenant_status_created
    on simpoint_inv_risk_alerts (tenant_id, status, created_at);

create index idx_inv_risks_invoice
    on simpoint_inv_risk_alerts (invoice_id, alert_type);
