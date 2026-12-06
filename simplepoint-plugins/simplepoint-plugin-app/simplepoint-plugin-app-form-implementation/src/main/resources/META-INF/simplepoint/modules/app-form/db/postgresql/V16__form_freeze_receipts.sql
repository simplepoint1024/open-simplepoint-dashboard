create table simpoint_app_form_freezes (
    tenant_id varchar(64) not null,
    form_id varchar(36) not null,
    draft_revision bigint not null,
    version_number integer not null,
    primary key (tenant_id, form_id, draft_revision),
    foreign key (tenant_id, form_id, version_number)
        references simpoint_app_form_versions (tenant_id, form_id, version_number) on delete cascade
);
