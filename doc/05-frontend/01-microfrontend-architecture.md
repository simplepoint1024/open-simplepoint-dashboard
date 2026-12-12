# 微前端架构、模块联邦与运行时生命周期

SimplePoint 前端工程位于 [`simplepoint-react/`](../../simplepoint-react/)，是一个基于 **pnpm 11 Workspace + Rsbuild 2.1 / Rslib 0.23 + Module Federation 2.8 + React 19 + Ant Design 6 + TypeScript 7** 的企业级微前端工作区。它在开发态支持独立按模块热更新，在发布态既可按微服务分别打包分发，也可在单机聚合宿主中零改动聚合挂载。

---

## 一、工作区拓扑与 8 大应用模块全景

```mermaid
flowchart TB
    subgraph HOST["宿主壳应用 modules/simplepoint-host (无 MF exposes)"]
        SHELL["Shell 布局 / 顶部与侧边导航 / 多页签保活"]
        REG["动态 Remote 注册器<br/>(/common/resources/service-routes)"]
        SINGLE["12 个宿主级共享单例<br/>(react / antd / router / query / icon / contexts)"]
        THEME["外观引擎 (Classic / Material 3)<br/>& i18n 同步桥"]
    end

    subgraph REMOTES["7 个业务微前端 Remote (共暴露 64 个页面入口)"]
        R1["common (:3001)<br/>27 页 · 租户/组织/权控/国际化/存储/通知/个人中心"]
        R2["auditing (:3002)<br/>6 页 · 审计日志/错误日志/限流/监控/Redis 浏览器"]
        R3["dna (:3003)<br/>17 页 · 驱动/数据源/元数据/SQL 控制台/联邦视图"]
        R4["ai (:3004)<br/>7 页 · 模型/API Key/知识库/MCP/沙箱运行时"]
        R5["app (:3005)<br/>2 页 · 应用工作台/表单设计器与运行态"]
        R6["workflow (:3006)<br/>4 页 · 流程设计/待办/已办/事项中心"]
        R7["scheduler (:3007)<br/>1 页 · 统一调度中心<br/>(library.name: __sp_mf_scheduler__)"]
    end

    subgraph LIBS["4 个共享基础库 (libs/*)"]
        L1["@simplepoint/components<br/>(SimpleTable / DataTable / SForm / TableActions / Drawer)"]
        L2["@simplepoint/shared<br/>(HTTP / QueryScope / i18n / 路由 / 类型契约)"]
        L3["@simplepoint/calculation<br/>(ANTLR4 浏览器纯语法库)"]
        L4["@simplepoint/calculation-editor<br/>(受控可视化公式编辑器)"]
    end

    SHELL --> REG
    REG --> R1 & R2 & R3 & R4 & R5 & R6 & R7
    SINGLE -.->|"import: false 运行时共享"| R1 & R2 & R3 & R4 & R5 & R6 & R7
    R1 & R2 & R3 & R4 & R5 & R6 & R7 --> L1 & L2
    R5 --> L3 & L4
```

### 1.1 锁定工具链版本
- **包管理与运行时**：`pnpm 11.15.1`、`Node.js 24.19.0`、`TypeScript 7.0.2`
- **核心 UI 框架**：`React 19.2.7`、`Ant Design 6.5.1`、`React Router 8.2.0`、`TanStack Query 5.101.2`、`@rjsf/core 6.7.0`
- **构建与联邦**：`Rsbuild 2.1.6`、`Rslib 0.23.2`、`@module-federation/enhanced 2.8.0`
- **确定性构建护栏**：所有应用明确关闭持久化磁盘构建缓存（`performance.buildCache: false`），杜绝跨版本模块联邦清单陈旧污染。

### 1.2 8 应用 + 4 共享库明细

