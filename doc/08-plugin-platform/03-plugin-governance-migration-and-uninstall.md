# 插件包格式、多租户安装启停与安全卸载治理规范

> **文档状态**：架构设计基线（Target Architecture v1）  
> **前置阅读**：  
> - [公共插件架构、安装卸载生命周期与安全隔离标准](01-plugin-architecture-and-lifecycle.md)  
> - [全平台统一扩展点规范与低代码自定义扩展 SDK](02-extension-points-and-lowcode-sdk.md)

企业软件中“安装插件”往往容易，真正考验架构成熟度的是：**版本升级不破坏存量单据、多租户独立启停互不干扰、以及卸载时既能彻底回收权限与入口，又绝不导致历史财务/审批单据白屏或数据损坏**。本文档对此给出完整工程规范。

---

## 一、标准插件包规范（`.sppkg`）

所有 Tier 1（随宿主/独立部署并附带清单）、Tier 2（远程热插拔插件）与 Tier 3（低代码扩展包）统一采用标准归档格式 **`.sppkg`**（ZIP 容器，体积上限 `32 MiB`，条目上限 `2,000`，强制防 Zip Slip 路径穿越与解压炸弹比率检查）：

```text
invoice-plugin-1.0.0.sppkg
├── plugin-manifest.json          # 必填：插件元数据、依赖、扩展点、权限、兼容性声明
├── CHECKSUMS.sha256              # 必填：包内全部文件 SHA-256 清单
├── signature.sig                 # 可选（生产环境可强制）：Cosign / Ed25519 签名
├── assets/
│   ├── icon.svg                  # 插件图标（经 SVG 安全清洗，禁止 script/foreignObject）
│   └── screenshots/              # 插件中心展示预览图
├── i18n/
│   ├── zh-CN.json                # 插件多语言资源
│   └── en-US.json
├── resources/
│   ├── menus-and-permissions.json # 菜单、权限点、数据权限与字段权限描述符
│   └── dictionaries.json         # 标准系统字典贡献
├── web/                          # 可选：前端 Module Federation 2.8 静态产物（或声明远端 URL）
│   └── mf/mf-manifest.json
├── bundles/                      # 可选（Tier 3 或随插件附带的低代码模板）：脱敏应用/表单/门户模板
│   └── templates.json
└── migrations/                   # 仅 Tier 1 元数据引用说明（实际 DDL 严格由 @ModuleMigrations 执行）
```

### 1.1 核心 `plugin-manifest.json` 契约结构

```json
{
  "schemaVersion": "sepp/v1",
  "pluginId": "com.simplepoint.invoice",
  "version": "1.0.0",
  "tier": "NATIVE_COMPOSABLE",
  "name": { "zh-CN": "发票管理", "en-US": "Invoice Management" },
  "summary": { "zh-CN": "发票识别、查重、验真、跨流程复用分摊与财务闭环" },
  "vendor": "SimplePoint Official",
  "platformCompatibility": {
    "minPlatformVersion": "1.0.0",
    "maxPlatformVersion": "2.x",
    "requiredModules": ["identity", "storage", "app-form", "workflow"]
  },
  "scopes": ["PLATFORM", "TENANT"],
  "runtime": {
    "moduleId": "invoice",
    "httpNamespace": "/invoice",
    "remoteEndpoint": null,
    "frontendRemote": {
      "name": "invoice",
      "entry": "/invoice/mf/mf-manifest.json",
      "mfVersion": "1.0.0"
    }
  },
  "extensions": {
    "formComponents": ["field.invoice@1"],
    "formLifecycleHooks": ["invoice.reserve_allocations", "invoice.consume_allocations", "invoice.release_allocations"],
    "portalWidgets": ["invoice.my_wallet@1", "invoice.risk_alerts@1"],
    "analyticsDataSources": ["invoice.tax_summary@1", "invoice.compliance_metrics@1"],
    "providerChannels": ["invoice.ocr", "invoice.verification"],
    "mcpTools": ["invoice.wallet.query", "invoice.dedup.check"]
  },
  "uninstallPolicy": {
    "defaultMode": "ARCHIVE_AND_DEGRADE",
    "allowPurgeAfterDays": 30,
    "activeReferenceGuard": true
  }
}
```

### 1.2 安装前六道强制校验门禁

