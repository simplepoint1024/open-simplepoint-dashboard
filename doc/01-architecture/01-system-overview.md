# 系统总体架构与技术栈全景

本文档从宏观架构、模块分层、核心技术栈基线与工程边界约束四个维度，系统性说明 `open-simplepoint-dashboard` 的整体设计。

---

## 一、平台定位与核心设计原则

`open-simplepoint-dashboard` 并非传统单体后台模板，而是一个面向企业级多租户平台的 **“模块化内核 + 可组合业务引擎”** 全栈基座，遵循以下六项架构原则：

1. **一份实现，多态部署**：领域逻辑与部署宿主解耦，同一套 `@PlatformModule` 业务实现无需复制代码即可运行在 **单机聚合（Standalone）、微服务分布式、混合编排** 三种形态下。
2. **显式声明替代隐式扫描**：模块化宿主通过 `@EnablePlatformModules` 显式装配目标模块，拒绝全局包扫描、拒绝按类路径顺序盲选 Provider、拒绝运行时自动 DDL。
3. **安全与多租户纵深防御**：认证、授权上下文解析、资源受众校验、行级数据权限（`DataScope`）与列级字段权限（`FieldScope`）全部由服务端强制执行，前端显隐绝不作为授权边界。
4. **跨领域解耦与可靠异步**：强一致领域操作通过有界契约的 `@RemoteContract` 同步调用（本地调用同样走虚拟线程隔离与 OAuth2 鉴权）；跨服务最终一致与生命周期协同统一走 JDBC Outbox/Inbox + RabbitMQ 可靠事件总线。
5. **前后端契约一致**：服务端 `/schema`、i18n 语言包、ANTLR4 公式文法、RE2 正则校验、分页上限（50/100/200/500）与表单组件契约均以前后端共享或自动化校验方式保持强一致。
6. **高危负载零信任隔离**：AI 外部工具（MCP Server）运行在独立 Go OCI 容器沙箱节点，强制镜像签名/SBOM/漏洞准入、只读根文件系统、Seccomp/AppArmor 与出站域名代理。

---

## 二、总体分层架构图

```mermaid
flowchart TB
    subgraph L1["接入与展现层（Presentation & Edge）"]
        Browser["浏览器 SPA（simplepoint-react）<br/>Host 壳 + 7 微前端 Remote（64 暴露页）"]
        OpenApi["兼容模型 API 客户端<br/>OpenAI / Anthropic (/v1)"]
        McpClient["外部 MCP 客户端<br/>Streamable HTTP (/mcp)"]
        JdbcClient["BI / SQL 客户端<br/>DNA JDBC Driver (:15432)"]
    end

    subgraph L2["入口路由与安全边界（Gateway & Identity Edge）"]
        HostGw["simplepoint-service-host (:8080)<br/>WebFlux 网关 · TokenRelay · 令牌桶限流 · SPA 分流"]
        AuthEdge["simplepoint-service-authorization (:9000)<br/>OAuth2.1 / OIDC · PS256 · MFA · 外部 IdP"]
        StandaloneEdge["simplepoint-service-standalone (:18088)<br/>单 JVM 全模块聚合宿主 · Redis 会话 · HashRouter"]
    end

    subgraph L3["旗舰业务引擎层（Flagship Engines）"]
        DNA["DNA 数据平台<br/>驱动隔离 · 10 方言 · Calcite 联邦 · 运行时表治理"]
        APP["APP 低代码引擎<br/>41 组件 · 关联/明细 · 24 步执行编排 · 应用包"]
        CALC["独立公式引擎<br/>ANTLR4 · 67 函数 · 38 位精度"]
        WF["Flowable 8 流程中心<br/>安全硬化 BPMN · 表单绑定 · 审批协同"]
        SCHED["统一任务调度中心<br/>db-scheduler · 双作用域 · 工作日历 · 熔断告警"]
        AI["AI / RAG / MCP 平台<br/>27 厂商 · pgvector RRF · MCP Gateway · Go OCI 沙箱"]
    end

    subgraph L4["平台治理与支撑层（Foundation & Governance）"]
        RBAC["RBAC & 多租户（identity）<br/>账号/成员/组织/角色/套餐权益/行列权限/权限自动化"]
        OIDC["OIDC 与外部认证（oidc）"]
        I18N["国际化与多语言字段（i18n）"]
        OSS["全代理对象存储（storage）"]
        NOTIF["系统通知与 SSE（notification）"]
        PERSONAL["个人工作中心（personal）"]
        AUDIT["审计日志 / 限流 / Redis 浏览器（auditing）"]
    end

    subgraph L5["平台内核与基础设施适配层（Platform Kernel）"]
        COMP["模块组合与安装内核<br/>simplepoint-platform-*"]
        ROUTER["服务路由与远程调用<br/>simplepoint-remoting / service-router"]
        DATA["持久化、迁移与所有权<br/>simplepoint-data-*"]
        EVENTS["可靠事件总线<br/>simplepoint-events-*"]
        SEC["安全内核<br/>simplepoint-security-*"]
        CORE["核心抽象与缓存<br/>simplepoint-api / core / boot / cache"]
    end

    subgraph L6["基础设施层（Infrastructure）"]
        PG[("PostgreSQL 16/17 + pgvector")]
        REDIS[("Redis 7")]
        MQ[("RabbitMQ")]
        MINIO[("MinIO / S3")]
        CONSUL[("Consul 1.20")]
        DOCKER["Docker Engine (via Socket Proxy)"]
    end

    Browser --> HostGw
    Browser --> StandaloneEdge
    OpenApi --> HostGw
    OpenApi --> StandaloneEdge
    McpClient --> HostGw
    McpClient --> StandaloneEdge
    JdbcClient --> DNA

    HostGw --> AuthEdge
    HostGw --> L3
    HostGw --> L4
    StandaloneEdge --> L3
    StandaloneEdge --> L4

    L3 --> L5
    L4 --> L5
    L5 --> L6
    AI --> DOCKER
```

