# 本地开发、Docker Compose、单机生产部署与离线安装指南

SimplePoint 支持 **无 Docker 原生本地开发（`./dev` CLI）**、**全栈容器编排（`docker-compose.yml`）** 以及 **单机全模块聚合生产部署（`simplepoint-service-standalone` + 离线安装器 `simplepoint-platform-installation-host`）** 三种交付路径。

---

## 一、基础环境前提

| 依赖 | 最低/锁定要求 | 用途 |
| --- | --- | --- |
| **JDK** | **JDK 21**（Temurin / Microsoft OpenJDK 21） | 所有后端 Java 服务的编译与运行 |
| **Node.js & pnpm** | **Node.js 24.19.0** + **pnpm 11.15.1** | `simplepoint-react` 微前端开发、构建与门禁审计 |
| **PostgreSQL** | **PostgreSQL 17**（含 `pgvector` 与 `pg_trgm` 扩展） | 全平台主库与 AI 知识库向量检索 |
| **Redis** | **Redis 7+** | 会话、授权版本缓存、限流、MCP 亲和与通知分发 |
| **RabbitMQ** | **RabbitMQ 3.13 / 4.x**（微服务部署或启用可靠事件时） | 跨服务可靠事件总线的 Broker |
| **MinIO / S3** | 兼容 S3 的对象存储 | 平台附件、表单文件与知识库文档存储 |
| **Consul** | **Consul 1.18+**（仅微服务模式） | 服务发现与集中配置（单机聚合模式无需 Consul） |
| **Go** | **Go 1.24**（仅开发/构建 AI OCI 沙箱服务时） | `tool-runtime-node` / `tool-egress-proxy` / `tool-image-verifier` |

---

## 二、本地开发方式

### 方式 A：单机全模块本地开发（最轻量，推荐日常业务研发）
单机聚合宿主 `simplepoint-service-standalone` 在单 JVM 内组合全部 37 个生产模块（含 `dna`、`app`、`workflow`、`scheduler`、`ai`），**无需启动 Consul 或 RabbitMQ 集群**：
1. 准备好本地 PostgreSQL（带 `pgvector`）与 Redis；
2. 首次建库使用离线安装器完成数据库迁移与基础数据准备（详见第四节）；
3. 启动单机后端：
   ```bash
   ./gradlew :simplepoint-services:simplepoint-service-standalone:bootRun
   ```
4. 如需实时热更新调试前端，在 `simplepoint-react/` 目录执行：
   ```bash
   pnpm install --frozen-lockfile
   pnpm dev:host
   ```
   按需并行启动正在开发的 Remote（如 `pnpm --filter @simplepoint/app dev` 或 `pnpm --filter @simplepoint/scheduler dev`）。

### 方式 B：原生多服务开发工具 `./dev`（不依赖 Docker）
根目录 `./dev`（封装 [`scripts/shell/devctl.sh`](../../scripts/shell/devctl.sh)）用于本机快速编排 Consul + 多 Java 微服务开发：

```bash
# 1. 初始化私有环境文件（权限自动收敛为 0600，绝不提交 Git）
cp config/dev.env.example .simplepoint/dev.env
# 编辑 .simplepoint/dev.env 指向本机 PostgreSQL / Redis / Consul

# 2. 环境体检与初始化（Profile 支持 core / ai / full）
./dev doctor full
./dev init full

# 3. 启动、查看状态与日志
./dev up full              # 可加 --backend-only 跳过前端
./dev status
./dev logs common --follow
./dev restart dna
./dev down full
```

> **当前 `./dev` Profile 覆盖范围说明**：
> - `core`：`authorization (9000)`、`common (7000)`、`host (8080)`
> - `ai`：`core` + `ai (2888)`、`mcp-gateway (2890)`
> - `full`：`ai` + `auditing (6000)`、`dna (2777)`
> - *注意*：`app`、`workflow`、`scheduler` 独立微服务的 `./dev` 编排尚未合入 `devctl.sh`，当前开发这三类能力建议优先使用 **单机聚合宿主** 或独立 `bootRun`（已记入 [演进规划](../07-roadmap/01-architecture-roadmap.md)）。

---

## 三、全栈 Docker Compose 编排

