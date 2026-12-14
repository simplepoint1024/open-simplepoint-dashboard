# 流程中心与 Flowable 8.0 审批引擎

SimplePoint 流程中心（`simplepoint-plugin-workflow` + `simplepoint-service-workflow`）基于 **嵌入式 Flowable 8.0.0** 构建，面向企业级审批流与 APP 低代码表单业务闭环，以 **零 Spring Boot  vendor Starter、严格 BPMN 安全白名单、事务一致性外发通知、双世代成员名称投影与三方协同历史清理** 为核心工程特征。

---

## 一、模块拓扑与嵌入式 Flowable 8.0.0 安全硬化

```mermaid
flowchart TB
    subgraph WF_HTTP["workflow-http (@ModuleHttp('/workflow'))"]
        C1["流程定义 / 运行时权限 / 概览 API"]
        C2["待办任务 / 已办任务 / 审批动作 API"]
        C3["流程实例 / 事项中心 / 删史编排 API"]
    end

    subgraph WF_CORE["workflow 模块 (@PlatformModule)"]
        SVC["WorkflowDefinition / Task / Instance / Resubmission Service"]
        ENG["FlowableEngineFactory (直连 flowable-spring 8.0.0)"]
        PROJ["WorkflowMemberLabelProjection<br/>(双世代成员标签投影)"]
        NOTIF["WorkflowNotificationOutbox<br/>(5s 轮询退避外发)"]
        EVT["@ModuleEvents<br/>(WorkflowEventDeclarations)"]
    end

    subgraph DB["workflow 存储绑定 (ModuleStorageBindings)"]
        T18["18 张业务表<br/>simpoint_workflow_* (V1-V8)"]
        T45["45 张 Flowable 8.0 引擎表<br/>39 act_* + 6 flw_* (@FlowableProcessSchema)"]
        OUTBOX["sp_event_outbox / inbox / receipts"]
    end

    subgraph REMOTE["跨模块 RPC 与事件协作"]
        APP["app 模块<br/>(ApplicationFormWorkflowPort + 双向事件)"]
        PER["personal 模块<br/>(三方删史协同)"]
        ID["identity / saas / notification<br/>(MemberLabelDirectory / TenantDirectory / 通知)"]
    end

    WF_HTTP --> SVC
    SVC --> ENG
    SVC --> PROJ
    SVC --> NOTIF
    SVC --> EVT
    ENG --> T45
    SVC --> T17
    EVT --> OUTBOX
    SVC <-->|"RPC / 可靠事件"| REMOTE
```

### 1.1 模块声明与依赖边界
- **核心模块 `workflow`**（`WorkflowEngineConfiguration`）：
  - 提供 RPC 契约：`WorkflowBusinessRuntimeService`（`workflow.business-runtime:1`）。
  - 消费 RPC 契约：`ApplicationFormWorkflowPort`、`NotificationDeliveryService`、`TenantDirectory`、`AuditIdentityDirectory`、`MemberLabelDirectory`。
  - 数据迁移：自有 `V1`–`V8` 迁移管理 18 张 `simpoint_workflow_*` 表（其中 `V8__workflow_delegations.sql` 新增审批代理规则表 `simpoint_workflow_delegations`）；同时通过 `@FlowableProcessSchema` 显式声明并纳管 **45 张 Flowable 8.0.0 原生表**（39 张 `act_*` 流程与通用表 + 6 张 `flw_*` 事件注册表），随离线安装器统一建表与审计。
- **HTTP 适配模块 `workflow-http`**：声明 `@ModuleHttp("/workflow")` 与 `@ModuleResourceOwner("workflow")`，在单机与微服务模式中无修改复用。

### 1.2 Flowable 8.0.0 安全硬化清单
平台通过 `verifyModuleBoundaries` 与 `WorkflowEngineConfiguration` 对 Flowable 实施深度加固，严禁默认配置进入生产：

| 加固项 | 实现方式与目的 |
| --- | --- |
| **禁用 vendor Boot Starter** | 严禁依赖 `flowable-spring-boot*`（由 Gradle 架构门禁拦截），通过 `WorkflowEngineFactory` 直接组装 `SpringProcessEngineConfiguration`，仅在选中 `workflow` 模块时启动 |
| **存储与事务独占绑定** | 数据源与事务管理器严格取自 `ModuleStorageBindings.require("workflow")`，不读取宿主全局主库 |
| **零运行时 DDL** | 强制 `database-schema-update=false` 与 `check-process-definitions=false`，启动阶段绝不自动修改表结构或部署类路径流程 |
| **禁用任意 Bean / 表达式注入** | `configuration.setBeans(Map.of())` 清空 Spring Bean 暴露面；替换 `ExactWorkflowExpressionFactory` 仅允许白名单精确变量表达式，彻底阻断 JUEL/SpEL RCE |
| **活动行为受控** | 注入自定义 `WorkflowActivityBehaviorFactory` 管控节点路由与审批行为 |
| **BPMN 建模元素白名单** | `modeling.json` 严格限制 `maxProcesses=1`、`maxParticipants=1`，**显式禁止** `scriptTask`、`serviceTask`、`businessRuleTask`、`sendTask`、`receiveTask`、`callActivity`、`manualTask`、`participantMultiplicity` 与 `messageFlow` |
| **历史与异步执行器** | `history-level=audit|full`，`async-executor-activate=true`，并在宿主关闭时受控优雅停机 |

