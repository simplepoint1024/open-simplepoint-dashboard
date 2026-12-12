# 平台可靠事件总线（Outbox / Inbox / RabbitMQ）

本文档详述 SimplePoint 跨领域可靠异步事件体系（`simplepoint-events/*`），涵盖事件信封契约、JDBC 事务型 Outbox/Inbox 状态机、RabbitMQ 拓扑与安全模型、模块化多身份隔离以及全平台 7 个逻辑事件归属方的完整订阅全景。

---

## 一、设计约束与架构原则

平台所有跨模块/跨服务可靠业务事件**必须**使用 `simplepoint-events-api` + JDBC Outbox/Inbox + RabbitMQ 适配器，严格禁止以下反模式：
- 禁止业务模块直接使用 `RabbitTemplate` 发布跨服务事件（绕过本地事务将产生双写不一致）。
- 禁止将 Spring 本地 `ApplicationEvent` 或 Redis Pub/Sub 当作跨服务可靠消息总线（Redis Pub/Sub 仅用于通知 SSE 唤醒、MCP 变更广播等可丢失的即时刷新信号）。
- 禁止通过直接读写其他模块的持久化表替代领域事件协作。
- 禁止在事件载荷中序列化 Java 类名、用户凭证或权限快照；所有载荷必须使用显式版本化纯 JSON 契约。

---

## 二、模块构成与 3 张标准事件表

| 模块 | 职责 |
| --- | --- |
| `simplepoint-events-api` | 纯 JDK 21 契约层：`EventMessage`、`EventPublisher`、`EventHandler`、`EventDeclarations`、`@ModuleEvents`（自动携带 `@ModuleSharedSchemas("platform-events")`） |
| `simplepoint-events-jdbc` | `JdbcEventStore`、`EventDispatcher`、`EventCodec`、`EventRetryPolicy`，基于标准 JDBC 实现租约抢占与幂等处理 |
| `simplepoint-events-rabbit` | `RabbitEventTransport`、`RabbitEventReceiver`、`EventWorkers`，提供单宿主 RabbitMQ 收发与确认 |
| `simplepoint-events-composition` | 模块化组合宿主的多身份事件运行时（为每个 `@ModuleEvents` 归属方提供独立 RabbitMQ `ConnectionFactory` 与存储组绑定的 `JdbcEventStore`） |
| `simplepoint-events-migrations` | `ModuleEventMigrations` SPI，按物理库自动去重贡献 `platform-events` V1 迁移脚本 |

### 2.1 统一事件信封（`EventMessage`）
单条消息 UTF-8 序列化上限 **`32 KiB`**（`EventCodec.MAX_BYTES`），载荷必须为 JSON Object：

| 字段 | 约束说明 |
| --- | --- |
| `eventId` | 全局唯一 UUID，用作 Inbox 幂等去重键与 AMQP `messageId` |
| `eventType` / `schemaVersion` | 显式事件名与整数版本号（`>= 1`），共同构成路由键 `{eventType}.v{schemaVersion}` |
| `producer` | 逻辑生产者身份（如 `app`、`dna`、`common`、`workflow`、`personal`、`authorization`） |
| `tenantId` / `resourceId` / `generation` | 多租户与资源范围（`tenantId <= 255`、`resourceId <= 160`、`generation >= 0` 用于拒绝过期世代乱序事件） |
| `operationId` / `correlationId` | 业务操作标识与链路追踪关联 ID |
| `occurredAt` / `payload` / `audience` | 事件发生时间、JSON 对象业务载荷、可选外部受众路由头 |

### 2.2 三张通用数据库表（`platform-events` V1）
1. **`sp_event_jobs_v1`**：按归属方隔离的 Outbox/Inbox 统一作业账本，唯一约束 `(owner, direction, subscription, event_id)`，状态机 **`PENDING` → `PROCESSING` → `DONE` | `DEAD`**，通过 `lease_token` 与 `lease_until` 实现多副本并发抢占与过期租约回收。
2. **`sp_event_replays_v1`**：运维人员对 `DEAD` 死信作业执行人工重放（`JdbcEventStore.replay(jobId, actor, reason)`，仅允许 `DEAD → PENDING`）的审计留痕表。
3. **`sp_event_quarantine_v1`**：对不受信生产者、交换机/路由键不匹配、重复 `eventId` 但内容被篡改或格式损坏的毒消息，在返回 Broker `basicAck` 之前将原始帧（上限 `32 KiB` Base64）隔离留证。