---

## 三、精确技术栈基线（源码实测锁定版本）

### 3.1 后端与构建工具链

| 分类 | 组件 / 依赖 | 当前版本 | 关键说明 |
| --- | --- | --- | --- |
| **语言与构建** | Java Toolchain | `21` | `JavaLanguageVersion.of(21)`；Kotlin `2.2.20` 按需启用 |
| **构建工具** | Gradle Wrapper | `8.12` | 启用 `dependencyLocking`；Checkstyle `10.23.0`（`maxWarnings = 0`） |
| **应用框架** | Spring Boot / Framework | `4.0.1` / `7.0.2+` | 内嵌 Tomcat `11.0.15`、HikariCP `7.0.2`、Micrometer `1.16.1` |
| **安全与授权** | Spring Security / Auth Server | `7.0.2` | OAuth2 Authorization Server 统一并入 Spring Security 7；Nimbus `11.30.1` |
| **微服务治理** | Spring Cloud / Consul | `2025.1.0` / `5.0.0` | `simplepoint-service-router` 实现本地隔离 + Consul 发现 |
| **持久化与迁移** | Hibernate / Spring Data JPA / Flyway | `7.2.0.Final` / `4.0.1` / `11.14.1` | Jakarta Persistence `3.2.0`；**Flyway 严禁进入业务服务运行时**，仅离线安装器使用 |
| **JSON 序列化** | Jackson 2 & Jackson 3 | `2.20.1` & `3.0.3` | 双模块同时注册 `FieldScopeJacksonModule` / `FieldScopeJackson3Module` |
| **消息与缓存** | Spring AMQP / RabbitMQ / Redis | `4.0.1` / `5.27.1` / Redis `7` | Quorum Queue + 事务 Outbox/Inbox；Redis 用于会话、权限缓存、限流、SSE |
| **核心引擎库** | Apache Calcite | `1.40.0` | DNA 跨数据源联邦 SQL 解析、优化与执行 |
| | Flowable | `8.0.0` | 流程引擎（直接使用 `flowable-spring`，禁止 Boot Starter） |
| | `db-scheduler` | `15.6.0` | 统一调度中心持久化单队列引擎 |
| | ANTLR4 / RE2J | `4.13.2` / `1.8` | 公式引擎与权限表达式文法；无回溯正则校验 |
| | MCP Java SDK / AWS S3 SDK | `2.0.0` / `2.42.27` | MCP `2025-11-25` 协议栈；6 类 S3 兼容对象存储 |
| **工具沙箱** | Go | `1.24` | 3 个独立静态二进制服务（distroless / nonroot Alpine + Cosign + Trivy） |

