# 平台公共治理与支撑服务

本文档汇总 SimplePoint 平台级 6 大公共支撑能力域的设计与安全边界：**国际化（i18n）、对象存储（Storage）、系统通知与 SSE（Notification）、个人工作中心（Personal）、审计与限流（Auditing）以及安全 Redis 浏览器（Audit Redis）**。

---

## 一、国际化与业务字段多语言（`simplepoint-plugins-i18n` + Core）

### 1.1 两层多语言体系
平台将 **“界面静态文案 / 字段标题”** 与 **“业务记录动态多语言值”** 严格解耦：

1. **界面与平台词条（`i18n` 模块，6 张表）**：
   - 表结构：`simpoint_i18n_{languages,namespaces,messages,countries,regions,timezones}`，其中 `simpoint_i18n_messages` 具有 `(namespace, code, locale)` 唯一约束与 `global` 标记（默认全局命名空间：`common`、`errors`、`messages`、`settings`）。
   - 启动同步：各业务模块将自有翻译置于 `META-INF/simplepoint/modules/<id>/i18n/<locale>/<ns>.json`，在 `REGISTRATION` 阶段通过 RPC `i18n.message-registration:2` 幂等注册；`mapping(locale, ns)` 合并命名空间时若发现同键冲突会显式抛出 `IllegalStateException`。
   - 前端一致性：`simplepoint-react/scripts/sync-i18n-bundles.mjs --check` 静态扫描所有前端 `t(...)` 字面量与已登记动态键，强制校验 `zh-CN` / `en-US` 双语对齐与命名空间声明完整。
2. **业务记录多语言值（`@LocalizedField` + `LocalizedText`）**：
   - 数据契约：`LocalizedText(String defaultValue, String defaultLocale, Map<String, String> translations)`，通过 `@Converter` `LocalizedTextConverter` 以 JSON 随宿主聚合**同事务落库**，租户自定义翻译绝不修改全局 `simpoint_i18n_messages`。
   - 服务端校验（`LocalizedTexts`）：严格校验合法 BCP 47 语言标签（拒绝 `und` 与扩展子标签）、按 **Unicode 码点数** 计量长度（默认上限 `255` 码点、`32` 语种），非法输入统一返回 `form.localized.invalid`；查询按精确匹配优先、再退化为语言前缀匹配。
   - 权限与 UI 继承：`LocalizedFieldSchema` 自动为 `SForm` 输出 `x-localized` (v1) 与 `LocalizedText` 编辑器；字段读写策略跨全语种继承，`HIDDEN`/`MASKED` 绝不触发翻译读取。

---

## 二、全代理对象存储（`simplepoint-plugins-storage`）

### 2.1 架构边界与支持平台
- **模块化约束**：`storage` 模块声明 `@ModulePersistence(sameStoreAs = "identity")`，因配额聚合查询需与租户表协同；管理 3 张表：`simpoint_storage_{provider_configs,objects,tenant_quotas}`。
- **6 类 S3 兼容平台**：`MINIO`、`S3`、`ALIYUN_OSS`、`TENCENT_COS`、`QINIU_KODO`、`CEPH`，统一由 AWS SDK v2 `S3Client` 驱动（`MINIO`/`CEPH` 默认 `pathStyleAccess=true`）。
- **凭证加密**：`secret_key_ciphertext` 采用版本化 `v1:` **AES-256-GCM**（密钥源自 `SIMPLEPOINT_STORAGE_CREDENTIAL_ENCRYPTION_KEY`）；更新留空保留既有密文；已关联对象的存储配置禁止删除。