---

## 三、端到端可靠投递与消费时序

```mermaid
sequenceDiagram
    participant BizA as 生产者业务服务（如 app）
    participant DB_A as 生产者本地库（sp_event_jobs_v1）
    participant WorkerA as Outbox Dispatcher
    participant MQ as RabbitMQ（sp.events.{producer}）
    participant RecvB as RabbitEventReceiver（消费者）
    participant DB_B as 消费者本地库（sp_event_jobs_v1）
    participant HandlerB as 消费者 EventHandler（如 dna/common）

    Note over BizA,DB_A: 1. 业务事实与 Outbox 原子同事务提交
    BizA->>DB_A: INSERT 业务表 + INSERT OUTBOX (PENDING)
    DB_A-->>BizA: COMMIT（afterCommit 立即唤醒 Dispatcher）

    Note over WorkerA,MQ: 2. 租约抢占 + 强制路由 + 关联确认
    WorkerA->>DB_A: UPDATE SET state='PROCESSING', lease_token=?
    WorkerA->>MQ: publish(exchange=sp.events.{producer}, key={type}.v{ver}, persistent, mandatory=true, userId={producer})
    MQ-->>WorkerA: Publisher Confirm ACK（无 Return 退回）
    WorkerA->>DB_A: UPDATE OUTBOX SET state='DONE'

    Note over MQ,DB_B: 3. 强校验 + REQUIRES_NEW Inbox 落库先于 Broker ACK
    MQ->>RecvB: deliver(manual ACK, prefetch=8)
    RecvB->>RecvB: 校验 userId / exchange / routingKey / messageId
    alt 非法或重复篡改消息
        RecvB->>DB_B: INSERT sp_event_quarantine_v1
        RecvB-->>MQ: basicAck（防止毒消息死循环）
    else 合法消息
        RecvB->>DB_B: REQUIRES_NEW: INSERT INBOX (PENDING) 幂等去重
        RecvB-->>MQ: basicAck（若 DB 不可用则抛出不 ACK，1s 后重入队）
    end

    Note over DB_B,HandlerB: 4. 行锁围栏 + 业务副作用 + 回执 Outbox 原子提交
    HandlerB->>DB_B: SELECT lease_token ... FOR UPDATE 核验租约
    HandlerB->>DB_B: 本地业务落库 + 可选写入完成事件 OUTBOX + UPDATE INBOX='DONE'
    DB_B-->>HandlerB: COMMIT
```

### 重试策略与监控指标（`EventInfrastructureProperties`）
- **派发与租约参数**：单批 `20` 条、轮询间隔 `1s`、Publisher Confirm 超时 `10s`、执行租约 `60s`、消费者 `prefetch=8`、并发 `1..2`。
- **指数退避与死信**：首次重试 `2s`，指数增长上限 `5m`，最大尝试 **`12` 次** 后转入 `DEAD` 态等待人工核查与审计重放；Quorum Queue 设置 **`x-delivery-limit = -1`**，所有业务重试由数据库控制，避免 Broker 静默丢弃。
- **可观测性与就绪隔离**：
  - 暴露 Micrometer 指标 `simplepoint.events.jobs{direction, state[, module, owner]}` 实时监控积压与死信。
  - **存储就绪与 Broker 健康解耦**：数据库不可用（`moduleEventStorage`）会阻断服务就绪；RabbitMQ 短暂抖动仅反映在独立 `moduleEventTransport` 健康项上，**不会**把依赖 Outbox 缓存的业务服务从 RPC 路由中摘除。

---

## 四、RabbitMQ 拓扑约定与安全隔离

- **Virtual Host**：默认 `/simplepoint`。
- **交换机**：每个逻辑生产者拥有专属持久化 `DirectExchange`：`sp.events.{producer}`。
- **队列**：每个订阅拥有专属持久化 **Quorum Queue**：`sp.events.{consumerOwner}.{subscriptionId}`。
- **最小权限 ACL 与用户校验**：
  - 生产环境强制 `simplepoint.events.declare-topology=false`（拓扑与账号由离线安装器 `broker-review` / `broker` 预先创建；模块化组合宿主开启 `declare-topology=true` 将直接拒绝启动）。
  - RabbitMQ 要求消息属性 `user_id` 必须等于认证连接用户名；每个逻辑模块拥有独立 RabbitMQ 账号，ACL 严格限制为 `configure=""`、`write` 仅限自有交换机、`read` 仅限自有订阅队列。
  - 在单机聚合宿主中，`simplepoint-events-composition` 依然为每个逻辑归属方维护独立的 `ConnectionFactory` 与密码配置（`simplepoint.events.modules.<moduleId>.password`），绝不共享连接或借用宿主账号。