### 3.2 前端技术栈（`simplepoint-react/`）

| 分类 | 组件 / 依赖 | 当前版本 | 关键说明 |
| --- | --- | --- | --- |
| **包管理与运行时** | Node.js / pnpm | `24.19.0` / `11.15.1` | Gradle 通过 `com.github.gradle.node:7.1.0` 自动管理 |
| **视图与路由** | React / React Router / Ant Design | `^19.2.7` / `^8.2.0` / `^6.5.1` | 单机版采用 `HashRouter`；全量图标由宿主单一提供 |
| **构建与联邦** | Rsbuild / Rslib / MF Plugin / TypeScript | `^2.1.6` / `^0.23.2` / `^2.8.0` / `^7.0.2` | 强制 `performance.buildCache: false` 防止联邦产物陈旧 |
| **数据与表单** | TanStack Query / RJSF + AJV8 / `re2js` | `^5.101.2` / `^6.7.0` / `2.8.6` | 工作区作用域缓存隔离；前后端 RE2 正则语义对齐 |
| **专业编辑器** | `bpmn-js` / CodeMirror / `@dnd-kit` / `react-markdown` | `^18.31.0` / `^4.25.11` / `^6.3.1` / `10.1.0` | BPMN 建模、SQL 控制台、拖拽表单与安全 Markdown 渲染 |

---

## 四、仓库顶层目录与 133 个 Gradle 模块分层

根 `settings.gradle.kts` 显式注册 **133 个可构建 Gradle 模块**（无隐式通配扫描），外加 `simplepoint-react/` 前端工作区与 3 个 Go 服务目录：

```text
open-simplepoint-dashboard/
├── simplepoint-api/               # 公共基础契约、BaseEntity/BaseService、LocalizedText、SerialNumberRule
├── simplepoint-core/              # 实体/服务/控制器基类、$query AST、ANTLR 权限表达式、双 Jackson 字段权限
├── simplepoint-boot/              # Boot 通用 Starter 与 Consul 配置环境处理器
├── simplepoint-cache/             # CacheService 抽象与 Redis JSON 缓存实现
├── simplepoint-calculation/       # 零 Spring 依赖 Java 21 独立公式引擎（ANTLR4 + 67 函数）
├── simplepoint-remoting/          # 传输无关远程契约（@RemoteContract / @RemoteOperation）
├── simplepoint-service-router/    # ServiceRouter 核心（本地虚拟线程隔离 + OAuth2 S2S）与 Consul 发现
├── simplepoint-data/              # JPA 基类、模块化持久化、Calcite 核、JSON Schema、迁移 SPI/Flyway、物理所有权
├── simplepoint-events/            # 可靠事件 API、JDBC Outbox/Inbox、RabbitMQ 适配、模块化多身份事件、迁移
├── simplepoint-security/          # 安全核心域模型、OAuth2/OIDC 授权服务、资源服务与登录审计模块
├── simplepoint-platform/          # 模块组合内核、Spring 组合激活、引导注册表、字典、HTTP 挂载、离线安装器
├── simplepoint-plugins/           # 全部业务领域与可选 HTTP 适配器插件：
│   ├── simplepoint-plugins-rbac/          # 身份、账号、成员、组织、角色、资源、数据/字段权限、多租户、工作日历、权限自动化
│   ├── simplepoint-plugins-oidc/          # OAuth2 客户端、外部 IdP 与账号绑定
│   ├── simplepoint-plugins-i18n/          # 语言、命名空间、消息、国家/地区/时区
│   ├── simplepoint-plugins-storage/       # 6 类 S3 兼容代理对象存储与租户配额
│   ├── simplepoint-plugins-auditing/      # 登录/错误/授权日志、网关限流、Redis 浏览器
│   ├── simplepoint-plugin-notification/   # 系统通知与 SSE 实时推送
│   ├── simplepoint-plugin-personal/       # 个人事项、待办、消息与回收站
│   ├── simplepoint-plugin-common-ui/      # Common 聚合前端菜单与资源声明
│   ├── simplepoint-plugin-dna/            # 数据接入、方言、元数据、Calcite 联邦、JDBC 驱动、表单运行时底座
│   ├── simplepoint-plugin-app/            # 低代码应用工作台、41 组件表单引擎、执行编排、应用包移植
│   ├── simplepoint-plugin-workflow/       # Flowable 8 流程中心、待办事项、审批自动化与名称投影
│   ├── simplepoint-plugin-scheduler/      # db-scheduler 统一调度中心（双作用域、工作日历、熔断告警）
│   └── simplepoint-plugin-ai/             # 模型兼容网关、pgvector 知识库、MCP 控制面、OCI 运行时、扩展目录
├── simplepoint-services/          # 11 个 Java 可运行服务 + 3 个 Go OCI 沙箱服务
├── simplepoint-examples/          # ServiceRouter 示例（API / Consumer / Provider）
├── simplepoint-react/             # 前端 pnpm 工作区（1 Host + 7 Remotes + Mocks + 4 Shared Libs）
├── config/                        # Consul 基础/开发配置模板与 dev.env.example
├── docker/                        # 容器运行时 Dockerfile、PKI、安全配置（Seccomp/AppArmor）与依赖 Compose
├── gradle/                        # 公共构建约定、模块边界校验、前端发行包校验脚本
├── scripts/                       # dev CLI、镜像构建/签名、平台本地全量校验与专项验证脚本
└── doc/                           # 中文文档中心与历史设计/验收归档
```

