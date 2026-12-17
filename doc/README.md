# SimplePoint Dashboard 中文技术文档中心

欢迎来到 **`open-simplepoint-dashboard`** 官方中文文档中心。本套文档基于当前仓库代码（JDK 21 / Spring Boot 4.0.1 / Spring Security 7.0.2 / React 19 / Ant Design 6 / Rsbuild + Module Federation 2.8 / Go 1.24）全面重构，力求做到 **架构边界清晰、技术细节准确、与源码 100% 对齐**。

---

## 一、按角色推荐阅读路线

| 你的角色 | 推荐阅读顺序 |
| --- | --- |
| **系统架构师 / 技术负责人** | [01 系统总体架构](01-architecture/01-system-overview.md) → [02 模块化组合架构](01-architecture/02-modular-composition.md) → [04 持久化与离线迁移](01-architecture/04-data-persistence-and-migrations.md) → [05 可靠事件总线](01-architecture/05-reliable-events.md) → [08 公共插件体系](08-plugin-platform/01-plugin-architecture-and-lifecycle.md) → [07 演进规划](07-roadmap/01-architecture-roadmap.md) |
| **后端开发工程师** | [01 系统总体架构](01-architecture/01-system-overview.md) → [02 安全与权控全册](02-security-governance/03-authorization-rbac-data-field-scope.md) → 对应业务引擎文档（`03-business-engines/`） → [08 扩展点与 SDK](08-plugin-platform/02-extension-points-and-lowcode-sdk.md) → [API 与集成总览](06-operations-and-guides/01-api-and-integration-reference.md) → [贡献指南](../CONTRIBUTING.md) |
| **前端开发工程师** | [微前端与模块联邦架构](05-frontend/01-microfrontend-architecture.md) → [平台 UI 组件与 Schema 规范](05-frontend/02-platform-ui-standards.md) → [APP 低代码表单引擎](03-business-engines/02-app-lowcode-form-engine.md) → [08 扩展点与 SDK](08-plugin-platform/02-extension-points-and-lowcode-sdk.md) → [API 与查询协议](06-operations-and-guides/01-api-and-integration-reference.md) |
| **运维 / 安全 / SRE** | [服务拓扑与路由](01-architecture/03-service-topology.md) → [认证加固与密钥轮换](02-security-governance/01-authentication-and-oauth2.md) → [08 插件装卸治理](08-plugin-platform/03-plugin-governance-migration-and-uninstall.md) → [本地开发、容器与单机离线安装](06-operations-and-guides/02-local-development-and-deployment.md) → [测试、CI 与故障排查](06-operations-and-guides/03-testing-ci-and-troubleshooting.md) |
| **低代码 / 流程 / 财务实施顾问** | [多租户与权益账本](02-security-governance/02-multi-tenancy-and-entitlements.md) → [DNA 数据平台](03-business-engines/01-dna-data-platform.md) → [APP 低代码表单引擎](03-business-engines/02-app-lowcode-form-engine.md) → [公式引擎](03-business-engines/03-calculation-engine.md) → [流程中心](03-business-engines/04-workflow-center.md) → [09 发票管理与财务集成](09-invoice-management/01-overview-and-ux-design.md) |

---

## 二、全量文档地图

### 01 · 总体架构与核心底座（`doc/01-architecture/`）
1. [系统总体架构与技术栈全景](01-architecture/01-system-overview.md) — 平台定位、技术栈锁定版本、分层架构图、133 模块与边界校验规则
2. [模块化组合架构（单机 / 微服务 / 混合部署）](01-architecture/02-modular-composition.md) — `@PlatformModule` 元模型、37 个生产模块清单、`ServiceRouter` 虚拟线程隔离、逐模块 OAuth2 身份与两阶段引导
3. [服务拓扑、网关路由与通信协议](01-architecture/03-service-topology.md) — 14 个服务端口矩阵、WebFlux 网关全量路由、SPA 分流与单机 `HashRouter`、南北向/东西向通信协议
4. [数据持久化、多库存储绑定与离线迁移体系](01-architecture/04-data-persistence-and-migrations.md) — 实体/仓储基类、`$query` 协议、多库隔离、`@ModuleMigrations`、~185+ 核心数据表全景、物理所有权协议与离线安装器 CLI
5. [平台可靠事件总线（Outbox / Inbox / RabbitMQ）](01-architecture/05-reliable-events.md) — 32 KiB 事件信封、三表租约状态机、事务提交与 ACK 语义、7 个逻辑归属方完整 Exchange/Queue 拓扑与死信审计重放

### 02 · 安全、身份、多租户与权控（`doc/02-security-governance/`）
6. [认证中心、OAuth2.1 / OIDC 与安全加固](02-security-governance/01-authentication-and-oauth2.md) — 过滤链顺序、`PS256` 密钥环轮换、MFA/TOTP、外部 IdP 绑定与 SSRF 防护、非浏览器凭证会话、Step-Up 二次确认与 S2S 认证
7. [多租户架构、工作空间模型与套餐权益账本](02-security-governance/02-multi-tenancy-and-entitlements.md) — 三类运行时作用域 vs 四类资源受众兼容矩阵、组织与成员管理、套餐权益账本、老库纳管与受管导航树
8. [RBAC、资源目录、行级数据权限、列级字段权限与权限自动化](02-security-governance/03-authorization-rbac-data-field-scope.md) — 鉴权与 `verified-v8` 缓存链路、部署世代与正式下线撤权、ANTLR4 数据权限表达式、列级字段四道防线、表单驱动权限自动化引擎与审计台账

