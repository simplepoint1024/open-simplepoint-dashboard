# APP 低代码应用与表单引擎

**APP（`simplepoint-plugins/simplepoint-plugin-app/*`）** 是 SimplePoint 的企业级低代码应用构建与运行平台，提供“可视化表单设计 → 物理数据底座自动发布 → 标准列表/详情/看板运行态 → 审批流/权限/定时任务编排 → 跨环境应用包移植”的完整闭环。

---

## 一、核心领域模型与发布状态机

### 1.1 应用、页面与导航树
- **应用（`simpoint_app_definitions`）**：租户级低代码容器，包含若干业务页面（`simpoint_app_pages`）、表单（`simpoint_app_forms`）与独立草稿（`simpoint_app_form_drafts`）。
- **不可变版本与页面绑定**：表单草稿先冻结为不可变版本（`simpoint_app_form_versions`），再通过可恢复发布流程绑定到页面（`simpoint_app_form_page_bindings`）。
- **受管导航树（`ApplicationNavigation`）**：由目录（支持多语言 `LocalizedText` 与图标）与页面构成的有界树，通过 `identity` 的 `saas.managed-resource:1` 修订围栏原子同步到租户菜单，绝不跨库修改权限模块表。

### 1.2 表单发布全链路（可中断恢复）

```mermaid
stateDiagram-v2
    [*] --> VALIDATING
    VALIDATING --> VERSION_FROZEN : 校验组件/字段/公式/关联/约束
    VERSION_FROZEN --> DATA_PREPARING : 调用 DNA 准备物理表与迁移
    DATA_PREPARING --> DATA_READY : DNA 物理模型 ACTIVE
    DATA_READY --> RESOURCE_BINDING : 注册页面资源/字段与数据权限描述符
    RESOURCE_BINDING --> ACTIVATING : 切换页面绑定至目标版本
    ACTIVATING --> ACTIVE : 业务运行态可用
    DATA_PREPARING --> RETRYING : 瞬时故障可 resume 重试
    RETRYING --> DATA_PREPARING
    ACTIVE --> RETIRED : 新版本发布替换或页面下线
    VALIDATING --> FAILED
    DATA_PREPARING --> FAILED
    RESOURCE_BINDING --> FAILED
```

- **正式下线与恢复**：页面或应用批量下线（单批上限 `100` 表单 / `500` 页面）通过 `resource.offline.requested.v1` 协同 `common`（撤权）与 `dna`（投影失效），同时在事务提交后通过 `SchedulerControlPort` 自动取消该页面关联的全部托管定时任务；重新上线保留历史数据但不自动复活已撤销的普通授权。

---

## 二、完整 43 个表单组件契约清单（前后端 1:1 强一致）

后端 `DefaultFormComponentRegistry` 与前端 `platformFormComponents`（`simplepoint-react/libs/components/FormRuntime/componentRegistry.ts`）共同锁定 **43 个版本化（`@1`）组件**：

### 2.1 内置平台组件（25 个）

