# 公共插件架构、安装卸载生命周期与安全隔离标准

> **文档状态**：架构设计基线（Target Architecture v1）  
> **适用范围**：SimplePoint 全平台后端模块、低代码引擎（APP/DNA）、企业门户（Portal）、分析驾驶舱（Analytics）、微前端（Module Federation 2.8）与移动端（KMP / Android / iOS）。

本文档定义 SimplePoint 的**公共插件平台标准（SimplePoint Extension & Plugin Platform, SEPP）**，旨在将“插件安装、启停、升级、卸载与全平台扩展点接入”沉淀为与具体业务无关的统一基础设施。后续无论是发票管理、电子签章、银企直连、自定义表单组件、企业门户卡片、经营驾驶舱数据源，还是行业套件，均遵循同一套标准交付与治理。

---

## 一、设计目标与核心架构判断

### 1.1 为什么不能采用“JVM 动态热加载任意 JAR”模式

在 Java / Spring Boot / JPA 体系下，直接允许运行期上传任意 JAR 并动态加载/卸载 ClassLoader 存在根本性的工程风险，且违背 SimplePoint 既有的平台铁律：

1. **违反模块组合与数据库迁移边界**：平台已通过 `@PlatformModule`、`@EnableModulePersistence` 与 `@ModuleMigrations`（见 [模块化组合架构](../01-architecture/02-modular-composition.md)）严格禁止运行期执行非受控 DDL 或隐式动态 Entity 扫描；JVM 热卸载 JPA 实体与 Spring Bean 极易导致 Metaspace 泄漏与事务管理器不一致。
2. **破坏多租户安全与最小权限边界**：同 JVM 内运行不受信任的第三方字节码，可直接反射突破 `AuthorizationContext`、`tenantFilter` 与逐模块 OAuth2 客户端凭证隔离。
3. **割裂单机与微服务同码部署**：SimplePoint 要求同一套业务代码零拷贝支持单机聚合、微服务与混合部署。

### 1.2 SimplePoint 推荐解法：三态分级插件运行时模型

为同时满足 **“真正支持直接安装与卸载”“支持低代码自定义扩展”“符合安全/迁移/微前端规范”** 三个目标，平台采用 **三态分级插件模型（Three-Tier Plugin Runtime）**：

```mermaid
flowchart TB
    subgraph CONTROL["平台插件控制面 (simplepoint-plugin-registry)"]
        CAT["插件目录与包仓库 (.sppkg)<br/>Manifest校验 · 签名验真 · 依赖解析"]
        PLAT["平台级安装管理<br/>INSTALLED / ENABLED / DISABLED / UNINSTALLED"]
        TEN["租户级启停与权益联动<br/>对接 TenantResourceEntitlement 账本"]
        DISC["统一扩展发现 API<br/>/common/plugins/extensions + service-routes"]
    end

    subgraph TIER1["Tier 1 · 原生编排插件 (Native Composable Plugin)"]
        T1A["官方 / 高一致性领域插件<br/>如：发票(invoice)、邮件(mail)、考勤(attendance)"]
        T1B["遵循 @PlatformModule + @ModuleMigrations + @ModuleEvents<br/>强事务本地/RPC服务 + 受控离线/在线迁移"]
    end

    subgraph TIER2["Tier 2 · 远程进程外热插拔插件 (Remote Extension Service)"]
        T2A["第三方 / 独立业务扩展服务<br/>运行于独立进程 / K8s Pod / OCI沙箱"]
        T2B["零重启热注册、热升级、热卸载<br/>通过 SEP v1 协议 (OAuth2 + JSON契约 + Outbox事件)"]
    end

    subgraph TIER3["Tier 3 · 低代码声明式扩展包 (Low-Code Extension Pack)"]
        T3A["租户 / 实施顾问自助搭建 · 免编码免发版"]
        T3B["复合表单组件 · 声明式动作/Webhook连接器<br/>门户卡片模板 · 驾驶舱模板 · 业务表单应用包"]
    end

    subgraph UI["多端动态装配与降级"]
        WEB["Web 宿主 (Host Shell)<br/>Module Federation 2.8 registerRemotes(force:true)<br/>动态路由 + 表单/门户/驾驶舱扩展槽位"]
        MOB["移动端 (KMP / Android / iOS)<br/>声明式能力发现 + 原生/标准卡降级渲染"]
    end

    CONTROL --> TIER1 & TIER2 & TIER3
    DISC --> WEB & MOB
```