| 包 / 目录 | 角色 | 本地端口 | 暴露入口 / 职责说明 |
| --- | --- | :---: | --- |
| `modules/simplepoint-host` | 微前端宿主壳（`host`） | 3000 | 路由外壳、登录态与作用域切换、动态 Remote 注册、多页签容器、12 个共享单例提供者（无 `exposes`） |
| `modules/simplepoint-common` | 业务 Remote（`common`） | 3001 | **27 页**：平台/租户概览、用户/角色/权限/资源、数据与字段权限、组织、租户与套餐、国际化、存储、通知、工作日历、个人中心与设置 |
| `modules/simplepoint-audit` | 业务 Remote（`auditing`） | 3002 | **6 页**：审计日志、错误日志、接口限流策略、系统监控指标、Redis 浏览器 |
| `modules/simplepoint-dna` | 业务 Remote（`dna`） | 3003 | **17 页**：驱动包、数据源、元数据同步与表结构浏览、SQL 控制台、联邦目录/视图/数据政策、表单物理模型 |
| `modules/simplepoint-ai` | 业务 Remote（`ai`） | 3004 | **7 页**：厂商模型、BYOK 凭据、API Key、调用账本、知识库与检索、MCP 服务发布与目录、工具运行时节点 |
| `modules/simplepoint-app` | 业务 Remote（`app`） | 3005 | **2 页**：低代码应用与表单设计工作台、已发布动态业务表单运行页（含子表、公式、审批与定时任务面板） |
| `modules/simplepoint-workflow` | 业务 Remote（`workflow`） | 3006 | **4 页**：流程定义与 BPMN 建模器、我的待办、我的事项、流程监控与删史 |
| `modules/simplepoint-scheduler` | 业务 Remote（`scheduler`） | 3007 | **1 页**：统一任务调度中心；`library: { type: 'global', name: '__sp_mf_scheduler__' }` 避开浏览器原生 `window.scheduler` Prioritized Task Scheduling API 冲突 |
| `modules/mocks` | 开发 Mock | — | 仅开发态使用的 MSW（Mock Service Worker）接口桩 |
| `libs/components` | 共享 UI 库 | — | `@simplepoint/components`：全平台统一表格、表单、动作栏、抽屉、选择器与设计态基础控件 |
| `libs/shared` | 共享内核库 | — | `@simplepoint/shared`：请求客户端、`useQueryScope`、上下文、权限工具、日期格式化、图标总表 |
| `libs/calculation` | 共享语法库 | — | `@simplepoint/calculation`：由 Java ANTLR4 生成的纯浏览器语法解析/诊断/打印库（不求值） |
| `libs/calculation-editor` | 共享组件库 | — | `@simplepoint/calculation-editor`：积木 + 表达式双模式受控可视化公式编辑器 |

> 全部 7 个 Remote 均通过统一的 `collectPageExposes` 自动扫描页面入口目录，当前累计暴露 **64** 个可按需加载的远端视图。

---

## 二、12 个宿主单例与图标集中治理

为避免 React 双实例 Hook 崩溃、Ant Design 主题上下文丢失以及每个 Remote 重复打包数百 KB 图标库，平台严格规定以下 **12 个共享依赖仅由 `host` 提供**，所有业务 Remote 配置 `import: false` 与 `singleton: true`：

1. `react`
2. `react/jsx-runtime`
3. `react/jsx-dev-runtime`
4. `react-dom`
5. `antd`
6. `dayjs`
7. `react-router`
8. `@tanstack/react-query`
9. `@simplepoint/shared/types/icon`（全平台唯一的 Ant Design 图标注册表，业务 Remote 严禁直接全量引入 `@ant-design/icons`）
10. `loading/context`（全局加载遮罩上下文）
11. `page/context`（多页签保活与选中态上下文）
12. `api/feedbackBridge`（统一通知、错误提示与 401/Step-Up 交互桥）

---

## 三、运行时动态加载、作用域隔离与多页签保活

```mermaid
sequenceDiagram
    participant U as 浏览器用户
    participant H as Host Shell
    participant B as /common/resources/service-routes
    participant R as Remote (mf-manifest.json)

    U->>H: 登录并选定工作区 (PLATFORM / TENANT / PERSONAL)
    H->>B: 拉取当前授权菜单与 Remote 清单映射
    B-->>H: 返回各服务入口 URL 与动态菜单树
    H->>H: 动态 registerRemotes() 注册模块联邦入口
    U->>H: 鼠标悬停菜单项 >= 180ms
    H->>R: 静默预加载 Remote 入口 (并发上限 <= 2)
    U->>H: 点击菜单切换页签
    H->>H: 激活已有保活页签或挂载新页签 (最多 8 页签软缓存)
    Note over U,H: 切换租户/工作区时 -> 递增 QueryScope<br/>AbortSignal.any 取消在途普通 HTTP 请求 (保留 SSE 长连接)
```

