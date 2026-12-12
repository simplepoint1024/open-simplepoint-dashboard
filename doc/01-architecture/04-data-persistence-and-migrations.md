# 数据持久化、多库存储绑定与离线迁移体系

本文档系统阐述 SimplePoint 的数据层基础抽象、模块化多库隔离（`@EnableModulePersistence`）、声明式离线迁移（`@ModuleMigrations`）、物理命名空间所有权协议（`simplepoint-data-ownership`）以及全平台核心数据表全景。

---

## 一、实体基类、软删除与统一仓储查询

### 1.1 实体与审计基类（`simplepoint-core`）
- **`BaseEntityImpl<I>`**：
  - 主键采用 `@UuidStringGenerator` 生成字符串 UUID。
  - 标准系统审计字段：`createdBy`、`updatedBy`、`createdAt`、`updatedAt`、`deletedAt`、`createOrgDeptId`，由 JPA 回调与 `BaseServiceImpl` 在服务端自动填充，**严禁业务载荷写入或伪造 `deletedAt`**。
  - 软删除机制：`@SQLDelete` / `@SQLDeleteAll` 将删除转化为 `SET deleted_at = CURRENT_TIMESTAMP`，配合 Hibernate `@Filter(name = "softDeleteFilter", condition = "deleted_at IS NULL")` 透明过滤。
- **`TenantBaseEntityImpl<I>`**：
  - 继承 `BaseEntityImpl`，新增不可变非空列 `tenant_id`（`updatable = false, nullable = false`）与 Hibernate `@Filter(name = "tenantFilter", condition = "tenant_id = :tenantId")`。
  - 仓储层执行查询前由 `BaseRepositoryImpl.enableTenantFilter()` 自动绑定当前授权上下文的 `X-Tenant-Id`（缺失则直接拒绝；平台级管理员在受控跨租户场景需显式边界）。

### 1.2 分页、排序与结构化查询协议（`simplepoint-data-jpa`）
- **统一分页契约（`TablePagination`）**：标准页大小 **`50 / 100 / 200 / 500`**，默认 `50`，硬上限 `500`；前后端 Schema 与服务端执行严格对齐。
- **稳定排序**：默认按 `createdAt DESC`（由 `DefaultTableOrder` 声明，序号类模型保持其显式 `sort` 字段），最多接受 3 个用户排序字段，统一使用 `CASE WHEN path IS NULL THEN 1 ELSE 0 END` 实现 `NULLS LAST`，并强制追加主键 `id` 作为稳定决胜列，杜绝跨页漂移。
- **结构化查询（`$query` — `QueryDocument` v1）**：
  - 有界 JSON AST：最大长度 `8,192` 字符、最多 `32` 节点、最大嵌套深度 `4`、数组条件（`in`/`not:in`）最多 `100` 项，严格检测重复键并以 `BigDecimal` 解析浮点数防精度丢失。
  - 支持 `and`、`or`、`not`、`exists`（1 层关联存在性）及标量/区间操作符。
  - **字段安全防推理**：`QueryCapabilities` 在构造 Criteria 前剔除并拒绝针对 `HIDDEN` / `MASKED` 字段、关联对象或集合字段的筛选与排序，防止通过过滤条件侧信道推理敏感值。
  - **行级数据权限合取**：`DataScopePredicates` 将行级数据权限（含 `EXPRESSION` AST）编译为 Criteria `Predicate`，与服务端固定范围条件（`limitScoped`、`limitMemberships` 等）在用户过滤树外层以 `AND` 严格合取，并同时作用于列表查询与 `count` 查询。

---

## 二、模块化多库存储隔离（`@EnableModulePersistence`）

模块化宿主（如 `simplepoint-service-standalone` 或混合编排宿主）使用 `@EnableModulePersistence` 接管数据层装配，**显式排除** Spring Boot 默认的全局 `DataJpaRepositoriesAutoConfiguration` 与 `HibernateJpaAutoConfiguration`：

