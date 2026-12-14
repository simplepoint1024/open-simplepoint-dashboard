# HTTP API 规范、查询协议与全模块端点总览

本篇面向前端研发、第三方集成方与测试工程师，系统说明 SimplePoint 全平台统一的 HTTP 协议约定、响应与错误信封、`$query` 统一查询语言、分页/多语言/租户头约定以及 7 大平台命名空间与 3 类开放网关的完整端点索引。

---

## 一、通用 HTTP 请求头与作用域约定

| 请求头 | 适用场景 | 说明 |
| --- | --- | --- |
| `Authorization: Bearer <JWT>` | 开放 API / 东西向 RPC / MCP | 平台认证中心签发的 `PS256` OAuth2 Access Token（浏览器同源控制台使用 `HttpOnly` 会话 Cookie + CSRF） |
| `X-Tenant-Id` | 租户作用域接口 | 当前活动租户 ID；切换工作区时由前端自动附加，后端强校验用户与该租户的有效成员/授权关系 |
| `Accept-Language` | 全站接口 | 指定响应错误文案与 `@LocalizedField` 投影的优先语言（如 `zh-CN`、`en-US`） |
| `X-SimplePoint-Step-Up` / 会话确认令牌 | 高危敏感操作 | 修改安全策略、轮换密钥、删除租户/关键配置时所需的二次确认凭证 |

---

## 二、统一响应信封与多语言错误契约

### 2.1 标准响应与分页结构
- **普通资源与动作响应**：遵循后端统一 DTO / `Response<T>` 契约；标准列表响应包含分页切片（`content`、`totalElements`、`totalPages`、`number`、`size`），并严格受 `TablePagination` 限制：
  - 允许页大小：**`50` / `100` / `200` / `500`**（默认 `50`）；
  - 未显式传排序参数时，普通资源列表默认按创建时间降序 + 主键唯一稳定 tie-breaker 输出。

### 2.2 领域错误信封规范
所有面向外部与前端的领域异常均输出结构化错误信封，严禁泄露内部堆栈或通过匹配英文异常文案做前端翻译：

```json
{
  "code": "APP_FORM_VALIDATION_FAILED",
  "messageKey": "app.form.validation.failed",
  "message": "表单数据校验未通过",
  "fieldErrors": [
    {
      "field": "employee_code",
      "messageKey": "app.form.field.pattern.mismatch",
      "message": "工号格式不符合规范"
    }
  ]
}
```

错误规范核心约束：
1. **稳定命名空间 `messageKey`**：前端按 `messageKey` 从多语言包渲染用户可读文案，同时保留机器可读诊断码 `code`；
2. **禁止透传敏感输入作为翻译参数**：绝不把用户提交的原始值直接拼进错误模板参数返回，防止信息反射与日志污染。

---

## 三、`$query` 统一查询协议（AST v1）

所有继承 `BaseController` / `BaseService` 的标准资源列表与 DNA 动态表单列表统一支持结构化查询协议，彻底替代手工拼接 JPQL/SQL 字符串：

- **基础过滤参数**：支持相等、模糊匹配、区间（`gte`/`lte`/`gt`/`lt`）、集合（`in`）、空值（`isNull`）与逻辑组合（`and`/`or`）的结构化 AST 条件树。
- **服务端安全重写**：
  1. 解析器先验证字段名属于当前资源的合法可见字段白名单；
  2. 对 **`HIDDEN` 与 `MASKED` 字段一律拒绝作为过滤、排序或模糊搜索条件**，彻底阻断侧信道推理；
  3. 自动与当前用户命中的 **行级数据权限表达式 AST** 以 `AND` 逻辑合并后，交由 JPA `Specification` 或 DNA 方言安全参数化生成器执行（全部值严格绑定预编译参数，杜绝 SQL 注入）。
- **Schema 自描述端点**：每个标准 CRUD 资源暴露 `GET <resource-base>/schema`，一次性下发列定义、表单 RJSF Schema、字段多语言键、只读/必填规则及当前用户被授权的操作按钮集合。

---

## 四、7 大平台业务命名空间端点总览