---

## 二、流程定义、表单契约与运行态状态机

### 2.1 流程定义生命周期

```mermaid
stateDiagram-v2
    [*] --> DRAFT: 创建草稿 / copy-to-draft
    DRAFT --> DRAFT: 编辑 BPMN 与节点表单绑定 (draftRevision 乐观递增)
    DRAFT --> PUBLISHED: 校验白名单 + 计算 SHA-256 校验和 + 发布不可变版本
    PUBLISHED --> OFFLINE: 下线 (禁止新起草，在途实例继续完结)
    OFFLINE --> PUBLISHED: 重新启用
    PUBLISHED --> DRAFT: 复制为新草稿 (copy-to-draft)
```

- **版本与防篡改**：每次草稿编辑推进 `draftRevision` 防止并发覆盖；发布生成不可变流程定义版本与 BPMN XML SHA-256 校验和，确保历史实例与流程图渲染永不因草稿修改漂移。
- **表单绑定契约（`WorkflowFormContract` v1）**：
  - `variables`：声明暴露给条件网关与审批路由的表单字段变量集合；
  - `startBinding`：起草节点绑定的应用表单页与场景配置；
  - `taskBindings`：按用户任务节点 ID 映射节点可读/可编辑字段与动作权限。

### 2.2 流程实例、待办事项与重提机制

```mermaid
stateDiagram-v2
    [*] --> RUNNING: 发起实例 (人工起草 / APP 表单提交触发)
    RUNNING --> COMPLETED: 全部审批节点通过
    RUNNING --> REJECTED: 审批人驳回终止
    RUNNING --> WITHDRAWN: 发起人撤回
    RUNNING --> CANCELED: 管理员/系统取消
    REJECTED --> RUNNING: 1:1 重新提交 (previous_instance_id 关联新实例)
    WITHDRAWN --> RUNNING: 1:1 重新提交 (previous_instance_id 关联新实例)
```

- **业务单据 1:1 强绑定（`simpoint_workflow_business_links`）**：
  - 联合唯一键 `(tenant_id, provider, business_key)`；
  - APP 低代码表单默认约定 `provider = "simplepoint-app"`、`business_key = "app-form:<64位十六进制 submissionId>"`，避免重复发起多条审批实例。
- **个人工作台双视图与归档**：
  - **待办中心（Inbox）**：区分 `pending`（待我处理）与 `completed`（我已处理）；规范跳转 URL 为 `/my/todos?task=<taskId>&instance=<instanceId>`。
  - **我的事项（Matters）**：区分 `started`（我发起的）、`copied`（抄送给我的）与 `all`（全部相关）；规范跳转 URL 为 `/my/items?instance=<instanceId>[&view=copied]`。
  - **个人归档（`simpoint_workflow_personal_archive`）**：支持用户将已完结事项移入个人归档而不影响租户审计账本。
- **OA 标准审批协同操作与审批代理规则（`V8`）**：
  - **任务转交（`POST /workflow/tasks/{id}/transfer`）**：当前处理人或租户管理员将待办转交同组织其他成员，清除既有委派状态并写入 `TRANSFERRED` 审计与外发通知。
  - **任务委派与回交（`POST /workflow/tasks/{id}/delegate`）**：基于 Flowable `DelegationState.PENDING` 将任务委派他人协办；委派中严格禁止受托人直接驳回（`reject` 拦截），受托人点击完成时调用 `resolveTask` 自动交还委托人（状态变更为 `RESOLVED`）并记录 `DELEGATE_RESOLVED` 审计。
  - **运行态加抄送（`POST /workflow/instances/{id}/cc`）**：发起人、当前办理人或管理员可向同租户成员追加知会抄送，自动去重写入 `simpoint_workflow_instance_watchers` 并投递站内通知。
  - **一键催办与冷却保护（`POST /workflow/instances/{id}/remind`）**：向当前活跃待办人发送 `HIGH` 优先级 `【催办】` 通知，内置同实例 **10 分钟冷却窗口**（重复催办返回 HTTP `409` 防骚扰）。
  - **审批代理规则（`/workflow/delegations` CRUD + 自动路由）**：支持个人或管理员按生效时间区间与可选 `definitionKey` 配置请假/出差自动代理规则；任务分派与启动时 `applyActiveDelegations` 自动将命中规则的待办路由给代理人并留存 `AUTO_DELEGATED` 审计。

---

## 三、APP 表单审批自动化双向协同

当 APP 表单在审批节点上配置了后置自动化（如权限自动变更、定时任务注册、关联写入等）时，流程引擎与 APP 表单引擎通过 **事务性可靠事件** 形成严格异步闭环，避免长事务跨服务锁死：