1. **格式与签名校验**：核验 `CHECKSUMS.sha256`、`signature.sig`（生产默认开启可信签名策略）与归档边界。
2. **版本与依赖矩阵校验**：检查 `platformCompatibility` 与 `requiredModules` / 依赖插件版本范围，缺失或冲突立即拒绝并给出明确原因。
3. **命名空间独占校验**：确认 `pluginId`、`httpNamespace`、`frontendRemote.name`、组件类型标识、资源码与现有模块/插件零冲突（绝不按加载顺序静默覆盖）。
4. **作用域与权限审查**：核验资源树满足 `ResourceScopePolicy` 层次兼容约束，禁止租户级插件声明 `SYSTEM` 越权权限。
5. **前端包体与安全合规检查**：若内嵌 `web/mf/` 产物，核验 `mf-manifest.json` 完整性、12 个宿主单例外部化声明及入口体积上限（对齐 `check-mf-entry-sizes.mjs`）。
6. **数据库迁移预检（Tier 1）**：遵循 `@ModuleMigrations` 规范，检查版本连续性、校验和无漂移与无未纳管冲突表；绝不在运行态跳过迁移校验或执行自动 `clean`/`repair`。

---

## 二、控制面核心数据模型（`simpoint_plg_*`）

`simplepoint-plugin-registry` 模块拥有 5 张轻量控制面表（独立 `@ModuleMigrations` 演进）：

| 表名 | 作用域 | 核心职责与关键约束 |
| --- | --- | --- |
| `simpoint_plg_catalog` | 平台 | 插件主档（`plugin_id` 唯一、层级 `tier`、供应商、当前活跃版本、平台状态 `INSTALLED/ENABLED/DISABLED/UNINSTALLED`） |
| `simpoint_plg_versions` | 平台 | 不可变版本记录（`plugin_id + version` 唯一、`manifest_json`、`.sppkg` 存储对象 ID、`sha256`、签名验证状态、静态产物世代号） |
| `simpoint_plg_extension_index` | 平台 | 扁平化扩展点索引（`plugin_id`、`extension_type`、`extension_key`、`version`、`descriptor_json`、`enabled`），供表单/门户/驾驶舱高速发现与冲突检测 |
| `simpoint_plg_tenant_activations` | 租户 | 租户级插件激活台账（`tenant_id + plugin_id` 唯一、状态 `ACTIVE/SUSPENDED/UNINSTALLED`、绑定版本、配置快照、激活/停用/卸载时间戳与操作人） |
| `simpoint_plg_lifecycle_audits` | 平台/租户 | 全生命周期审计与卸载影响评估快照表（安装/升级/停用/卸载/物理清理全留痕） |

---

## 三、安装、升级、停用与安全卸载全流程规范

### 3.1 安装与租户开通流程（“一次确认，自动装配”）

1. **平台级安装**：
   - 校验 `.sppkg` → 持久化包至 `storage` → 注册平台插件版本与扩展点索引；
   - Tier 1 插件由安装器/启动引导完成 `@ModuleMigrations` 与逐模块 OAuth2 客户端注册；Tier 2 插件通过安全引导流程签发专属 OAuth2 凭据并验证健康探针（`GET /_simplepoint/plugin/health`）；
   - 将插件资源同步至平台资源目录（`security.resource:4`）并自动挂接对应的平台应用条目（可按需编入套餐或开放给租户自选）。
2. **租户级安装（启用）**：
   - 租户管理员点击【安装】→ 核验租户套餐权益或免费许可 → 原子写入 `simpoint_plg_tenant_activations(ACTIVE)`；
   - 通过 `saas.managed-resource:1` 导入该插件的租户菜单与权限点（默认授予 `TENANT_OWNER` 与指定管理角色，普通员工权限由管理员按需分配，绝不隐式放开敏感财务权限）；
   - 若插件提供初始化钩子（如发票插件自动按租户信息创建默认核算主体与默认合规规则），以幂等键执行租户初始化；
   - 失效该租户权限版本与前端 `service-routes` 签名，前端无缝感知新菜单与新组件。

### 3.2 平滑升级与版本兼容原则

- **前端多代静态资源留存**：复用现有 `archive-assets.mjs` 思路，保留最近 **3 个版本** 的插件 MF 静态资产，升级瞬间在线用户不会出现 `ChunkLoadError`。
- **表单历史快照不可变性**：已发布表单版本引用的 `field.invoice@1` 在插件升级至 `1.x` 时必须保持向后兼容；若有破坏性变更必须升大版本为 `field.invoice@2`，旧表单继续按 `@1` 语义安全运行，新设计表单使用 `@2`。
- **失败无损回退**：升级健康检查失败或迁移预检未通过时，保持原活跃版本不受影响。

