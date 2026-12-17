# 全平台统一扩展点规范与低代码自定义扩展 SDK

> **文档状态**：架构设计基线（Target Architecture v1）  
> **前置阅读**：[公共插件架构、安装卸载生命周期与安全隔离标准](01-plugin-architecture-and-lifecycle.md)

本文档定义 SimplePoint 面向全平台的 **8 大标准扩展点契约（Extension Points）** 与 **低代码自定义扩展能力模型**，确保表单设计器、业务运行态、企业门户、经营驾驶舱、权限目录、AI 助手及移动端可以统一、安全地装载与卸载各类插件贡献，而不是为每个业务需求打一次性补丁。

---

## 一、全平台 8 大标准扩展点全景

```mermaid
flowchart TB
    MANIFEST["plugin-manifest.json (sepp/v1)<br/>统一声明贡献清单"]

    MANIFEST --> EP1["EP-01 表单组件扩展<br/>FormComponentExtension<br/>设计态 + 运行态 + 移动端降级"]
    MANIFEST --> EP2["EP-02 低代码动作与生命周期钩子<br/>FormLifecycleHookExtension<br/>同步强事务预占 + 异步后置编排"]
    MANIFEST --> EP3["EP-03 企业门户组件扩展<br/>PortalWidgetExtension<br/>复用 PortalWidgetContributor"]
    MANIFEST --> EP4["EP-04 经营分析驾驶舱扩展<br/>AnalyticsExtension<br/>聚合数据源 + 自定义图表卡片"]
    MANIFEST --> EP5["EP-05 菜单、路由与权控扩展<br/>NavigationAndAuthExtension<br/>菜单/权限点/行列权限/字典/i18n"]
    MANIFEST --> EP6["EP-06 基础设施通道 Provider SPI<br/>ProviderChannelExtension<br/>多通道配置/默认路由/连通性测试"]
    MANIFEST --> EP7["EP-07 事件与定时调度扩展<br/>EventAndScheduleExtension<br/>Outbox事件 + db-scheduler任务"]
    MANIFEST --> EP8["EP-08 AI / MCP 工具扩展<br/>AiMcpToolExtension<br/>遵守 RBAC 的平台受控工具"]
```

---

## 二、核心扩展点详细契约

### 2.1 EP-01：表单组件扩展（Form Component Extension）

**现状核实**：平台已存在后端 [`FormComponentContributor`](../../simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-form-api/src/main/java/org/simplepoint/plugin/app/form/api/service/FormComponentContributor.java) 与前端 [`platformFormComponents`](../../simplepoint-react/libs/components/FormRuntime/componentRegistry.ts)、[`designerPropertyEditors`](../../simplepoint-react/libs/components/FormDesigner/extensions/index.ts)，但目前均为**编译期静态注册**。

**标准化升级方案（Composite Dynamic Registry）**：

1. **后端复合注册表（`CompositeFormComponentRegistry`）**：
   - 保留内置 43 个核心组件不变，新增从 `plugin-registry` 拉取**当前租户已启用插件**声明的扩展组件描述符；
   - 扩展组件标识强制带插件命名空间与版本号：`plugin.<pluginId>.<componentName>@<major>`（官方内置公共组件可注册标准命名如 `field.invoice@1`），严格防冲突；
   - 每个组件声明必须包含：
     - `supportedFieldTypes` 与 `storageMode`（支持 `JSON` / `STRING` / `UUID` 等）；
     - `propertySchema`（声明式属性 JSON Schema，供无自定义属性面板的轻量插件自动生成设计器配置 Tab）；
     - `remoteExports`（可选 Module Federation 远端模块导出路径：`runtimeWidget`、`designerPreview`、`propertyTabs`、`cellRenderer`、`readOnlySummary`）；
     - `fallbackDisplaySpec`（**强制必填**：声明该组件值如何提取为纯文本摘要，供列表列展示、打印、导出以及**插件卸载后的只读降级展示**）；
     - `mobileContract`（声明移动端是 `NATIVE_ADAPTER` 还是 `DECLARATIVE_SUMMARY`，保证移动端永不白屏）。
2. **前端动态槽位与三表统一**：
   - `FormComponentRegistry`、`DesignerPropertyRegistry`、`designerPreviews` 升级为支持按租户/页面动态合并远端扩展条目；
   - 远端组件通过 `loadRemote("<pluginRemote>/<exposePath>")` 懒加载，外层强制包裹 `PluginComponentBoundary`（加载态骨架屏 + 超时/异常自动降级到 `fallbackDisplaySpec` 只读摘要）；
   - 设计器右侧属性栏严格遵守平台规范：插件自定义属性必须注册为独立 `DesignerPropertyTab`（带稳定 `key`、`labelKey`、`icon`、`component`），不得修改通用设计器控制器。
