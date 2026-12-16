-- PostgreSQL baseline owned by mail. Compatible with H2 PostgreSQL mode.

create table simpoint_mail_accounts (
    id varchar(64) not null,
    code varchar(64) not null,
    name varchar(120) not null,
    description varchar(500),
    protocol varchar(16) not null default 'SMTP',
    host varchar(255) not null,
    port integer not null default 587,
    username varchar(255),
    encrypted_password varchar(1024),
    from_address varchar(255) not null,
    from_name varchar(120),
    reply_to varchar(255),
    security_mode varchar(16) not null default 'STARTTLS',
    auth_enabled boolean not null default true,
    connection_timeout_ms integer not null default 10000,
    read_timeout_ms integer not null default 15000,
    write_timeout_ms integer not null default 15000,
    enabled boolean not null default true,
    default_account boolean not null default false,
    daily_limit integer not null default 0,
    extra_properties_json text,
    last_test_status varchar(16),
    last_test_message varchar(500),
    last_tested_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id),
    constraint uk_mail_accounts_code unique (code)
);

create index idx_mail_accounts_enabled_default
    on simpoint_mail_accounts (enabled, default_account, deleted_at);

create table simpoint_mail_templates (
    id varchar(64) not null,
    scope_type varchar(16) not null,
    tenant_id varchar(64),
    code varchar(80) not null,
    name varchar(120) not null,
    category varchar(32) not null default 'CUSTOM',
    description varchar(500),
    subject_template varchar(500) not null,
    html_body_template text,
    text_body_template text,
    content_type varchar(16) not null default 'HTML',
    preferred_account_code varchar(64),
    variables_json text,
    built_in boolean not null default false,
    enabled boolean not null default true,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    created_by varchar(128),
    updated_by varchar(128),
    version bigint,
    primary key (id)
);

create index idx_mail_templates_scope_tenant_code
    on simpoint_mail_templates (scope_type, tenant_id, code, deleted_at);

create index idx_mail_templates_category_enabled
    on simpoint_mail_templates (category, enabled, deleted_at);

create table simpoint_mail_messages (
    id varchar(64) not null,
    scope_type varchar(16) not null,
    tenant_id varchar(64),
    account_id varchar(64),
    account_code varchar(64),
    account_name varchar(120),
    send_source varchar(16) not null,
    trigger_key varchar(100),
    template_code varchar(80),
    from_address varchar(255),
    from_name varchar(120),
    to_recipients_json text not null,
    cc_recipients_json text,
    bcc_recipients_json text,
    reply_to varchar(255),
    subject varchar(500) not null,
    html_body text,
    text_body text,
    content_type varchar(16) not null,
    attachments_json text,
    custom_headers_json text,
    priority varchar(16) not null default 'NORMAL',
    status varchar(16) not null,
    retry_count integer not null default 0,
    provider_message_id varchar(255),
    error_code varchar(64),
    error_message text,
    sent_at timestamp(6) with time zone,
    operator_id varchar(128),
    operator_name varchar(128),
    correlation_id varchar(128),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    version bigint,
    primary key (id)
);

create index idx_mail_messages_scope_tenant_created
    on simpoint_mail_messages (scope_type, tenant_id, created_at);

create index idx_mail_messages_source_status_created
    on simpoint_mail_messages (send_source, status, created_at);

create index idx_mail_messages_account_created
    on simpoint_mail_messages (account_code, created_at);
