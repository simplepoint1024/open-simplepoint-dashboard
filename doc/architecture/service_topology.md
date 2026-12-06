# 服务拓扑（Service Topology）

## 1. 背景与目标

本仓库的代码结构是“分层能力 + 组合式服务”，真正运行时并不是所有模块都独立启动，而是由少数几个服务应用把底层能力组装起来。本文只描述**当前仓库已经落地的运行时拓扑**，帮助读者回答两个问题：

1. 哪些服务需要启动，它们各自负责什么。
2. 前端微前端是如何和这些服务边界对齐的。

## 2. 后端服务一览

| 服务 | 入口类 | 技术栈 | 主要职责 | 关键依赖特征 |
| --- | --- | --- | --- | --- |
| `simplepoint-service-host` | `org.simplepoint.gateway.server.Host` | WebFlux + Spring Cloud Gateway + OAuth2 Client + Redis WebSession | 统一入口、登录跳转、会话承载、前端壳应用静态资源出口 | `spring-cloud-gateway-server-webflux`、`spring-session-data-redis` |
| `simplepoint-service-common` | `org.simplepoint.common.server.Common` | Servlet MVC + JPA + Resource Server | 默认业务聚合服务，承载 RBAC、菜单路由、OIDC 客户端管理、租户、字典、i18n、对象存储等平台能力 | `simplepoint-security-oauth2-resource`、RBAC/OIDC/i18n/tenant/storage/personal 领域模块 |
| `simplepoint-service-authorization` | `org.simplepoint.authorization.server.Authorization` | Servlet MVC + Spring Authorization Server + Thymeleaf | OAuth2/OIDC 授权服务器、登录与 Token/OIDC 端点 | `simplepoint-security-oauth2-server`、Redis、Thymeleaf |
| `simplepoint-service-auditing` | `org.simplepoint.auditing.server.Auditing` | Servlet MVC + JPA + Resource Server | 审计日志、限流规则、Redis 监控等运维/审计能力 | auditing logging/rate-limit/redis 领域模块 |
| `simplepoint-service-dna` | `org.simplepoint.dna.server.DnaApplication` | Servlet MVC + JPA + Resource Server | JDBC 驱动、方言、数据源、联邦 SQL 与动态结构存储 | `simplepoint-plugin-dna` 系列模块 |
| `simplepoint-service-ai` | `org.simplepoint.ai.server.AiApplication` | Servlet MVC + JPA + Resource Server | 模型接入、独立知识库、pgvector 混合检索与 AI 工作台 remote | `simplepoint-plugin-ai-core-*`、`simplepoint-plugin-ai-knowledge-*`、service-router、RBAC resource API、i18n API |
| `simplepoint-service-app` | `org.simplepoint.app.server.ApplicationWorkbenchApplication` | Servlet MVC + JPA + Resource Server | 应用工作台、表单设计器与运行时、审批执行规则及外部服务订阅 | `simplepoint-plugin-app-*`、service-router、事件 Outbox/Inbox、RBAC resource API、i18n API |
| `simplepoint-service-workflow` | `org.simplepoint.workflow.server.WorkflowApplication` | Servlet MVC + JPA + Resource Server + Flowable | 流程定义与不可变版本、任务、事项、抄送、状态图和消息 outbox | `simplepoint-plugin-workflow-*`、Flowable 8、service-router、RBAC resource API、i18n API |
| `simplepoint-service-standalone` | `org.simplepoint.standalone.server.StandaloneApplication` | Servlet MVC + `@EnablePlatformModules` | 单体组合宿主，复用各领域模块与全部微前端资产 | `simplepoint-platform-composition` 与所选领域模块 |

### 共同点

- 这些服务入口都使用 `@Boot`，而不是原生 `@SpringBootApplication`。
- 业务服务通过 `@EnableServiceRouter(basePackages = "org.simplepoint")` 接入服务路由。
- `common`、`auditing`、`dna`、`ai`、`app`、`workflow` 都是 Servlet 资源服务；`host` 是 WebFlux 边缘服务；`authorization` 是 OAuth2/OIDC 授权服务器。

## 3. 前端应用与后端映射

如果工作区中存在 `simplepoint-react/`，当前前端按“一个后端服务对应一个前端子应用”的方式组织：

| 前端应用 | 构建名 | 开发基路径 | 发布位置 | 角色 |
| --- | --- | --- | --- | --- |
| `modules/simplepoint-host` | host shell | 由 host 服务静态资源承载 | `simplepoint-service-host/src/main/resources/static/` | 主壳应用，负责菜单、路由、租户切换和远程模块注册 |
| `modules/simplepoint-common` | `common` | `/common/mf` | `simplepoint-service-common/src/main/resources/static/{mf,esm,cjs}` | 平台主业务 remote |
| `modules/simplepoint-audit` | `auditing` | `/auditing/mf` | `simplepoint-service-auditing/src/main/resources/static/{mf,esm,cjs}` | 审计与监控 remote |
| `modules/simplepoint-dna` | `dna` | `/dna/mf` | `simplepoint-service-dna/src/main/resources/static/{mf,esm,cjs}` | DNA remote |
| `modules/simplepoint-ai` | `ai` | `/ai/mf` | `simplepoint-service-ai/src/main/resources/static/{mf,esm,cjs}` | AI 工作台、模型供应商、模型目录和知识库 remote |
| `modules/simplepoint-app` | `app` | `/app/mf` | `simplepoint-service-app/src/main/resources/static/{mf,esm,cjs}` | 应用工作台 remote |
| `modules/simplepoint-workflow` | `workflow` | `/workflow/mf` | `simplepoint-service-workflow/src/main/resources/static/{mf,esm,cjs}` | 流程定义、任务中心和事项 remote |

