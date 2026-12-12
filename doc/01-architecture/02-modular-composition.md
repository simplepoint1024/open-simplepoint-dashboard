# 模块化组合架构（单机 / 微服务 / 混合部署）

本文档详解 SimplePoint 的核心架构创新——**模块化服务组合体系（`simplepoint-platform-composition`）**，说明平台如何用同一套领域代码零拷贝地支持单机聚合、微服务拆分与混合编排部署。

---

## 一、核心设计思想

传统系统在“单体”与“微服务”之间往往二选一：单体部署简单但边界腐化；微服务拆分彻底但运维成本高、小规模客户交付重。SimplePoint 通过将 **逻辑模块边界** 与 **物理进程部署** 解耦来解决这一矛盾：

- **逻辑身份与宿主无关**：模块 ID、RPC 契约（`name:version`）、数据库迁移历史表、Bootstrap 状态键、事件生产者/队列名称、HTTP 路由前缀均绑定到**逻辑模块**而非物理服务名或宿主机名。
- **单机不降级安全与事务边界**：即使两个模块同处一个 JVM，跨模块 RPC 依然经过虚拟线程隔离、JSON 线缆编解码与 OAuth2 客户端凭证鉴权，绝不隐式共享事务或绕过可信调用方校验。
- **规划即事实源**：`ModuleCatalog` → `ModulePlan` → `DeploymentPlan` 在启动和安装期前瞻校验依赖完整性、包独占性、契约唯一性与路由一致性，任何缺失或冲突立即快速失败。

---

## 二、声明式模块元模型

每个可组合模块在类路径的 `META-INF/simplepoint/modules.imports`（单文件上限 `64 KiB`，上限 `256` 模块）中登记其 `@PlatformModule` 声明类，纯规划内核可在**不初始化业务 Bean**的前提下完成依赖解析。

| 注解 | 归属模块 | 核心职责 |
| --- | --- | --- |
| `@PlatformModule` | `platform-composition` | 声明 `id`、`version`、独占扫描 `packages`、本地强依赖 `requires`、提供契约 `provides`、消费契约 `consumes`、启动初始化器 `initializers` |
| `@ModulePersistence` | `data-jpa-composition` | 声明 JPA `entityPackages` 与强制共库约束 `sameStoreAs`（支持传递合并） |
| `@ModuleMigrations` | `data-migrations-api` | 声明是否拥有独立数据库 Schema（`ownsSchema = true/false`），绑定 `META-INF/simplepoint/modules/<id>/db/manifest.properties` |
| `@ModuleSharedSchemas` | `data-migrations-api` | 声明依赖的共享基础设施 Schema（如 `platform-events`、`flowable-process`），按目标物理库去重生成 |
| `@ModuleHttp` | `platform-http-servlet` | 声明可选 HTTP 适配器的挂载前缀 `namespace`、`scopedAuthorization` 与静态路由提取器 `routes` |
| `@ModuleEvents` | `events-api` | 声明模块级事件生产/订阅契约类，元注解自动携带 `@ModuleSharedSchemas("platform-events")` |
| `@ModuleInitialization` | `platform-composition` | 声明初始化阶段（`BOOTSTRAP` / `REGISTRATION`）、是否注册资源及依赖的 RPC 契约 |
| `@ModuleResourceOwner` | `platform-composition` | 声明模块资源目录归属方（如 `app`、`dna`、`workflow`、`scheduler`、`ai`、`auditing`） |
| `@ModuleDictionaries` | `platform-dictionary-api` | 声明模块贡献的标准系统字典集合 |

模块非机密默认配置位于 `META-INF/simplepoint/modules/{id}.properties`（仅允许 `simplepoint.*` 键，禁止写入密钥或覆盖显式环境变量）。

---

## 三、全平台 37 个已注册生产 `@PlatformModule` 全景

### 3.1 核心与基础设施宿主模块（4 个）

| 模块 ID | 职责 |
| --- | --- |
| `bootstrap-registry` | 启动引导贡献持久化状态表与老宿主状态迁移账本 |
| `authorization-audit` | 认证中心登录审计事件生产者（事件身份 `authorization`） |
| `authorization-http` | OAuth2.1 / OIDC 授权端点与浏览器会话安全链（挂载 `/`） |
| `common-ui` | 平台基础前端菜单与资源声明聚合模块 |

### 3.2 业务领域模块（20 个）

