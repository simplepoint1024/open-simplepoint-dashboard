# 多租户架构、工作空间模型与套餐权益账本

本文档说明 SimplePoint 的多租户隔离模型、运行时作用域与资源声明受众的严格边界、组织与成员体系，以及基于权益账本的租户套餐订阅与受管导航树机制。

---

## 一、多租户核心链路

SimplePoint 默认采用 **共享进程 + 请求上下文驱动的逻辑多租户**（同时可通过 `@EnableModulePersistence` 按模块独立分库），完整端到端链路如下：

```mermaid
flowchart LR
    U["用户切换工作区（平台 / 组织租户 / 个人空间）"] --> H["请求携带 X-Tenant-Id / X-Context-Id / X-Role-Id"]
    H --> F["AuthorizationContextFilter<br/>服务端验签并解析权威 AuthorizationContext"]
    F --> S["ResourceScopeHandlerInterceptor<br/>核验运行时作用域与接口资源受众兼容"]
    S --> B["BaseServiceImpl / BaseRepositoryImpl<br/>启用 Hibernate tenantFilter + 写入自动落库 tenant_id"]
    B --> P["行级 DataScope + 列级 FieldScope<br/>查询、计数、写入、序列化全链路拦截"]
```

核心安全铁律：
- **`X-Tenant-Id` 仅作为工作区选择意图**：服务端必定核验该用户是否真实归属于该租户（或具有平台管理权限），绝不盲信请求头。
- **跨工作区零残留**：前端切换租户或角色时，`useQueryScope()` 驱动 TanStack Query 取消在途请求、清除旧作用域缓存并重挂载路由视图，防止跨租户数据闪现。

---

## 二、运行时作用域 vs 资源声明受众（兼容矩阵）

平台严格区分 **请求所处的运行时作用域** 与 **菜单/接口声明的受众范围**，杜绝“租户功能挂在平台菜单并弹一个不可用占位页”的反模式：

- **运行时作用域（`AuthorizationScopeType`，3 种）**：`PLATFORM`（平台治理态）、`TENANT`（组织租户工作区）、`PERSONAL`（个人工作空间）。
- **资源声明受众（`ResourceScopeType`，4 种）**：`SYSTEM`（系统底座运维）、`PLATFORM`（平台运营管理）、`TENANT`（组织租户业务）、`PERSONAL`（个人空间业务）。未声明的历史资源默认 Fail-Safe 为 `SYSTEM`。
- **行动者角色（`AuthorizationActorRole`，6 种）**：`PLATFORM_ADMIN`、`TENANT_OWNER`、`TENANT_ADMIN`、`TENANT_MEMBER`、`PERSONAL_OWNER`、`PERSONAL_MEMBER`。

### 兼容校验规则（`ResourceScopePolicy.isAccessible`）

| 运行时作用域 | 允许访问的资源受众 | 特别约束 |
| --- | --- | --- |
| **`PLATFORM`** | `PLATFORM`；且仅当 `isAdministrator == true` 时额外允许 `SYSTEM` | 平台普通角色（如 `ACCOUNT_ADMIN`、`AUDITOR`）不享有超级管理员旁路 |
| **`TENANT`** | **仅限 `TENANT`** | `AuthorizationContext.asAuthorities()` 在 `TENANT` 作用域**不会**授予 `ROLE_Administrator`，确保平台超管切入组织工作区后仍受组织权限约束 |
| **`PERSONAL`** | **仅限 `PERSONAL`** | 独立个人租户隔离，不可越权访问组织资源 |

> 层次校验约束：资源树中子资源的 `scopeTypes` 必须是父资源 `scopeTypes` 的子集（`ResourceScopePolicy.isValidChild`）。

---

## 三、租户类型、组织架构与成员体系

### 3.1 租户与账号边界
- **全局账号 vs 租户成员分离**：
  - 全局账号（邮箱、密码、MFA、外部 IdP、平台角色）归属 **平台账号管理**（`/common/platform/accounts`）与 **个人设置**。
  - 租户成员关系（`simpoint_saas_tenant_user_rel`）归属 **租户成员管理**（`/common/tenant-members`，路由 `/#/workspace/users`），包含成员启用态、归属组织 `org_id`、乐观锁 `revision` 与成员类型 `userType`（`INTERNAL` / `EXTERNAL` / `REFERENCE`）。
  - **租户所有者保护**：禁止停用或移除组织租户所有者；离职移出租户（`OFFBOARD_TENANT_MEMBER`）仅解除该用户在本租户的成员关系、组织归属与全部租户角色，**绝不删除其全局账号，也不影响其他租户**。
- **个人工作空间（`PERSONAL` 租户）**：新注册账号自动获得专属个人工作空间，二次登录稳定复用同一空间。

