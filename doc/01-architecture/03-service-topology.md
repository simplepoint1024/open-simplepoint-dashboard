# 服务拓扑、网关路由与通信协议

本文档汇总 SimplePoint 全部 **14 个可运行服务** 的精确端口矩阵、网关路由规则、SPA 文档导航分流机制以及南北向/东西向通信协议。

---

## 一、14 个可运行服务完整矩阵

仓库 `simplepoint-services/` 下包含 **11 个 Java（Spring Boot 4.0.1 / JDK 21）服务** 与 **3 个 Go 1.24 零信任沙箱服务**：

| 服务目录 | 运行时与主类 | Spring 应用名 | 本地默认端口 | `dev` / Compose 端口 | 附加协议端口 | 内嵌前端资产 | 健康/就绪探针 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `simplepoint-service-standalone` | Java Servlet (`StandaloneApplication`) | `simplepoint-standalone` | `8080`（生产通常 `18088`） | `18088`（Dockerfile） | 本地诊断口可选 `18089` | Host + **全部 7 个 Remote** | `/actuator/health/readiness` |
| `simplepoint-service-host` | Java WebFlux (`Host`) | `host` | `2555` | `8080` | — | `simplepoint-host` (`static/`) | `/actuator/health` |
| `simplepoint-service-authorization` | Java Servlet (`Authorization`) | `authorization` | `2999` | `9000` | — | 服务端登录/MFA/授权页 | `/actuator/health/readiness` |
| `simplepoint-service-common` | Java Servlet (`Common`) | `common` | `2666` | `7000` | — | `simplepoint-common` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-auditing` | Java Servlet (`Auditing`) | `auditing` | `6000` | `6000` | — | `simplepoint-audit` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-dna` | Java Servlet (`DnaApplication`) | `dna` | `2777` | `2777` | **`15432`**（DNA JDBC） | `simplepoint-dna` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-ai` | Java Servlet (`AiApplication`) | `ai` | `2888` | `2888` | **`2889`**（mTLS 控制面） | `simplepoint-ai` (`static/mf/`) | `/actuator/health` |
| `simplepoint-service-app` | Java Servlet (`ApplicationWorkbenchApplication`) | `app` | `2999` | `2999` | — | `simplepoint-app` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-workflow` | Java Servlet (`WorkflowApplication`) | `workflow` | `2666` | `2666` | — | `simplepoint-workflow` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-scheduler` | Java Servlet (`SchedulerApplication`) | `scheduler` | `2668` | `2668` | — | `simplepoint-scheduler` (`static/mf/`) | `/actuator/health/readiness` |
| `simplepoint-service-mcp-gateway` | Java Servlet (`McpGatewayApplication`) | `mcp-gateway` | `2890` | `2890`（仅内部暴露） | — | 无 | `/actuator/health` |
| `simplepoint-service-tool-runtime-node` | Go 1.24 (`cmd/tool-runtime-node`) | — | `:2891` | `2891`（mTLS） | 经 Socket Proxy 访问 Docker | 无 | `GET /health` |
| `simplepoint-service-tool-egress-proxy` | Go 1.24 (`cmd/tool-egress-proxy`) | — | `:2892` | `2892`（内部） | HTTP `:80` / HTTPS `CONNECT :443` | 无 | `healthcheck` 子命令 |
| `simplepoint-service-tool-image-verifier` | Go 1.24 (`cmd/tool-image-verifier`) | — | `:2893` | `2893`（mTLS） | Cosign + Trivy 扫描 | 无 | `healthcheck` 子命令 |

> **端口冲突提示**：`host`(`2555`)、`authorization`(`2999`)、`common`(`2666`) 的本地默认值与 `app`(`2999`)、`workflow`(`2666`) 存在重叠。在 `dev` 与 `compose` 的 Consul 配置中，前三个服务已统一覆写为 `8080` / `9000` / `7000`，从而完全消除冲突。

---

## 二、微服务网关路由全表（`simplepoint-service-host`）

`simplepoint-service-host` 基于 Spring Cloud Gateway（WebFlux），默认全局过滤器包含 **`SaveSession`** 与 **`TokenRelay`**，并开启基于 Consul 的小写服务发现（`lower-case-service-id=true`）与空闲连接回收（`max-idle-time: 10s`、`eviction-interval: 5s`）。此外，内置 **`McpSessionAffinityFilter`** 通过 Redis（`simplepoint:mcp:sessions:`，TTL `10m`）为多副本 `mcp-gateway` 维持 `Mcp-Session-Id` 会话粘性。

| Route ID | 优先级 | 定义来源 | 上游目标 | 路径匹配 Predicates | 过滤器 Filters |
| --- | --- | --- | --- | --- | --- |
| `common-api` | `-100` | `WorkspaceBootstrapRoutes.java` | `lb://common` | `Path=/common/**` | `StripPrefix=1` |
| `userinfo-proxy` | `0` | Consul `host/application.properties` | `lb://authorization` | `Path=/userinfo` | `RemoveRequestHeader=Cookie`, `RewritePath=/userinfo, /userinfo`, `PreserveHostHeader` |
| `mcp-publications` | `0` | Consul `host/application.properties` | `lb://mcp-gateway` | `Path=/mcp/**,/.well-known/oauth-protected-resource/**,/.well-known/oauth-client/**` | `RemoveRequestHeader=Cookie`, `PreserveHostHeader` |
| `authorization-ui` | `0` | Consul `host/application.properties` | `lb://authorization` | `Path=/authorization/**` | `StripPrefix=1`, `SetRequestHeader=X-Forwarded-Prefix, /authorization`, `PreserveHostHeader` |
| `ai-api` | `-100` | `host` 配置 & Consul | `lb://ai` | `Path=/ai/**` | `StripPrefix=1` |
| `app-api` | `-100` | `host` 配置 & Consul | `lb://app` | `Path=/app/**` | `StripPrefix=1` |
| `workflow-api` | `-100` | `host` 配置 & Consul | `lb://workflow` | `Path=/workflow/**` | `StripPrefix=1` |
| `dna-api` | `-100` | `host` 配置 & Consul | `lb://dna` | `Path=/dna/**` | `StripPrefix=1` |
| `auditing-api` | `-100` | `host/application.properties` | `lb://auditing` | `Path=/auditing/**` | `StripPrefix=1` |
| `scheduler-api` | `-100` | `host/application.properties` | `lb://scheduler` | `Path=/scheduler/**` | `StripPrefix=1` |