所有平台内部控制台 HTTP 端点均由 `@ModuleHttp("<prefix>")` 权威声明，无论在微服务网关后还是单机聚合宿主内，对外逻辑路径保持 **100% 一致**：

| 命名空间 | 所属模块 | 代表性核心端点 | 主要能力 |
| --- | --- | --- | --- |
| **`/common`** | `common-http` 等 | `/common/resources/service-routes`<br/>`/common/users`、`/common/roles`、`/common/permissions`、`/common/resources`<br/>`/common/tenants`、`/common/packages`、`/common/entitlements`<br/>`/common/organizations`、`/common/departments`<br/>`/common/data-permissions`、`/common/field-permissions`<br/>`/common/i18n/*`、`/common/storage/*`<br/>`/common/notifications/*`（含 SSE）、`/common/work-calendars/*`<br/>`/common/personal/*`、`/common/attendance/*`、`/common/preferences/*` | 微前端路由清单、身份与 RBAC、多租户与套餐权益、组织架构、行列权控、国际化、对象存储、实时通知、工作日历、个人中心、考勤打卡与外观偏好 |
| **`/auditing`** | `auditing-http` | `/auditing/audit-logs`、`/auditing/error-logs`<br/>`/auditing/rate-limits`<br/>`/auditing/metrics/*`、`/auditing/redis/*` | 审计与错误日志、限流规则管理、运行指标与受控 Redis 浏览器 |
| **`/dna`** | `dna-http` | `/dna/drivers`、`/dna/data-sources`、`/dna/metadata/*`<br/>`/dna/sql/execute`、`/dna/federation/*`<br/>`/dna/runtime/*` | 隔离 JDBC 驱动与数据源、元数据目录、SQL 控制台、Calcite 联邦查询与 DNA 运行时表治理 |
| **`/app`** | `app-http` | `/app/applications`、`/app/pages`、`/app/forms/*`<br/>`/app/forms/{formId}/calculations/preview`<br/>`/app/runtime/{pageId}/schema`、`/records`、`/records/preview`<br/>`/app/runtime/{pageId}/{import,export,print}`<br/>`/app/packages/{export,import}`<br/>`/app/permission-automation/*` | 低代码应用与导航、表单设计/发布/上下线、动态单据 CRUD、公式预览、导入导出与打印、应用包移植、表单驱动权限自动化台账 |
| **`/workflow`** | `workflow-http` | `/workflow/definitions/*`、`/workflow/runtime/permissions`、`/workflow/overview`<br/>`/workflow/tasks/{pending,completed,{id}/form,{id}/{claim,complete,reject}}`<br/>`/workflow/instances/*`、`/workflow/instances/history-removals`<br/>`/workflow/inbox/*`、`/workflow/matters/*` | Flowable 流程定义与发布、待办/已办审批、发起/撤回/重提、个人工作台事项视图与三方协同删史 |
| **`/scheduler`** | `scheduler-http` | `/scheduler/jobs/capabilities`<br/>`/scheduler/jobs`、`/{id}/{pause,resume,trigger,executions}`<br/>`/scheduler/jobs/preview`、`/scheduler/jobs/calendars` | 平台与租户定时任务 CRUD、启停/熔断恢复/手工触发、执行历史、触发时间预览与工作日历查询 |
| **`/ai`** | `ai-http` | `/ai/providers`、`/ai/models`、`/ai/credentials`、`/ai/api-keys`<br/>`/ai/invocations`<br/>`/ai/knowledge-bases/*`、`/ai/mcp/*`、`/ai/runtime-nodes/*` | 27 厂商模型配置、BYOK、API Key、调用账本、RAG 知识库索引检索、MCP 工具发布与沙箱节点管理 |

---

## 五、开放标准协议与外部系统集成入口

除上述管理台 API 外，平台原生暴露四类标准化对外协议接口，便于外部脚本、BI 工具、SDK 与 AI 客户端零侵入对接：