### 3.2 组织架构树（`simpoint_saas_organizations`）
- 支持多级树形部门结构，子树查询受 `MAX_ORGANIZATION_SUBTREE = 100,000`（每批 `500`）保护，支撑行级数据权限 `DEPT` 与 `DEPT_AND_BELOW` 编译。
- 支持可选部门负责人 **`leader_id`**（V20 新增）：`OrganizationLeaderPolicy` 强制校验负责人必须是当前租户所有者或启用状态的租户成员，且设置负责人仅作组织关系与审批路由依据，不隐式授予额外权限。

---

## 四、应用、套餐与租户资源权益账本

SimplePoint 采用 **平台目录 → 应用包 → 套餐 → 租户套餐实例 → 资源权益账本** 五层商业化权益模型（V10–V23 演进）：

```mermaid
flowchart TB
    Res["平台资源目录<br/>simpoint_ac_resources"] --> App["平台应用<br/>simpoint_saas_applications<br/>(core / storage / ai / app / workflow / scheduler)"]
    App --> Pkg["平台套餐<br/>simpoint_saas_packages<br/>(simplepoint-standard / simplepoint-personal)"]
    Pkg --> Inst["租户套餐实例<br/>simpoint_saas_tenant_package_instances<br/>PENDING -> ACTIVE -> REVOKED"]
    Inst --> Cred["资源权益凭证<br/>simpoint_saas_tenant_resource_credits<br/>(有效期起止 / 撤销时间戳)"]
    Cred --> Ent["有效权益汇总<br/>simpoint_saas_tenant_resource_entitlements<br/>(starts_at / expires_at)"]
    Ent --> TRes["租户工作区资源目录<br/>simpoint_saas_tenant_resources<br/>(PLATFORM / CUSTOM 模式 · 含 APP 动态生成页面)"]
```

### 4.1 套餐实例生命周期与账本算法（`ResourceEntitlementLedger`）
- **分配与激活**：平台管理员为租户分配套餐实例（`POST /common/platform/tenants/{tenantId}/package-instances`），租户所有者激活（`POST /common/tenants/current-packages/{id}/activate`，按租户所有者行锁串行化）。
- **激活效应**：将套餐关联的平台资源（单次上限 `5,000`）导入租户工作区目录，签发 `TenantResourceCredit` 凭证，计算 `TenantResourceEntitlement` 有效时间窗，并刷新租户权限版本。
- **撤销与确定性重算**：撤销套餐实例将对应凭证标记 `revoked_at`，由 `ResourceEntitlementLedger` 重新合并剩余有效凭证的时间窗口，确保多套餐叠加购买时撤销其一不误伤其他仍有效权益。
- **存量租户显式纳管**：V14 前已存在的老租户在 `simpoint_saas_tenant_resource_setup` 中标记为 `ADOPTION_REQUIRED`，可通过平台接口（`/platform/tenants/{tenantId}/resource-adoption`）或离线安装器 `tenants-review` / `tenants-adopt`（单批最多 `10,000` 租户）完成无损纳管。

### 4.2 内置预置与升级自愈（`BuiltInTenantProvisionerImpl`）
首次启动由 Bootstrap 贡献 `("rbac-tenant", "workspace", "default-tenant-workspace", v3, order=400)` 自动初始化：
- **6 个内置应用**：`simplepoint-core`、`simplepoint-storage`、`simplepoint-ai`、`simplepoint-app`、`simplepoint-workflow`、`simplepoint-scheduler`。
- **2 套内置套餐**：`simplepoint-standard`（包含全部 6 个应用，面向组织租户）与 `simplepoint-personal`（包含基线应用 `simplepoint-core`、`simplepoint-storage`，面向个人工作空间）。
- **3 个默认租户角色**：`ROLE_TENANT_OWNER`、`ROLE_TENANT_ADMIN`、`ROLE_TENANT_MEMBER`。
- **模块注册自动归属与升级自愈**：各业务服务启动注册资源目录时，`BuiltInTenantProvisionerImpl` 自动将资源归属到对应内置应用（例如 `scheduler` 归属 `simplepoint-scheduler`、`dna.runtime.*` 归属 `simplepoint-app`）；老版本升级新增 `scheduler` 时自动幂等创建 `simplepoint-scheduler` 并挂接到 `simplepoint-standard`，**绝不越权修改既有租户角色授权**。

---

## 五、受管应用导航树（`ManagedTenantResourceService`）

低代码 APP 平台生成的业务页面与导航目录不直接修改 `identity` 的资源表，而是通过受控 RPC **`saas.managed-resource:1`** 协同管理：
- **生命周期接口**：`prepare`、`activate`、`activateGeneration`、`activateWithPermissions`、`refreshPermissions`、`deactivate`。
- **导航修订围栏**：`applyNavigation` / `cancelNavigation` 依赖 `simpoint_saas_tenant_resources` 的 `navigation_root_key`、`navigation_revision`、`navigation_digest` 列校验整棵导航树完整有界、保留页面稳定 ID 与既有授权状态，并按修订号拦截过期发布或重试命令。
- **元数据刷新安全**：刷新已发布表单权限描述符绝不会重新启用已下线资源，也绝不会复活已被撤销的普通角色授权。