### 03 · 核心业务引擎设计（`doc/03-business-engines/`）
9. [DNA 数据接入、联邦查询与运行时治理引擎](03-business-engines/01-dna-data-platform.md) — 隔离类加载器 JDBC 驱动、10 方言 + SPI、元数据工作台、Calcite 1.40 联邦 SQL、DNA JDBC 驱动（`:15432`）、表单物理表治理与所有权
10. [APP 低代码应用与表单引擎](03-business-engines/02-app-lowcode-form-engine.md) — 43 个前后端对齐表单组件全表（含 `field.phone@1` 国际区号自适应手机号与 `field.location@1` 地理定位存证）、主子表非破坏性演进/关联关系/流水号/动态默认值/RE2 校验/8 类聚合约束、24 步 DAG 执行编排、跨应用经营分析驾驶舱、全场景 OA/ERP/CRM/HR 闭环与最小权限上下文投影
11. [独立公式计算引擎与可视化公式编辑器](03-business-engines/03-calculation-engine.md) — 零依赖 Java 21 计算内核、ANTLR4 Java/TS 双端文法对齐、67 个标准函数全表（含工作日历）、38 位十进制精度与受控可视化编辑器
12. [流程中心与 Flowable 8.0 审批引擎](03-business-engines/04-workflow-center.md) — 嵌入式 Flowable 8.0.0 安全硬化、OA 转交/委派回交/加抄送/催办冷却/审批代理规则（V8）、表单契约绑定、审批自动化双向协同、成员名称投影与三方协同删史
13. [统一任务调度中心与工作日历体系](03-business-engines/05-scheduler-center.md) — `db-scheduler` 单队列持久化、平台/租户双作用域与配额、三种调度模式与 `HolidayPolicy`、代数围栏/重试/熔断告警、可信 RPC、删单撤任务与历史自举清理
14. [AI 工作台、知识库 RAG、MCP 网关与 Go OCI 沙箱](03-business-engines/06-ai-and-mcp-platform.md) — 27 厂商与 `/v1` 兼容网关、V2 预算配额与 429 熔断、平台内置 RBAC 受控 MCP 服务端（JSON-RPC 2.0）、`pgvector` RRF 混合检索、MCP `2025-11-25` 网关与 OAuth 2.1、3 个 Go 零信任沙箱服务

### 04 · 平台公共治理与支撑服务（`doc/04-platform-services/`）
15. [国际化、对象存储、通知与 SSE、个人工作台、审计限流、Redis 浏览器与考勤通讯录支撑](04-platform-services/01-common-governance-services.md) — 8 大公共基础能力域（含考勤引擎 V2 原始打卡审计/服务端 CSV/夜间自动核算/锁账、通讯录隐私可见策略与安全 CSV/vCard 导出、平台移动端推送运维台与离职全域会话回收）的存储模型、安全边界与接口契约

### 05 · 前端微前端架构与 UI 开发规范（`doc/05-frontend/`）
16. [微前端架构、模块联邦与运行时生命周期](05-frontend/01-microfrontend-architecture.md) — Host + 7 个 Remote 全景、12 个宿主单例、动态路由与预加载、工作区 Query 隔离、8 页签软保活、双外观预设与体积门禁
17. [平台统一 UI 组件体系与 Schema 驱动开发规范](05-frontend/02-platform-ui-standards.md) — `/schema` 协议、地区自适应手机号/日期/货币规范、`SimpleTable`/`DataTable`/`SForm`/`TableActions`/`ResourceDrawer` 选型矩阵与 AST 强制合规审计

### 06 · API 规范、部署运维与排障指南（`doc/06-operations-and-guides/`）
18. [HTTP API 规范、查询协议与全模块端点总览](06-operations-and-guides/01-api-and-integration-reference.md) — 统一响应/错误信封、`$query` 协议、7 大命名空间端点索引与外部集成接入方式
19. [本地开发、Docker Compose、单机生产部署与离线安装指南](06-operations-and-guides/02-local-development-and-deployment.md) — Docker Compose、`./dev` CLI、单机聚合离线安装全流程、环境变量手册与容器构建签名规范
20. [测试体系、CI/CD 质量门禁与故障排查手册](06-operations-and-guides/03-testing-ci-and-troubleshooting.md) — GitHub Actions 4 阶段流水线、`verify_platform.sh` 与高频故障定位清单

### 07 · 演进规划与路线图（`doc/07-roadmap/`）
21. [平台演进规划、已知工程缺口与中长期路线图](07-roadmap/01-architecture-roadmap.md) — 阶段里程碑盘点、基于当前代码的 P0/P1 工程补齐项与中长期平台演进蓝图

