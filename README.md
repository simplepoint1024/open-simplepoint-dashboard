[![CI](https://github.com/simplepoint1024/open-simplepoint-dashboard/actions/workflows/ci.yml/badge.svg)](https://github.com/simplepoint1024/open-simplepoint-dashboard/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)

# SimplePoint Dashboard（`open-simplepoint-dashboard`）

**SimplePoint Dashboard** 是一个面向企业级后台与平台型 SaaS 应用的开源全栈基础平台，定位为 **“模块化平台内核 + 可组合企业级业务引擎”**，支持**单机聚合（Standalone）、微服务分布式、混合编排**三种部署形态复用同一套领域实现。

- **后端工作区**：基于 **JDK 21 + Spring Boot 4.0.1 + Spring Security 7.0.2 + Gradle 8.12** 的多模块工作区，显式注册 **133 个 Gradle 模块**，配套 **3 个 Go 1.24 零信任 OCI 工具沙箱服务**。
- **前端工作区**：内嵌于 `simplepoint-react/` 的 **pnpm 11 + React 19 + Ant Design 6 + Rsbuild / Rslib + Module Federation 2.8** 微前端工作区，包含 **1 个 Host 壳应用 + 7 个业务微前端 Remote（64 个暴露页面）+ 4 个共享基础库**。
- **核心架构范式**：以 **`@PlatformModule` 模块组合内核**、**多租户与四维权控（功能 / 资源 / 行级数据 / 列级字段）**、**事务型 Outbox/Inbox 可靠事件总线**、**离线受控数据库迁移与物理所有权治理** 为基座，向上统一承载 **DNA 数据联邦与运行时引擎、APP 低代码应用与表单引擎、独立公式计算引擎、Flowable 8 流程中心、统一任务调度中心、AI 模型网关与 MCP/OCI 沙箱工作台**。

---

## 一、平台全景架构

```mermaid
flowchart TB
    subgraph Client["接入层与微前端（simplepoint-react）"]
        Host["Host 壳应用 (@simplepoint/host)<br/>动态路由 · 12 个共享单例 · 双主题 · 多页签保活"]
        Remotes["7 个 Module Federation 2.8 远端微应用<br/>common(27) · dna(17) · ai(7) · auditing(6) · workflow(4) · app(2) · scheduler(1)"]
        ExtClients["外部协议客户端<br/>OpenAI/Anthropic API · MCP Streamable HTTP · DNA JDBC(:15432)"]
        Host --> Remotes
    end

    subgraph Edge["入口与安全边界"]
        Gateway["微服务网关 simplepoint-service-host (:8080)<br/>WebFlux · TokenRelay · 令牌桶限流 · SPA 分流"]
        AuthSrv["认证授权中心 simplepoint-service-authorization (:9000)<br/>OAuth2.1 / OIDC · PS256 密钥环 · MFA/TOTP · 外部 IdP"]
        Standalone["单机聚合宿主 simplepoint-service-standalone (:18088)<br/>单 JVM 装载全量 37 模块 + 全量前端资产 · HashRouter"]
    end

    subgraph Engines["核心业务引擎域"]
        DNA["DNA 数据平台<br/>10 方言 · Calcite 联邦 SQL · 表单物理表治理"]
        APP["APP 低代码引擎<br/>41 表单组件 · 关联/主子表 · 执行编排 · 应用包移植"]
        Calc["独立公式引擎<br/>ANTLR4 · 67 函数 · 38 位精度 · 工作日历"]
        WF["Flowable 8 流程中心<br/>安全硬化 BPMN · 表单绑定 · 审批自动化"]
        Sched["统一任务调度中心<br/>db-scheduler · 双作用域 · 工作日历策略 · 熔断告警"]
        AI["AI / RAG / MCP 平台<br/>27 厂商 · pgvector 混合检索 · MCP Gateway · Go OCI 沙箱"]
    end

    subgraph Gov["平台治理与公共服务域"]
        RBAC["RBAC & 多租户<br/>组织/角色/套餐权益/数据与字段权限/权限自动化台账"]
        CommonSvc["公共治理服务<br/>i18n/多语言字段 · S3 代理存储 · 通知/SSE · 个人工作台 · 审计/Redis 浏览器"]
    end

    subgraph Kernel["模块化平台内核与可靠基础设施"]
        Comp["@PlatformModule 组合内核<br/>ModulePlan · 隔离本地调用 · 逐模块 OAuth2 身份"]
        Events["可靠事件总线<br/>JDBC Outbox/Inbox · RabbitMQ Quorum Queue · 7 逻辑归属方"]
        Mig["离线安装与迁移内核<br/>@ModuleMigrations · Flyway 11 离线执行 · 物理所有权"]
    end

    subgraph Infra["底层基础设施"]
        PG[("PostgreSQL 16/17<br/>+ pgvector / pg_trgm")]
        Redis[("Redis 7<br/>会话/权限缓存/限流/SSE")]
        MQ[("RabbitMQ<br/>Quorum Queues")]
        MinIO[("MinIO / S3<br/>对象存储")]
        Consul[("Consul 1.20<br/>微服务发现与配置")]
    end

    Host --> Gateway
    Host --> Standalone
    ExtClients --> Gateway
    ExtClients --> Standalone
    Gateway --> AuthSrv
    Gateway --> Engines
    Gateway --> Gov
    Standalone --> Engines
    Standalone --> Gov
    Engines --> Kernel
    Gov --> Kernel
    Kernel --> Infra
```

---

## 二、核心能力全景

| 能力域 | 核心特性 | 深入文档 |
| --- | --- | --- |
| **模块化组合内核** | 37 个 `@PlatformModule` 声明；编译/启动期包独占与依赖校验；`ServiceRouter` 虚拟线程本地隔离 + 逐模块 OAuth2 凭证；支持单机 / 微服务 / 混合部署无缝切换 | [模块化组合架构](doc/01-architecture/02-modular-composition.md) |
| **认证、多租户与四维权控** | OAuth2.1 / OIDC（`PS256` 密钥环轮换、MFA/TOTP、外部 IdP、Device Flow、CIMD）；`PLATFORM`/`TENANT`/`PERSONAL` 三作用域隔离；套餐权益账本；行级 `DataScope`（ANTLR4 表达式引擎）+ 列级 `FieldScope`（查询/Schema/写入/序列化四道防线）；表单驱动权限自动化与审计台账 | [认证与安全](doc/02-security-governance/01-authentication-and-oauth2.md) · [多租户与权益](doc/02-security-governance/02-multi-tenancy-and-entitlements.md) · [RBAC与行列权限](doc/02-security-governance/03-authorization-rbac-data-field-scope.md) |
| **DNA 数据平台** | 隔离类加载器 JDBC 驱动管理；10 种内置方言 + 外部 SPI 方言；元数据工作台与 DDL；Apache Calcite 1.40 跨源联邦 SQL、查询策略/模板/审计/资产/质量规则；独立 DNA JDBC 驱动（`:15432`）；面向 APP 表单的物理表运行时治理与所有权协议 | [DNA 数据平台](doc/03-business-engines/01-dna-data-platform.md) |
| **APP 低代码表单引擎** | 41 个前后端严格对齐的标准与扩展组件；主子表、1:1/M:1/1:N/M:N 关联与值映射、服务端流水号、动态默认值、RE2 无回溯正则与 8 类跨字段约束；24 步 DAG 执行规则（单据回执/回写/通知/权限变更/定时触发）；CSV/XLSX 防注入导出、导入、打印、看板；脱敏应用包（`simplepoint.app.bundle/v1`）跨环境移植 | [APP 低代码表单引擎](doc/03-business-engines/02-app-lowcode-form-engine.md) |
| **独立公式计算引擎** | 零 Spring 依赖 Java 21 计算内核；ANTLR4 统一文法自动生成 TypeScript 解析器；67 个标准函数（含 `ISWORKDAY`/`NETWORKDAYS`/`WORKDAY` 工作日历函数）；38 位 `BigDecimal` 精度；受控 React 可视化公式编辑器 | [公式计算引擎](doc/03-business-engines/03-calculation-engine.md) |
| **流程中心（Flowable 8）** | 嵌入式 Flowable 8.0.0 安全硬化（零 Spring Bean 表达式暴露、白名单建模策略）；表单版本快照绑定；待办/已办/发起/抄送/个人归档；审批节点自动化与消息等待恢复；成员名称双代投影与三方协同删史 | [流程中心](doc/03-business-engines/04-workflow-center.md) |
| **统一任务调度中心** | `db-scheduler` 15.6.0 持久化调度；`PLATFORM`/`TENANT` 双作用域与配额治理；`ONCE`/`CRON`/`INTERVAL` + 工作日历 `HolidayPolicy`（`RUN`/`SKIP`/`NEXT_WORKDAY`）；代数围栏、指数退避重试、熔断器与高优站内告警；表单删单/下线自动撤任务；每晚历史清理自举 | [统一任务调度中心](doc/03-business-engines/05-scheduler-center.md) |
| **AI / RAG / MCP / Go 沙箱** | 27 厂商模型接入与 OpenAI/Anthropic `/v1` 兼容网关、速率限制与计费账本；`pgvector` HNSW + 全文/三元组 RRF 混合检索知识库（20 种文档解析）；独立 MCP `2025-11-25` 网关与 OAuth 2.1；3 个 Go 1.24 零信任 OCI 沙箱服务（mTLS SPIFFE、出站代理、Cosign+SBOM+Trivy 准入） | [AI 与 MCP 平台](doc/03-business-engines/06-ai-and-mcp-platform.md) |
| **平台公共治理服务** | 多语言与 `@LocalizedField` 业务字段翻译；6 类 S3 兼容全代理对象存储（AES-256-GCM 凭证、配额、缩略图缓存）；稀疏回执系统通知 + SSE 推送；个人工作中心；操作/登录/授权审计、网关令牌桶限流与安全 Redis 浏览器 | [平台公共治理服务](doc/04-platform-services/01-common-governance-services.md) |
| **可靠事件与离线迁移** | 事务型 JDBC Outbox/Inbox + RabbitMQ Quorum Queue（7 逻辑归属方隔离、租约围栏、死信审计重放）；`@ModuleMigrations` 声明式 SQL + 离线安装器 CLI（业务运行时禁止携带 Flyway） | [持久化与迁移](doc/01-architecture/04-data-persistence-and-migrations.md) · [可靠事件总线](doc/01-architecture/05-reliable-events.md) |

---

## 三、核心技术栈基线

| 层面 | 技术选型与当前锁定版本 |
| --- | --- |
| **后端运行时** | JDK `21` · Gradle `8.12` · Kotlin `2.2.20` · Spring Boot `4.0.1` · Spring Framework `7.0.x` · Spring Security & Authorization Server `7.0.2` · Spring Cloud `2025.1.0` |
| **持久化与引擎** | Hibernate `7.2.0.Final` · Spring Data JPA `4.0.1` · Flyway `11.14.1`（仅离线安装器）· Apache Calcite `1.40.0` · Flowable `8.0.0` · `db-scheduler` `15.6.0` · ANTLR4 `4.13.2` · RE2J `1.8` · MCP SDK `2.0.0` |
| **前端运行时** | Node.js `24.19.0` · pnpm `11.15.1` · React `19.2.7` · Ant Design `6.5.1` · React Router `8.2.0` · TanStack Query `5.101.2` · RJSF `6.7.0` · Rsbuild `2.1.6` · Rslib `0.23.2` · Module Federation `2.8.0` · TypeScript `7.0.2` · `bpmn-js` `18.31.0` · `re2js` `2.8.6` |
| **安全工具沙箱** | Go `1.24`（`tool-runtime-node` / `tool-egress-proxy` / `tool-image-verifier`）· Docker Socket Proxy · Seccomp / AppArmor · Cosign · Trivy |
| **基础设施** | PostgreSQL `16/17`（含 `pgvector` + `pg_trgm`）· Redis `7` · RabbitMQ（Quorum Queues）· MinIO / S3 · Consul `1.20` |

---

## 四、可运行服务矩阵（14 个服务）

| 服务目录 | 技术栈 | 推荐运行端口（Compose / `dev`） | 附加端口 | 职责摘要 |
| --- | --- | --- | --- | --- |
| `simplepoint-service-standalone` | Java Servlet（单机聚合） | `18088` | — | 单 JVM 聚合宿主，装载全量业务模块 + Host + 7 个微前端，独立生产/轻量部署首选 |
| `simplepoint-service-host` | Java WebFlux | `8080`（默认 `2555`） | — | 微服务网关、OAuth2 Login、TokenRelay、限流、SPA 分流与 Host 壳资源 |
| `simplepoint-service-authorization` | Java Servlet | `9000`（默认 `2999`） | — | OAuth2.1 / OIDC 授权中心、登录/注册/MFA/外部 IdP 绑定、JWKS |
| `simplepoint-service-common` | Java Servlet | `7000`（默认 `2666`） | — | 身份/RBAC/多租户/资源目录/OIDC/i18n/对象存储/通知/个人中心/工作日历 + `common` remote |
| `simplepoint-service-auditing` | Java Servlet | `6000` | — | 登录/错误/授权审计日志、网关限流规则、安全 Redis 浏览器 + `auditing` remote |
| `simplepoint-service-dna` | Java Servlet | `2777` | `15432`（DNA JDBC） | 数据源/方言/元数据、Calcite 联邦查询、数据质量、表单数据运行时底座 + `dna` remote |
| `simplepoint-service-ai` | Java Servlet | `2888` | `2889`（mTLS 控制面） | 模型网关 `/v1`、API Key/计费、pgvector 知识库、MCP 控制面、OCI 运行时编排 + `ai` remote |
| `simplepoint-service-app` | Java Servlet | `2999` | — | 低代码应用与表单设计器/运行态、执行编排、应用包移植 + `app` remote |
| `simplepoint-service-workflow` | Java Servlet | `2666` | — | Flowable 8 流程中心、待办/事项、审批自动化协同 + `workflow` remote |
| `simplepoint-service-scheduler` | Java Servlet | `2668` | — | 独立统一调度中心（`db-scheduler`）、工作日历策略、历史清理 + `scheduler` remote |
| `simplepoint-service-mcp-gateway` | Java Servlet | `2890`（内部） | — | 独立无状态 MCP `2025-11-25` 协议网关（Streamable HTTP + Redis 会话粘性） |
| `simplepoint-service-tool-runtime-node` | Go 1.24 | `2891`（mTLS） | — | OCI MCP 容器沙箱节点运行时（Seccomp/AppArmor/只读根文件系统/`runtime-launcher`） |
| `simplepoint-service-tool-egress-proxy` | Go 1.24 | `2892`（内部） | — | 沙箱出站 HTTP/HTTPS CONNECT 策略代理（HMAC 令牌 + SSRF 拦截） |
| `simplepoint-service-tool-image-verifier` | Go 1.24 | `2893`（mTLS） | — | 镜像准入校验服务（Cosign 签名 + SPDX/CycloneDX SBOM + Trivy 漏洞门禁） |

> 完整端口映射、网关路由规则与混合编排方式详见 [服务拓扑与通信协议](doc/01-architecture/03-service-topology.md)。

---

## 五、快速开始

### 方式 A：Docker Compose 一键启动微服务全栈（推荐首次体验）

```bash
git clone https://github.com/simplepoint1024/open-simplepoint-dashboard.git
cd open-simplepoint-dashboard
docker compose up --build
```

启动完成后访问 `http://localhost:8080`（Host UI）、`http://localhost:8500`（Consul UI）、`http://localhost:19001`（MinIO Console）。

开发态默认预置账号（仅限本地开发，切勿用于生产，启动前可通过 `SIMPLEPOINT_ADMIN_PASSWORD` 等环境变量覆盖）：

| 角色 | 邮箱 | 默认密码 | 身份说明 |
| --- | --- | --- | --- |
| 平台管理员 | `simplepoint@mail.com` | `123456` | 平台超级管理员 + 默认示例组织所有者 |
| 租户管理员 | `manager@simplepoint.local` | `123456` | 示例组织租户管理员 |
| 普通成员 | `member@simplepoint.local` | `123456` | 示例组织普通成员 |

### 方式 B：无 Docker 本机开发（`./dev` CLI）

本机准备好 JDK 21、PostgreSQL 16+、Redis 7、Consul 1.20 后：

```bash
mkdir -p .simplepoint
cp config/dev.env.example .simplepoint/dev.env && chmod 600 .simplepoint/dev.env
# 按本机环境编辑 .simplepoint/dev.env
./dev doctor core
./dev init core
./dev up core          # 或 ./dev up ai / ./dev up full（仅调后端可加 --backend-only）
```

### 方式 C：单机聚合发行包构建（含全量前端与联邦清单校验）

```bash
./gradlew :simplepoint-services:simplepoint-service-standalone:installDist
./gradlew :simplepoint-platform:simplepoint-platform-installation-host:installDist
```

> 所有发行任务均强制执行前端构建与 `verifyFrontendDistribution`（校验入口、7 个远端 `mf-manifest.json` 及声明的 JS/CSS 资产），禁止携带 `-Psimplepoint.frontend.skip=true`。详细生产部署与离线安装流程见 [本地开发与生产部署指南](doc/06-operations-and-guides/02-local-development-and-deployment.md)。

### 前端工作区独立开发与校验

```bash
cd simplepoint-react
corepack enable && corepack prepare pnpm@11.15.1 --activate
pnpm install --frozen-lockfile
pnpm typecheck          # 校验 9 个 TypeScript 子工程
pnpm build              # 构建 Host + 7 个 Module Federation Remote
pnpm dev:host           # 启动本地 Host 开发服务（另支持 dev:common/audit/dna/ai/app/workflow/scheduler）
```

### 本地全量质量门禁（与 GitHub Actions CI 一致）

```bash
./scripts/shell/verify_platform.sh                   # 前端门禁（无浏览器）+ 后端边界/Checkstyle/单测
./scripts/shell/verify_platform.sh --with-dist       # 追加 Standalone 发行包与前端资产校验
./scripts/shell/verify_platform.sh --with-browser    # 追加 Playwright 核心浏览器回归
./scripts/shell/verify_platform.sh --with-postgres   # 追加 PostgreSQL 真实迁移与纳管测试
```

---

## 六、完整中文文档导航

全新重构的系统架构、技术细节与演进规划文档集中在 [`doc/`](doc/README.md)：

| 分册 | 涵盖内容 | 入口 |
| --- | --- | --- |
| **总索引** | 按角色阅读路线、全量文档地图、历史归档索引 | [`doc/README.md`](doc/README.md) |
| **01 · 总体架构与核心底座** | 系统总体架构、模块化组合、服务拓扑与路由、持久化与离线迁移、可靠事件总线 | [`doc/01-architecture/`](doc/01-architecture/01-system-overview.md) |
| **02 · 安全、多租户与权控** | OAuth2.1/OIDC 认证加固、多租户与套餐权益账本、RBAC / 行级数据权限 / 列级字段权限 / 权限自动化 | [`doc/02-security-governance/`](doc/02-security-governance/01-authentication-and-oauth2.md) |
| **03 · 核心业务引擎设计** | DNA 数据联邦与治理、APP 低代码表单引擎、公式计算引擎、Flowable 8 流程中心、统一调度中心、AI/RAG/MCP 与 Go 沙箱 | [`doc/03-business-engines/`](doc/03-business-engines/01-dna-data-platform.md) |
| **04 · 平台公共治理服务** | i18n 与多语言字段、对象存储、通知与 SSE、个人工作台、审计/限流与 Redis 浏览器 | [`doc/04-platform-services/`](doc/04-platform-services/01-common-governance-services.md) |
| **05 · 前端架构与 UI 规范** | 微前端模块联邦架构、运行时生命周期与平台强制 UI 组件标准 | [`doc/05-frontend/`](doc/05-frontend/01-microfrontend-architecture.md) |
| **06 · API、部署运维与排障** | HTTP API 与集成总览、本地开发/Docker/单机离线安装部署、CI 门禁与故障排查手册 | [`doc/06-operations-and-guides/`](doc/06-operations-and-guides/01-api-and-integration-reference.md) |
| **07 · 演进规划与路线图** | 已交付里程碑、基于当前代码的工程补齐清单与中长期架构演进路线 | [`doc/07-roadmap/`](doc/07-roadmap/01-architecture-roadmap.md) |

---

## 七、参与贡献与开源协议

- 贡献流程、代码规范与提交前必跑门禁请阅读 [`CONTRIBUTING.md`](CONTRIBUTING.md) 与 [`AGENTS.md`](AGENTS.md)。
- 安全漏洞私密披露流程请阅读 [`SECURITY.md`](SECURITY.md)。
- 本项目基于 **Apache License 2.0** 开源，详见 [`LICENSE`](LICENSE) 与 [`NOTICE.md`](NOTICE.md)。