---

## 五、架构边界强制守护（`verifyModuleBoundaries`）

为防止长期迭代出现循环依赖、框架污染与职责越界，[`gradle/module-boundaries.gradle.kts`](../../gradle/module-boundaries.gradle.kts) 将以下 **6 类架构红线** 固化为 `./gradlew check` 与 CI 强制阻断门禁：

1. **领域实现与可选 HTTP 适配器严格隔离**：校验全部 20 组领域-HTTP 映射——领域实现不得在 `runtimeClasspath` 引入任何 HTTP 适配器 JAR；HTTP 适配器不得依赖任何 `simplepoint-service-*` 服务宿主（`simplepoint-service-router-*` 除外）。
2. **纯内核与迁移/事件契约零框架污染**：`simplepoint-calculation`、`simplepoint-data-migrations(-api)`、`simplepoint-events-api`、`simplepoint-events-migrations`、`simplepoint-plugin-workflow-migrations`、`simplepoint-plugin-scheduler-migrations` 严禁传递引入 Spring、Hibernate、JPA、RabbitMQ、Flowable 或任何 `*-implementation` 模块。
3. **禁止厂商 Boot 引擎自动装配**：`simplepoint-plugin-workflow-implementation` 与 `simplepoint-service-workflow` 禁止引入 `org.flowable:flowable-spring-boot*`，必须使用平台自有引擎工厂统一接管数据源与事务。
4. **禁止业务运行时携带 Flyway**：所有迁移元数据消费者、业务实现模块与运行服务严禁依赖 `org.flywaydb` 或 `simplepoint-data-migrations`（仅离线安装器 `simplepoint-platform-installation-host` 可加载 Flyway 执行器）。
5. **打包字节码级服务隔离扫描**：
   - `simplepoint-service-authorization` 禁止包含 `rbac/*/rest/*` 或 `rbac/credentials/*` 类。
   - `simplepoint-service-host` 与 `simplepoint-service-dna` 禁止包含 `auditing/logging/(repository|rest|service)/*` 类。
   - `simplepoint-service-mcp-gateway` 严禁包含 PostgreSQL/MySQL 驱动或任何 `*-implementation` 模块（保证纯粹无状态）。
6. **前端发行包完整性门禁（`verifyFrontendDistribution`）**：9 个携带前端资产的服务在执行 `installDist`/`distZip`/`distTar` 时拒绝 `-Psimplepoint.frontend.skip=true`，并逐一校验入口 HTML、所有 `mf-manifest.json` 及其声明的同步/异步 JS 与 CSS 文件真实存在且 `publicPath` 对齐。
