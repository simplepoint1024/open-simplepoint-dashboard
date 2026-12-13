# DNA 数据接入、联邦查询与运行时治理引擎

**DNA（Data Network & Architecture）** 是 SimplePoint 的企业级数据接入、跨源联邦 SQL、数据资产质量治理与低代码表单物理存储底座，横跨 `simplepoint-plugins/simplepoint-plugin-dna/*` 与 `simplepoint-data/simplepoint-data-calcite` / `simplepoint-data-ownership`。

---

## 一、模块分层与协作架构

```mermaid
flowchart TB
    HTTP["dna-http (@ModuleHttp /dna)<br/>15 个前端工作台页面（14 平台 + 1 租户运行时治理）"]
    JDBC["dna-jdbc-driver<br/>独立 JDBC JAR · TCP/TLS :15432"]

    subgraph Domain["DNA 领域模块"]
        CORE["dna-core (3 表)<br/>驱动类加载器隔离 · 数据源 · 10 方言 + SPI · 元数据工作台"]
        FED["dna-federation (10 表, sameStoreAs=dna-core)<br/>Calcite 1.40 联邦查询 · 视图/策略/模板/审计 · 资产/质量 · 数据模型"]
        RT["dna-runtime (15 表, 事件身份 dna)<br/>物理表生命周期 · 迁移计划 · 主子表/关联/M:N 事务记录引擎"]
    end

    APP["APP 表单引擎 (app-form)"]
    OWN["simplepoint-data-ownership<br/>目标库物理命名空间所有权目录"]
    EXT[("异构外部数据源<br/>PG / MySQL / Oracle / SQLServer / ClickHouse / Dameng / Hive / Presto / Trino")]

    HTTP --> CORE & FED & RT
    JDBC --> FED
    APP <-->|"RPC: dna.form-runtime:1 / dna.owned-record:1<br/>Events: resource.offline / form.storage-removal"| RT
    FED --> CORE
    RT --> CORE & FED & OWN
    CORE --> EXT
```

| 模块 ID | 存储与迁移 | 核心职责与提供契约 |
| --- | --- | --- |
| `dna-core` | `V1`（3 表） | JDBC 驱动制品管理与隔离类加载器、数据源连接池与健康统计、内置/外置方言 SPI、元数据树与 DDL |
| `dna-federation` | `V1`（10 表，`sameStoreAs="dna-core"`） | 虚拟 Catalog/Schema/View、Apache Calcite 1.40 SQL 引擎、查询策略/模板/审计、JDBC 用户授权、数据资产、数据质量规则、平台数据模型 |
| `dna-runtime` | `V1`–`V7`（15 表） | 提供 `dna.form-runtime:1` 与 `dna.owned-record:1`；管理 APP 表单物理模型、Schema 迁移、主子表/关联映射/集合记录读写与物理表清理 |
| `dna-http` | `ownsSchema=false` | 统一挂载 `/dna`（核心与联邦端点兼容 `/dna/*` 与 `/platform/dna/*` 双前缀） |
| `dna-jdbc-driver` | 独立客户端 JAR | 注册 `META-INF/services/java.sql.Driver`（`DnaJdbcDriver`），对接 `:15432` Socket 服务 |

---

## 二、驱动类加载隔离、方言 SPI 与元数据工作台（`dna-core`）

### 2.1 隔离类加载器驱动加载（`DefaultJdbcManagedDataSourceFactory`）
外部异构数据库驱动版本常与平台内置依赖冲突。DNA 为每个受管数据源维护独立的 `ApplicationClassLoader`：
1. `JdbcDriverArtifactManager` 支持通过 URL 下载（`POST /drivers/{id}/download`）或 Multipart 上传驱动 JAR。
2. 实例化数据源时，以该数据源专属 `ApplicationClassLoader` 包装制品 URL，在切换线程上下文类加载器（TCCL）下构建 `HikariDataSource`，注入附加 JDBC `Properties`，并外包 `SimpleDataSource(ClassLoaderAwareDataSource(delegate, classLoader))`，实现驱动级彻底隔离。