| 插件层级 | 典型场景 | 安装/卸载方式 | 数据与安全边界 | 适用角色 |
| --- | --- | --- | --- | --- |
| **Tier 1 · 原生编排插件** | 发票、电子签章、银企直连等强事务核心插件 | 平台随发行版/独立服务部署并执行受控迁移；**租户/平台在 UI 一键安装（开通）、停用、卸载** | 完整 `@PlatformModule` 隔离、独占库表前缀与逐模块 OAuth2 身份 | 平台研发 / 官方套件 |
| **Tier 2 · 远程进程外插件** | ISV 行业扩展、独立 OCR/税控适配服务、定制审批外挂 | **运行时热上传 `.sppkg` 或填入插件服务地址 → 零重启安装、升级、停用、卸载** | 进程级强隔离、专属 OAuth2 Client、白名单出口与超时熔断 | ISV / 企业研发团队 |
| **Tier 3 · 低代码声明式扩展** | 复合业务控件、审批/按钮连接器、行业表单/门户/驾驶舱套件 | **租户或平台管理员导入 `.sppkg` 一键安装/卸载，零代码、零重启** | 纯声明式 DSL + RE2/计算公式沙箱，绝不执行任意脚本 | 实施顾问 / 租户管理员 |

> **关键设计统一性**：无论插件属于 Tier 1、Tier 2 还是 Tier 3，对上层消费方（低代码表单引擎、企业门户、驾驶舱、微前端宿主、移动端、RBAC 权控）暴露的**插件清单（Manifest）、扩展点注册协议、启停状态机、权限撤权机制与卸载降级行为完全一致**。

---

## 二、总体分层架构与核心职责划分

平台新增轻量化公共控制面模块 **`simplepoint-plugin-registry`**（遵循标准四层子模块拆分：`*-api`、`*-implementation`、`*-module`、`*-rest`），严格遵守模块边界，不直接读写其他业务域的表。

```mermaid
flowchart LR
    subgraph REG["插件注册与治理中心 (plugin-registry)"]
        R_STORE["插件档案与版本仓库<br/>simpoint_plg_plugins / versions"]
        R_INST["平台与租户安装状态<br/>simpoint_plg_installations / tenant_activations"]
        R_EXT["扩展点索引缓存<br/>simpoint_plg_extension_points"]
        R_DEP["引用依赖与影响分析<br/>PluginReferenceInspector"]
    end

    subgraph HOSTS["平台消费宿主（通过标准 SPI / RPC 拉取）"]
        H_RBAC["identity (RBAC & 权益账本)<br/>saas.managed-resource:1 / security.resource:4"]
        H_APP["app-form (低代码表单与驾驶舱)<br/>表单组件 / 生命周期钩子 / 驾驶舱数据源"]
        H_PORTAL["portal (企业门户)<br/>PortalWidgetContributor 聚合"]
        H_MF["simplepoint-host (微前端宿主)<br/>/common/resources/service-routes"]
        H_AI["ai-mcp (内置受控 MCP)<br/>AI 工具目录聚合"]
    end

    REG -->|"声明式资源注册与正式下线撤权"| H_RBAC
    REG -->|"同步组件/钩子/数据源元数据"| H_APP
    REG -->|"同步门户卡片目录"| H_PORTAL
    REG -->|"下发活跃 Remote 清单与版本"| H_MF
    REG -->|"同步受控工具声明"| H_AI
```

### 2.1 严格模块边界原则