### 3.1 动态路由与悬停预加载
- **服务端驱动路由装配**：宿主不硬编码后端微前端部署地址，而是在启动时调用 `/common/resources/service-routes` 获取已授权服务与 Remote 清单 URL，兼容独立网关代理、多子域与单机聚合静态路由（单机模式下与 `HashRouter` 自动协同）。
- **180ms 悬停预加载**：用户在导航菜单项悬停超过 **`180ms`** 时触发对应 Remote 的低优先级预取，同时并发预取上限锁定为 **`2`**，平衡首开秒切体验与带宽占用。

### 3.2 工作区作用域隔离与请求围栏（`useQueryScope`）
- **作用域键隔离**：所有业务查询通过 `useQueryScope()` 将当前租户、工作区模式与用户上下文注入 TanStack Query Key；切换租户或登出时即时失效旧作用域缓存，绝不跨租户串显旧数据。
- **精准取消保护 SSE**：请求客户端使用 `AbortSignal.any` 组合组件卸载信号与作用域切换信号，自动取消页面关闭或切租户时的在途普通拉取请求，同时显式避让并保护全局通知 **SSE 长连接**不被误杀。
- **保留页签内浮层围栏**：保活页签中的抽屉、详情弹窗或编辑态必须绑定当前页签所属页面身份（`usePageSelected` / `usePageRetention`）而非读取全局 `window.location`，并在页签切换、关闭或授权变更时自动取消陈旧读取并加共享写操作锁。

### 3.3 多页签 8 页签软保活与外观系统
- **8 页签软缓存**：宿主多页签容器最多保活 **8** 个打开的业务视图，减少频繁切换菜单导致的列表状态丢失；页面需显式开启 `allowTabEviction` 声明可被安全淘汰，确保含未保存草稿的设计器页面不被静默销毁。
- **双外观预设（`appearance.v1`）**：支持 **Classic**（经典企业后台）与 **Google Material 3** 两套主题预设，连同侧边栏布局、密度、表格列偏好等同步持久化至账号偏好存储；同步失败时本地编辑保留且围栏陈旧覆盖。
- **运行时性能埋点**：内置 `window.spPerformance.snapshot()`，可在浏览器控制台或自动化测试中即时导出首屏加载、Remote 挂载耗时与页签切换指标。

---

## 四、多代静态资源归档与体积质量门禁

### 4.1 滚动升级不断页（`archive-assets.mjs`）
微前端宿主与远端静态资源在滚动发布时容易出现旧标签页引用已删除 Chunk 的 `ChunkLoadError`。打包流水线内置 `archive-assets.mjs` 机制，保留最近 **3 个发布世代** 的带哈希静态产物，确保在线老用户在平滑刷新前不会白屏。

### 4.2 CI 强制体积与打包安全门禁
每次前端构建与 PR 校验都会执行以下门禁脚本（位于 `simplepoint-react/scripts/`）：

| 门禁脚本 | 强制检查项 |
| --- | --- |
| `check-mf-entry-sizes.mjs` | 每个 Remote 入口体积 **`<= 512 KiB`**、首屏同步 JS 文件数 **`<= 8`**、同步 JS 总 gzip 体积 **`<= 90 KiB`** |
| `build-safety.test.mjs` | 校验所有 Remote 是否保持 `performance.buildCache: false`、宿主单例声明完整、无非法循环依赖与越权打包 |
| `verifyFrontendDistribution`（Gradle） | 在服务端打 `installDist` / `distZip` / `distTar` 时强制核验内嵌前端入口及其声明的全部 JS/CSS 产物真实存在，严禁发布“Java 正常但 UI 404”的残缺包 |
