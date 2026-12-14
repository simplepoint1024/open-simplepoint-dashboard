# AI 工作台、知识库 RAG、MCP 网关与 Go OCI 沙箱

SimplePoint 的 AI 能力体系并非简单的 LLM 接口代理，而是一套覆盖 **多厂商模型聚合与兼容协议网关、租户 BYOK、PostgreSQL `pgvector` 混合知识库检索、MCP `2025-11-25` OAuth 2.1 企业工具网关** 以及 **基于 Go 1.24 + OCI 零信任容器沙箱的远程工具执行平面** 的完整企业 AI 基础设施。

---

## 一、控制面、数据面与零信任执行面全景

```mermaid
flowchart TB
    subgraph CLIENTS["客户端与智能体"]
        SDK["OpenAI / Anthropic SDK<br/>(/v1/chat/completions, /v1/responses, /v1/messages)"]
        MCP_C["外部 MCP Client / IDE<br/>(/mcp/{publication-code}, OAuth 2.1 PKCE)"]
        UI["AI 工作台微前端 (modules/simplepoint-ai)"]
    end

    subgraph JAVA_CP["Java AI 控制面与网关 (27 张核心表)"]
        AI_HTTP["ai-http (@ModuleHttp('/ai'))"]
        AI_CORE["ai-core (6表)<br/>模型目录 / 27厂商 / BYOK / /v1 协议网关 / 计费账本 / 预算配额"]
        AI_KB["ai-knowledge (4表, sameStoreAs=ai-core)<br/>Tika 20格式解析 / 租约队列 / pgvector RRF 混合检索"]
        AI_RT["ai-runtime (8表)<br/>运行时节点注册 / 镜像策略 / 实例租约"]
        AI_MCP["ai-mcp (7表, sameStoreAs=ai-runtime)<br/>MCP 服务发布 / OAuth 客户端 / 凭据映射 / 内置受控平台 MCP"]
        AI_CAT["ai-catalog (2表, sameStoreAs=ai-mcp)<br/>官方 MCP Registry 目录同步"]
    end

    subgraph MCP_GW["无状态 MCP 网关 (simplepoint-service-mcp-gateway)"]
        GW["Streamable HTTP (MCP SDK 2.0.0)<br/>PS256 JWT / Redis 限流与会话亲和 / 无 DB 驱动"]
    end

    subgraph GO_DP["Go 1.24 零信任 OCI 沙箱执行平面 (3 个独立服务)"]
        VER["tool-image-verifier (:2893)<br/>mTLS 准入: Cosign + SBOM + Trivy"]
        NODE["tool-runtime-node (:2891)<br/>mTLS SPIFFE / Docker Socket Proxy<br/>ReadonlyRootfs / Seccomp / AppArmor / 65532"]
        EGR["tool-egress-proxy (:2892)<br/>HMAC 能力令牌 / DNS 白名单 / SSRF 拦截"]
    end

    SDK --> AI_CORE
    UI --> AI_HTTP
    AI_HTTP --> AI_CORE
    AI_HTTP --> AI_KB
    AI_HTTP --> AI_MCP
    AI_HTTP --> AI_RT
    AI_HTTP --> AI_CAT

    MCP_C --> GW
    GW <-->|"控制面元信息 & 令牌验签"| AI_MCP
    AI_RT <-->|"TLS 1.3 mTLS"| VER
    AI_RT <-->|"TLS 1.3 mTLS (SPIFFE)"| NODE
    GW <-->|"TLS 1.3 mTLS (SPIFFE)"| NODE
    NODE -->|"唯一出口流量"| EGR
```