### 3.3 安全卸载协议（核心设计：零破坏、可追溯、可反悔）

```mermaid
flowchart TB
    REQ["发起卸载请求<br/>(租户级或平台级)"] --> PRE["阶段 1：影响面预检 (Preflight)<br/>扫描引用该插件的表单 / 门户 / 驾驶舱 / 在途流程 / 活跃占用"]
    PRE --> CHK{"存在强阻塞项?<br/>(如：审批中占用的业务资源)"}
    CHK -->|"是"| BLOCK["阻断卸载并列出待处理清单<br/>引导先审批完结或撤回在途单据"]
    CHK -->|"否"| CONF["展示影响清单并要求确认<br/>(菜单下线 · 组件面板隐藏 · 历史只读降级)"]
    CONF --> EXEC["阶段 2：原子下线与撤权"]
    EXEC --> E1["触发 resource.offline.requested.v1<br/>撤销菜单与权限并递增权限版本"]
    EXEC --> E2["取消该插件全部托管定时任务<br/>(SchedulerControlPort)"]
    EXEC --> E3["标记扩展点为 DISABLED<br/>设计器/门户/驾驶舱禁止新选"]
    EXEC --> E4["更新状态为 UNINSTALLED<br/>默认保留业务数据归档"]
    E1 & E2 & E3 & E4 --> DEG["阶段 3：运行态优雅降级<br/>• 历史单据按 fallbackDisplaySpec 只读渲染<br/>• 门户/驾驶舱卡片对普通用户隐藏、对管理员提示可清理"]
    DEG --> OPT["可选阶段 4（冷静期后）<br/>平台超管 Step-Up 二次确认 → 导出归档后执行 PURGE"]
```

### 3.4 卸载后各宿主端优雅降级矩阵

| 宿主端 | 卸载前引用关系 | 卸载后的确定性表现 |
| --- | --- | --- |
| **表单设计器** | 某表单草稿包含插件组件 | 左侧组件库不再出现该组件；已摆放节点标黄提示“所属插件已卸载”，允许管理员删除该字段或重新安装插件，**禁止发布含已卸载插件的新版本** |
| **已发布表单列表与详情** | 历史报销单包含插件组件值 | 列表列与详情页使用记录保存的 `fallbackDisplaySpec` 快照只读渲染（如“数电专票 · ¥1,060.00 · 已核销”），**绝不白屏或报错**；若用户尝试新建/提交引用该组件的记录，服务端明确拦截提示 |
| **企业门户** | 已发布门户摆放了插件卡片 | 普通用户查看门户时该卡片静默隐藏并自动重排网格；门户管理员进入编辑态时看到占位提示卡片，可一键移除 |
| **经营驾驶舱** | 驾驶舱绑定了插件数据源或卡片 | 评估时该卡片返回 `accessible = false, reason = PLUGIN_UNINSTALLED`，其余卡片正常渲染，不引发全局异常 |
| **审批历史与总账凭证** | 审批流变量/财务凭证关联了插件业务单号 | 历史审批快照与财务凭证保留不可变文本摘要与单号，满足多年财务审计追溯要求 |

---

## 四、治理监控与运维健康度

1. **插件健康度与熔断隔离**：平台级监控页展示每个插件的状态、版本、已开通租户数、同步钩子 P95 耗时、错误率与死信队列积压数；当 Tier 2 远程插件连续失败超阈值时自动进入熔断态并告警，避免拖慢宿主业务。
2. **与业务域解耦的就绪探针**：严格遵守 SimplePoint 事件与服务健康规范——某可选插件宕机或被停用，绝不影响核心平台（认证、租户、基础低代码、工作流）的就绪检查与正常服务。
3. **分期建设建议**：
   - **第一阶段（随发票插件首发落地）**：落地 `simplepoint-plugin-registry` 控制面、`.sppkg` 清单规范、租户一键启停与安全卸载流程、复合表单组件注册表、同步/异步钩子协议、门户与驾驶舱扩展数据源 SPI（完整支撑 Tier 1 插件，如发票）。
   - **第二阶段（生态开放）**：补齐 Tier 2 远程热插拔插件协议（SEP v1）与动态远端 MF 托管分发。
   - **第三阶段（租户自助）**：开放应用工作台内的 Tier 3 低代码自定义扩展设计器（复合组件、模板连接器与插件包打包）。