### 08 · 公共插件体系与低代码扩展标准（`doc/08-plugin-platform/`）
22. [公共插件架构、安装卸载生命周期与安全隔离标准](08-plugin-platform/01-plugin-architecture-and-lifecycle.md) — 三态分级插件运行时（原生编排 / 远程热插拔 / 低代码声明式扩展）、控制面分层、平台与租户双层启停状态机及零信任安全边界
23. [全平台统一扩展点规范与低代码自定义扩展 SDK](08-plugin-platform/02-extension-points-and-lowcode-sdk.md) — 8 大标准扩展点（表单组件、同步/异步生命周期钩子、门户卡片、驾驶舱数据源与卡片、权控菜单、通道 Provider、事件调度、AI/MCP 工具）、低代码自定义扩展护栏与移动端兼容协议
24. [插件包格式、多租户安装启停与安全卸载治理规范](08-plugin-platform/03-plugin-governance-migration-and-uninstall.md) — `.sppkg` 插件包与 `sepp/v1` 清单、六道校验门禁、控制面数据模型、影响面预检、正式下线撤权与卸载后历史只读优雅降级矩阵

### 09 · 发票管理与财务集成设计（`doc/09-invoice-management/`）
25. [发票管理总体架构与极简用户体验设计](09-invoice-management/01-overview-and-ux-design.md) — 四层模块拓扑与“底层极严谨、表层极简单”的渐进式交互设计（普通员工 3 步报销/拆票/分享、财务三灯体检与整票溯源、管理员 3 分钟开箱即用）
26. [发票领域模型、多级查重、多科目合开一票与跨流程复用算账设计](09-invoice-management/02-domain-model-dedup-and-allocation.md) — 10 张 `simpoint_inv_*` 核心表与 ER 模型、四级查重指纹、三层分摊账本、价税精确拆分与尾差归口算法、含税/不含税双模式预算口径、跨人共享授权、同步行锁并发防双花与红冲级联风控
27. [三级识别解析引擎、多通道验真 SPI 与税务合规风控设计](09-invoice-management/03-parsing-ocr-verification-and-compliance.md) — L1 原生 XML/OFD/PDF 零成本解析 → L2 商用 OCR SPI → L3 平台 AI 视觉兜底、内置沙箱与多通道密文路由、初验/付款前复验双阶段防伪及可配置税务合规规则引擎
28. [发票插件化装配、低代码财务闭环联动与移动端全链路设计](09-invoice-management/04-plugin-integration-finance-and-mobile.md) — 发票作为 `sepp/v1` 旗舰插件的 6 类扩展贡献、`field.invoice@1` 组件契约、与现有费用报销/对公付款/对账/凭证/预算/驾驶舱的联动闭环、移动端收票拆报方案与 3 阶段验收矩阵

---

## 三、配套专项参考与历史归档

为保障测试脚本、容器构建元数据与历史交付审计证据链完整，以下资产目录予以保留并与新版文档并存：

| 目录 / 文件 | 用途与定位 |
| --- | --- |
| [`doc/deployment/container_images.md`](deployment/container_images.md) | 容器镜像命名、Bake 构建、SLSA Provenance、SBOM 与 Cosign 签名规范（与 Dockerfile OCI 元数据链接对齐） |
| [`doc/deployment/sql/`](deployment/sql/) | 历史手工 SQL 演进脚本归档（由部分历史升级与纳管回归测试引用；新环境请统一使用 `@ModuleMigrations` + 离线安装器） |
| [`doc/deployment/rabbitmq/`](deployment/rabbitmq/) | 独立微服务部署使用的 RabbitMQ 拓扑 JSON 定义与示例 Compose |
| [`doc/design/`](design/) | 各大型专题（模块化组合、APP 表单引擎、DNA 数据底座、公式/关联交付、流程中心、权限泛化等）的历史设计计划与阶段验收记录 |
| [`doc/reviews/`](reviews/) | 历史架构与代码组织评审归档 |
| [`doc/release-notes/`](release-notes/) | 历史功能上下线与变更说明归档 |
| [`doc/validation/`](validation/) 与 [`doc/verification/`](verification/) | 历史生产/准生产专项验收记录、矩阵 JSON 与部署证据 |
| 各模块目录内 `README.md` | 贴近源码的模块级运行与契约说明（如 [`simplepoint-events/README.md`](../simplepoint-events/README.md)、[`simplepoint-calculation/README.md`](../simplepoint-calculation/README.md)、[`simplepoint-react/README.md`](../simplepoint-react/README.md)） |

---

## 四、文档维护约定

1. **代码即事实源**：端口、模块数量、函数列表、组件清单、表名与门禁规则变更时，应同步更新对应分册文档，避免文档与代码漂移。
2. **图表规范**：架构图、时序图与状态机图统一使用 Mermaid（`flowchart`、`sequenceDiagram`、`stateDiagram-v2`、`erDiagram`），节点含特殊字符时使用双引号包裹。
3. **安全脱敏**：文档中严禁写入真实生产域名、公网 IP、私密密钥或内网凭据，统一使用占位符与环境变量说明。