### Java 模块分组与同库共置边界（27 张表）
- **控制面模型与知识库存储组**：`ai-core`（6 表，含 `V2__ai_billing_quotas.sql` 新增的 `simpoint_ai_billing_quotas`）与 `ai-knowledge`（4 表，声明 `sameStoreAs = ai-core`），需 PostgreSQL 启用 `vector`（`pgvector`）与 `pg_trgm` 扩展。
- **工具运行时与 MCP 控制面存储组**：`ai-runtime`（8 表）、`ai-mcp`（7 表，`sameStoreAs = ai-runtime`）与 `ai-catalog`（2 表，`sameStoreAs = ai-mcp`）。
- **完全无数据库边缘网关**：`simplepoint-service-mcp-gateway`（模块 `mcp-gateway`，路由前缀 `/`）故意不引入任何 JDBC/JPA 驱动，仅依赖 Redis 与控制面 RPC/验签，实现横向无状态弹性扩展。

---

## 二、多厂商模型路由、`/v1` 兼容网关与 API Key 治理

### 2.1 协议与厂商目录
- **三大上游协议适配器**：`OPENAI`、`ANTHROPIC`、`OPENAI_COMPATIBLE`（覆盖所有兼容 OpenAI 规范的自托管或云厂商端点）。
- **27 家预置厂商标识**：涵盖 `OPENAI`、Anthropic、Google、Azure、DeepSeek、Qwen、Zhipu、Moonshot、MiniMax、Doubao、Ollama、vLLM（`VLLM`）直至通用 `CUSTOM` 自定义接入。
- **8 类模型能力类型**：`LLM`、`EMBEDDING`、`RERANK`、`IMAGE`、`AUDIO`、`MODERATION`、`MULTIMODAL`、`OTHER`。
- **双源供应与安全校验**：支持平台统一纳管（`SYSTEM`）与租户自带密钥（`TENANT` BYOK）；租户配置自定义 Base URL 时强制执行 **SSRF 地址校验**，阻断回环、内网私段与云元数据地址。

### 2.2 标准对外协议端点
网关同时支持同步 JSON 与 **Server-Sent Events（SSE）流式响应**：
- **OpenAI 兼容面**：
  - `GET /v1/models`
  - `POST /v1/chat/completions`
  - `POST /v1/responses`（以及 `/compact`、`/input_tokens`、`/{id}`、`/{id}/input_items`、`/{id}/cancel`）
- **Anthropic 兼容面**：
  - `POST /v1/messages`

### 2.3 API Key、限流、护栏与隐私账本
- **密钥零明文持久化**：API Key 仅在生成/轮换响应时展示一次，数据库仅保存短前缀 `keyPrefix` 与加椒哈希 `secretHash`（支持平滑密钥轮换）。
- **请求限流与大小护栏**：
  - 单 Key 速率限制：`rateLimitPerMinute` 范围 `1..100,000`（默认 `60` 次/分钟）；
  - 单请求体硬边界：总文本上限 `1,000,000` 字符、单次消息上限 `1,000` 条、工具定义上限 `256` 个、输出 Token 上限 `32,768`。
- **仅记元数据计费账本（`simpoint_ai_invocations`）**：记录调用者、租户、模型、状态码、耗时与 Prompt/Completion Token 用量；**严禁持久化用户输入 Prompt 与模型生成正文**，最大限度保障企业数据隐私。
- **AI 预算配额与网关硬熔断（`simpoint_ai_billing_quotas`，`V2__ai_billing_quotas.sql`）**：
  - 支持按 `WORKSPACE`（工作空间）、`API_KEY` 与 `MODEL` 三维度配置 `DAILY` / `MONTHLY` 滚动 UTC 周期 Token 上限与多币种费用上限；管理端点 `/ai/workbench/billing/quotas` 与前端 AI 计费「预算配额」页签完全打通。
  - `AiGatewayAccessServiceImpl` 在每次 `/v1/*` 网关推理前实时核对已启用配额：命中 `WARN` 模式记录告警放行，命中 `BLOCK` 模式立即以 **`RATE_LIMIT`（HTTP `429`）** 硬熔断拦截，防止模型调用预算失控。

---

## 三、知识库与 PostgreSQL `pgvector` RRF 混合检索（RAG）

`ai-knowledge` 直接依托 PostgreSQL 原生扩展实现高性价比、强租户隔离的文档知识库检索，无需引入额外独立向量数据库运维栈：

