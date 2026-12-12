# 平台演进规划、已知工程缺口与中长期路线图

本篇基于当前仓库最新代码基线，客观盘点 SimplePoint 已经沉淀完成的平台里程碑，**如实列出源码级核验发现的 P0/P1 工程一致性缺口**，并给出面向企业级低代码、数据治理、AI 与云原生交付的中长期演进路线图。

---

## 一、已完成的核心平台里程碑

| 领域 | 已交付并经门禁/集成验证的能力基线 |
| --- | --- |
| **模块化组合底座** | 37 个 `@PlatformModule` 生产模块全覆盖、单机/微服务/混合同码部署、`ServiceRouter` 虚拟线程隔离、逐模块 OAuth2 身份、离线安装器 29 命令体系与多库存储隔离 |
| **企业安全与多租户** | OAuth 2.1 / OIDC (`PS256` 密钥环轮换)、MFA/TOTP、外部 IdP 绑定、Step-Up 二次确认、三态作用域与四态受众矩阵、套餐权益账本、ANTLR4 行级数据权限、列级字段四道防线、表单驱动权限自动化与完整审计台账 |
| **DNA 数据平台** | 隔离类加载器多版本 JDBC 驱动管理、10 种方言、元数据自动同步、受控 SQL 控制台、Apache Calcite 1.40 跨库联邦 SQL、`:15432` DNA JDBC 服务与表单物理表所有权协议 |
| **APP 低代码与公式** | 41 个前后端对齐表单组件、主子表/关联/流水号/RE2 校验/8 类聚合约束、24 步 DAG 执行编排、独立零依赖 67 函数公式引擎（含工作日历）与双模式可视化编辑器、应用包导出导入与正式下线撤权 |
| **流程与统一调度** | 安全硬化嵌入式 Flowable 8.0.0（零 Boot Starter、BPMN 白名单、双世代成员投影、三方协同删史）+ `db-scheduler` 15.6.0 平台/租户双作用域统一调度中心（工作日历、代数围栏、熔断告警、表单 `ScheduleRule` 闭环） |
| **AI 与零信任沙箱** | 27 厂商 `/v1` OpenAI/Anthropic 兼容网关、`pgvector` RRF 混合 RAG、MCP `2025-11-25` 无状态 OAuth 2.1 网关、3 个 Go 1.24 零信任 OCI 沙箱服务（mTLS SPIFFE / Cosign+SBOM+Trivy / HMAC 出口代理） |
| **前端工程与质量门禁** | React 19 + AntD 6 + Rsbuild/MF 2.8（Host + 7 Remote 64 入口）、12 宿主单例、8 页签保活、Classic/Material 3 双外观、AST 强制 UI 审计与 4 阶段 GitHub Actions CI |

---

## 二、P0 / P1 已知工程缺口清单（基于源码审计）

以下缺口均来自当前代码仓库逐项核对，计划在下一迭代优先收口，以彻底消除文档、开发体验与容器交付之间的“最后一公里”断层：

### P0 — 开发编排与容器构建覆盖一致性（高优先）
1. **补齐独立 `scheduler` 服务与 `rabbitmq` 的容器编排**：
   - 现状：`simplepoint-service-scheduler`（端口 `2668`）已具备完整业务实现与模块注册，但尚未加入根目录 `docker-compose.yml` 与 `docker-bake.hcl`；根目录 `docker-compose.yml` 亦未内置 `rabbitmq` Broker 容器（目前仅在 `doc/deployment/rabbitmq/` 保留拓扑模板）。
   - 目标：将 `scheduler` 服务镜像目标与 `rabbitmq`（加载标准拓扑与健康探针）纳入 `docker-bake.hcl` 与 `docker-compose.yml`，令容器化微服务栈开箱即具备完整异步事件与独立调度能力。
