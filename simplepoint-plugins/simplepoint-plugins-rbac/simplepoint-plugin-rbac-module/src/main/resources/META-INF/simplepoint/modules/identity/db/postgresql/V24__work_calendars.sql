-- Platform and tenant work calendars for deterministic workday and holiday calculations.
create table simpoint_saas_work_calendars (
    id varchar(255) not null,
    tenant_id varchar(64),
    code varchar(64) not null,
    name varchar(128) not null,
    weekend_days varchar(64) not null default 'SATURDAY,SUNDAY',
    description varchar(512),
    built_in boolean not null default false,
    enabled boolean not null default true,
    sort integer default 0,
    created_at timestamp(6) with time zone,
    created_by varchar(255),
    updated_at timestamp(6) with time zone,
    updated_by varchar(255),
    deleted_at timestamp(6) with time zone,
    create_org_dept_id varchar(255),
    primary key (id)
);

create unique index uk_simpoint_saas_work_calendars_scope_code
    on simpoint_saas_work_calendars (coalesce(tenant_id, ''), upper(code))
    where deleted_at is null;

create index idx_simpoint_saas_work_calendars_tenant
    on simpoint_saas_work_calendars (tenant_id)
    where deleted_at is null;

create table simpoint_saas_work_calendar_days (
    id varchar(255) not null,
    calendar_id varchar(255) not null,
    calendar_date date not null,
    day_type varchar(16) not null,
    name varchar(128) not null,
    remark varchar(255),
    created_at timestamp(6) with time zone,
    created_by varchar(255),
    updated_at timestamp(6) with time zone,
    updated_by varchar(255),
    deleted_at timestamp(6) with time zone,
    create_org_dept_id varchar(255),
    primary key (id)
);

create unique index uk_simpoint_saas_work_calendar_days_cal_date
    on simpoint_saas_work_calendar_days (calendar_id, calendar_date)
    where deleted_at is null;

create index idx_simpoint_saas_work_calendar_days_cal_year
    on simpoint_saas_work_calendar_days (calendar_id, calendar_date);

-- Built-in platform templates: STANDARD (Mon-Fri) and CN_LEGAL (2026 China statutory holidays & make-up workdays).
insert into simpoint_saas_work_calendars (
    id, tenant_id, code, name, weekend_days, description, built_in, enabled, sort,
    created_at, created_by, updated_at, updated_by
) values
    ('00000000-0000-4000-8000-00000000c001', null, 'STANDARD', '标准双休工作日历', 'SATURDAY,SUNDAY',
     '平台内置标准周一至周五工作日历（不含法定节假日调休）', true, true, 0,
     current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8000-00000000c002', null, 'CN_LEGAL', '中国法定工作日历', 'SATURDAY,SUNDAY',
     '平台内置中国法定节假日与调休补班工作日历（预置 2026 年国家法定节假日安排，支持按年维护与组织级覆盖）', true, true, 1,
     current_timestamp, 'system', current_timestamp, 'system')
on conflict (id) do nothing;

