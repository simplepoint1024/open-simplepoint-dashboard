-- Durable idempotency and audit ledger for automated tenant membership and role mutations.
create table simpoint_ac_permission_automation_ledger (
    operation_id varchar(128) not null,
    tenant_id varchar(64) not null,
    operation varchar(40) not null,
    target_user_id varchar(64) not null,
    request_fingerprint varchar(64) not null,
    status varchar(24) not null,
    membership_created boolean not null default false,
    membership_removed boolean not null default false,
    organization_updated boolean not null default false,
    organization_id varchar(64),
    before_role_ids_json text not null,
    granted_role_ids_json text not null,
    revoked_role_ids_json text not null,
    after_role_ids_json text not null,
    actor_id varchar(64),
    source_module varchar(64),
    source_json text,
    completed_at timestamp(6) with time zone not null,
    primary key (operation_id)
);

create index idx_simpoint_ac_perm_auto_tenant_user
    on simpoint_ac_permission_automation_ledger (tenant_id, target_user_id, completed_at desc);

create index idx_simpoint_ac_perm_auto_tenant_time
    on simpoint_ac_permission_automation_ledger (tenant_id, completed_at desc);
