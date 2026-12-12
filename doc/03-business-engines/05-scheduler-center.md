# 统一任务调度中心与工作日历体系

SimplePoint 统一任务调度中心（`simplepoint-plugin-scheduler` + `simplepoint-service-scheduler`）为 **平台级运维任务**、**租户级定时任务** 以及 **APP 低代码表单驱动的业务定时回调** 提供统一、持久化、高可靠的定时触发引擎。它不引入重型 DAG 编排或独立注册中心，而是以 **单队列数据库持久化调度器（`db-scheduler`）+ 代数围栏 + 熔断告警 + 统一工作日历** 深度融入平台架构。

---

## 一、定位、部署形态与引擎架构

```mermaid
flowchart TB
    subgraph CALLERS["三类统一入口"]
        UI_P["平台/租户调度中心界面<br/>(modules/simplepoint-scheduler)"]
        UI_F["APP 表单 ScheduleRule 组件<br/>& RecordScheduledJobs 面板"]
        RPC["可信业务模块 RPC<br/>(SchedulerControlPort<br/>scheduler.control:1)"]
    end

    subgraph HTTP["scheduler-http (@ModuleHttp('/scheduler'))"]
        API["/scheduler/jobs/*<br/>capabilities / CRUD / pause / resume<br/>trigger / executions / preview / calendars"]
    end

    subgraph CORE["scheduler 模块 (@PlatformModule)"]
        SVC["SchedulerJobService<br/>(作用域校验 / 配额 / 预览 / 生命周期)"]
        ENG["SchedulerEngineFactory<br/>(db-scheduler 15.6.0 单 OneTimeTask:<br/>sp.scheduler.dispatch)"]
        DISP["Handler Dispatcher"]
        H1["APP_FORM_CALLBACK<br/>(AppFormScheduleCallbackPort)"]
        H2["NOTIFICATION_DISPATCH<br/>(NotificationDeliveryService)"]
        H3["PLATFORM_BUILTIN<br/>(heartbeat.ping / execution.prune)"]
    end

    subgraph DB["scheduler 独占存储绑定 (V1 三表)"]
        T1["sp_scheduler_tasks<br/>(db-scheduler 持久化队列)"]
        T2["sp_scheduler_job_definitions<br/>(任务定义 / 代数 / 熔断计数)"]
        T3["sp_scheduler_job_executions<br/>(执行历史 / 退避 / 耗时 / 异常)"]
    end

    subgraph CAL["saas 模块工作日历"]
        WC["WorkCalendarDirectory<br/>(saas.work-calendar:1)<br/>STANDARD / CN_LEGAL + 租户覆写"]
    end

    UI_P --> API
    UI_F --> API
    RPC --> SVC
    API --> SVC
    SVC -->|"TransactionSynchronization.afterCommit()"| ENG
    SVC --> T2
    ENG <-->|"心跳 30s / 轮询 2s"| T1
    ENG --> DISP
    DISP --> H1
    DISP --> H2
    DISP --> H3
    DISP -->|"PESSIMISTIC_WRITE + generation 校验"| T2
    DISP --> T3
    SVC -.->|"计算下次触发时间"| WC
    DISP -.->|"顺延/跳过法定节假日"| WC
```

### 1.1 双部署形态零代码复制
- **单机聚合 / 模块化宿主**：由 `SchedulerModuleConfiguration` 加载，自动注入 `ModuleStorageBindings.require("scheduler")`，与其余 36 个生产模块共享单机部署。
- **独立微服务 `simplepoint-service-scheduler`**（默认端口 `2668`）：通过 `LegacySchedulerEngineConfiguration` 复用同一个 `SchedulerEngineFactory`，零业务代码复制。

### 1.2 `db-scheduler` 15.6.0 嵌入式内核设计
- **单一队列任务模型**：全系统仅注册 1 个 `OneTimeTask`（任务名 `sp.scheduler.dispatch`），任务实例 ID 与 `job_definition.id` 及最新触发计划关联；避免传统固定周期任务难以动态修改 Cron/节假日顺延的问题。
- **严格存储隔离与零启动 DDL**：数据表 `sp_scheduler_tasks`、`sp_scheduler_job_definitions`、`sp_scheduler_job_executions` 全部由 `V1` 模块迁移显式建表，运行时绝不执行自动 DDL。
- **事务提交后入队**：业务写库更新任务定义后，在 `TransactionSynchronization.afterCommit()` 中安排或取消 `db-scheduler` 执行槽位，杜绝“事务回滚但任务已入队”的幽灵触发。
- **并发与停机治理**：实现 `SmartLifecycle`，心跳间隔 `30s`，停机最长等待 `15s` 确保在途任务优雅结束。

---