insert into simpoint_saas_work_calendar_days (
    id, calendar_id, calendar_date, day_type, name, remark,
    created_at, created_by, updated_at, updated_by
) values
    ('00000000-0000-4000-8001-202601010001', '00000000-0000-4000-8000-00000000c002', date '2026-01-01', 'HOLIDAY', '元旦', '2026年元旦放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202601020001', '00000000-0000-4000-8000-00000000c002', date '2026-01-02', 'HOLIDAY', '元旦', '2026年元旦放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202601030001', '00000000-0000-4000-8000-00000000c002', date '2026-01-03', 'HOLIDAY', '元旦', '2026年元旦放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202601040001', '00000000-0000-4000-8000-00000000c002', date '2026-01-04', 'WORKDAY', '元旦调休补班', '周日调休上班', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602140001', '00000000-0000-4000-8000-00000000c002', date '2026-02-14', 'WORKDAY', '春节调休补班', '周六调休上班', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602150001', '00000000-0000-4000-8000-00000000c002', date '2026-02-15', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602160001', '00000000-0000-4000-8000-00000000c002', date '2026-02-16', 'HOLIDAY', '春节', '2026年春节放假（除夕）', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602170001', '00000000-0000-4000-8000-00000000c002', date '2026-02-17', 'HOLIDAY', '春节', '2026年春节放假（初一）', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602180001', '00000000-0000-4000-8000-00000000c002', date '2026-02-18', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602190001', '00000000-0000-4000-8000-00000000c002', date '2026-02-19', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602200001', '00000000-0000-4000-8000-00000000c002', date '2026-02-20', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602210001', '00000000-0000-4000-8000-00000000c002', date '2026-02-21', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602220001', '00000000-0000-4000-8000-00000000c002', date '2026-02-22', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602230001', '00000000-0000-4000-8000-00000000c002', date '2026-02-23', 'HOLIDAY', '春节', '2026年春节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202602280001', '00000000-0000-4000-8000-00000000c002', date '2026-02-28', 'WORKDAY', '春节调休补班', '周六调休上班', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202604040001', '00000000-0000-4000-8000-00000000c002', date '2026-04-04', 'HOLIDAY', '清明节', '2026年清明节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202604050001', '00000000-0000-4000-8000-00000000c002', date '2026-04-05', 'HOLIDAY', '清明节', '2026年清明节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202604060001', '00000000-0000-4000-8000-00000000c002', date '2026-04-06', 'HOLIDAY', '清明节', '2026年清明节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605010001', '00000000-0000-4000-8000-00000000c002', date '2026-05-01', 'HOLIDAY', '劳动节', '2026年劳动节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605020001', '00000000-0000-4000-8000-00000000c002', date '2026-05-02', 'HOLIDAY', '劳动节', '2026年劳动节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605030001', '00000000-0000-4000-8000-00000000c002', date '2026-05-03', 'HOLIDAY', '劳动节', '2026年劳动节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605040001', '00000000-0000-4000-8000-00000000c002', date '2026-05-04', 'HOLIDAY', '劳动节', '2026年劳动节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605050001', '00000000-0000-4000-8000-00000000c002', date '2026-05-05', 'HOLIDAY', '劳动节', '2026年劳动节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202605090001', '00000000-0000-4000-8000-00000000c002', date '2026-05-09', 'WORKDAY', '劳动节调休补班', '周六调休上班', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202606190001', '00000000-0000-4000-8000-00000000c002', date '2026-06-19', 'HOLIDAY', '端午节', '2026年端午节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202606200001', '00000000-0000-4000-8000-00000000c002', date '2026-06-20', 'HOLIDAY', '端午节', '2026年端午节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202606210001', '00000000-0000-4000-8000-00000000c002', date '2026-06-21', 'HOLIDAY', '端午节', '2026年端午节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202609200001', '00000000-0000-4000-8000-00000000c002', date '2026-09-20', 'WORKDAY', '国庆调休补班', '周日调休上班', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202609250001', '00000000-0000-4000-8000-00000000c002', date '2026-09-25', 'HOLIDAY', '中秋节', '2026年中秋节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202609260001', '00000000-0000-4000-8000-00000000c002', date '2026-09-26', 'HOLIDAY', '中秋节', '2026年中秋节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202609270001', '00000000-0000-4000-8000-00000000c002', date '2026-09-27', 'HOLIDAY', '中秋节', '2026年中秋节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610010001', '00000000-0000-4000-8000-00000000c002', date '2026-10-01', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610020001', '00000000-0000-4000-8000-00000000c002', date '2026-10-02', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610030001', '00000000-0000-4000-8000-00000000c002', date '2026-10-03', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610040001', '00000000-0000-4000-8000-00000000c002', date '2026-10-04', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610050001', '00000000-0000-4000-8000-00000000c002', date '2026-10-05', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610060001', '00000000-0000-4000-8000-00000000c002', date '2026-10-06', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610070001', '00000000-0000-4000-8000-00000000c002', date '2026-10-07', 'HOLIDAY', '国庆节', '2026年国庆节放假', current_timestamp, 'system', current_timestamp, 'system'),
    ('00000000-0000-4000-8001-202610100001', '00000000-0000-4000-8000-00000000c002', date '2026-10-10', 'WORKDAY', '国庆调休补班', '周六调休上班', current_timestamp, 'system', current_timestamp, 'system')
on conflict (id) do nothing;