| 类别 | 组件标识 | 支持字段类型 | 前端 Widget / 行为说明 |
| --- | --- | --- | --- |
| **布局容器 (4)** | `layout.form@1`、`layout.grid@1`、`layout.group@1`、`layout.tabs@1` | 容器 | 表单根容器、栅格、分组卡片、页签布局 |
| **展示 (1)** | `display.text@1` | 无字段 | 静态标题与辅助说明文本（无自定义属性） |
| **基础输入 (13)** | `field.text@1` | `STRING` | 单行文本（支持 RE2 正则与码点长度校验） |
| | `field.serial-number@1` | `STRING` | `SerialNumber`（服务端自动编号，只读展示） |
| | `field.textarea@1` | `STRING`, `TEXT` | 多行长文本（`TEXT` 支持至 `1,048,576` 码点） |
| | `field.json@1` | `JSON` | JSON 文本编辑器与语法校验 |
| | `field.number@1` | `INT32`, `INT64`, `DECIMAL` | 整数 / 无损高精度 `Decimal` 组件 |
| | `field.switch@1` | `BOOLEAN` | `Switch` 布尔开关 |
| | `field.select@1` | 全部 11 种字段类型 | 单选下拉（基于字段 `choices`） |
| | `field.date@1` | `DATE` | 日历日期（保留日历值，不做时区偏移） |
| | `field.time@1` | `TIME` | `Time` 本地时刻选择器 |
| | `field.datetime@1` | `DATETIME` | 带时区瞬时时间戳选择器 |
| | `field.organization@1` | `STRING` | `OrganizationSelect` 租户组织树选择器 |
| | `field.tenant@1` | `STRING` | `TenantSelect` 租户选择器 |
| | `field.attachment@1` | `JSON`（`storageMode=ATTACHMENT`） | `FormAttachments` 对象存储受控附件上传（支持 `captureOnly` 现场拍照与 `watermarkPolicy` 水印策略） |
| **表单动作 (7)** | `action.save@1`、`action.submit@1`、`action.reset@1`、`action.open-dialog@1`、`action.open-drawer@1`、`action.close@1`、`action.apply@1` | 动作 | 保存草稿、提交、重置、弹窗/抽屉子场景导航、关闭、确认应用 |

### 2.2 扩展 Contributor 组件（18 个，来自 8 个 Contributor）

| Contributor | 组件标识 | 支持字段类型 | 关键声明属性与边界校验 |
| --- | --- | --- | --- |
| **Phone (1)** | `field.phone@1` | `STRING` | `PhoneComponentContributor`；按当前语言环境（`zh-CN`→`+86`、`en-US`→`+1`、`en-GB`→`+44`、`ja-JP`→`+81` 等 14 个主流地区）自动切换默认国家区号与展示格式，持久化严格归一化为国际标准 E.164（`+<dial><subscriber>`）；支持 `defaultRegion`（`AUTO` 或 ISO-2）、`allowedRegions`、`allowInternational`、`requireMobile` 服务端强校验 |
| **Location (1)** | `field.location@1` | `JSON` | `LocationComponentContributor`；结构化地理定位存证（`latitude`/`longitude`/`coordinateSystem: GCJ02|WGS84`/`accuracyMeters`/`source: GPS|NETWORK|FUSED|MANUAL`/`isMockDetected`），服务端校验精度阈值（`10..500m`）、微调半径（`0..500m`）与反模拟定位策略 |
| **Matrix (2)** | `layout.matrix@1`、`layout.cell@1` | 容器 | `rows` / `columns` 整数 `1..6`，子节点数量必须严格等于 `rows * columns` 且仅限 `layout.cell` |
| **Detail (1)** | `data.detail@1` | 归属子表 | `detailId`（必填）、`showRowIdentifier`（布尔）；行内共享宿主表单字段注册表与校验，绝不建第二套未提交缓冲 |
| **Reference (1)** | `field.reference@1` | `UUID`（`REFERENCE`） | `FormReference`；目标表信息定义在 `FormRelationDefinition`，不存于组件属性 |
| **Identity (2)** | `field.user@1` | `STRING` | `UserSelect`；`directory`：`tenant`（租户成员）或 `accounts`（平台账号，供入职场景选未入租户人员） |
| | `field.role@1` | `STRING`, `JSON` | `RoleSelect`；`multiple`、`directory`（`tenant-ids`/`tenant-authorities`）、`excludeAdminRoles`（默认 `true` 防越权）、`maxCount`（`1..50`，默认 `20`） |
| **ScheduleRule (1)** | `field.schedule-rule@1` | `JSON` | `ScheduleRule` 可视化调度规则编辑器；`allowedModes`（`ONCE,CRON,INTERVAL` 子集）、`defaultTimeZone`（默认 `Asia/Shanghai`）、`allowHolidayPolicy`（默认 `true`） |
| **Standard (9)** | `display.divider@1` | 无字段 | 分割线 |
| | `display.image@1` | 无字段 | `src`（仅限安全 HTTP(S) 或站内绝对路径 `<=2048` 字符）、`height`（`40..800`） |
| | `display.alert@1` | 无字段 | `text`（`<=4000`）、`severity`（`info`/`success`/`warning`/`error`） |
| | `display.progress@1` | 无字段 | `percent`（`0..100`） |
| | `display.icon@1` | 无字段 | `icon`（匹配 `*Outlined` 平台图标）、`size`（`12..96`） |
| | `display.markdown@1` | 无字段 | `text`（`<=16000`；渲染禁用原始 HTML 与不安全 URL） |
| | `field.rating@1` | `INT32` | `Rating` 评分星级（`count` `1..10`，默认 `5`） |
| | `field.cascader@1` | `JSON` | `Cascader` 级联选择（`options` 最多 `6` 层、总计 `<=200` 节点） |
| | `field.transfer@1` | `JSON` | `Transfer` 穿梭框（`options` 扁平列表 `<=200` 节点） |