```mermaid
flowchart LR
    Plan["ModulePlan<br/>已选 @PlatformModule 集合"] --> Bind["ModuleStorageBindings<br/>simplepoint.persistence.modules.<id>=<store>"]
    Bind --> GroupA["存储组 A（例如 main）<br/>独立 EntityManagerFactory<br/>独立 TransactionManager<br/>独立 JdbcTemplate & Repositories"]
    Bind --> GroupB["存储组 B（例如 dna / ai）<br/>独立 EntityManagerFactory<br/>独立 TransactionManager<br/>独立 JdbcTemplate & Repositories"]
    Bind --> MigPlan["ModuleMigrationPlan<br/>按存储组生成离线迁移计划"]
    Bind --> EvtStore["ModuleEventRuntime<br/>事件 Outbox/Inbox 绑定同库事务"]
```

核心不变量：
1. **协同存储传播**：模块若通过 `@ModulePersistence(sameStoreAs = "identity")` 声明强制共库（如 `storage` → `identity`、`dna-federation` → `dna-core`、`ai-knowledge` → `ai-core`、`ai-mcp` → `ai-runtime`、`ai-catalog` → `ai-mcp`），组合内核自动传递计算存储组闭包，确保跨模块本地事务不分裂。
2. **禁止隐式数据源选择**：模块必须通过构造器/配置工厂注入自有存储组资源，禁止使用无限定 `@PersistenceContext` / `@PersistenceUnit`、宿主主 DataSource 或全局查找；校验禁止不同存储组别名为同一 DataSource。
3. **运行时只校验不建表**：所有模块化持久化单元默认 `spring.jpa.hibernate.ddl-auto=validate`，运行时严禁执行建表 DDL。

---

## 三、声明式离线迁移体系（`@ModuleMigrations`）

### 3.1 元数据与执行器严格双模块隔离
- **`simplepoint-data-migrations-api`**（纯 JDK 21）：仅包含 `@ModuleMigrations`、`@ModuleSharedSchemas`、`ModuleMigrationPlan` 与 `ModuleMigrationContributor` SPI。零数据库访问、零 Spring、零 Flyway。
- **`simplepoint-data-migrations`**（含 Flyway `11.14.1`）：包含 `ModuleMigrationEngine` 与 `ModuleSchemaAdoption`，**仅允许由离线安装器 `simplepoint-platform-installation-host` 引入**，`verifyModuleBoundaries` 在编译与 CI 阶段严格拦截任何业务服务传递引入 Flyway。

### 3.2 模块迁移清单与历史表规范
每个拥有数据库的模块在 `META-INF/simplepoint/modules/<module-id>/db/manifest.properties` 中精确声明：
- `tables`：本模块拥有的全部物理表名（拒绝未声明表或跨模块重复声明）
- `dialects`：支持的数据库方言集合（`postgresql`、`h2`）
- `migrations`：严格递增不可变脚本列表，命名匹配 `V[1-9][0-9]*(?:_[0-9]+)*__[a-z][a-z0-9_]*\.sql`（位于 `db/<dialect>/` 下）

核心安全机制：
- **逻辑模块历史表**：每个逻辑模块使用独立 Flyway 历史表 **`sp_migration_<SHA256(module-id)前32位十六进制>`**，迁移状态随逻辑模块走，彻底解耦物理服务名与分合库形态。
- **共享基础设施贡献器（SPI）**：通过 `META-INF/services/org.simplepoint.data.migration.ModuleMigrationContributor` 按目标物理库自动去重注入：
  - `platform-events`（`sp_event_jobs_v1`、`sp_event_replays_v1`、`sp_event_quarantine_v1`）
  - `flowable-process`（Flowable 8.0.0 全部 45 张官方表，保留上游出处与校验和）
- **前置全面预检（Preflight）**：`migrate()` 执行任何 SQL 前先检查全部存储与模块，拒绝：计划不完整、存储别名冲突、校验和漂移、不支持的未来版本、以及**存在未纳管的既有自有表**（`LEGACY_SCHEMA_ADOPTION_REQUIRED`）。
- **零基线 vs 老库纳管**：
  - 空白模块接入共享非空库时，Flyway 以基线版本 `0` 初始化历史表，确保 **`V1` 起的全部脚本无一跳过**。
  - 已有历史表但无模块化迁移历史的存量 PostgreSQL 库，必须通过离线安装器执行两步审阅纳管（`schema-review` → `schema-adopt`），对比纯净参照库结构并写入 `sp_schema_adoptions_v1`（含脚本/结构/证据 SHA-256 校验和）。禁用 `clean`、禁用自动 `repair`、禁用 `outOfOrder`。

