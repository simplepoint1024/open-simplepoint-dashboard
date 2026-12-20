-- PostgreSQL incremental migration v2 owned by invoice. Compatible with H2 PostgreSQL mode.
-- Adds tenant-scoped deduplicated original invoice file storage and enriches allocation
-- traceability with source page, human-readable bill number, title, and claimant display name.

create table if not exists simpoint_inv_files (
    id varchar(64) not null,
    tenant_id varchar(64) not null,
    file_sha256 varchar(64) not null,
    file_name varchar(255),
    content_type varchar(128) not null,
    file_size bigint not null,
    content_bytes bytea not null,
    created_at timestamp(6) with time zone not null,
    created_by varchar(128),
    primary key (id),
    constraint uk_inv_file_tenant_sha256 unique (tenant_id, file_sha256)
);

alter table simpoint_inv_allocations add column if not exists source_page_id varchar(64);
alter table simpoint_inv_allocations add column if not exists source_bill_no varchar(128);
alter table simpoint_inv_allocations add column if not exists source_title varchar(255);
alter table simpoint_inv_allocations add column if not exists claimant_display_name varchar(160);

create index if not exists idx_inv_alloc_tenant_bill_no
    on simpoint_inv_allocations (tenant_id, source_bill_no);