---

## 三、高级数据建模与服务端校验体系

1. **11 种数据类型 & 5 种存储模式**：`STRING`、`TEXT`、`BOOLEAN`、`INT32`、`INT64`、`DECIMAL`、`DATE`、`TIME`、`DATETIME`、`UUID`、`JSON`；存储模式支持 `STORED`、`COMPUTED`（带公式时持久化）、`REFERENCE`、`ATTACHMENT`、`TRANSIENT`。
2. **字段读写策略、列级权限与动态交互规则**：
   - 写策略（`FormFieldWritePolicy`）：`EDITABLE`、`CREATE_ONLY`（仅新增可写）、`UNTIL_SUBMITTED`（草稿可写，提交后锁定）；与角色列级 `FieldScope`（支持页面级覆盖与角色级 `AuthorizationContext.fieldPermissions` 标准兜底）取交集并在服务端强制拦截绕过。
   - 交互规则与字段间比较：6 种效果（`SHOW`/`HIDE`/`ENABLE`/`DISABLE`/`REQUIRE`/`OPTIONAL`）+ 13 种条件运算符（`AND`/`OR`/`NOT`/比较/包含/判空），`FormCondition` 支持 `compareFieldId` 实现同表字段间动态阈值比较（如 `onHandQty <= safetyStock`、`receivedAmount >= orderTotal`）。
   - 子表非破坏性增量演进（`FormDetailEvolutionPolicy`）：已发布子表保持存量列不可变的同时，允许安全追加非必填（`submitRequired=false && storageRequired=false`）的标量/计算列并通过 DNA 增量迁移生效（如为订单明细追加 `receivedQty`/`shippedQty`/`remainingQty` 履约核销字段）。
3. **关联关系与值映射（`FormRelationDefinition` v1–v3）**：
   - 支持 `ONE_TO_ONE`、`MANY_TO_ONE`、`ONE_TO_MANY`（反向视图复用既有 M:1）、`MANY_TO_MANY`（独立集合边表，支持将存量 M:1 平滑转换/替换为 M:N）。
   - 单值关联最多配置 **32 条值映射（`FormReferenceMapping`）**，支持实时关联显示（`LIVE`）与服务端快照带出（`SERVER_SNAPSHOT` + 人工确认）。