根目录 [`docker-compose.yml`](../../docker-compose.yml) 定义了 **20 个容器服务、6 个卷与 4 个内部隔离网络**：

| 分层 | 服务清单 | 网络与安全隔离设计 |
| --- | --- | --- |
| **基础中间件（5）** | `postgres`（内置 `pgvector`）、`redis`、`minio`、`minio-init`、`consul` | `simplepoint_postgres_data`、`simplepoint_redis_data`、`simplepoint_minio_data` 持久化卷；`runtime-postgres` 为 `internal: true` 内部网 |
| **引导与 PKI（2）** | `bootstrap`（配置与初态检查）、`runtime-pki`（签发 mTLS SPIFFE 证书） | `simplepoint_runtime_pki` 证书卷 |
| **Java 业务微服务（9）** | `authorization`、`common`、`auditing`、`dna`、`app`、`workflow`、`ai`、`mcp-gateway`、`host` | 统一由 `host`（WebFlux 网关）承接外部入口，后端服务通过内部网络互通 |
| **Go OCI 零信任沙箱（4）** | `docker-socket-proxy`、`tool-egress-proxy`、`tool-image-verifier`、`tool-runtime` | `runtime-engine` / `runtime-egress` / `runtime-transport` 三重 `internal: true` 零外网隔离网络；`simplepoint_runtime_secrets` 使用 `tmpfs (16m, uid=65532, mode=0700)` 内存卷杜绝秘密落盘；`simplepoint_trivy_cache` 缓存漏洞库 |

> **当前 Compose 覆盖边界**：`docker-compose.yml` 与 `docker-bake.hcl` 尚未包含独立 `scheduler` 容器与独立的 `rabbitmq` Broker 容器；RabbitMQ 拓扑模板位于 [`doc/deployment/rabbitmq/`](../deployment/rabbitmq/)。

### 镜像构建、Bake 与供应链签名
项目采用 **Docker Buildx Bake（[`docker-bake.hcl`](../../docker-bake.hcl)）** 统一管理 15 个目标镜像构建，并配套 [`scripts/shell/build_images.sh`](../../scripts/shell/build_images.sh) 与 [`scripts/shell/sign_images.sh`](../../scripts/shell/sign_images.sh)：
```bash
# 本地并行构建并加载到 Docker 引擎
scripts/shell/build_images.sh --load

# 推送至镜像仓库并附带 SLSA Provenance + SPDX SBOM + Cosign 签名
SIMPLEPOINT_IMAGE_REGISTRY=<your-registry> SIMPLEPOINT_IMAGE_TAG=<semver> \
  scripts/shell/build_images.sh --push --sign
```
完整的镜像命名规则、OCI 标签、Cosign 验证与 Trivy 策略请参阅 [`doc/deployment/container_images.md`](../deployment/container_images.md)。

---

## 四、单机生产部署与离线安装器 CLI 全流程

在生产环境中，平台严格执行 **特权安装与业务运行分离**：运行态服务严禁开启自动建表或自动 DDL，所有建表、基础数据、RabbitMQ 拓扑预置与历史库纳管必须由离线可执行包 **`simplepoint-platform-installation-host`** 在受控维护窗口中完成。

```mermaid
flowchart LR
    P["1. 准备 0600 私有配置<br/>/private/installation.properties"] --> PLAN["2. plan<br/>校验模块依赖/存储绑定/迁移计划"]
    PLAN --> MIG["3. migrate<br/>执行 @ModuleMigrations 建表与升级"]
    MIG --> VER["4. verify<br/>校验表结构/历史校验和/零漂移"]
    VER --> PROV["5. provision-review / provision<br/>(及可选 broker / ownership / tenants 纳管)"]
    PROV --> RUN["6. 启动 simplepoint-service-standalone<br/>(只读 Schema 校验 + 业务服务上线)"]
```

### 4.1 打包分发产物（强制携带完整前端产物）
> ⚠️ **严禁** 在生产发行打包命令中使用 `-Psimplepoint.frontend.skip=true`（该参数仅限后端单元测试）。`installDist` / `distZip` / `distTar` 会自动触发 `verifyFrontendDistribution`，核验内嵌前端入口和所有声明 JS/CSS 资产完整存在。