```mermaid
sequenceDiagram
    participant APP as APP 表单引擎
    participant MQ as 可靠事件总线 (Outbox/RabbitMQ)
    participant WF as 流程中心 (Flowable)

    APP->>MQ: form.workflow.start-requested<br/>(submissionId / formSnapshot / variables)
    MQ->>WF: 启动流程实例并写入 business_link
    WF->>MQ: workflow.form-submission-result<br/>(回写实例 ID 与当前节点状态)

    Note over WF: 审批人在某节点点击「通过」
    WF->>MQ: workflow.form-node-approved<br/>(等待表单节点后置动作完成)
    MQ->>APP: 事务执行节点动作 (权限变更/调度注册等)
    APP->>MQ: form.workflow-resume-requested<br/>(触发 simplepoint.form-action-completed 信号)
    MQ->>WF: 收到恢复事件 -> 推进 Flowable 流程至下一节点
    WF->>MQ: workflow.form-submission-result<br/>(终态回写 APPROVED / REJECTED / WITHDRAWN)
```

关键工程保证：
- **流程等待态安全**：节点审批后，若命中表单动作钩子，流程停留在受控接收/等待信号 `simplepoint.form-action-completed`；只有 APP 事务完成并确认发出 `form.workflow-resume-requested` 后，流程才会推进下一节点。
- **幂等与世代围栏**：全部事件携带稳定 `operationId`、租户标识与实例世代，重试或乱序重投不会造成重复推流或重复授权。

---

## 四、高并发辅助机制：成员标签投影、通知外发与协同删史

### 4.1 双世代成员名称投影（`WorkflowMemberLabelProjection`）
为在流程列表、审批人筛选与待办统计中支持高效服务端分页/排序/检索而不跨越模块直连 `identity` 用户表，流程中心维护专属只读显示投影：
- **三表结构**：`simpoint_workflow_member_label_state`（当前活跃世代与租约）、`simpoint_workflow_member_label_labels`（按世代隔离的成员标签数据）、`simpoint_workflow_member_label_refresh`（增量刷新队列）。
- **增量同步**：订阅 `identity.member-labels.observed.v1` 事件实时更新活跃世代；
- **无事务全量重建**：远程分批拉取 `MemberLabelDirectory` 必须在数据库事务之外执行（严禁在事务中挂起连接），写完新世代全部页后再原子切换指针：
  - `pages-per-run = 8`（每页最多 200 条）
  - `pages-per-build = 500`
  - `concurrent-runs = 2`
  - `run-timeout = 10s`，租约 `lease-duration = 60s`（围栏过期 Worker）。

### 4.2 通知事务外发箱（`simpoint_workflow_notification_outbox`）
- 审批待办、抄送、通过、驳回与撤回提醒在流程状态变更的 **同一本地事务** 写入 `simpoint_workflow_notification_outbox`。
- 后台调度线程每 `5s` 批量拉取 `50` 条投递至 `NotificationDeliveryService`；状态流转 `PENDING -> RETRY（指数退避，上限 300s）-> SENT`，确保通知中心短时抖动不影响审批主链路。

### 4.3 三方协同历史清理（History Removal）
彻底清理已终结的敏感历史流程实例时，需同步清除流程引擎、APP 表单关联以及个人工作台引用：
1. 管理员批量发起删除请求（单批上限 `100` 条实例），流程中心持久化清理编排作业并发布 `workflow.history-removal.requested`。
2. 必须集齐全部必选参与方（`app` 与 `personal`）回传的 `workflow.history-removal.completed` 持久化完成回执后，主作业才标记完成，防止出现孤儿待办或悬空业务链接。

---

## 五、核心 HTTP API 契约（前缀 `/workflow`）

| 端点分组 | 路径 | 用途 |
| --- | --- | --- |
| **流程定义** | `/workflow/definitions`、`/{id}/copy-to-draft`、`/{id}/publish`、`/{id}/offline` | BPMN 草稿编辑、版本发布、下线与复制 |
| **运行时能力与概览** | `/workflow/runtime/permissions`、`/workflow/overview` | 派生当前操作者流程权限与统计概览 |
| **任务处理** | `/workflow/tasks/pending`、`/tasks/completed`、`/tasks/{id}/form`、`/tasks/{id}/{claim,complete,reject}` | 待办/已办列表、节点表单上下文、签收/通过/驳回 |
| **流程实例** | `/workflow/instances`、`/instances/started`、`/instances/copied`、`/instances/{id}/{diagram,progress,actions,resubmission-form,nodes/{nodeId},resubmit,withdraw,cancel}` | 发起、进度/流程图追踪、撤回、取消与 1:1 重提 |
| **批量删史** | `/workflow/instances/history-removals` | 创建与查询三方协同历史清理任务 |
| **个人工作台视图** | `/workflow/inbox/*`、`/workflow/matters/*` | 供「我的待办」与「我的事项」微前端页面直接消费 |