3. **服务端值校验与字段权限穿透**：
   - 扩展组件存储值在提交时由服务端 `FormComponentValueValidator` 执行校验（Tier 1 走本地隔离 RPC，Tier 2 走 SEP 同步校验回调，Tier 3 走声明式 JSON Schema + RE2 校验）；
   - 完全继承宿主字段的 `FormFieldWritePolicy` 与列级 `FieldScope`（当字段被设为 `HIDDEN` 或 `MASKED` 时，前端不触发任何插件数据加载请求，服务端同步拦截写穿透）。

---

### 2.2 EP-02：低代码动作与生命周期钩子扩展（Form Lifecycle & Action Hook）

单纯靠组件只能解决“填单和展示”，财务、库存、合同签章等真实业务还需要**表单提交、审批通过、驳回、撤回、删单时与插件状态强一致联动**。

在现有 `FormExecutionPlan`（见 [APP 低代码表单引擎](../03-business-engines/02-app-lowcode-form-engine.md)）基础上，新增标准化插件步骤类型 **`PLUGIN_HOOK`**，严格区分两类执行语义：

| 钩子模式 | 触发时机 | 执行语义 | 典型场景 | 失败行为 |
| --- | --- | --- | --- | --- |
| **同步前置/提交事务钩子（`SYNC_GUARD`）** | 记录 `SUBMITTED` 提交瞬间（写库前/同链路） | **同步调用、严格超时（默认 3s）、必带幂等键 `operationId`**；插件内部加数据库行锁完成额度/资源预占 | 发票额度防超领预占、防重复报销强拦截、强实时外部合规阻断 | 返回结构化 `messageKey` 错误，**直接阻断表单提交**，不产生脏单据 |
| **异步终态/编排钩子（`ASYNC_ACTION`）** | `APPROVED` / `REJECTED` / `WITHDRAWN` / `RECORD_DELETED` / `SCHEDULE_TRIGGERED` | 基于现有 Outbox (`FormExternalActionEvents`) 至少一次可靠投递，带幂等键与状态回执 | 审批通过核销发票、驳回/撤回释放预占、触发电子签章、推送凭证 | 自动退避重试 → 进入死信队列供审计重放，不阻塞审批主流程 |

**防悬挂补偿机制（关键工程细节）**：
若 `SYNC_GUARD` 在提交阶段成功完成了插件侧预占（如锁定了发票额度），但紧随其后的表单落库或流程启动发生意外回滚，宿主必须立即发起**同步补偿释放（best-effort）**，同时写入一张本地补偿待清理记录由后台扫尾任务（或插件侧 TTL 核对）兜底释放，确保**零永久死锁额度**。

```mermaid
sequenceDiagram
    participant U as 员工/提交人
    participant APP as APP 表单运行态
    participant PLG as 插件同步钩子 (如 invoice)
    participant WF as Flowable 审批流

    U->>APP: 提交报销单 (含 idempotencyKey)
    APP->>APP: 1. 常规字段/公式/约束预校验
    APP->>PLG: 2. SYNC_GUARD: reserve(opKey, allocations)
    alt 校验通过且行锁预占成功
        PLG-->>APP: 200 OK (reservationReceipt)
        APP->>APP: 3. 落库单据 + 写入启动审批 Outbox
        alt 落库或流程启动异常
            APP->>PLG: 补偿 release(opKey)
            APP-->>U: 提交失败（提示原因）
        else 成功
            APP-->>U: 提交成功
            WF-->>APP: 4. 审批结果 (APPROVED / REJECTED / WITHDRAWN)
            APP->>PLG: 5. ASYNC_ACTION (Outbox): consume / release(opKey)
            PLG-->>APP: 幂等回执 SUCCEEDED
        end
    else 额度不足 / 重复 / 验真拦截
        PLG-->>APP: 409/400 (messageKey + 友好提示)
        APP-->>U: 直接阻断提交，高亮异常发票
    end
```

---

### 2.3 EP-03：企业门户组件扩展（Enterprise Portal Widget Extension）