1. **控制面与数据面解耦**：`plugin-registry` 只管理插件元信息、安装包校验、版本/依赖、启停状态、扩展点索引与健康探针；业务数据（例如发票单据、电子合同）完全归属插件自身的数据源或服务，绝不穿透进控制面表。
2. **权限永不旁路**：插件安装时必须通过 `security.resource:4` 与 `saas.managed-resource:1` 注册其资源码与作用域（`SYSTEM`/`PLATFORM`/`TENANT`/`PERSONAL`），严格服从现有 [多租户与权益账本](../02-security-governance/02-multi-tenancy-and-entitlements.md) 的受众矩阵；未授权限的用户既看不到插件菜单，也无法调用插件扩展接口或渲染插件卡片。
3. **微前端单例复用**：所有插件提供的 Web 前端远程入口（Remote）必须基于 **Module Federation 2.8** 构建，复用宿主提供的 **12 个共享单例**（见 [微前端架构](../05-frontend/01-microfrontend-architecture.md)），并满足入口体积与安全审计门禁。宿主已有 `MfRoutes.ts` 中的 `remoteVersion` / `pluginVersion` 签名字段将直接用于插件版本热刷新。
4. **故障隔离（Blast-Radius Isolation）**：单个插件的服务不可用、响应超时或前端渲染异常，绝不允许拖垮宿主应用、表单设计器、企业门户或驾驶舱。后端统一采用短超时 + 熔断降级，前端统一包裹 `PluginErrorBoundary`。

---

## 三、双层插件生命周期状态机（平台级 × 租户级）

为了兼顾 SaaS 多租户运营与私有化单机交付，插件生命周期严格拆分为**平台级（可用性供给）**与**租户级（工作区开通使用）**两层：

### 3.1 平台级插件生命周期

```mermaid
stateDiagram-v2
    [*] --> UPLOADED : 上传 .sppkg / 发现内置模块
    UPLOADED --> VERIFIED : 校验 Manifest、版本兼容、签名与权限清单
    UPLOADED --> REJECTED : 校验失败
    VERIFIED --> INSTALLING : 执行受控迁移 / 分配OAuth2凭证 / 注册Remote与资源
    INSTALLING --> INSTALLED : 安装完成（默认未向租户开放）
    INSTALLING --> INSTALL_FAILED : 安装失败（支持幂等重试或清理回滚）
    INSTALL_FAILED --> INSTALLING : 修复后重试
    INSTALLED --> ENABLED : 平台启用（可供租户安装/开通）
    ENABLED --> DISABLED : 平台停用（冻结新增使用，阻断新请求）
    DISABLED --> ENABLED : 重新启用
    ENABLED --> UPGRADING : 滚动升级至高版本（先兼容校验再切换）
    UPGRADING --> ENABLED : 升级成功
    UPGRADING --> ENABLED : 升级失败回退旧活跃版本
    DISABLED --> UNINSTALLING : 确认无在途占用 → 撤权/注销扩展点/归档数据
    INSTALLED --> UNINSTALLING
    UNINSTALLING --> UNINSTALLED : 软卸载完成（保留只读历史快照与归档）
    UNINSTALLED --> PURGED : 冷静期后 Step-Up 二次确认物理清理（可选）
```

### 3.2 租户级插件生命周期（面向租户管理员的“一键装卸”）

租户管理员（`TENANT_OWNER` / 授权 `TENANT_ADMIN`）无需接触运维、数据库或重启服务，在工作区 **【插件中心】** 内即可自主完成装卸：

```mermaid
stateDiagram-v2
    [*] --> AVAILABLE : 平台已启用且租户套餐允许
    AVAILABLE --> ACTIVE : 点击“安装/启用”（初始化租户默认配置、导入受管菜单与权益）
    ACTIVE --> SUSPENDED : 点击“停用”（隐藏菜单与组件面板，历史数据只读保留）
    SUSPENDED --> ACTIVE : 点击“重新启用”（不自动复活已被手工撤销的普通角色授权）
    ACTIVE --> UNINSTALL_CHECK : 点击“卸载”触发影响面预检
    SUSPENDED --> UNINSTALL_CHECK : 点击“卸载”触发影响面预检
    UNINSTALL_CHECK --> ACTIVE : 存在阻塞项（如审批中占用的发票）阻止卸载
    UNINSTALL_CHECK --> UNINSTALLED : 无阻塞或确认优雅降级 → 正式下线撤权 + 快照归档
    UNINSTALLED --> AVAILABLE : 可随时重新安装并选择纳管/新建数据
```