### 3.1 文档解析与租约式异步索引
- **Apache Tika 20 种格式原生抽取**：`txt`、`md`、`csv`、`json`、`xml`、`html`、`pdf`、`doc`、`docx`、`xls`、`xlsx`、`ppt`、`pptx`、`rtf`、`odt`、`ods`、`odp`、`epub` 以及纯文本直传。
- **异步租约任务队列（`simpoint_ai_knowledge_index_jobs`）**：文档上传落库后生成待索引作业，后台 Worker 通过租约抢占执行分片、调用配置的 `EMBEDDING` 模型生成向量，并原子回写切分片段与检索索引，支持失败重试与增量重建。

### 3.2 三索引融合与 RRF 混合排序
每条知识片段在 PostgreSQL 内维护三类互补索引：
1. **语义向量索引**：`vector(2000)` 列上的 **HNSW Cosine** 近似最近邻索引；
2. **全文检索索引**：`tsvector` 列上的 **GIN** 倒排索引；
3. **模糊字面索引**：`pg_trgm` **GIN** 三元组索引（增强专有名词、编码与短词召回）。

检索支持三种模式：`VECTOR`（纯向量）、`KEYWORD`（纯关键词）与 **`HYBRID`（倒数排名融合 RRF）**：
- 默认融合参数：`RRF k = 60`，`candidateMultiplier = 5`，单路最大候选集 `maxCandidates = 1,000`；
- 如已配置 `RERANK` 模型，可在 RRF 融合后追加精排打分；所有查询在 SQL 层即强制下推 `tenant_id` 与知识库授权范围过滤。

---

## 四、MCP 网关（`2025-11-25`）与 OAuth 2.1 工具发布

`simplepoint-service-mcp-gateway`（基于官方 **MCP Java SDK 2.0.0**，支持协议版本 **`2025-11-25`**）将平台托管或容器化运行的 MCP 工具统一以企业级安全形态对外发布：

- **Streamable HTTP 单入口**：`/mcp/{publication-code}` 同时支持请求/响应与流式通知，基于 Redis 实现分布式会话亲和、限流与服务端变更广播（`notifications/tools/list_changed` 等）。
- **标准 OAuth 2.1 安全接入**：
  - 支持授权码 + **PKCE S256**；
  - 完整暴露 **RFC 9728** 受保护资源元数据与 **RFC 8707** Resource Indicators（精准受众绑定）；
  - 兼容 **CIMD（Client ID Metadata Document）** 与 **DCR（Dynamic Client Registration）**，适配主流 AI IDE 与智能体客户端零手工配置接入；
  - 使用平台统一 **PS256** JWT 验签链路，网关无状态校验权限边界。
- **官方 MCP Registry 目录同步（`ai-catalog`）**：支持定时/按需拉取官方 MCP Registry 元数据供管理员审核并一键纳管进租户工具目录。
- **平台内置 RBAC 受控 MCP 服务端（`/ai/workbench/mcp/platform`）**：
  - 提供标准 **MCP JSON-RPC 2.0**（`initialize` 协议 `2025-03-26`、`ping`、`tools/list`、`tools/call`）及 REST 辅助端点（`GET /tools`、`POST /tools/{name}/call`），并通过 `PlatformMcpTool` SPI 支持模块增量扩展。
  - 内置 4 项只读受控工具：`platform_workspace_context`（工作空间上下文）、`platform_ai_billing_summary`（AI 计费汇总）、`platform_ai_quota_status`（预算配额占用状态）与 `platform_ai_models_list`（可用模型清单，通过 `AiModelDefinitionService` 严格遵循跨模块领域服务边界，零供应商密钥暴露）。
  - **强权控不变量**：`tools/list` 按调用者实时 `AuthorizationContext` 动态过滤未授权工具，`tools/call` 越权调用直接返回 JSON-RPC **`-32003 Forbidden`**，绝不跨租户或绕过 RBAC 泄露数据。

---

## 五、Go 1.24 零信任 OCI 沙箱执行平面

为确保第三方或租户安装的 MCP / AI 工具代码绝无法逃逸、窃取宿主机凭据或扫描企业内网，平台采用 **3 个独立 Go 1.24 轻量微服务** 构建纵深防御执行平面：