4. **服务端流水号（`SerialNumberRule` v1）**：支持 `UUID`、`SNOWFLAKE` 与 `CUSTOM`（模板如 `ALL-{date:yyyyMMdd}-{seq:4}`，支持 `NEVER`/`YEAR`/`MONTH`/`DAY` 重置周期与 IANA 时区，发布后规则不可篡改）。
5. **动态默认值（`FormDynamicDefault`）**：`CURRENT_USER`、`CURRENT_DEPT`、`TODAY`、`NOW`，均在服务端按请求上下文安全解析。
6. **无回溯 RE2 校验与 8 类聚合约束**：
   - 字符串校验在前后端统一采用 **RE2**（Java `re2j` / 前端 `re2js`，模式 `<=512` 字符、程序体积 `<=4096`），杜绝恶意正则导致的 ReDoS 灾难性回溯；长度严格按 Unicode 码点计数。
   - 8 类跨字段与主子表约束（`FormValidationConstraint.Kind`）：`RANGE`、`AFTER`、`COMPARE`、`DETAIL_COUNT`、`DETAIL_RANGE`、`DETAIL_SUM`、`NO_OVERLAP`、`RELATION_LIMIT`。

---

## 四、业务执行规则与自动化编排引擎（`FormExecutionPlan`）

页面可绑定 **审批流程执行规则** 或 **无流程记录生命周期规则（`sp.record.lifecycle` v1）**，以 **1–24 步有向无环图（DAG）** 编排多步骤自动化动作：

```mermaid
flowchart LR
    T["10 类触发源<br/>APPROVED / REJECTED / WITHDRAWN / APPROVAL_NODE<br/>RECORD_CREATED / UPDATED / SUBMITTED<br/>SCHEDULE_TRIGGERED / STEP_SUCCEEDED / STEP_FAILED"] --> Plan["FormExecutionPlan (1..24 步 DAG)"]
    Plan --> A1["1. 单据动作<br/>CREATE_RECEIPT / REQUEST_EXTERNAL_RESULT"]
    Plan --> A2["2. 原子回写 (Writeback)<br/>本表或跨表 SET/ADD/SUBTRACT (<=64 项)<br/>支持 PROTECT_FIELDS / REQUIRE_VERSION"]
    Plan --> A3["3. 站内通知 (Notification)<br/>SUBMITTER / USER_FIELD / STATIC_USERS(<=20)<br/>占位符模板渲染"]
    Plan --> A4["4. 权限自动化 (PermissionChange)<br/>6 种原子权限操作 · 岗位关联角色解析<br/>直连 IdentityPermissionAutomationPort<br/>离职级联清理考勤/通讯录/推送/会话"]
    Plan --> A5["5. 定时调度 (Schedule)<br/>UPSERT / CANCEL · 4 种时间来源<br/>直连 SchedulerControlPort + 回调执行"]
    Plan --> A6["6. 考勤联动 (Attendance)<br/>UPSERT/CANCEL_ADJUSTMENT · SYNC_MEMBER · LOCK_PERIOD<br/>直连 AttendanceAutomationPort (attendance.automation:1)"]
    Plan --> A7["7. 通讯录同步 (ContactsSync)<br/>UPSERT_PROFILE / CLEAR_PROFILE<br/>直连 ContactsSyncPort (contacts.sync:1)"]
    Plan --> Resume["可选 resumeNode<br/>向 Flowable 发射收执信号恢复流程等待"]
```