### 2.2 10 种内置方言 + 动态外部 SPI 方言
- **10 种内置 `JdbcDatabaseDialect`**：`postgresql`、`mysql`、`oracle`、`sqlserver`、`clickhouse`、`dameng`（达梦）、`hive`（HiveServer2）、`presto`、`trino` 与通用回退 `generic`。
- **外部方言热扩展**：支持通过 URL 或 JAR 上传注册第三方方言包（`/dialects/url`、`/dialects/upload`），由 `JdbcDialectSourceArtifactManager` 通过标准 `ServiceLoader<JdbcDatabaseDialect>` 动态发现。
- **元数据工作台（`/metadata/{dataSourceId}/*`）**：提供树节点惰性展开（`/children`）、表结构与约束查询（`/structure`）、SQL 补全目录（`/completion-catalog`）、分页数据预览（`/preview`）及受权限控制的 DDL（建/删命名空间、表、视图、列、约束）。

---

## 三、Apache Calcite 联邦查询、数据治理与 DNA JDBC（`dna-federation`）

### 3.1 联邦目录与 SQL 控制台
- **联邦编排**：每个启用数据源自动映射为 `DATA_SOURCE` 类型 Catalog；管理员可另建 `VIRTUAL` 虚拟 Catalog，组合多个物理 Schema 与逻辑 SQL View（`FederationCalciteCatalogAssembler`），通过 Apache Calcite `1.40.0` 执行跨数据源 `JOIN`、投影下推与统一 SQL 规划。
- **SQL 控制台（`/federation/sql-console/*`）**：
  - `POST /explain`：查看 Calcite 逻辑与物理执行计划。
  - `POST /query`：只读查询（受 `FederationQueryPolicy` 的 `allowSqlConsole`、`allowCrossSourceJoin`、`maxRows`、`timeoutMs` 约束，禁止写语句，触发 `DNA_INVALID_REQUEST` 拦截）。
  - `POST /execute`：受控写执行，由 **`FederationSqlWriteOwnership`** 强制检查目标物理表所有权，**严禁通过 SQL 控制台越权篡改平台或 APP 受管物理表**。
  - `POST /export`：受配额与策略约束的结果集导出（CSV 等）。
- **查询审计、模板、资产与质量规则**：
  - 所有查询均写入只读审计表 `simpoint_dna_federation_query_audits`。
  - 数据模型（`/platform/dna/models/data-models`）管理可复用查询模型（`DNA_SQL` / `NATIVE_SQL`，乐观 `@Version`）。
  - 数据资产（`DataAsset`）按 `catalogId`/`schemaPattern`/`tablePattern`/标签归类治理。
  - 数据质量规则（`DataQualityRule`）支持 6 类可执行检查：`NOT_NULL`、`UNIQUE`、`RANGE`、`REGEX`、`ROW_COUNT`、`CUSTOM_SQL`（严重度 `INFO` / `WARNING` / `ERROR` / `CRITICAL`），通过 `POST /data-quality/execute` 实测并校验标识符防注入。

### 3.2 独立 DNA JDBC 驱动与 Socket 协议（`:15432`）
外部 BI 工具（如 DBeaver、DataGrip、Java 应用）可通过 `simplepoint-plugin-dna-jdbc-driver` 直连平台联邦视图：

```text
jdbc:simplepoint:dna://<host>:15432?user=<email>&password=<pwd>&catalogCode=<catalog>&tenantId=<tenantId>&ssl=true
```

- **认证安全**：Socket 服务（`FederationJdbcSocketServer`，默认最大 `200` 并发连接、`50` 并发查询、`300s` 空闲超时，支持 PKCS12 TLS）不直接保存或验证密码哈希，而是调用 `identity` 的 `security.credentials` RPC 换取 256-bit 短期不透明句柄，再按 `FederationJdbcConnectionUser` 细粒度校验 `METADATA` / `QUERY` / `EXPLAIN` / `DDL` / `DML` 权限。
- **帧协议**：长度前缀 JSON 帧（单帧上限 `16 MiB`），完整实现 18 条 JDBC 协议命令：`CONNECT`、`PING`、`CATALOGS`、`SCHEMAS`、`TABLE_TYPES`、`TABLES`、`COLUMNS`、`PRIMARY_KEYS`、`INDEX_INFO`、`IMPORTED_KEYS`、`EXPORTED_KEYS`、`TYPE_INFO`、`QUERY`、`EXECUTE_UPDATE`、`EXECUTE_DDL`、`FLUSH_CACHE`、`BATCH`、`CLOSE`。

