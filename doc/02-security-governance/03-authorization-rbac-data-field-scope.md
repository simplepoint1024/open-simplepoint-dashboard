# RBAC、资源目录、行级数据权限、列级字段权限与权限自动化

本文档完整拆解 SimplePoint 的四维权控内核（功能权限、资源世代、行级数据权限、列级字段权限）以及面向低代码表单的自动化权限变更引擎与审计台账。

---

## 一、端到端请求鉴权与上下文缓存链路

```mermaid
sequenceDiagram
    participant Client as 客户端 / 网关
    participant ResSrv as Resource Server<br/>(JwtAuthenticationConverterDelegate)
    participant Redis as Redis 7
    participant Filter as AuthorizationContextFilter
    participant AuthCtxSvc as AuthorizationContextService<br/>(identity RPC)
    participant ScopeInt as ResourceScopeHandlerInterceptor
    participant Ctrl as 业务 Controller / Service

    Client->>ResSrv: HTTP 请求 + Bearer PS256 JWT + X-Tenant-Id / X-Role-Id
    ResSrv->>ResSrv: 校验 PS256 签名、exp 与 aud (simplepoint-api)
    ResSrv->>Redis: 查询 simplepoint:security:revoked-token:{jti}
    alt 令牌已吊销
        ResSrv-->>Client: 401 Unauthorized
    end

    ResSrv->>Filter: 进入上下文解析
    Filter->>AuthCtxSvc: checkedCurrentVersion(tenantId) + checkedCurrentSubjectVersion(userId)
    Filter->>Redis: 读取 verified-v8:<SHA256(user,tenant,role,ver,subVer)>
    alt 缓存未命中或校验不匹配
        Filter->>AuthCtxSvc: 全量计算 AuthorizationContext（角色/权限/DataScope/FieldScope）
        Filter->>Redis: 写入缓存（TTL = min(2h, validUntil - now)）
    end
    Filter->>Filter: 写入 RequestContextHolder 并构造请求级 SecurityContext

    Filter->>ScopeInt: 进入 MVC 控制器拦截
    ScopeInt->>ScopeInt: 解析 @PreAuthorize / BaseController#schema<br/>核验 ClasspathResourceScopeRegistry 作用域兼容<br/>绑定唯一所属页面代码至 ResourcePolicyContext
    alt 作用域不兼容或归属页面存在二义性
        ScopeInt-->>Client: 403 Forbidden（Fail-Closed）
    end

    ScopeInt->>Ctrl: @PreAuthorize + 行级 DataScope + 列级 FieldScope 执行
    Ctrl-->>Client: 脱敏/裁剪后的合法响应
```

核心缓存一致性保障：
- 缓存键 `simplepoint:security:authorization-context:verified-v8:<SHA256([userId, tenantId, roleId, version, subjectVersion])>` 同时绑定 **租户权限版本** 与 **用户主体版本**。
- 任何角色增删、资源撤权、成员组织变动、2FA 变更或自动化权限执行均即时递增对应版本号，实现秒级全局权限生效，且复用缓存前仍强制二次核验 `validUntil`、`userId`、`tenantId`、`roleId` 及双版本号。

---

## 二、资源目录部署世代与正式下线撤权

### 2.1 资源注册部署世代（`security.resource:4`）
- 各模块在启动阶段二（`REGISTRATION`）将自有 `resources.json` 提交至 `ResourceRegistrationService`（强制 `isolateLocalCalls = true`）。
- 单次快照硬上限 `10,000` 个资源节点、树深度上限 `64`；写入通过单例锁表 `simpoint_resource_catalog_revision`（10s 超时）串行化，避免多副本并发写脏树形祖先表 `simpoint_ac_resource_ancestors_rel`。
- 依托 `simpoint_resource_registration_deployments` / `operations`（V5）跟踪部署世代，防止旧版本副本回滚覆盖新版本注册资源，同时禁止使外部模块挂载的子资源成为孤儿节点。