- **关键闭环联动**：
  - **跨应用单据下推（Cross-App `CREATE_RECEIPT`）**：`FormExecutionRule.Receipt` 支持可选 `targetApplicationId`，可在审批或记录生命周期触发时跨应用自动创建目标单据草稿/已提交记录（含子表明细行、来源行标识 `sourceRowId` 与明细 `REFERENCE` 字段映射）；服务端具备跨应用懒加载环检测，执行时按目标页面资源码独立校验权限，并通过 `FormAutomatedReferenceMappingResolver` 自动完成服务端写时引用快照与映射观测（仅含 `LIVE` 实时展示映射的关联自动跳过写时观测）。
  - **按明细行批量关联回写（Detail-Row Batch `UPDATE_RELATED`）**：`FormExecutionPlan.RelatedTarget` 支持 `sourceDetailId`，可将源明细表多行按目标记录 ID 自动分组聚合（同目标 `ADD`/`SUBTRACT` 增量合并，单批上限 100 目标）；写入前对整批目标执行前置字段与 `RANGE`/`COMPARE` 约束校验（任一行违规整批零污染拦截），并记录逐目标崩溃恢复检查点（`BatchProgress`）防重复累加/扣减。
  - **按来源行精确履约核销（Source-Row Detail Fulfillment）**：`FormExecutionPlan.RelatedTarget` 支持 `targetDetailId` + `rowMatchFieldId`（结合源子表明细 `sourceDetailId`），可在入库/出库审批通过后自动回写目标主单（如采购/销售订单）的主表汇总字段及**指定明细行**的已收/已发数量（`receivedQty`/`shippedQty`），并与子表 `DETAIL_RANGE` 约束协同实现行级防超收/防超发拦截。
  - **回写后目标状态自动跃迁（`Writeback.transitions`）**：`Writeback` 支持声明有序 `List<TargetTransition>`；在回写值合并与公式重算后，基于目标单据的最新投影依次求值 `FormCondition`（含 `compareFieldId` 字段间比较），首条命中即在同一原子写入事务中完成目标单据状态流转（如 `OPEN → PARTIAL → PAID`、`APPROVED → RECEIVING → COMPLETED`、`NORMAL → LOW_STOCK ↔ NORMAL`）。
  - **边缘触发去重告警（`NotificationSpec.onTransitionOnly`）**：在 `RECORD_UPDATED` 生命周期规则（涵盖人工编辑与上游回写触发的 `records.updateInternal`）中，开启 `onTransitionOnly=true` 后仅当记录从“更新前不满足条件”跃迁为“更新后满足条件”时发送告警通知（如低库存/缺货首次跌破安全库存发送 `URGENT` 站内消息），停留在异常态的后续更新不重复刷屏；执行规则条件亦原生支持 `REFERENCE` 字段（如判空分流）。
  - **入职/转正/调岗/离职全链路人事自动化**：结合 `field.user(directory=accounts)`、`field.role(multiple=true)`、`field.reference`（引用岗位角色目录）与 `PermissionChangeSpec`、`AttendanceActionSpec`、`ContactsSyncSpec`，实现“入职审批通过 → 自动建档 → 拉入租户 → 按岗位授权 → 同步企业通讯录名片 → 自动加入考勤组”；转正/调岗同步更新岗位头衔与差量换权；离职审批通过后 `OFFBOARD_TENANT_MEMBER` 自动解除租户成员与角色授权并**级联清理**考勤组及未来排班（`AttendanceAutomationPort`）、清除企业通讯录名片（`ContactsSyncPort`）、停用移动端推送设备（`MobileDeviceControlPort`）并吊销全部 OAuth2/Web/移动端在线会话（`AccountSessionControlPort`），同时保留底层平台账号可审计可复职。
  - **假勤申请、销假冲销与月度锁账闭环**：通过 `AttendanceActionSpec` 将请假、补卡、加班、出差/外勤（含 `field.location@1` 定位存证与差旅报销跨应用推单）、销假与月度考勤确认单直连考勤引擎 V2，支持自动写入调整项、重算每日考勤台账、销假按 `sourceId` 冲销并退回年假余额以及审批终审自动锁定月度考勤账期（锁账后排班/补卡/调整返回 HTTP `409` 拦截）。
  - **临时权限与合同/假期到期定时调度**：结合 `field.schedule-rule@1` 与 `ScheduleSpec(UPSERT)` + `SCHEDULE_TRIGGERED` 分支，审批通过或记录创建后自动在调度中心注册托管任务（如临时权限回收、劳动合同试用期/到期续签提醒、年假清零预警），到期由 `db-scheduler` 回调 `AppFormScheduleCallbackPort` 自动执行；若单据被删除或页面下线，自动取消关联托管任务。
- **外部系统集成（`FormEventSubscription`）**：支持向已登记外部 OAuth 客户端定向投递出站事件（`form.integration.delivery.v1`、`form.external.delivery.v1`）及接收外部入站动作（`form.external.action.v1` 创建草稿/提交/回报结果）。