**现状核实**：[`PortalWidgetContributor`](../../simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-api/src/main/java/org/simplepoint/plugin/portal/api/PortalWidgetContributor.java) 与 [`PortalModels.PortalWidgetDefinition`](../../simplepoint-plugins/simplepoint-plugin-portal/simplepoint-plugin-portal-api/src/main/java/org/simplepoint/plugin/portal/api/PortalModels.java#L253-L291) 已经预留了 `WidgetCategory.EXTENSION`、`remoteComponent`、`configSchema`、`requiredAuthorities`、`supportedClients` 和 `supportedScopes`。

**公共插件标准收口内容**：
1. 门户目录服务（`PortalServiceImpl`）除聚合进程内 Spring Bean `PortalWidgetContributor` 外，自动聚合 `plugin-registry` 中当前租户已启用的 Tier 2 / Tier 3 门户卡片定义；
2. `remoteComponent` 统一使用标准坐标 `mf://<pluginRemote>/<exposeModule>`（如 `mf://invoice/PortalWalletWidget`），前端门户画布自动动态解析并传入标准上下文 `PortalWidgetRuntimeProps`（`instanceId`, `config`, `scope`, `density`, `onNavigate`, `refreshSignal`）；
3. **跨端兼容**：插件卡片可同时提供轻量数据接口 `GET /<plugin>/portal-widgets/<widgetType>/summary`，移动端门户按标准结构（KPI 数字、快捷入口、待办列表）直接原生渲染，无需在移动端跑 WebView！

---

### 2.4 EP-04：经营分析驾驶舱扩展（Analytics Cockpit Extension）

**现状核实**：[`ApplicationAnalytics.WidgetSpec`](../../simplepoint-plugins/simplepoint-plugin-app/simplepoint-plugin-app-form-api/src/main/java/org/simplepoint/plugin/app/form/api/model/ApplicationAnalytics.java#L98-L120) 当前强耦合于低代码页面的 `applicationId + pageId`，原生插件数据（如发票进项税统计、考勤出勤率、AI 成本汇总）无法直接放入统一经营驾驶舱。

**公共插件标准扩展方案（零破坏向后兼容）**：
在 `WidgetSpec` 上增加可选 `dataSourceType`（默认 `APP_FORM`，保持存量驾驶舱 100% 兼容）与 `pluginSource`（`pluginId`, `sourceKey`, `params`），开放两类标准 SPI：

1. **`AnalyticsDataSourceContributor`（标准指标数据源扩展——推荐优先使用）**：
   - 插件声明可统计指标、维度、筛选条件、允许聚合方式与所需权限码；
   - 评估时由驾驶舱引擎在**无外层数据库事务**上下文中调用插件 `evaluate(AnalyticsSourceQuery)`，返回标准 `KPI` / `BREAKDOWN` / `TREND` / `GAUGE` / `ALERT_LIST` 数据与可钻取目标路由 `drillTargetRoute`；
   - **最大收益**：直接复用驾驶舱已有的全部 14 种图表样式、日期快捷筛选、响应式排版以及**移动端驾驶舱原生渲染**，且严格遵循 Fail-Closed 单卡片权限隔离！
2. **`AnalyticsCustomWidgetContributor`（自定义可视化卡片扩展）**：
   - 仅当标准图表无法表达（如发票红冲风险雷达、组织关系拓扑图）时使用，通过 `mf://<pluginRemote>/<exposeModule>` 渲染，并强制声明 `requiredAuthorities` 与降级摘要。

---

### 2.5 EP-05 ~ EP-08：公共支撑扩展点一览

| 扩展点 | 标准机制 | 平台约束 |
| --- | --- | --- |
| **EP-05 菜单、路由、权限与字典** | Manifest 声明 `resources`、`i18n`、`dictionaries`、`dataScopes`、`fieldScopes` | 严格遵守 `ResourceScopePolicy` 作用域矩阵；卸载时走 `resource.offline.requested.v1` 正式撤权 |
| **EP-06 基础设施通道 Provider SPI** | 统一 `ChannelProviderDescriptor` + 通道配置模型（作用域 `PLATFORM`/`TENANT`、唯一默认通道、按 `code` 指定路由、密文凭据、连通性测试） | 复用于 OCR、发票验真、短信、电子签章、银企直连、物流查询，统一 UI 交互范式 |
| **EP-07 事件与定时调度** | 声明 `events.publishes` / `events.subscribes`（基于 `simplepoint-events-api`）及 `schedules`（基于 `db-scheduler`） | 事件载荷严格版本化，禁止序列化 Java 类名或凭据；插件卸载自动取消托管定时任务 |
| **EP-08 AI / MCP 受控工具** | 声明 `mcpTools[]`（名称、输入 JSON Schema、所需权限码、只读/写标识） | 由平台内置 MCP 服务端统一鉴权代理，绝不绕过当前用户的 RBAC 与行列权限 |

---

## 三、低代码自定义扩展能力（Tier 3：租户自助免发版）

为满足“**支持低代码自定义扩展**”且不引入任意脚本安全风险，平台在应用工作台提供 **【扩展能力设计】**，允许租户管理员或实施顾问用纯可视化方式创建并打包 4 类自定义扩展：

```mermaid
flowchart LR
    subgraph STUDIO["低代码扩展设计态 (无需写Java/发版)"]
        C1["1. 复合表单组件<br/>组合基础字段 + 预设公式/校验 + 展示模板<br/>例：标准含税/税率/不含税三联金额组"]
        C2["2. 声明式业务连接器<br/>HTTP/Webhook/RPC 模板 + 鉴权引用<br/>入参/出参映射 + 失败策略"]
        C3["3. 门户与驾驶舱卡片模板<br/>绑定授权表单或插件数据源<br/>配置筛选/样式/钻取链接"]
        C4["4. 业务应用插件包<br/>打包一组关联表单+流程+门户+驾驶舱<br/>形成可一键安装卸载的行业插件"]
    end

    STUDIO --> PKG["导出为标准 .sppkg (Tier 3)<br/>SHA-256 校验 · 脱敏依赖重绑"]
    PKG --> MARKET["在本租户启用 / 分享至平台插件库 / 跨环境安装卸载"]
```

### 3.1 低代码自定义扩展的 4 条安全护栏
1. **零任意代码执行**：禁止在浏览器或服务端执行任意 JS/Groovy/SpEL 脚本；计算逻辑复用平台零依赖公式引擎（67 标准函数），文本校验复用无回溯 RE2。
2. **模板式连接器防 SSRF**：自定义连接器的密钥存于租户密文凭据库，URL 受平台出口白名单与超时/大小上限约束（单次响应 `<= 1 MiB`、超时 `<= 5s`）。
3. **跨环境无痛移植**：扩展包导出时自动剥离租户 ID、运行态数据与密钥，导入目标环境时复用现有 `ApplicationBundleAdvisorySupport` 生成一键依赖重绑向导。
4. **与原生插件完全同权治理**：租户创建的低代码扩展同样具备版本号、影响面分析、停用、卸载和历史只读降级保护。

---

## 四、移动端扩展兼容规范（KMP / Android / iOS）

移动端无法像浏览器一样热拉取任意 React Bundle，因此公共插件标准对移动端采用 **“两级适配协议”**：

1. **一级（核心官方插件原生适配）**：如发票插件等高频核心模块，在 `open-simplepoint-mobile/shared` 中按需提供 KMP Store 与双端原生组件，由 `MobileDiscoveryDocument.capabilities` 按租户已安装插件清单**动态开关入口**（未安装插件的租户，移动端自动隐藏对应菜单和组件，绝不展示不可用占位符）。
2. **二级（通用声明式渲染与优雅降级）**：对于第三方或低代码自定义插件：
   - 门户卡片与驾驶舱指标通过标准数据契约原生渲染；
   - 表单扩展组件若移动端暂无原生编辑器，依据 Manifest 中的 `mobileContract` 展示**结构化摘要卡片 + 跳转受控详情/提示桌面端编辑**，同时完整保留只读查看、审批通过/驳回与草稿完整性。

---

## 五、开发者 SDK 结构规划（供后续实施参考）

为降低插件开发门槛，未来落地时沉淀两套极薄的公共 SDK（仅依赖 `*-api` 契约，不引入重型宿主依赖）：

- **后端 SDK (`simplepoint-extension-sdk-java`)**：提供 `@SimplePointPlugin`、`PluginExtensionManifestBuilder`、SEP v1 HTTP/RPC 契约注解、标准化错误信封与幂等拦截器模板。
- **前端 SDK (`@simplepoint/plugin-sdk`)**：提供 Rsbuild Module Federation 2.8 一键配置 preset（自动声明 12 个宿主单例、关闭 `buildCache`、接入体积门禁）、标准 TypeScript 类型契约（`FormComponentPluginProps`、`PortalWidgetRuntimeProps`、`AnalyticsWidgetRuntimeProps`）与本地独立调试宿主壳。
