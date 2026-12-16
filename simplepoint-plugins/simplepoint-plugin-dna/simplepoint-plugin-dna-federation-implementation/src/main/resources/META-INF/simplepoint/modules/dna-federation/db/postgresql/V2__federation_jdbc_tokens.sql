-- Personal JDBC access tokens for external BI/IDE/service connections without sharing human passwords.
create table if not exists simpoint_dna_federation_jdbc_tokens (
    id varchar(255) not null,
    user_id varchar(64) not null,
    user_display_name varchar(128),
    token_name varchar(128) not null,
    token_prefix varchar(32) not null,
    token_hash varchar(128) not null unique,
    catalog_code varchar(128),
    tenant_id varchar(64),
    read_only boolean default true,
    enabled boolean default true,
    expires_at timestamp(6) with time zone,
    last_used_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone,
    updated_at timestamp(6) with time zone,
    deleted_at timestamp(6) with time zone,
    created_by varchar(255),
    updated_by varchar(255),
    create_org_dept_id varchar(255),
    primary key (id)
);

create index if not exists idx_dna_jdbc_tokens_user_id on simpoint_dna_federation_jdbc_tokens (user_id);