### 网关公开白名单（`SecurityConfig.java`）
以下路径在网关侧放行（下游服务仍各自执行独立鉴权或签名验证）：
- 登录与授权入口：`/{registrationId}/authorize`、`/{registrationId}/login`、`/login`、`/authorization/**`
- 探针与静态资源：`/actuator/**`、`/static/**`、`/{service}/mf/**`、`/svg.svg`、`/.well-known/appspecific/**`
- 协议专用入口（自带 API Key 或独立 OAuth Bearer 鉴权）：`/ai/v1/**`、`/mcp/**`、`/.well-known/oauth-protected-resource/**`、`/.well-known/oauth-client/**`

其余所有浏览器路径均要求 OAuth2 Login（PS256 JWT 解码）+ 会话绑定 CSRF（`GET /csrf` + `BrowserCsrfMatcher`）。

---

## 三、SPA 文档导航分流与单机路由差异

### 3.1 微服务网关模式（`simplepoint-service-host`）
在网关模式下，前端页面 URL 与后端 API 共享前缀（如 `/app/**`、`/workflow/**`、`/scheduler/**`、`/ai/workbench/**`）。为避免浏览器刷新页面误打到后端 JSON 接口，网关采用 **两套精确分流机制**：

1. **文档导航识别器（`SpaNavigationRequest::isDocumentNavigation`）**：
   - `AiSpaRouteConfig`（`/ai/workbench/**`）、`AppSpaRouteConfig`（`/app/**` 排除 `/app/mf/**`）、`WorkflowSpaRouteConfig`（`/workflow/**` 排除 `/workflow/mf/**`）、`SchedulerSpaRouteConfig`（`/scheduler/**` 排除 `/scheduler/mf/**`）。
   - 仅当请求头满足 `Sec-Fetch-Dest: document` 或显式 `Accept: text/html`（非 `*/*`）时，返回 `static/index.html`（`Cache-Control: no-store`）；否则自动穿透到 Gateway API 路由或 `/mf/` 静态资源路由。
2. **显式前端控制器转发（`SpaForwardController`）**：
   - 精确匹配 `/dashboard`、`/profile`、`/settings`、`/system/**`、`/i18n/**`、`/monitoring/**`、`/platform/**`、`/support/**` 及 DNA 全部显式子路径，统一返回 `static/index.html`（`no-store`）。