---

## 五、全平台 7 个逻辑事件归属方全景拓扑

| 逻辑归属方（模块） | 生产者交换机 | 发布的事件（Routing Key） | 订阅队列与上游来源 |
| --- | --- | --- | --- |
| **`app`** (`app-form`) | `sp.events.app` | `resource.offline.requested.v1`<br/>`workflow.history-removal.completed.v1`<br/>`form.storage-removal.requested.v1`<br/>`application.catalog-removal.requested.v1`<br/>`form.workflow.start-requested.v1`<br/>`form.workflow-resume-requested.v1`<br/>`form.integration.delivery.v1`（外部受众）<br/>`form.external.delivery.v1`（外部受众） | `resource-offline.common` ← `common` / `resource.offline.completed.v1`<br/>`resource-offline.dna` ← `dna` / `resource.offline.completed.v1`<br/>`workflow-history-remove-app` ← `workflow` / `workflow.history-removal.requested.v1`<br/>`form-storage-removed` ← `dna` / `form.storage-removal.completed.v1`<br/>`application-catalog-removed` ← `common` / `application.catalog-removal.completed.v1`<br/>`form-submission.project` ← `workflow` / `workflow.form-submission-result.v1`<br/>`form-submission.project-node` ← `workflow` / `workflow.form-node-approved.v1`<br/>*(另支持外部入站 `form.external.action.v1`)* |
| **`dna`** (`dna-runtime`) | `sp.events.dna` | `resource.offline.completed.v1`<br/>`form.storage-removal.completed.v1` | `resource-offline.projection` ← `app` / `resource.offline.requested.v1`<br/>`form-storage-remove` ← `app` / `form.storage-removal.requested.v1` |
| **`common`** (`identity`) | `sp.events.common` | `resource.offline.completed.v1`<br/>`application.catalog-removal.completed.v1`<br/>`security.credential-audit.v1`<br/>`identity.member-labels.observed.v1` | `resource-offline.grants` ← `app` / `resource.offline.requested.v1`<br/>`application-catalog-remove` ← `app` / `application.catalog-removal.requested.v1` |
| **`workflow`** (`workflow`) | `sp.events.workflow` | `workflow.history-removal.requested.v1`<br/>`workflow.form-submission-result.v1`<br/>`workflow.form-node-approved.v1` | `member-labels.refresh` ← `common` / `identity.member-labels.observed.v1`<br/>`form-submission.start` ← `app` / `form.workflow.start-requested.v1`<br/>`form-submission.resume-wait` ← `app` / `form.workflow-resume-requested.v1`<br/>`workflow-history-removed-app` ← `app` / `workflow.history-removal.completed.v1`<br/>`workflow-history-removed-personal` ← `personal` / `workflow.history-removal.completed.v1` |
| **`personal`** (`personal`) | `sp.events.personal` | `workflow.history-removal.completed.v1` | `workflow-history-remove-personal` ← `workflow` / `workflow.history-removal.requested.v1` |
| **`auditing`** (`audit-logging`) | *(无)* | *(仅消费)* | `login-audit` ← `authorization` / `security.login-audit.v1`<br/>`credential-audit` ← `common` / `security.credential-audit.v1` |
| **`authorization`** (`authorization-audit`) | `sp.events.authorization` | `security.login-audit.v1` | *(仅生产)* |

> 典型端到端协同案例：
> 1. **资源正式下线**：`app` 发出 `resource.offline.requested.v1` → `common` 撤销全部普通授权并递增权限版本、`dna` 使只读资源投影失效 → 双方各回发 `resource.offline.completed.v1` → `app` 收集齐必需参与者回执后才将下线标记完成。
> 2. **表单审批协同**：`app` 写入提交快照并发出 `form.workflow.start-requested.v1` → `workflow` 拉取冻结输入启动 Flowable → 审批节点通过发出 `workflow.form-node-approved.v1` → `app` 执行自动化计划并按需回发 `form.workflow-resume-requested.v1` 推动流程继续。