当前仓库里已经能看到这些静态资源目录：`common`、`auditing`、`dna` 服务下存在 `mf/`、`esm/`、`cjs/`，而 `host` 服务下存在 `index.html` 和壳应用静态资源。

## 4. 菜单、服务名与远程模块装配链路

当前前端运行时并不是硬编码 remote 列表，而是由 `common` 服务把“可访问菜单 + 需要加载的服务名”一起返回给 host。

```mermaid
sequenceDiagram
  participant Browser as Browser
  participant HostUI as host shell
  participant HostSvc as service-host
  participant Common as service-common
  participant Auth as service-authorization
  participant Remote as common/auditing/dna/ai/app/workflow remote

  Browser->>HostSvc: 访问 host
  HostSvc->>Auth: OAuth2/OIDC 登录跳转
  Auth-->>Browser: 会话 / Token
  Browser->>HostUI: 加载 host shell
  HostUI->>Common: GET /common/resources/service-routes
  Common-->>HostUI: routes + services + entryPoint
  HostUI->>Remote: 按 /{service}/mf/mf-manifest.json 注册 remote
  Remote-->>Browser: 暴露页面组件
```

这条链路里的几个关键约定：

1. `ResourcesController` 暴露 `/resources/service-routes`，`simplepoint-host` 前端实际请求的是 `/common/resources/service-routes`。
2. `ResourceServiceImpl.routes()` 会从资源的 `component` 字段提取首段作为服务名，例如 `common/platform/Tenant` 会提取出 `common`。
3. `ServiceResourceRouteResult.of(...)` 默认把远程入口约定为 `/mf/mf-manifest.json`。
4. host 前端的 `formatMfEntry()` 会把服务名解析为 `/{name}/mf/mf-manifest.json`；如果后端显式返回 `entry`，则以显式值为准。

这意味着：

- 资源配置里的 `component` 命名必须和 remote 名称保持一致。
- remote 构建产物的公开路径必须和后端服务暴露路径保持一致。

## 5. 服务边界怎么划

### `host`

- 负责 WebFlux 网关、OAuth2 Client、Redis WebSession。
- 负责壳应用静态资源和登录页。
- 不承载主要业务 CRUD。

### `common`

- 是当前默认的平台业务聚合服务。
- 资源、角色、用户、租户、字典、i18n、对象存储等常见后台能力都在这里组合。
- host 前端依赖它返回资源路由树和服务路由。

### `authorization`

- 负责认证、令牌、OIDC/OAuth2 服务器能力。
- 是整套系统的身份入口，而不是普通资源服务。

### `auditing`

- 聚合审计日志、限流规则、Redis 监控等能力。
- 既有独立后端服务，也有对应的审计 remote 页面。

### `dna`

- 聚合 JDBC 驱动、方言、数据源等数据接入能力。
- 有独立后端服务和独立 remote 页面。

### `ai`

- 提供 AI 业务能力的独立扩展边界。
- `simplepoint-plugin-ai` 是 AI 领域聚合层；模型供应商、凭证、系统/租户混合作用域、模型目录和厂商适配器位于 `simplepoint-plugin-ai-core-*`，知识库、文档解析、分块和 pgvector 混合检索位于独立的 `simplepoint-plugin-ai-knowledge-*`。
- 知识库、MCP 和工具运行时分别由 knowledge、mcp、runtime 插件族承载，按需依赖 `ai-core-api`。

## 6. 当前实现里的两个重要事实

### 6.1 远程模块运行时以资源路由结果为准

仓库里虽然存在 `MicroModule` 实体和 `/ops/microapps` 管理接口，但 host 壳应用当前实际使用的是 `/common/resources/service-routes` 的结果来注册 remote，而不是直接读取 `microapps` 列表。

### 6.2 服务组合主要靠 Gradle 依赖，不靠单独“业务框架层”

例如 `simplepoint-service-common` 的 `build.gradle.kts` 直接引入了 RBAC、OIDC、i18n、tenant、storage 等插件模块；这说明运行时服务边界更多体现在“哪些模块被组装到哪个服务”上，而不是每个能力都单独拆成一个可运行服务。

P0/P1 合并后，AI 各领域的 repository/service 归入 `-implementation`，管理 REST
及其测试直接由 AI 服务拥有。RBAC 管理 REST 由 Common 服务拥有。这样可让
授权服务按需共享领域实现，而不加载 AI 管理端点。
详细映射见 [模块合并记录](module_consolidation.md)。

## 7. 阅读建议

如果你要追某个页面是怎么显示出来的，推荐按下面顺序看：

1. `simplepoint-host` 前端的 `fetchServiceRoutes()`、`useRegisterRemotes()`、`RouteRenderer`
2. `common` 服务的 `ResourcesController`、`ResourceServiceImpl.routes()`
3. 对应 remote 的 `module.exposes.ts` 和 `rslib.config.ts`
4. 对应后端服务的 `src/main/resources/static/` 产物目录

## 8. 关联文档

- 系统概览：`doc/architecture/system_overview.md`
- 项目结构：`doc/architecture/project_structure_diagram.md`
- DNA 联邦查询平台设计：`doc/design/dna_federated_query_platform.md`
- 前端微前端：`doc/architecture/frontend_microfrontend.md`
- Schema 驱动 UI：`doc/architecture/schema_driven_ui.md`