### 3.2 单机聚合模式（`simplepoint-service-standalone`）
- 前端统一采用 **`HashRouter`**（路由形如 `/#/dna/dashboard`、`/#/workspace/users`、`/#/app/workbench`、`/#/scheduler/jobs`），天然与所有后端 REST API 路径完全正交，无路径冲突。
- `StandaloneDocumentController` 仅托管 `GET /` 与 `/index.html`（`Cache-Control: no-store`），未认证浏览器由 `@Order(31)` 安全链重定向至 `/login`。
- `@Order(30)` 无状态静态资源链直接放行 `/assets/**`、`/favicon.ico`、`/svg.svg` 及构建期生成的 `META-INF/simplepoint/frontend.imports` 中声明的全部 `/{remote}/mf/**` 资产，配置精确缓存策略：
  - 哈希 JS/CSS（`/assets/**`、`/{remote}/mf/*.js|*.css`）：`max-age=365d, private, immutable`
  - 联邦清单（`/{remote}/mf/*.json`）：`no-cache` + `ShallowEtagHeaderFilter`（确保发版即感知）

---

## 四、全链路通信协议全景

```mermaid
flowchart LR
    subgraph NorthSouth["南北向协议（外部 -> 平台）"]
        B["浏览器 HTTPS<br/>Cookie Session / CSRF / SSE"]
        O["模型 API HTTPS<br/>Bearer API Key / SSE 流"]
        M["MCP Streamable HTTP<br/>PS256 JWT + Mcp-Session-Id"]
        J["DNA JDBC TCP/TLS (:15432)<br/>长度前缀 JSON 帧 (<=16MiB)"]
    end

    subgraph EastWest["东西向协议（平台内部）"]
        SR["ServiceRouter RPC<br/>POST /_simplepoint/service-router/invoke<br/>OAuth2 client_credentials + 本地虚拟线程隔离"]
        EB["RabbitMQ 可靠事件总线<br/>DirectExchange sp.events.{owner}<br/>Quorum Queue + Correlated Confirm"]
        RD["Redis 7 共享协调面<br/>Session · 权限缓存 · 限流 · SSE Pub/Sub · MCP 粘性"]
        MTLS["AI <-> Go 沙箱 TLS 1.3 mTLS<br/>SPIFFE URI SAN 双向身份校验"]
    end

    NorthSouth --> EastWest
```

| 通道类型 | 协议与端口 | 认证方式 | 关键超时/容量上限 |
| --- | --- | --- | --- |
| 浏览器业务请求 | HTTPS / HTTP (`8080` / `18088`) | OAuth2 Session + CSRF | 文件上传默认上限 `20MB`（请求 `22MB`） |
| 站内通知推送 | SSE (`GET /common/notifications/stream`) | 登录态会话 / JWT | 连接 `30m`，单用户最多 `5` 并发，`25s` 心跳 |
| 模型兼容接口 | HTTPS (`/ai/v1/*`) | `Bearer` / `x-api-key` | 单请求最大 `1M` 输入字符、`32,768` 输出 Token |
| MCP 协议网关 | Streamable HTTP (`/mcp/{code}`) | OAuth2.1 PS256 JWT | 协议版本 `2025-11-25`，Redis 每分钟限流 |
| DNA JDBC 驱动 | TCP / PKCS12 TLS (`15432`) | 账号密码 / OTP → 256-bit 凭证句柄 | 单帧 `16 MiB`、`200` 并发连接、`50` 并发查询 |
| 模块间 RPC | HTTP (`/_simplepoint/service-router/invoke`) 或本地虚拟线程 | OAuth2 `client_credentials`（`SCOPE_service-router.invoke`） | 远程默认连接 `1s` / 读 `3s`；本地并发 `256` / 深度 `16` |
| 可靠异步事件 | AMQP 0-9-1（RabbitMQ `/simplepoint`） | 逐模块独立 RabbitMQ 账号与精确 ACL | 消息体 `32 KiB`；租约 `60s`；最多重试 `12` 次进死信 |
| AI 运行时沙箱 | TLS 1.3 mTLS (`2889` / `2891` / `2893`) | SPIFFE URI SAN 证书校验 | 租约与 Fencing Token 防脑裂（过期返回 `409`） |