---

## 四、全平台核心数据表全景（24 个归属方，~185+ 张表）

| 归属模块 / 贡献方 | 迁移版本 | 表数量 | 核心物理表清单 |
| --- | --- | ---: | --- |
| `identity` | `V1`–`V25` | 49 | `simpoint_ac_{users,user_preferences,roles,user_role_rel,resources,resource_ancestors_rel,role_resource_grants,role_scope_binding,data_scope,data_scope_dept,field_scope,field_scope_entry,permission_automation_ledger,micro_modules,micro_services,route_domains}`；`simpoint_platform_{identity,identity_role,security_state,security_audit,step_up}`；`simpoint_resource_{catalog_revision,registration_deployments,registration_operations}`；`simpoint_saas_{tenants,tenant_user_rel,organizations,applications,application_resource_rel,packages,package_application_rel,tenant_package_rel,tenant_resources,tenant_resource_setup,tenant_package_instances,tenant_package_instance_resources,tenant_resource_entitlements,tenant_resource_credits,dictionaries,dictionary_items,work_calendars,work_calendar_days}`；`simpoint_dictionary_*`；`simpoint_identity_member_label_*`；`simpoint_managed_app_retirements` |
| `oidc` | `V1`–`V3` | 5 | `simpoint_ac_oauth2_{client,authorization,consent}`、`simpoint_ac_external_identity_{provider,link}` |
| `i18n` | `V1` | 6 | `simpoint_i18n_{languages,namespaces,messages,countries,regions,timezones}` |
| `storage` | `V1` | 3 | `simpoint_storage_{provider_configs,objects,tenant_quotas}` |
| `notification` | `V1` | 2 | `simpoint_system_notifications`、`simpoint_notification_receipts` |
| `personal` | `V1`–`V3` | 5 | `simpoint_personal_{items,item_events,todos,messages,workflow_message_fences}` |
| `audit-logging` | `V1` | 3 | `simpoint_aud_{login_logs,error_logs,resource_grant_logs}` |
| `audit-rate-limit` | `V1` | 2 | `simpoint_aud_{service,endpoint}_rate_limit_rules` |
| `dna-core` | `V1` | 3 | `simpoint_dna_jdbc_{data_sources,dialect_sources,drivers}` |
| `dna-federation` | `V1` | 10 | `simpoint_dna_{data_assets,data_quality_rules,data_models}`、`simpoint_dna_federation_{catalogs,schemas,views,jdbc_users,query_policies,query_templates,query_audits}` |
| `dna-runtime` | `V1`–`V7` | 15 | `simpoint_dna_physical_{models,model_versions,bindings}`、`simpoint_dna_schema_{migrations,migration_steps}`、`simpoint_dna_{runtime_audit_events,model_resource_bindings,record_create_receipts,resource_projections,relation_catalogs,relation_definitions,relation_guards,ownership_adoptions,retired_cleanup_evidence,form_storage_removals}` |
| `app-form` | `V1`–`V16` | 20 | `simpoint_app_{definitions,pages,forms,form_drafts,form_versions,form_publications,form_page_bindings,form_release_keys,form_policy_publications,form_submissions,resource_offline,removed_submissions,form_removals,catalog_removals,form_approval_executions,form_execution_rules,form_event_subscriptions,form_event_deliveries,external_form_inputs,form_freezes}` |
| `workflow` | `V1`–`V7` | 17 | `simpoint_workflow_{definitions,definition_versions,instances,instance_watchers,notification_outbox,actions,engine_signals,operation_receipts,business_links,form_bindings,member_label_state,member_label_labels/labels,member_label_refresh,personal_archive,history_removals,history_removal_batches,submission_requests}` |
| `flowable-process`（SPI） | `V1` | 45 | 39 张 `act_*` + 6 张 `flw_*` Flowable 8.0.0 原生表 |
| `scheduler` | `V1` | 3 | `sp_scheduler_tasks`、`sp_scheduler_job_definitions`、`sp_scheduler_job_executions` |
| `ai-core` | `V1` | 5 | `simpoint_ai_{providers,models,api_keys,gateway_resources,invocations}` |
| `ai-knowledge` | `V1` | 4 | `simpoint_ai_knowledge_{bases,documents,chunks,index_jobs}` |
| `ai-runtime` | `V1` | 8 | `simpoint_ai_runtime_{nodes,pools,workloads,leases,secrets,mcp_profiles,mcp_revisions,mcp_descriptors}` |
| `ai-mcp` | `V1` | 7 | `simpoint_ai_mcp_{servers,capability_snapshots,oauth_authorizations,provider_connections,publications,tasks,tool_invocations}` |
| `ai-catalog` | `V1` | 2 | `simpoint_ai_catalog_{entries,sync_states}` |
| `bootstrap-registry` | `V1`–`V2` | 3 | `simpoint_platform_contribution`、`simpoint_bootstrap_registry_revision`、`simpoint_bootstrap_legacy_transfers` |
| `platform-events`（SPI） | `V1` | 3 | `sp_event_jobs_v1`、`sp_event_replays_v1`、`sp_event_quarantine_v1` |
| `installation-journal` | `V1` | 4 | `simpoint_installation_{targets,operations,steps,attempts}` |
| `schema-adoption` | — | 1 | `sp_schema_adoptions_v1` |