2. **对齐 `build_images.sh`、`sign_images.sh` 与 `./dev`（`devctl.sh`）服务清单**：
   - 现状：`docker-bake.hcl` 已包含 `app` 与 `workflow`，但 `scripts/shell/build_images.sh` 的 `ALL_TARGETS` 与 `sign_images.sh` 尚未补齐 `app`、`workflow`、`scheduler`；本地无 Docker 脚本 `scripts/shell/devctl.sh` 亦未纳入 `app`、`workflow`、`scheduler` 三个独立服务。
   - 目标：统一各脚本的服务清单单一事实源，补齐 `Dockerfile` 与签名发布链路，使 `./dev up full` 与 `build_images.sh --load` 覆盖全部生产服务。
3. **清理空壳占位模块**：
   - 现状：`simplepoint-security-servlet` 当前为遗留空占位模块。
   - 目标：评估确认无外部依赖后彻底归档清理，进一步精简 Gradle 构建图。

### P1 — 生产治理与治理细粒度补强
4. **AI 计费与额度硬配额治理**：
   - 现状：`simpoint_ai_invocations` 已记录元数据与 Token 用量，入口已有每分钟限流与请求体上限，但缺少按租户 / API Key / 模型维度的 **日/月 Token 或费用硬预算配额与超额告警/阻断**。
   - 目标：新增预算策略表、Redis 滑动聚合计数与异步对账账本，支持软告警与硬熔断双模式。
5. **DNA 表单运行时物理 DDL 方言扩展**：
   - 现状：DNA 联邦与元数据查询支持 10 种方言，但 APP 表单托管物理表的 DDL 运行时治理目前优先支持 **PostgreSQL 与 MySQL**。
   - 目标：按企业客户数据库诉求，逐步将表单物理表托管与所有权协议扩展至达梦（DM）、Kingbase、Oracle 与 SQL Server。

---

## 三、中长期架构演进蓝图

```mermaid
flowchart LR
    P1["阶段一：工程交付闭环<br/>• 补齐 scheduler/rabbitmq/app/workflow 全栈脚本与镜像<br/>• 清理空壳模块<br/>• 完整 E2E 自动化矩阵常态化"] --> P2["阶段二：低代码与数据智能深化<br/>• APP 低代码页面/仪表盘/报表视图<br/>• DNA 表单运行时国产数据库 DDL 扩展<br/>• AI 租户预算配额 + 表单/流程 Agent 编排"]
    P2 --> P3["阶段三：云原生与开放生态<br/>• 官方 Helm Chart / K8s Operator<br/>• OpenAPI 3.1 规范自动生成与多语言 SDK<br/>• 多语言文档（英文站）与插件市场生态"]
```

### 3.1 APP 低代码应用扩展
- **视图形态扩展**：在现有「标准资源列表 + 抽屉表单 + 看板/打印/导出」基础上，扩展面向业务人员的 **低代码分析仪表盘（图表/KPI 卡片组件）、透视统计视图与自定义门户页**，复用同一套 DNA 联邦查询与行/列字段权控引擎。
- **跨表单与事件触发编排深化**：在现有「表单 → 权限自动化」「表单 → Flowable 审批」「表单 → 统一调度中心」三板斧基础上，补齐结构化 **跨表单规则触发与字段级 Webhook 回调（带签名与重放审计）**。

### 3.2 AI 与低代码/数据底座双向融合
- **受控平台内建 MCP 工具集**：将 DNA 只读联邦查询、APP 表单受权检索/起草、流程待办摘要与调度查询封装为遵守当前用户 RBAC + 行列权限的官方内建 MCP 工具，实现 **“AI 助手绝不越权查到用户本身看不见的字段”**。
- **可观测与成本中心**：补充租户级 AI 成本分摊报表、模型降级路由策略（Fallback / 延迟熔断）与知识库检索命中率评测工具。

### 3.3 云原生运维与开发者生态
- **Kubernetes 标准化交付**：沉淀官方 **Helm Chart**，将离线安装器作为 Helm `pre-install` / `pre-upgrade` Job 自动执行 `migrate` 与 `verify`，实现零人工干预的 K8s 滚动升级与安全回滚。
- **契约与多语言文档生态**：自动从 `@ModuleHttp` 控制器生成与维护 OpenAPI 3.1 规范及 TypeScript/Java 客户端 SDK；在当前完整中文文档基线上同步建设英文技术文档站。