```bash
# 构建离线安装器与单机全量服务发行包
./gradlew \
  :simplepoint-platform:simplepoint-platform-installation-host:installDist \
  :simplepoint-services:simplepoint-service-standalone:installDist
```

### 4.2 准备权限受控的安装配置
`InstallationFiles` 在代码层强制校验配置文件必须为 **仅属主可读写的普通文件（`chmod 600`）**，禁止符号链接与同组/其他用户可读，否则拒绝启动：
```bash
install -m 600 /dev/null /private/installation.properties
# 在其中写入 simplepoint.modules.active、数据库连接、凭据与目标策略
```

### 4.3 离线安装器全部 29 条标准命令分组（`InstallationMain`）
调用格式统一为：`<installation-host-bin> <command> /private/installation.properties`

| 命令分组 | 命令列表 | 用途说明 |
| --- | --- | --- |
| **规划、迁移与校验** | `plan`、`migrate`、`verify` | 计算模块组合计划、执行不可变版本化 SQL 迁移（覆盖全部业务表、Flowable 45 表、`db-scheduler` 3 表与共享表）、核验校验和零漂移 |
| **基础数据与凭证预置** | `provision-review`、`provision` | 先审阅后写入初始化角色、引导账户与模块间调用策略 |
| **事件 Broker 拓扑** | `broker-review`、`broker` | 先审阅后幂等创建 RabbitMQ Exchange/Queue/DLQ/ACL（避免在生产业务运行态自动声明拓扑） |
| **老版本迁移与多租户纳管** | `legacy-review`、`legacy-adopt`<br/>`schema-review`、`schema-adopt`<br/>`tenants-review`、`tenants-adopt` | 面向升级自旧版本的存量库，先生成只读审阅报告再安全纳管历史迁移账本、Schema 归属与租户数据 |
| **DNA 物理表所有权全流程** | `ownership-review`、`ownership-install`、`ownership-verify`、`ownership-activate-fresh`<br/>`ownership-inventory-review` / `verify`<br/>`ownership-target-review` / `verify`<br/>`ownership-schema-review` / `verify`<br/>`ownership-adoption-review` / `adopt` / `verify`<br/>`ownership-cleanup-review` / `adopt` / `verify` | 治理并纳管 APP/DNA 表单动态物理表与目标数据源所有权，包含盘点、目标库审查、Schema 对齐、纳管切换与退役清理闭环 |

### 4.4 上线后必做双验证
后端健康检查（`/actuator/health`）`UP` **不足以证明前端 UI 可用**。每次部署后必须同时验证：
1. **服务健康与数据库/事件状态**：检查 `/actuator/health` 确认业务就绪态为 `UP`，独立排查事件传输健康指示器；
2. **微前端清单与静态入口可达**：请求宿主入口页与各模块 `mf-manifest.json` 及其声明的核心 JS/CSS 资产返回 `200 OK` 且无 404/MIME 错配。

---

## 五、关键环境变量速查

| 环境变量 | 说明 |
| --- | --- |
| `SIMPLEPOINT_POSTGRES_HOST` / `PORT` / `DATABASE` / `USERNAME` / `PASSWORD` | PostgreSQL 连接信息（需启用 `pgvector`、`pg_trgm`） |
| `SIMPLEPOINT_REDIS_HOST` / `PORT` / `PASSWORD` | Redis 连接信息 |
| `CONSUL_HTTP_ADDR` / `CONSUL_HTTP_TOKEN` | 微服务模式 Consul 地址与 ACL 令牌 |
| `SIMPLEPOINT_AUTH_KEYRING_*` | `PS256` 签名密钥环配置（生产环境严禁使用开发默认密钥） |
| `SIMPLEPOINT_TOOL_EGRESS_SIGNING_KEY` | Go `tool-egress-proxy` 能力令牌 HMAC 签名密钥 |
| `SIMPLEPOINT_SCHEDULER_ENGINE_ENABLED` | 是否在本实例开启 `db-scheduler` 后台轮询执行器 |
| `SIMPLEPOINT_IMAGE_REGISTRY` / `SIMPLEPOINT_IMAGE_TAG` | 容器镜像仓库前缀与发布版本标签 |