| 模块 ID | Schema 归属 | 存储协同 (`sameStoreAs`) | 事件身份 | 核心提供契约 / 能力 |
| --- | --- | --- | --- | --- |
| `identity` | `V1`–`V25`（49 表） | 独立 | `common` | 认证鉴权、RBAC、多租户、权益账本、工作日历、权限自动化 |
| `oidc` | `V1`–`V3`（5 表） | 独立 | — | OAuth2 注册客户端、外部 IdP 与账号绑定 |
| `i18n` | `V1`（6 表） | 独立 | — | 多语言目录、消息注册中心与翻译映射 |
| `personal` | `V1`–`V3`（5 表） | 独立 | `personal` | 个人事项、待办、消息与回收站 |
| `notification` | `V1`（2 表） | 独立 | — | 系统通知、稀疏回执与 SSE 推送 |
| `storage` | `V1`（3 表） | `identity` | — | S3 代理对象存储、租户配额与缩略图缓存 |
| `dna-core` | `V1`（3 表） | 独立 | — | JDBC 驱动隔离、数据源、10 方言与元数据工作台 |
| `dna-federation` | `V1`（10 表） | `dna-core` | — | Calcite 联邦查询、视图、策略、质量与 DNA JDBC |
| `dna-runtime` | `V1`–`V7`（15 表） | 独立 | `dna` | 表单物理表治理、迁移计划、主子表/关联/集合记录引擎 |
| `app-form` | `V1`–`V16`（20 表） | 独立 | `app` | 应用工作台、41 组件表单引擎、执行编排、应用包 |
| `workflow` | `V1`–`V7`（17 表）+ Flowable（45 表） | 独立 | `workflow` | Flowable 8 流程引擎、表单绑定、名称投影、通知出站 |
| `scheduler` | `V1`（3 表） | 独立 | — | `db-scheduler` 双作用域统一调度中心 |
| `audit-logging` | `V1`（3 表） | 独立 | `auditing` | 登录/错误/授权变更审计日志 |
| `audit-rate-limit` | `V1`（2 表） | 独立 | — | 网关服务级/端点级令牌桶限流规则 |
| `audit-redis` | `ownsSchema=false` | 无库表 | — | 安全有界 Redis 键空间浏览器 |
| `ai-core` | `V1`（5 表） | 独立 | — | 27 厂商模型适配、`/v1` 兼容网关、API Key 与计费 |
| `ai-knowledge` | `V1`（4 表） | `ai-core` | — | `pgvector` HNSW + 全文/三元组混合检索知识库 |
| `ai-runtime` | `V1`（8 表） | 独立 | — | OCI 容器运行时节点/池/工作负载/租约控制面 |
| `ai-mcp` | `V1`（7 表） | `ai-runtime` | — | MCP Server/发布/OAuth 2.1/调用控制面 |
| `ai-catalog` | `V1`（2 表） | `ai-mcp` | — | 扩展目录与官方 MCP Registry 同步 |

### 3.3 可选 HTTP 适配器模块（13 个，均 `ownsSchema = false`）

| HTTP 模块 ID | 挂载前缀 (`@ModuleHttp`) | 适配领域模块 |
| --- | --- | --- |
| `identity-http` / `oidc-http` / `i18n-http` / `personal-http` / `notification-http` / `storage-http` | `/common`（共享前缀，通过 `ControllerHttpRoutes` 静态互斥校验） | 对应 6 个基础领域模块 |
| `auditing-http` | `/auditing` | `audit-logging` + `audit-rate-limit` + `audit-redis` |
| `dna-http` | `/dna` | `dna-core` + `dna-federation` + `dna-runtime` |
| `app-http` | `/app` | `app-form` |
| `workflow-http` | `/workflow` | `workflow` |
| `scheduler-http` | `/scheduler` | `scheduler` |
| `ai-http` | `/ai` | `ai-core` + `ai-knowledge` + `ai-runtime` + `ai-mcp` + `ai-catalog` |
| `mcp-gateway` | `/`（`scopedAuthorization = false`） | 独立无状态 MCP 协议网关 |

---

## 四、服务路由、本地虚拟线程隔离与逐模块身份

### 4.1 契约定义与幂等护栏
跨模块远程契约统一在 `*-api` 模块使用 `@RemoteContract(name, version, errorDecoder, isolateLocalCalls)` 与 `@RemoteOperation(idempotent)` 声明：
- **严格区分幂等性**：只有显式标注 `@RemoteOperation(idempotent = true)` 的只读或幂等写操作才允许在网络异常 / HTTP 5xx / 路由缺失时执行传输重试或 Fallback；非幂等写操作发生超时绝不自动重放，防止重复扣减或双写。
- **安全错误解码**：远程响应不得指定任意 Java 异常类名反序列化，必须由契约显式声明无参 `RemoteErrorDecoder` 转换为领域异常。

### 4.2 本地调用与远程调用一致性（`IsolatedLocalInvoker`）

```mermaid
sequenceDiagram
    participant Caller as 调用方模块 Bean（如 app-form）
    participant Proxy as ModuleClientFactoryBean 代理
    participant Router as ServiceRouterInvocationHandler
    participant Iso as IsolatedLocalInvoker（本地隔离）
    participant Remote as RestClientRemoteInvoker（远程 HTTP）
    participant Provider as 目标模块 Provider（如 scheduler）

    Caller->>Proxy: 调用 @RemoteContract 方法
    Proxy->>Router: 携带调用方模块专属 OAuth2 身份
    alt 同 JVM 存在本地 Provider（local-first=true）
        Router->>Iso: 序列化为 JSON 信封
        Iso->>Iso: 分配新 Java 21 虚拟线程（无继承 ThreadLocal）
        Iso->>Iso: 获取并验证调用方模块 OAuth2 client_credentials JWT
        Iso->>Provider: 在全新 SecurityContext 与独立事务边界内执行
        Provider-->>Iso: 返回 JSON 响应信封
        Iso-->>Caller: 反序列化 DTO 或抛出声明业务异常
    else 目标模块在远端服务
        Router->>Remote: 从 Consul 解析 name:version 实例（RoundRobin）
        Remote->>Provider: POST /_simplepoint/service-router/invoke + Bearer JWT
        Provider-->>Remote: JSON 响应信封
        Remote-->>Caller: 反序列化 DTO
    end
```