| 集成场景 | 协议与端点 | 认证方式 | 适用客户端 |
| --- | --- | --- | --- |
| **统一 SSO / 第三方应用接入** | OAuth 2.1 / OIDC<br/>`/.well-known/openid-configuration`<br/>`/oauth2/authorize`、`/oauth2/token`、`/oauth2/revoke`、`/oauth2/jwks` | 授权码 + PKCE S256 / `client_credentials`（`PS256`） | 企业自研应用、OIDC 客户端、自动化脚本 |
| **原生移动端（iOS + Android）** | 实例自动发现与直通 API<br/>`GET /.well-known/simplepoint-mobile`<br/>`GET/PUT/DELETE /common/notifications/devices`<br/>全业务命名空间直通（`/common`、`/workflow`、`/app`、`/userinfo` 等） | OAuth 2.1 PKCE S256 公开客户端（`simplepoint-mobile`，强制单次旋转 Refresh Token + 登出 Redis 即时吊销）+ `Authorization: Bearer <PS256-JWT>`（单机与微服务网关双形态无状态直通） | `open-simplepoint-mobile` 官方原生 App 与私有化重打包客户端 |
| **大模型统一网关** | OpenAI & Anthropic 兼容 HTTP + SSE<br/>`/v1/models`、`/v1/chat/completions`<br/>`/v1/responses/*`、`/v1/messages` | AI API Key（`Bearer sk-...`） | OpenAI SDK、Anthropic SDK、LangChain、Dify 等 |
| **企业 AI 工具网关（MCP）** | MCP `2025-11-25` Streamable HTTP<br/>`/mcp/{publication-code}`<br/>`/.well-known/oauth-protected-resource` | OAuth 2.1 PKCE S256（支持 RFC 9728 / 8707 / CIMD / DCR） | Claude / Cursor / VS Code / 自研 Agent |
| **联邦 SQL / BI 工具直连** | DNA JDBC Socket 协议<br/>`jdbc:simplepoint:dna://<host>:15432/<catalog>` | 平台账号或非浏览器凭证会话（受数据权限与行/列策略保护） | DBeaver、DataGrip、Superset、BI 报表工具 |

### 5.1 原生移动端接入与推送配置摘要

- **实例发现（`GET /.well-known/simplepoint-mobile`）**：单机聚合与微服务网关统一暴露无鉴权 JSON v1 发现文档（`Cache-Control: no-store`），返回 `serverId`、`deploymentMode`、`oauth`（`issuer`、`clientId`、`redirectUri`、PKCE 与旋转刷新标记）、核心业务路径与能力矩阵；支持多服务器地址自由切换。
- **双模式离线推送 SPI（`simplepoint.notification.mobile-push.*`）**：
  - `mode=DISABLED`（默认）：纯内网降级为前台 SSE 与轮询，外发箱自动安全消费；
  - `mode=RELAY`：向无状态 `Push Relay` 网关转发脱敏唤醒载荷（仅含 `serverId`、`tenantId`、截断 `<=120` 码点脱敏标题与经校验站内路由 `routePath`，绝不透传受 `FieldScope` 管控的正文），遇到 `404`/`410`/`INVALID_TOKEN` 自动停用失效设备令牌；
  - `mode=DIRECT`：供政企重打包客户通过注册自定义 `MobilePushTransport` Bean 直连自有 APNs / 厂商推送凭据。
- **独立考勤模块与定位契约（`attendance` / `attendance-http`）**：
  - 端点统一挂载于 `/common/attendance/{server-time,today,punch,monthly,groups}`，通过 `/.well-known/simplepoint-mobile` 自动声明 `endpoints.attendance` 与 `capabilities.attendance`；
  - 服务端时钟权威判定迟到/早退，显式区分并高精度归一化 `WGS84` / `GCJ02` 坐标，支持多 GPS 围栏 + 企业 Wi-Fi BSSID SHA-256 哈希白名单 + 模拟定位拒绝（`422` `attendance.error.mockLocationRejected`）+ `idempotencyKey`/`nonce` 防重放；
  - 低代码表单扩展 `field.location@1` 定位组件与 `field.attachment@1` 的可选 `captureOnly` / `watermarkPolicy` 防翻拍属性，完整兼容存量表单快照。