---

## 四、极简用户体验定位（降低平台与租户使用成本）

插件体系如果设计成复杂的“开发者控制台”，普通管理员根本用不起来。平台强制遵循 **“三层可见性设计”**：

1. **普通员工（零感知）**：员工根本不需要知道什么是“插件”或“Module Federation”。安装发票插件后，员工在工作区直接看到【我的票夹】，在报销单里直接看到“选发票”按钮；停用后入口自动消失，历史已报销单据依然可流畅查看。
2. **租户管理员（应用商店式一键操作）**：
   - 看到的是清晰的业务卡片（图标、一句话价值说明、包含哪些页面/表单组件/门户卡片、是否免费或包含在当前套餐）；
   - 点击 **【安装】** → 弹窗只显示 1 屏摘要（会新增哪 2 个菜单、哪 1 个表单组件）→ 确认即生效，并附带 **“3 分钟快速引导”**；
   - 点击 **【卸载】** → 系统自动列出影响清单（如“当前有 2 张表单正在使用该组件，卸载后历史单据仍可查看但不能再新建引用”），一目了然，绝不盲目破坏业务。
3. **平台运维 / 插件开发者（专业治理能力后置）**：
   - 签名证书管理、远程插件端点鉴权、扩展点健康监控、版本灰度切换、底层数据归档与物理清理全部收口在 **平台级【插件治理中心】**，与租户日常使用彻底隔离。

---

## 五、安全与零信任隔离规范

| 安全维度 | 强制标准 |
| --- | --- |
| **身份与最小权限** | 每个 Tier 1 / Tier 2 插件必须拥有独立的 OAuth2 客户端身份（`simplepoint-plugin-{pluginId}`），仅授予其 Manifest 显式声明并经管理员批准的 Scope；严禁借用宿主或其他模块凭证。 |
| **终端用户上下文传递** | 宿主调用远程插件时，必须同时携带插件客户端令牌与经宿主验签的最小化用户上下文头（TenantId / ActorId / 已解析权限子集），远程插件不得自行伪造或放宽租户作用域。 |
| **网络与 SSRF 防护** | Tier 2 远程插件端点与 Tier 3 Webhook 连接器必须经服务端域名/网段白名单校验，禁止访问内网环回地址（`127.0.0.1`、`169.254.169.254` 等云元数据段），强制 HTTPS（本地开发模式显式开关例外）。 |
| **前端安全与沙箱** | 远程 MF 入口仅允许来自插件注册表登记的受信任同源路径或签名 CDN 域名，强制 SRI/版本哈希校验；渲染外部文案禁用原始 HTML 与 `javascript:` URL；遵守平台 CSP 策略。 |
| **敏感凭据保护** | 插件运行所需的第三方密钥（如 OCR Key、税局验真 Secret）统一通过平台密文存储（AES-256-GCM 信封加密，参考 `MailCredentialCipher` / `ObjectStorageCredentialCipher`），接口永不回传明文，严禁写入 Manifest 或默认配置文件。 |
| **审计留痕** | 插件的上传、签名校验、安装、升级、启用、停用、卸载、权限变更、物理清理全部写入平台安全审计日志，含操作人、租户、版本与变更前影响评估快照。 |

---

## 六、关联文档导航

- 下一篇：[全平台统一扩展点规范与低代码自定义扩展 SDK](02-extension-points-and-lowcode-sdk.md)
- 第三篇：[插件包格式、多租户安装启停与安全卸载治理规范](03-plugin-governance-migration-and-uninstall.md)
- 首个参考实践：[发票插件化装配、低代码财务闭环与移动端设计](../09-invoice-management/04-plugin-integration-finance-and-mobile.md)