## 二、双作用域模型、安全边界与配额

调度中心通过 `resources.json` 明确声明支持 `["PLATFORM", "TENANT"]` 双作用域，并在服务端强制拒绝 `PERSONAL` 个人作用域访问：

| 维度 | 平台作用域（`PLATFORM`） | 租户作用域（`TENANT`） |
| --- | --- | --- |
| **数据隔离** | `tenant_id IS NULL` | `tenant_id = X-Tenant-Id`（强制校验租户上下文） |
| **最小触发间隔** | `10` 秒 | `60` 秒（防止单租户高频任务拖垮集群） |
| **活跃任务配额** | 无租户配额限制 | 默认每租户最多 **`200`** 个非终态任务（`ACTIVE` + `PAUSED` + `CIRCUIT_OPEN`，可配 `1..5000`） |
| **允许处理器类型** | `APP_FORM_CALLBACK`、`NOTIFICATION_DISPATCH`、`PLATFORM_BUILTIN` | 仅 `APP_FORM_CALLBACK`、`NOTIFICATION_DISPATCH`（**严禁** `PLATFORM_BUILTIN`） |
| **可信 RPC 调用校验** | 仅允许在 `simplepoint.scheduler.allowed-callers` 白名单内的调用方模块调用 `SchedulerControlPort` | 同左，并强制透传最终租户作用域 |

---

## 三、三种调度模式与工作日历策略

### 3.1 调度模式
1. **`ONCE`（一次性定时）**：指定绝对触发时间 `fireAt`（含时区）；触发成功后进入 `COMPLETED` 终态。
2. **`CRON`（周期表达式）**：支持标准 5 位（自动补齐秒位规范化）或 6 位 Spring Cron 表达式，结合指定 IANA 时区计算下一次触发时刻。
3. **`INTERVAL`（固定间隔）**：按固定秒数周期触发，受当前作用域最小间隔（平台 10s / 租户 60s）强校验。

### 3.2 工作日历集成（`WorkCalendarDirectory`）
调度中心通过 `saas.work-calendar:1` 复用与公式引擎完全一致的平台工作日历（`STANDARD` 周一至周五、`CN_LEGAL` 中国法定节假日及调休、以及租户自定义覆写日历），支持三种 **`HolidayPolicy`**：

| 策略 | 行为与安全上限 |
| --- | --- |
| **`RUN`** | 忽略节假日，按原始计划照常触发 |
| **`SKIP`** | 若命中非工作日则直接跳过本次并顺推下一周期（内部保护上限：连续跳过最多 **`500`** 次迭代，防止全休配置导致死循环） |
| **`NEXT_WORKDAY`** | 若命中非工作日，保留原计划时分秒并顺延至下一个有效工作日触发（向前探测上限 **`366`** 天） |

- **实时触发预览**：`POST /scheduler/jobs/preview` 允许用户在创建任务或配置表单 `ScheduleRule` 时即时计算未来最多 **20 次** 精确触发时间，直观验证 Cron 与节假日顺延效果。

---

## 四、三类任务处理器与 APP 低代码表单深度集成

| 处理器类型 | 职责与边界 | 特殊终止/保护语义 |
| --- | --- | --- |
| **`APP_FORM_CALLBACK`** | 通过 `AppFormScheduleCallbackPort` 回调 APP 表单表单实例触发动作（到期提醒、自动归档、权限回写、状态流转等） | 若回调返回永久终止信号 `cancelJob = true`（如单据已删除、表单已下线或不再满足条件），调度中心立即将任务置为 **`CANCELLED`** 不再重试 |
| **`NOTIFICATION_DISPATCH`** | 定时向指定收件人集合投递站内/多渠道通知 | 单任务收件人硬上限 **`50`** 人 |
| **`PLATFORM_BUILTIN`** | 平台级内建维护任务（仅 `PLATFORM` 作用域可用） | 内置 `scheduler.heartbeat.ping`（链路探活）与 `scheduler.execution.prune`（历史清理） |

### 4.1 历史执行记录自举清理（`scheduler.execution.prune`）
- 当 `simplepoint.scheduler.seed-built-in-maintenance-jobs=true`（默认开启）时，服务启动自动幂等注册内置平台任务 `scheduler.execution.prune`：
  - 默认计划：`0 0 3 * * *`（`Asia/Shanghai` 每日凌晨 3 点）；
  - 按 `default-execution-retention-days`（默认 `90` 天，可配 `1..3650`）清理过期执行历史；
  - **尊重软删除**：若平台管理员显式停用或软删除了该内置任务，后续重启绝不会静默复活它。