### 2.2 正式下线撤权与不可逆复活
- 资源正式下线由归属模块（如 `app`）发出可靠事件 `resource.offline.requested.v1`。
- `identity`（`common`）在事务内撤销 `simpoint_ac_role_resource_grants` 对应普通授权记录、递增租户权限版本，并保留历史业务数据；授权查询显式过滤撤销标记，不依赖请求态软删除过滤器。
- **重新上线绝不自动恢复已撤销的普通授权**（包括撤权前缓存的授权快照），必须由管理员显式重新赋权。

---

## 三、行级数据权限（`DataScope`）与 ANTLR4 表达式引擎

### 3.1 六种数据范围策略（`DataScopeType`）

| 策略类型 | 优先级 | 语义说明 |
| --- | :---: | --- |
| `SELF` | 0 | 仅本人创建（`created_by = $user.id`） |
| `EXPRESSION` | 0 | 基于页面注册 `PermissionPageDescriptor` 校验后的自定义策略表达式 |
| `CUSTOM` | 1 | 显式勾选的部门列表（`simpoint_ac_data_scope_dept`） |
| `DEPT` | 2 | 仅当前用户所属部门（`create_org_dept_id = $user.organizationId`） |
| `DEPT_AND_BELOW` | 3 | 当前用户所属部门及全部下级子部门（`create_org_dept_id IN $user.organizationIds`） |
| `ALL` | 4 | 当前租户内全量数据 |

- 页面级 `resourceDataScopes` 优先覆盖历史角色全局 `dataScopeType`；**未配置数据范围时默认拒绝（`DENY`）**，仅管理员回退 `ALL`。

### 3.2 权限表达式 DSL（`PermissionRule.g4`）
- 基于 ANTLR4 独立文法编译，结果由 `PermissionExpression` 进行 LRU-256 缓存（硬上限：`8,192` 字符、`1,024` Token、`32` 个 `NOT`、`16` 层括号嵌套）。
- 白名单上下文变量（`PermissionExpression.CONTEXTS`）：`$user.id`、`$user.organizationId`、`$user.organizationIds`、`$tenant.id`。
- **读写双执行引擎**：
  - **列表与计数**：`DataScopePredicates.compile(...)` 将 AST 编译为 JPA Criteria `Predicate`（完整实现 SQL 三值逻辑 `TRUE`/`FALSE`/`UNKNOWN`），并同步应用于数据查询与 `count(*)`。
  - **新增/修改/删除**：`PermissionExpressionEvaluator` 在 Java 内存中对拟写入实体实时求值（`@DataScopeFilter` + `DataScopeAspect` + `BaseServiceImpl.assertAccessible`），防止越权写入不属于自身数据范围的记录。

---

## 四、列级字段权限（`FieldScope`）四道防线

字段访问级别（`FieldAccessType`）按最严格优先原则合并（同一用户多角色叠加冲突时取高优先级限制）：

$$\text{HIDDEN (4)} > \text{MASKED (3)} > \text{VISIBLE (2)} > \text{EDITABLE (1)}$$

策略存储在 `simpoint_ac_field_scope` 与 `simpoint_ac_field_scope_entry`，支持 `FQCN#field` 精确匹配、DTO `@PermissionResource` 别名映射与 `@PermissionFields` 派生字段继承，在服务端以下 **四道防线** 强制生效：

1. **查询与排序防线（防推理攻击）**：`QueryCapabilities.readable(...)` 禁止对 `HIDDEN` 或 `MASKED` 字段执行任何过滤条件或排序，杜绝通过 `WHERE salary > 50000` 侧信道套取脱敏字段真值。
2. **Schema 投影防线**：`FieldPermissionPolicy.applySchema(...)` 从 `/schema` JSON Schema 中彻底移除 `HIDDEN` 属性，并将 `VISIBLE` / `MASKED` 字段标为 `readOnly: true` 与 `x-field-access`。
3. **写入拦截防线**：`BaseServiceImpl` 新增时清除非 `EDITABLE` 字段（原始类型不可写直接拒绝），更新时强制用数据库原值覆写非 `EDITABLE` 字段，拦截直接调接口篡改只读/脱敏列。
4. **双 Jackson 序列化防线**：同时注册 Jackson 2 `FieldScopeJacksonModule` 与 Jackson 3 `FieldScopeJackson3Module`，响应序列化时自动剔除 `HIDDEN` 字段、将 `MASKED` 字段统一脱敏为 `"***"`；对 `@LocalizedField` 同样跨全语种继承源字段策略（脱敏/隐藏字段不触发翻译读取）。