关键硬约束：
- **强制本地隔离**：在 `@EnablePlatformModules` 宿主中，`simplepoint.service-router.consumer.local-isolation` 必须为 `true`（关闭会触发 `MODULE_CALL_ISOLATION_REQUIRED` 启动失败）。
- **并发与深度护栏**：虚拟线程隔离器受信号量并发上限（默认 `256`，最大 `4096`）、递归调用深度上限（默认 `16`，最大 `64`）与超时控制保护。
- **逐模块凭证绑定**：`ModuleClientFactoryBean` 作为 Prototype Bean，在 Spring 注入点（`InjectionPoint`）检查所属模块，将 RPC 客户端永久绑定到该模块的 OAuth2 客户端（默认 `simplepoint-module-{moduleId}`，可通过 `simplepoint.modules.credentials.{id}.*` 覆写），禁止通过全局 `ApplicationContext.getBean` 借用宿主凭证。

---

## 五、两阶段启动引导（`BOOTSTRAP` → `REGISTRATION`）

`ModuleInitializationRunner` 按严格两阶段顺序执行已选模块的 `initializers`：

1. **阶段一：`BOOTSTRAP`（基础数据与字典初始化）**
   - 包括默认管理员、示例租户与套餐、国家/地区/语言/时区、内置系统字典、内置工作日历等基础数据。
   - 按传统 `order` 排序执行；状态持久化在 `bootstrap-registry` 的 `simpoint_platform_contribution` 表中，使用逻辑模块键 `module/{moduleId}`（不再绑定物理服务名）。
   - 状态流转：`RUNNING` → `APPLIED` / `FAILED`。若进程崩溃留下 `RUNNING` 状态，重启时**绝不自动盲目重放**，避免破坏不确定写入；如检测到老服务名留存记录，则拒绝启动并要求先经离线安装器执行 `legacy-adopt`。
2. **阶段二：`REGISTRATION`（声明注册）**
   - 模块将自有 `resources.json`（菜单与权限点）、`i18n/<locale>/*.json`（翻译资源）同步到对应注册服务。
   - 资源注册采用部署世代协议（`security.resource:4`）保证多副本并发与回滚不丢失权限点；必需注册失败将直接阻断服务启动。

---

## 六、三种部署形态对比

```mermaid
flowchart LR
    subgraph Mode1["形态 1：单机聚合（Standalone）"]
        S1["simplepoint-service-standalone (:18088)<br/>单 JVM 装载全量 37 模块 + 全量前端<br/>本地虚拟线程隔离 · Consul 关闭 · HashRouter"]
    end

    subgraph Mode2["形态 2：全微服务拆分"]
        H2["host (:8080)"]
        A2["authorization (:9000)"]
        C2["common (:7000)"]
        D2["dna (:2777)"]
        P2["app (:2999)"]
        W2["workflow (:2666)"]
        SC2["scheduler (:2668)"]
        AI2["ai (:2888) + mcp-gateway + 3 Go 沙箱"]
        AU2["auditing (:6000)"]
        H2 --> A2 & C2 & D2 & P2 & W2 & SC2 & AI2 & AU2
    end

    subgraph Mode3["形态 3：混合编排（按需拆分）"]
        Core3["聚合核心宿主（common + app + workflow + scheduler）"]
        Heavy3["独立扩展服务（dna / ai + Go 沙箱）"]
        Core3 <-->|"ServiceRouter + RabbitMQ"| Heavy3
    end
```

| 维度 | 单机聚合（`standalone`） | 微服务分布式 | 混合编排 |
| --- | --- | --- | --- |
| **适用场景** | 中小企业私有化、PoC、一体化轻量生产 | 大规模高并发、独立团队自治、弹性扩缩容 | 核心治理单机部署 + DNA/AI 独立算力扩容 |
| **配置开关** | `@EnablePlatformModules` 默认全选 | 各独立 `simplepoint-service-*` 分别部署 | 通过 `simplepoint.modules.active` 显式选定子集 |
| **进程间通信** | `IsolatedLocalInvoker`（零网络跳数、保留完整安全隔离） | `RestClientRemoteInvoker` + Consul 发现 | 同进程走本地隔离，跨进程走远程路由 |
| **前端承载** | 单容器内嵌 Host + 全部 7 个 MF Remote | Host 与各业务服务各自承载对应 Remote | 由网关或聚合宿主统一映射 Remote 清单 |
| **事件与数据库** | 可共库或按模块分库，仍保多身份 RabbitMQ 隔离 | 按服务分库分账号，独立扩容 | 按存储组配置 `simplepoint.persistence.modules.*` |