---

## 五、标准运行态交互与跨环境应用包移植

### 5.1 标准运行态能力
发布后的表单业务页直接以平台标准 `SimpleTable` 列表呈现，新增/编辑使用抽屉内嵌 `PublishedFormRuntime`，**绝不引入冗余顶层 Tab 或第二套 CRUD 控制器**：
- **查询与统计**：17 种结构化过滤操作符、服务端公式/策略试算（`POST /records/preview`）、服务端数值指标汇总（`POST /records/summary`：`count`/`sum`/`average`/`min`/`max`）。
- **批量导入与安全导出**：支持 CSV 模板下载、预演与最多 `100` 行事务批量导入（`FormRecordImport`）；支持最多 `10,000` 行 CSV / XLSX（`SimpleXlsxWriter`）导出，自动中和 `=`, `+`, `-`, `@` 等电子表格公式注入风险。
- **可视化视图与辅助能力**：按选项字段分组拖拽的 **看板视图（`RecordKanbanView`）**、带授权过滤与子表展示的 **打印抽屉（`RecordPrintDrawer`）**、详情抽屉及直达视图内嵌的 **关联定时任务快捷管控（`RecordScheduledJobs`）**。

### 5.2 应用包跨环境移植协议（`simplepoint.app.bundle/v1`）
- **脱敏导出（`GET /app/applications/{id}/bundle?source=DRAFT|PUBLISHED`）**：自动剥离租户 ID、操作人、运行态数据、物理表名与 OAuth 密钥，附加规范 JSON 的 SHA-256 校验和（上限 `16 MiB`、`100` 页、`100` 表单、`99` 目录、`500` 重绑项）。
- **智能迁移建议（`ApplicationBundleAdvisorySupport`）**：自动为 `FORM_RELATION`、`INVERSE_VIEW`、`RELATED_CALCULATION`、`EXECUTION_RULE`（明确标注 `PERMISSION:`、`SCHEDULE:`、`ATTENDANCE:` 与 `CONTACTS:` 等跨模块外部依赖）与 `NAVIGATION_DIRECTORY` 生成脱敏重绑清单。
- **干跑预览、导入与重绑**：提供 `POST /bundles/preview`、`POST /bundles/import`、`POST /{id}/bundles/rebind-preview` 与 `POST /{id}/bundles/rebind`，支持导入后一键重绑同应用/跨应用/流程与权限依赖。

---

## 六、跨应用经营分析驾驶舱（`/app/analytics`）

为解决低代码多应用落地后的管理层跨应用经营汇总需求，APP 模块内置 **跨应用经营分析驾驶舱**（资源码 `app.analytics.view` / `app.analytics.manage`，模块联邦远程入口 `app/Analytics`，数据库表 `simpoint_app_analytics_dashboards`，迁移脚本 `V17__analytics_dashboards.sql`）：

1. **三类标准统计组件（单驾驶舱上限 24 组件）**：
   - **`KPI` 核心指标卡**：对目标业务页满足筛选条件的数据执行服务端聚合（`COUNT` / `SUM` / `AVG` / `MIN` / `MAX`），支持语义色调（`PRIMARY`/`SUCCESS`/`WARNING`/`DANGER`/`INFO`）与单位后缀。
   - **`BREAKDOWN` 维度分布**：按选项字段、标量字段或 `REFERENCE` 外键字段分组聚合，并自动调用 `ApplicationFormReferenceService` 实时解析人类可读业务标签（如仓库名称、客户名称）与选项中文标题。
   - **`ALERT_LIST` 预警与跟踪台账**：基于平台 `DataTable` 呈现高优先级待办/预警明细，每张组件卡片支持点击“进入台账”一键钻取至对应运行态业务页面。