### 2.2 全服务端代理与安全不变量
- **零预签名 URL 暴露**：所有上传、下载与图片读取均通过鉴权后的服务端代理接口完成，**不向浏览器下发直连 S3/MinIO 预签名 URL**。
- **强制租户路径前缀**：对象 Key 统一为 `[basePath/]tenants/<tenantId>/[<dir>/]<yyyy/MM/dd>/<uuid>-<fileName>`（未指定 `X-Tenant-Id` 时回退当前用户 `PERSONAL` 租户）。
- **上传一致性与配额**：上传前核验租户配额 `usedBytes + newBytes <= quotaBytes`；若 S3 写入成功但元数据落库失败，自动触发补偿删除 S3 对象；批量删除前对全量 ID 统一鉴权。默认上传限制单文件 `20 MB` / 请求 `22 MB`（图片组件默认 `5 MB`、附件组件 `10 MB`）。
- **按需安全缩略图**：`GET /common/object-storage/images/{id}?w=<width>` 强制对齐宽度档位 `{64, 128, 256, 512}`，限制原图 `<= 20 MiB` 与 `<= 25M` 像素，内置有界 LRU 缓存（最多 `128` 项、单张 `<= 256 KiB`），输出 `Cache-Control: private, max-age=86400` + 强 `ETag`。`sourceServiceName="rbac-avatar"` 的头像对象允许跨工作区读取。
- **跨服务附件访问（`common.object-storage-source`）**：供 APP 表单附件与 AI 知识库文档消费，强制同时校验 `tenantId` 与不可变 `sourceServiceName`，单次路由下载上限 **`64 MiB`**。

---

## 三、系统通知与 SSE 实时推送（`simplepoint-plugin-notification`）

- **双表稀疏设计**：`simpoint_system_notifications`（受众 `ALL`/`PLATFORM`/`TENANT`/`USER`，优先级 `LOW`/`NORMAL`/`HIGH`/`URGENT`，状态 `DRAFT`/`PUBLISHED`/`REVOKED`，唯一键 `(source, external_key)`）+ `simpoint_notification_receipts`（稀疏已读回执，避免全员广播写放大）。撤销后可复制为新草稿（新 ID 避免旧回执屏蔽新投递）。
- **双通道投递 RPC（`notification.delivery`）**：
  - 当 `tenantId != null`（如工作流通知、租户定时调度告警、APP 表单通知）：自动定向写入 `PersonalInboxGateway.deliverMessage(...)` 进入目标租户的「个人消息」（以 `notification:<sha256(externalKey)>` 幂等去重；个人网关不可用直接快速失败，绝不降级为全局广播）。
  - 当 `tenantId == null`（如平台级调度熔断告警）：幂等创建并发布 `USER` 受众系统通知。
- **数据库事实源 + Redis Pub/Sub + SSE 推送**：
  - 数据库收件箱是唯一事实源。事务提交后（`AFTER_COMMIT`），`NotificationPushDispatcher` 向 Redis 频道 `simplepoint:notifications:changed` 发送轻量唤醒信号（无 Redis 或无订阅者时本地降级直推）。
  - `NotificationSseBroker`（`GET /common/notifications/stream`）约束单连接 `30m` 超时、单用户最多 `5` 条并发 SSE（超额驱逐最旧）、每 `25s` 发送 `heartbeat`，显式响应 `X-Accel-Buffering: no` 防止 Nginx 缓冲卡死。

---

## 四、个人工作中心（`simplepoint-plugin-personal`）