```mermaid
sequenceDiagram
    participant CP as Java ai-runtime 控制面
    participant VER as tool-image-verifier (:2893)
    participant NODE as tool-runtime-node (:2891)
    participant EGR as tool-egress-proxy (:2892)

    CP->>VER: 1. mTLS 镜像准入请求 (不可变 digest)
    VER->>VER: 校验 Cosign 签名 -> 校验 SPDX/CycloneDX SBOM -> Trivy 漏洞门禁
    VER-->>CP: 准入通过 (Fail-Closed: 任一步失败即拒绝)

    CP->>NODE: 2. mTLS (SPIFFE) 签发租约 + fencing token 启动容器
    NODE->>NODE: 只读根文件系统 / CapDrop ALL / 65532:65532<br/>Seccomp + AppArmor / 256MiB-2GiB / 128-512 PIDs
    NODE->>NODE: runtime-launcher 从 0400 临时文件注入 ENV_AT_EXEC<br/>(严禁写入 Docker Config.Env!)
    NODE->>EGR: 3. 容器内唯一外网通道 (携带 HMAC 能力令牌)
    EGR->>EGR: 验签 + 域名白名单 + 拦截内网/元数据 IP (SSRF)
```

### 三服务职责与硬安全边界

| Go 服务 | 默认端口 | 核心安全机制 |
| --- | :---: | --- |
| **`simplepoint-service-tool-runtime-node`** | `2891` | • 强制 **TLS 1.3 双向 mTLS + SPIFFE ID** 鉴权：节点身份 `runtime-node/{id}`，仅接受来自 `ai-control-plane` 与 `mcp-gateway` 的客户端证书<br/>• 通过受限 **Docker Socket Proxy** 操作引擎，绝不直接暴露宿主机 Docker Daemon<br/>• 租约 + **Fencing Token** 防脑裂：过时租约请求一律返回 **`409 Conflict`**<br/>• 严格容器基线：仅允许 **digest 锁定** 镜像、非特权用户 `65532:65532`、`ReadonlyRootfs`、`CapDrop ALL`、`no-new-privileges`、自定义 **Seccomp** 与 **AppArmor** Profile、资源上限 `256MiB–2GiB` 内存与 `128–512` PIDs<br/>• 秘密零落盘泄露：内置 `runtime-launcher` 在 `exec` 启动瞬间从 `0400` 受保护秘密文件读取并注入 `ENV_AT_EXEC`，**绝不将凭据放入 Docker `Config.Env`**（避免 `docker inspect` 泄露） |
| **`simplepoint-service-tool-egress-proxy`** | `2892` | • 容器默认置于无直连外网的隔离网络，所有出站 HTTP（`:80`）与 HTTPS CONNECT（`:443`）必须经此无状态代理<br/>• 强验 **HMAC 能力令牌**（`SIMPLEPOINT_TOOL_EGRESS_SIGNING_KEY`），绑定实例与允许域名清单<br/>• 解析目标主机 IP 后二次校验，严格拦截回环、RFC1918 私网、链路本地与云厂商元数据 IP（防 DNS Rebinding & SSRF） |
| **`simplepoint-service-tool-image-verifier`** | `2893` | • **TLS 1.3 mTLS**、默认 **Fail-Closed** 三步供应链准入闸门：<br/>  1. **Cosign** 密钥或无密钥（Keyless）镜像签名校验<br/>  2. 已签名的 **SPDX / CycloneDX SBOM** 证明核验<br/>  3. **Trivy** 漏洞严重级别门禁扫描 |

---

## 六、相关参考与延伸阅读
- 模型接口参数样例与历史补充说明参见：[`doc/ai/model_api.md`](../ai/model_api.md) 与 [`simplepoint-services/simplepoint-service-ai/README.md`](../../simplepoint-services/simplepoint-service-ai/README.md)。
- 镜像构建、Cosign 签名与 SBOM 流水线参见：[`doc/deployment/container_images.md`](../deployment/container_images.md)。
