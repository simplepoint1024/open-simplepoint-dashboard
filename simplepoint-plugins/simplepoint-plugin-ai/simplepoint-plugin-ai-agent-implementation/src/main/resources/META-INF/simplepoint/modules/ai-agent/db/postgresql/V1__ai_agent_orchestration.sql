-- PostgreSQL baseline owned by ai-agent (co-stored with ai-core). Compatible with H2 PostgreSQL mode.

create table simpoint_ai_tool_definitions (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    code varchar(96) not null,
    name varchar(160) not null,
    description varchar(1000),
    source_type varchar(32) not null default 'HTTP',
    category varchar(32) not null default 'CUSTOM',
    risk_level varchar(24) not null default 'READ',
    confirmation_policy varchar(24) not null default 'HITL_CONFIRM',
    input_schema_json text,
    execution_config_json text,
    required_authority varchar(128),
    timeout_seconds integer not null default 30,
    enabled boolean not null default true,
    builtin boolean not null default false,
    created_by varchar(128),
    created_by_name varchar(160),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_ai_tool_scope_code
    on simpoint_ai_tool_definitions (scope_type, tenant_id, code, deleted_at);

create table simpoint_ai_skill_definitions (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    code varchar(96) not null,
    name varchar(160) not null,
    description varchar(1000),
    category varchar(32) not null default 'CUSTOM',
    skill_version varchar(32) not null default '1.0.0',
    status varchar(24) not null default 'PUBLISHED',
    trigger_hints_json text,
    instructions_markdown text not null,
    bound_tool_codes_json text,
    bound_kb_ids_json text,
    input_schema_json text,
    output_schema_json text,
    tags_json text,
    builtin boolean not null default false,
    enabled boolean not null default true,
    created_by varchar(128),
    created_by_name varchar(160),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_ai_skill_scope_code
    on simpoint_ai_skill_definitions (scope_type, tenant_id, code, deleted_at);

create table simpoint_ai_agent_definitions (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    code varchar(96) not null,
    name varchar(160) not null,
    avatar_icon varchar(64),
    description varchar(1000),
    category varchar(32) not null default 'GENERAL',
    system_prompt text not null,
    default_model_id varchar(64),
    allowed_model_ids_json text,
    allow_user_model_switch boolean not null default true,
    default_thinking_effort varchar(16) not null default 'MEDIUM',
    allowed_thinking_efforts_json text,
    allow_user_thinking_switch boolean not null default true,
    temperature double precision,
    max_output_tokens integer,
    max_tool_steps integer not null default 8,
    skill_codes_json text,
    tool_codes_json text,
    auto_execute_tool_codes_json text,
    knowledge_base_ids_json text,
    memory_enabled boolean not null default true,
    publish_to_global_copilot boolean not null default true,
    publish_to_portal_widget boolean not null default true,
    publish_to_api boolean not null default true,
    welcome_message varchar(500),
    suggested_prompts_json text,
    status varchar(24) not null default 'PUBLISHED',
    builtin boolean not null default false,
    enabled boolean not null default true,
    created_by varchar(128),
    created_by_name varchar(160),
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    version bigint,
    primary key (id)
);

create index idx_ai_agent_scope_code
    on simpoint_ai_agent_definitions (scope_type, tenant_id, code, deleted_at);

create table simpoint_ai_conversations (
    id varchar(64) not null,
    scope_type varchar(24) not null default 'TENANT',
    tenant_id varchar(64),
    user_id varchar(128) not null,
    user_name varchar(160),
    agent_id varchar(64) not null,
    agent_code varchar(96) not null,
    agent_name varchar(160) not null,
    title varchar(240) not null,
    selected_model_id varchar(64),
    thinking_effort varchar(16),
    page_context_json text,
    message_count integer not null default 0,
    total_input_tokens bigint not null default 0,
    total_output_tokens bigint not null default 0,
    last_message_at timestamp(6) with time zone not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    deleted_at timestamp(6) with time zone,
    primary key (id)
);

create index idx_ai_conv_owner
    on simpoint_ai_conversations (scope_type, tenant_id, user_id, last_message_at);

create table simpoint_ai_conversation_messages (
    id varchar(64) not null,
    conversation_id varchar(64) not null,
    role varchar(24) not null,
    content text,
    reasoning_content text,
    model_id varchar(128),
    thinking_effort varchar(16),
    tool_traces_json text,
    citations_json text,
    client_actions_json text,
    pending_action_id varchar(64),
    input_tokens integer,
    output_tokens integer,
    duration_millis bigint,
    created_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_ai_msg_conv
    on simpoint_ai_conversation_messages (conversation_id, created_at);

create table simpoint_ai_pending_actions (
    id varchar(64) not null,
    conversation_id varchar(64) not null,
    message_id varchar(64),
    agent_id varchar(64) not null,
    user_id varchar(128) not null,
    tenant_id varchar(64),
    tool_code varchar(96) not null,
    tool_name varchar(160) not null,
    risk_level varchar(24) not null,
    arguments_json text not null,
    preview_summary varchar(1000),
    status varchar(24) not null default 'PENDING',
    result_json text,
    decided_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_ai_action_conv
    on simpoint_ai_pending_actions (conversation_id, status);

create table simpoint_ai_user_memories (
    id varchar(64) not null,
    tenant_id varchar(64),
    user_id varchar(128) not null,
    agent_id varchar(64),
    memory_key varchar(120) not null,
    memory_value varchar(1000) not null,
    created_at timestamp(6) with time zone not null,
    updated_at timestamp(6) with time zone not null,
    primary key (id)
);

create index idx_ai_mem_owner
    on simpoint_ai_user_memories (tenant_id, user_id, agent_id);
