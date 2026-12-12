# 认证中心、OAuth2.1 / OIDC 与安全加固

本文档详述 SimplePoint 的统一认证安全架构（`simplepoint-security/*`、`simplepoint-plugins-oidc/*`、`simplepoint-plugin-rbac-authentication`、`simplepoint-plugin-rbac-credentials`），涵盖安全过滤链分层、签名密钥环轮换、MFA/外部 IdP 绑定、非浏览器凭证会话、平台特权二次确认（Step-Up）与服务间可信鉴权。

---

## 一、安全过滤链分层顺序（`simplepoint-security-oauth2-server`）

认证授权服务基于 **Spring Security 7.0.2（内建 Spring Authorization Server 7.0.2）**，按明确 `@Order` 划分四条互不串扰的安全过滤链：

| 顺序 | 过滤链 | 启用条件与匹配范围 | 安全策略 |
| --- | --- | --- | --- |
| `@Order(0)` | `serviceRouterSecurityFilterChain` | 传统单服务宿主（无 `ModulePlan`）匹配 `POST /_simplepoint/service-router/invoke` | 强制要求 `SCOPE_service-router.invoke` 与 `grant_type=client_credentials` |
| `@Order(5)` | `browserSessionSecurityFilterChain` | 单机聚合宿主（`simplepoint.security.browser.enabled=true`），匹配**不含 `Authorization` 请求头**的浏览器业务路径与 `/userinfo`、`/csrf` 等 | Redis Servlet Session + CSRF + `BrowserSessionIdentityFilter`（实时回查账号状态）+ 模块级 `AuthorizationContextFilter`（仅填充请求级 `SecurityContext`，不污染会话） |
| `@Order(10)` | `authorizationServerSecurityFilterChain` | Spring Authorization Server 标准端点（`/oauth2/*`、`/.well-known/*`、`/userinfo`、`/activate` Device Flow） | 浏览器授权确认与设备码页强制 CSRF；Token/Introspect/Revoke/Device 协议端点豁免 CSRF；支持 **CIMD**（Client ID Metadata Document）与 `PendingMfaFilter` |
| `@Order(20)` | `defaultSecurityFilterChain` | `/login`、`/register`、`/two-factor/verify`、`/external-account/link`、`/logout`、外部 OAuth2/OIDC 回调 | 表单登录接入 `LoginAttemptFilter` + `ProtectedPasswordAuthenticationProvider`；支持基于数据库的外部 IdP 动态登录；Thymeleaf 页面强制预置 CSRF Token |

> 在单机聚合宿主中，所有安全匹配路径均通过 `ModuleHttpPaths` 从同一 `ModulePlan` 派生，严禁硬编码或悄悄暴露未选模块的旧路径。

---

## 二、JWT 签发规范、`PS256` 密钥环与零停机轮换

### 2.1 令牌签发规则（`OidcConfiguration.jwtCustomizer`）
- **签名算法**：强制锁定 **`PS256`**（RSA-PSS with SHA-256），密钥长度 **>= 2048 位**。
- **受众（`aud`）**：优先采用经校验的 RFC 8707 `resource` 指标（合法 HTTPS URI 或白名单前缀），否则默认 `simplepoint-api`（`simplepoint.security.oauth2.token.audience`）并附加 `client_id`。
- **防声明伪造**：在所有 `TokenDecorator` 执行完毕后，无条件写入权威 `client_id` 与 `grant_type` 声明，防止用户属性伪造服务调用身份。
- **OIDC 会话与吊销**：ID Token 注入来自 `SessionRegistry` 的 SHA-256 URL-Safe `sid`，支持 OIDC RP-Initiated / Back-Channel Logout（`RevokingOidcLogoutSuccessHandler`）；吊销后的 Access Token 通过 `TokenRevocationService` 写入 Redis `simplepoint:security:revoked-token:{jti}`（TTL 等于令牌剩余有效期）。

### 2.2 生产密钥环管理与轮换（`LocalJwkConfiguration`）
- 生产环境**必须**配置 `simplepoint.authorization.signing-key-set-file`（环境变量 `SIMPLEPOINT_AUTHORIZATION_SIGNING_KEY_SET_FILE`），指向只读挂载的私密 JWK Set 文件（文件上限 `64 KiB`、权限仅服务 UID 可读，严禁入 Git/镜像/Consul/日志）。
- **严格校验**：文件内必须包含且**仅包含一把**活动 RSA 私钥（`alg=PS256`、`kid` 唯一非空、`use=sig`），允许并存多把已退役**公钥**用于验证轮换前尚未过期的旧令牌；配置缺失或损坏直接拒绝启动，绝不回退临时密钥。
- **零停机轮换步骤**：
  1. 在所有授权实例共享的 JWK Set 中先加入新密钥的**公钥**并发布；
  2. 将活动私钥切换为新私钥、旧私钥降级为仅保留公钥，全量滚动重启授权实例；
  3. 等待超过最大令牌有效期与时钟容差后，移除旧公钥。

---

## 三、登录保护、MFA/TOTP 与外部 IdP 绑定