2. **严格 Fail-Closed 权限隔离与事务边界**：
   - **页面/行/列三级隔离**：每个组件独立复用 `PublishedApplicationFormResolver`、`DnaInvocationContextFactory` 与 `FormRecordQueries` 进行实时权限校验；若当前用户无权访问某组件的来源页面或所引用字段被 `FieldScope` 隐藏/脱敏，该组件返回 `accessible=false` 且不泄露任何数值或行数据，其余有权限组件正常渲染。
   - **短事务元数据读取 + 无外层事务评估**：`ApplicationAnalyticsServiceImpl.evaluateDashboard` 与 `listTargets` 仅使用模块归属只读 `TransactionTemplate` 读取驾驶舱定义/目标元数据，随后在事务外逐组件评估与调用 DNA/引用服务，既不占用数据库连接池，也避免单组件 `RESOURCE_ACCESS_DENIED` 异常将外层事务标记为 `rollback-only`。
   - **前端平台规范合规**：驾驶舱展示页与组件编排抽屉（`DashboardEditorDrawer`）完全基于 `DataTable`、`TableActions`、`SForm` 与 Ant Design 语义卡片/抽屉实现，通过 `audit.mjs --strict` 零未审原生控件门禁。
    - **最小权限上下文投影与大租户扩展性**：`DnaInvocationContextFactory` 与 `FormSubmissionAuthorization` 仅投影当前表单及服务端解析的关联页面/工作流权限码（并设置 4096 企业级上限），既消除大租户（OA+HR+ERP+CRM 超过 512 权限码）时的上下文超限风险，又减少 RPC 序列化开销。
3. **企业级全场景 OA + ERP + HR + CRM 闭环实践**：已基于平台标准能力落地 **财务管理**（含银企对账银行收支流水台账、报销抵扣借款自动出款、月度结账锁期）、**项目管理**（工时人工成本归集至项目台账、里程碑验收自动推财务应收）、**供应链与采购**（防超收/超发、低库存边缘触发 Mini-MRP 自动推采购需求单、序列号与批次追溯台账）、**销售与全量 CRM**（客户分级授信与防超授信强风控、多国自适应 `field.phone@1` 客户联系人、外勤定位打卡拜访记录、销售合同审批与续签提醒、售后工单 SLA 定时预警与 CSAT 评分）以及 **人力考勤与薪酬** 全链路闭环，配套三大实时驾驶舱（《企业经营总览驾驶舱》、《人力与组织效能驾驶舱》、《CRM 销售与客户服务驾驶舱》）。
   - **ERP 经营闭环**：在租户运行态完成 **人力办公、财务管理（含 AR 应收 + AP 应付三单匹配）、供应链管理、采购管理、销售管理、项目管理** 6 大标准模块的端到端串联，涵盖 P2P 采购入库按行履约核销 + 应付三单匹配四账联平、OTC 报价转单 + 原子锁库防超卖 + 按行出库防超发 + 回款四账联平、安全库存边缘触发预警、库间调拨/盘点/采退/销退全分支、分岗最小权限与 10 组件跨应用《企业经营总览驾驶舱》。
   - **HR 全生命周期闭环（6 大目录 / 27 业务页 + 10 组件《人力与组织效能驾驶舱》）**：打通 **招聘职位需求 → 候选人与面试评价 → Offer 审批（自动下推入职草稿）→ 入职办理（自动建档/入租户/赋权/通讯录同步/考勤加组）→ 劳动合同与假期余额定时提醒 → 请假/销假/补卡/加班/出差外勤（定位+财务报销联动）→ 月度考勤锁账 → 月度薪资核算单（明细跨应用推送财务付款申请并真实扣减对公银行账户）→ 个人工资条（`DataScope: SELF` 强隔离 + 自动通知）→ 办公资产领用归还（联动 SCM 库存 + 离职未归还资产准入拦截）→ 绩效考核评估（自动回写档案评级）→ 离职交接（全域级联清理）**，并配齐 `ROLE_Hr_payroll` 薪酬专员角色与 7 列薪酬银行卡 `FieldScope` 服务端彻底隐藏策略。
