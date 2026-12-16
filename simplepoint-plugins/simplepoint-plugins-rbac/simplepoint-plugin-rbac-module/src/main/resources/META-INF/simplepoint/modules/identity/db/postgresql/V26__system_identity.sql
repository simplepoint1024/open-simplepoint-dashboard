-- Dedicated SYSTEM workspace identity role assignments (independent of PLATFORM & tenant roles).

create table simpoint_system_identity (
    user_id varchar(255) not null,
    primary key (user_id)
);

create table simpoint_system_identity_role (
    role_code varchar(255) not null check ((role_code in ('SYSTEM_ADMIN','SRE_OPS','SECURITY_AUDITOR'))),
    user_id varchar(255) not null,
    primary key (user_id, role_code)
);

alter table simpoint_system_identity_role
    add constraint fk_system_identity_role_identity
    foreign key (user_id)
    references simpoint_system_identity (user_id);

alter table simpoint_system_identity
    add constraint fk_system_identity_user
    foreign key (user_id)
    references simpoint_ac_users (id);