---

## 五、物理命名空间所有权与离线安装器 CLI

### 5.1 物理命名空间所有权（`simplepoint-data-ownership`）
面向 DNA 表单引擎在目标 PostgreSQL / MySQL 库动态创建物理业务表的场景，平台在目标命名空间安装目录表 **`simpoint_physical_object_owners_v1`**（附带注释标记 `simplepoint-physical-ownership:v1:<namespace-UUID>`）：
- 通过原生会话锁（`NamespaceSessionLock`）与非包装 JDBC 驱动检验（`PgConnection` / Connector/J `ConnectionImpl`）防止多实例竞态或误操作非受管业务表。
- MySQL 环境额外校验 `TRIGGER` 元数据权限证明（`MysqlTriggerMetadataAccess`），确保任何未登记对象不会被联邦 SQL 或表单 DDL 越权修改或删除。

### 5.2 离线统一安装器（`simplepoint-platform-installation-host`）
所有特权变更（Schema 迁移、老库纳管、客户端凭证预置、RabbitMQ 拓扑与 ACL 预置、租户权益迁移、物理所有权安装与旧写端退出验证）均由无 HTTP/RPC 端口的独立 CLI 工具完成，配置文件须满足私有权限（`0600`、非符号链接）且绑定发行包 JAR SHA-256 指纹：

```bash
./gradlew :simplepoint-platform:simplepoint-platform-installation-host:installDist
```

核心命令簇（全部高危写操作强制采用 **`*-review` 生成审阅指纹 → 人工复核 → 执行** 两步确认）：

| 命令簇 | 用途 |
| --- | --- |
| `plan` / `migrate` / `verify` | 预览、执行并验证全模块 Flyway 离线迁移（记录在 `simpoint_installation_*` 账本） |
| `provision-review` / `provision` | 按部署计划预置逐模块 OAuth2 客户端身份、资源目录及字典注册权限 |
| `broker-review` / `broker` | 预置 RabbitMQ 交换机、Quorum 队列、绑定、独立账号与最小权限 ACL |
| `schema-review` / `schema-adopt` | 存量 PostgreSQL 数据库的模块化 Schema 纳管（对照纯净基线结构） |
| `legacy-review` / `legacy-adopt` | 将旧服务名下的 Bootstrap 与字典贡献状态迁移至逻辑模块身份 `module/{id}` |
| `tenants-review` / `tenants-adopt` | 老租户资源目录与套餐权益账本批量纳管（单批上限 `10,000` 租户） |
| `ownership-*`（`review` / `install` / `verify` / `inventory-*` / `target-*` / `schema-*` / `cleanup-*` / `adoption-*`） | 目标业务库物理所有权目录安装、存量动态表盘点纳管、废弃表清理及旧写端（Docker/systemd）退出核验 |