管理 5 张表：`simpoint_personal_{items,item_events,todos,messages,workflow_message_fences}`，全部接口挂载于 `/common/personal/*`：
- **绝对隔离（零管理员旁路）**：所有数据强制按服务端派生的 `(owner_id, workspace)` 隔离（`PLATFORM:__platform__` 或 `TENANT:<tenantId>`），任何超级管理员均不可越权查看或篡改他人个人数据；写操作通过 `version` 实现乐观锁（冲突返回 `409`）。
- **个人事项（Items，组织租户）**：支持 `TODO`/`IN_PROGRESS`/`DONE`/`CANCELLED`、优先级 0–3、最多 50 项检查清单（未全部勾选不可完成）、置顶/归档/回收站与不可变状态审计 `item_events`；完成事项在同事务中生成个人消息。
- **个人待办（Todos，组织租户）**：支持手动待办与外部待办（如流程中心），外部来源待办禁止从个人中心手动完成/取消，且跳转链接仅允许同站绝对路径。
- **个人消息（Messages，全作用域）**：支持已读/归档/回收站/彻底清理；定时清理任务 `PersonalMessageRetention` 每 `5m` 清理回收站中超过 **`30` 天** 的消息。
- **流程删史防复活围栏**：订阅 `workflow.history-removal.requested.v1`，清理关联消息并写入 `simpoint_personal_workflow_message_fences`（V3）阻断过期重放，再原子回发 `workflow.history-removal.completed.v1`。
- **首页聚合**：`GET /common/personal/overview` 单次返回各分类最多 5 条摘要；首页卡片偏好与表格列偏好统一由 RBAC `/common/users/preferences`（`simpoint_ac_user_preferences`）持久化。

---

## 五、审计日志、网关令牌桶限流与安全 Redis 浏览器（`simplepoint-plugins-auditing`）

统一通过 `auditing-http` 挂载于 **`/auditing`**，所有管理功能严格限定 **`SYSTEM`** 作用域：

### 5.1 三类只读审计日志（`audit-logging`）
- **登录与凭证审计（`simpoint_aud_login_logs`）**：通过 RabbitMQ 可靠订阅 `security.login-audit:1`（`authorization`）与 `security.credential-audit:1`（`common`）落库，仅保存会话指纹（64 位 Hex）与主体哈希，严禁落库 Cookie、密码或 OTP。
- **系统错误日志（`simpoint_aud_error_logs`）**：由 Logback `ErrorLogReportingAppender`（`auditing-logging-monitor`）自动捕获 `WARN+` 或异常事件经 RPC `auditing.error-log` 上报（带 `ThreadLocal` 防重入保护）。
- **授权变更日志（`simpoint_aud_resource_grant_logs`）**：经 RPC `auditing.permission-change-log` 记录角色赋权、资源撤权与权限自动化变更明细。

### 5.2 两级网关令牌桶限流（`audit-rate-limit` + `auditing-rate-limit-gateway`）
- **规则分层**：服务级限流（`simpoint_aud_service_rate_limit_rules`，按 `service_id` 唯一）+ 端点级限流（`simpoint_aud_endpoint_rate_limit_rules`，按 `service_id` + `http_method` + `path_pattern` + `sort`）。
- **限流维度（`key_strategy`）**：`GLOBAL`、`CLIENT_IP`、`USER_ID`、`TENANT_ID`；参数包括 `replenish_rate`、`burst_capacity`、`requested_tokens`。
- **运行机制**：规则变更同步发布至 Redis 键 `simplepoint:gateway:rate-limit:{service,endpoint}-rules`；网关 `GatewayRateLimitFilter`（`GlobalFilter`，order `-10`）先审服务级再审端点级，超限返回 HTTP `429 Too Many Requests`，Redis 不可用时采用 Fail-Open 避免拖垮业务入口。

### 5.3 安全有界 Redis 浏览器（`audit-redis`，无数据库表）
- **有界进程快照（`RedisEntryQueryService`）**：由单后台线程（`redis-metadata-scan`）执行有界 `SCAN` 扫描并签发 `snapshotId` 版本号供稳定分页/筛选/排序，严格受控预算：`max-keys=100,000`、`max-estimated-bytes=32 MiB`、`max-snapshots=2`、`scan-timeout=60s`、`retention=300s`；任何写操作立即失效旧快照。
- **安全编辑与字段权控**：列表不拉取完整 Value，详情按需读取；仅允许编辑完整的 UTF-8 `STRING` 键值且体积不超过 **`256 KiB`**；批量删除上限 `100` 个键；`RedisEntryFieldPolicy` 全链路执行列级字段权限，若 `key` 字段被隐藏或脱敏则直接拒绝全部浏览与写入操作。