### 3.1 防爆破与双因素认证（`rbac-authentication`）
- **`LoginProtection`**：基于 Redis 维护有界登录尝试配额与 TOTP/挑战防重放记录，由浏览器 OAuth 登录与非浏览器凭证登录共用；**Redis 不可用时采用 Fail-Closed 策略拒绝认证**。
- **TOTP 2FA（`TwoFactorSetupService`）**：TOTP 密钥使用 `AuthenticationSecretCipher` 加密落库，开启/关闭/重置双因素均立即递增用户 `authorizationVersion` 强制刷新已有上下文缓存。

### 3.2 外部 OIDC / OAuth2 身份提供商（`simplepoint-plugins-oidc`）
支持 `OIDC` 与 `OAUTH2` 双协议，内置 `CUSTOM`、`GOOGLE`、`GITHUB`、`APPLE`、`MICROSOFT` 预设及 `VERIFIED_EMAIL` / `USER_ID` 匹配策略：
- **凭证加密**：`client_secret_ciphertext` 采用版本化 `v1:` **AES-256-GCM**（12 字节随机 IV、128 位 Tag，密钥源自 `simplepoint.security.oauth2.external-provider.credential-encryption-key` SHA-256 派生），绝不回显明文。
- **SSRF 防护（`ExternalIdentityProviderUrlValidator`）**：默认强制 HTTPS，拒绝 `userInfo`/Fragment，解析 DNS 并拦截回环、链路本地、RFC1918 内网、CGNAT（`100.64/10`）、基准测试网段（`198.18/15`）与多播地址，仅当显式开启 `allow_private_network = true` 才放行内网/HTTP。
- **账号绑定与解绑留痕（`ExternalIdentityAccountService`）**：
  - 持久化表 `simpoint_ac_external_identity_link` 在 V3 迁移中使用**部分唯一索引（`WHERE deleted_at IS NULL`）**约束 `(provider_id, external_subject)` 与 `(provider_id, user_id)`，使解绑保留历史审计的同时支持后续以新记录重新绑定。
  - 锁粒度收敛：绑定/解绑/修改提供商锁提供商行（批量删除按 ID 排序加锁防死锁），常规登录仅锁活跃绑定行；浏览器安全适配器绝不直接操作数据库，必须先在 `identity` 校验本地账号有效再委托 `oidc` 执行绑定。
  - 稳定错误码：`OIDC_BINDING_*` + 命名空间键 `external-idp.binding.*`（不回显敏感外部主体或数据库异常）。

---

## 四、非浏览器凭证会话与平台特权二次确认

### 4.1 非浏览器凭证会话（`rbac-credentials` — `security.credentials`）
专为 DNA JDBC 驱动（`:15432`）等非浏览器协议设计，确保密码哈希与 MFA 种子**永不离开 `identity` 模块**：
- `open`（非幂等）：校验用户名/密码（或 OTP）与 `LoginProtection` 策略，签发绑定调用方身份的 **256-bit 不透明句柄**，以哈希形式存入 Redis（`simplepoint.security.authentication.credential-session-lifetime`，默认 `20m`，区间 `1m`–`8h`，固定非滑动过期），并发布 `security.credential-audit:1` 审计事件。
- `check` / `close`（幂等）：供 DNA JDBC 校验活跃会话与显式登出。

### 4.2 平台高危操作二次确认（`PlatformStepUpService`）
修改平台管理员角色、启用/禁用或调整平台身份（`/common/platform/accounts/{userId}/identity`）时强制触发：
- 独立事务（`REQUIRES_NEW`，`noRollbackFor = AccessDeniedException`）核验操作人当前密码及 TOTP（若已开启 2FA，校验单调递增 `lastTotpStep` 防止同窗口重放）。
- 连续失败 `5` 次自动锁定 `900s`，每次拒绝均写入不可变审计表 `simpoint_platform_security_audit`（`STEP_UP_REJECTED`）。
- 写操作锁单例行 `simpoint_platform_security_state("platform")`，强校验乐观锁 `revision == authorizationVersion` 与必填 `1..500` 字符变更原因，并严禁禁用或降级最后一名有效超级管理员。

---

## 五、服务间可信调用认证（S2S Auth）

| 模式 | 配置值 | 校验机制 | 适用场景 |
| --- | --- | --- | --- |
| **OAuth2 客户端凭证（生产标准）** | `simplepoint.service-router.internal-auth.mode=oauth2` | 调用方以 `grant_type=client_credentials` + `scope=service-router.invoke` 换取 PS256 JWT（提前 `30s` 续期）；服务端由 `ServiceClientIdentity` 严格验证 `SCOPE_service-router.invoke`、`grant_type == "client_credentials"` 且 `client_id` 非空，其余一律拒绝 | 单机聚合、微服务与混合生产部署 |
| **共享令牌（遗留开发默认）** | `shared-token` | 请求头 `X-SimplePoint-Service-Router-Token` 常量时间比对（`MessageDigest.isEqual`） | 仅限早期本地开发兼容 |

> 401 自动恢复策略：当 OAuth2 客户端收到认证边界 HTTP 401 时，仅失效被拒绝的缓存令牌，获取新令牌后**最多重试 1 次**；403、业务异常、网络中断或超时绝不重放。