---

## 五、表单驱动权限自动化引擎与审计台账

面向企业入职自动拉入租户授权、调岗差量换角色、临时权限到期自动回收、离职解除租户关联等场景，`identity` 模块对外提供受控 RPC **`identity.permission-automation:1`**（`IdentityPermissionAutomationPort`）：

### 5.1 六种标准原子操作（`PermissionAutomationOperation`）

| 操作码 | 语义与行为 |
| --- | --- |
| `GRANT_ROLES` | 为目标用户追加指定业务角色；开启 `ensureTenantMembership=true` 且用户尚不在本租户时，自动拉入本租户并初始化成员与可选组织归属 |
| `REVOKE_ROLES` | 仅撤销指定业务角色，保留其余角色 |
| `REPLACE_ROLES` | 原子差量替换：撤销旧角色集 + 授予新角色集（支持同步更新归属组织） |
| `REVOKE_ALL_NON_ADMIN_ROLES` | 清空目标用户在本租户下的全部普通业务角色（保护管理员角色） |
| `OFFBOARD_TENANT_MEMBER` | 离职移出租户：撤销本租户全部角色、解除本租户成员关系与组织关联；**保留全局账号且不影响其他租户** |
| `SYNC_MEMBER_ORG` | 仅同步更新目标成员在本租户内的归属部门 |

### 5.2 五层防越权与幂等护栏
1. **调用方白名单**：仅允许受信任服务客户端（默认正则匹配 `app-form` / `simplepoint-service-app` / `simplepoint-module-app-form[-deployment-<32hex>]`，可通过 `IdentityPermissionAutomationProperties` 外置配置）调用。
2. **组织租户写锁**：仅允许在活跃 `ORGANIZATION` 租户上下文中执行，操作期间锁定目标租户行防止并发竞态。
3. **绝对防提权红线**：
   - `ALWAYS_BLOCKED_AUTHORITIES`：`ROLE_Administrator`、`ROLE_SUPER_ADMIN`、`ROLE_TENANT_OWNER` 严禁通过自动化被授予、撤销或替换。
   - `PROTECTED_ADMIN_AUTHORITIES`：额外保护 `ROLE_TENANT_ADMIN`；租户所有者与超级管理员严禁被 `OFFBOARD_TENANT_MEMBER` 移出。
   - 表单角色选择组件 `field.role@1` 默认开启 `excludeAdminRoles=true`（服务端写库与执行双拦截）。
4. **确定性幂等账本（`simpoint_ac_permission_automation_ledger`，V25）**：以 `operation_id` 为主键并记录载荷 SHA-256 `request_fingerprint`；相同参数重试直接返回 `REPLAYED`，相同 `operation_id` 但参数被篡改则直接拒绝；记录完整变更前后角色快照（`before`/`granted`/`revoked`/`after`）与来源应用/页面/表单/记录/步骤追踪信息。
5. **实时权限生效与双审计**：事务提交同步递增 `user.authorizationVersion`、刷新租户权限版本，并写入 `ResourceGrantLogRemoteService` 审计日志。

### 5.3 租户成员页「自动权限变更台账」UI
- 后端提供受租户隔离保护的只读查询端点 **`GET /common/permission-automation/ledger`**（支持按操作类型、状态、目标用户、关键字过滤与分页），并在 `GET /common/tenant-members/capabilities` 下发服务端能力标识 `viewPermissionLedger`。
- 前端租户成员页（`/#/workspace/users`）通过 `TableActions` 挂载「自动权限变更台账」入口，打开 [PermissionAutomationLedgerDrawer.tsx](../../simplepoint-react/modules/simplepoint-common/src/views/system/User/PermissionAutomationLedgerDrawer.tsx) 展示每条自动化记录的变更前后角色对比、组织变动与「打开来源表单」一键跳转（适配 React Router `useNavigate()`）。