### 4.2 APP 表单组件与单据生命周期联动
- **设计态与填写态组件（`ScheduleRule`）**：表单平台原生提供 `SCHEDULE_RULE` 组件，用户在填单时即可可视化配置一次/周期/间隔计划、工作日历与节假日策略并实时预览触发时间；审批通过或提交成功后由业务编排自动调用 `SchedulerControlPort` 注册托管任务。
- **单据详情内快捷运维（`RecordScheduledJobs`）**：在业务表单记录详情内直接挂载关联定时任务面板，按服务端派生权限提供 **查看执行记录 / 暂停 / 恢复 / 立即触发** 一键操作，无需跳离当前单据。
- **强一致防孤儿清理**：
  - 删除或归档表单记录时，APP/DNA 事务联动调用 `cancelManagedJobsByRecord(...)` 立即取消该单据关联的全部调度任务；
  - 表单或应用正式下线时，调用 `cancelManagedJobsByBusinessKeyPrefix(...)` 批量撤销下线表单名下的全部托管任务，杜绝已下线业务继续在后台触发回调。

---

## 五、任务生命周期、代数围栏与熔断告警

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: 创建任务 (generation = 1)
    ACTIVE --> PAUSED: 人工暂停 (generation++)
    PAUSED --> ACTIVE: 人工恢复 (generation++, 重算下次触发)
    ACTIVE --> COMPLETED: ONCE 任务执行成功
    ACTIVE --> CIRCUIT_OPEN: 连续失败达到 circuitBreakerThreshold<br/>(推送 HIGH 级告警通知)
    CIRCUIT_OPEN --> ACTIVE: 排查后人工恢复 (重置连续失败计数, generation++)
    ACTIVE --> CANCELLED: 人工取消 / 删单撤任务 / 回调 cancelJob=true
    PAUSED --> CANCELLED: 人工取消 / 删单撤任务
    CIRCUIT_OPEN --> CANCELLED: 人工取消 / 删单撤任务
```

高可靠执行保障机制：
1. **悲观行锁 + 代数围栏（`PESSIMISTIC_WRITE` + `generation`）**：任务被 Worker 拾取执行前先加行锁并校验槽位携带的 `generation` 是否与定义表当前值一致；若期间任务已被暂停、修改计划或取消，陈旧触发槽位立即安静丢弃，绝不误执行。
2. **有界指数退避重试**：单次执行失败后，在 `maxRetries`（`0..10`，默认 `3`）范围内按公式 `retryBackoffSeconds * 2^(min(attempt - 1, 6))` 计算下次重试延时，单次上限封顶 `3,600s`（1 小时）。
3. **自动熔断与高优告警**：当任务跨周期连续失败次数达到 `circuitBreakerThreshold`（`1..50`，默认 `5`），调度中心自动将其熔断为 **`CIRCUIT_OPEN`**，停止后续无效拉起，并通过 `NotificationDeliveryService` 向负责人/管理员发送 **`HIGH`** 优先级熔断告警通知。

---

## 六、关键配置与 HTTP API 清单

### 6.1 核心配置项（`simplepoint.scheduler.*`）

| 属性 | 默认值 | 允许范围 | 说明 |
| --- | --- | --- | --- |
| `engine-enabled` | `true` | boolean | 是否启动 `db-scheduler` 后台轮询线程（纯管理节点可设为 `false`） |
| `seed-built-in-maintenance-jobs` | `true` | boolean | 是否启动时幂等引导内置历史清理任务 |
| `threads` | `4` | `1..32` | 并发执行工作线程数 |
| `polling-interval-seconds` | `2` | `1..60` | 任务队列轮询间隔（秒） |
| `tenant-max-active-jobs` | `200` | `1..5000` | 单租户非终态任务配额上限 |
| `default-execution-retention-days` | `90` | `1..3650` | 执行历史默认保留天数 |
| `allowed-callers` | `[]` | list | 允许调用 `SchedulerControlPort` 的可信模块/服务白名单 |

### 6.2 HTTP 端点总览（前缀 `/scheduler/jobs`）
- `GET /scheduler/jobs/capabilities`：返回当前作用域与操作者具备的调度能力、最小间隔与配额信息；
- `GET / POST / PUT / DELETE /scheduler/jobs`：标准平台 `SimpleTable` 列表查询、创建、编辑与取消；
- `POST /scheduler/jobs/{id}/pause` / `resume` / `trigger`：暂停、恢复（含熔断恢复）与立即手动触发一次；
- `GET /scheduler/jobs/{id}/executions`：分页查询任务执行历史、耗时、重试次数与错误堆栈摘要；
- `POST /scheduler/jobs/preview`：输入规则与工作日历，预览未来最多 20 次触发时间；
- `GET /scheduler/jobs/calendars`：列出当前作用域可用的工作日历选项。