---

## 四、DNA 表单数据运行时底座（`dna-runtime`）

`dna-runtime` 是 APP 低代码表单引擎的专用物理存储与事务执行引擎，其前端治理界面（`/#/dna/models/runtime`）严格限定为 **`TENANT` 租户作用域**（`PLATFORM` 访问返回 `403`）。

### 4.1 物理模型与迁移状态机
- **当前支持的可执行物理方言**：**PostgreSQL**（`PostgresqlRuntimeSchemaDialect`）与 **MySQL**（`MysqlRuntimeSchemaDialect`）；方言成熟度分级（`DialectSupportTier`）：`SUPPORTED` / `READ_ONLY` / `EXPERIMENTAL`。
- **物理模型状态机**：
  ```mermaid
  stateDiagram-v2
      [*] --> DRAFT
      DRAFT --> VALIDATING
      VALIDATING --> READY
      READY --> MIGRATING
      MIGRATING --> VERIFYING
      VERIFYING --> ACTIVE
      VALIDATING --> FAILED
      MIGRATING --> FAILED
      VERIFYING --> FAILED
      ACTIVE --> RETIRED
  ```
- **迁移操作与风险分层**：
  - 11 种 DDL 原语：`CREATE_TABLE`、`ADD_COLUMN`、`RENAME_COLUMN`、`ALTER_COLUMN`、`DROP_COLUMN`、`CREATE_INDEX`、`DROP_INDEX`、`ADD_FOREIGN_KEY`、`DROP_FOREIGN_KEY`、`COMMENT_TABLE`、`COMMENT_COLUMN`。
  - 3 级风险评估：`SAFE`、`CONDITIONAL`、`DESTRUCTIVE`；每步维护独立状态（`PENDING` → `RUNNING` → `SUCCEEDED`/`SKIPPED`/`FAILED`），支持会话锁、故障 `retry` 与过期锁 `recover`。
  - 所有表操作均须通过 `simpoint_physical_object_owners_v1` 物理所有权校验；表单彻底删除时，通过 `form.storage-removal.requested.v1` 事件驱动留痕清理（`simpoint_dna_form_storage_removals`，单批上限 100 表单 / 2,000 物理模型）。

### 4.2 受管聚合记录引擎（`DnaOwnedRecordService`）
- 表单提交时，APP 仅传入逻辑模型 ID 与稳定字段 ID，物理表名、列名、租户列（`tenant_id`）、审计列、行级/列级权限与公式求值全部由 `dna-runtime` 在服务端解析并参数化下推。
- **原子事务覆盖范围**：
  - **主子表聚合**：同一事务完成父表与多张明细子表的增删改、乐观锁版本递增、公式重算与聚合约束验证。
  - **关联值映射与引用保护**：支持 `observeMapping`、`previewMapped`、`executeMapped`、`snapshotTargets` 与防删引用守卫（`simpoint_dna_relation_guards`，RESTRICT 保护）；`ON_SUBMIT` 关联重检遵循状态迁移语义（仅在记录进入提交条件或引用字段发生变更时重检，已提交记录的非引用字段回写不误报 `RECORD_REFERENCE_CONFLICT`，`ALWAYS` 模式保持每次更新重检）。
  - **M:N 集合边表**：提供 `pageCollection`、`observeCollection`、`executeCollection`、`findCollectionResult` 完整管理多对多关系边表。
  - **幂等创建回执**：通过 `simpoint_dna_record_create_receipts` 保证网络超时重试不会重复插入表单业务记录。
