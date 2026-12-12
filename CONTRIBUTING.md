# 贡献指南（Contributing Guidelines）

感谢关注并参与 `open-simplepoint-dashboard` 的建设。请遵循以下工程规范、架构边界与质量门禁进行协作。

---

## 一、基础环境要求

- **JDK**：**JDK 21**（Gradle 工具链强制要求 Java 21，建议 Eclipse Temurin 21 / Microsoft Build of OpenJDK 21）
- **构建工具**：仓库自带 `./gradlew`（Gradle `8.12`，无需全局安装）
- **前端工具链**：Node.js `24.x` 与 `pnpm 11.15.1`（Gradle 可自动管理；手动调试前端时执行 `corepack enable && corepack prepare pnpm@11.15.1 --activate`）
- **Go 工具链**（仅修改 `simplepoint-service-tool-*` 时需要）：Go `1.24+`
- **基础中间件**：PostgreSQL `16/17`（AI 模块需 `pgvector` + `pg_trgm`）、Redis `7`、Consul `1.20`、MinIO、RabbitMQ（事件总线启用时）

---

## 二、分支与提交规范

- **主干分支**：`main`
- **功能/修复分支**：`feat/<topic>`、`fix/<topic>`、`refactor/<topic>`、`docs/<topic>`、`chore/<topic>`
- **提交信息（Conventional Commits）**：
  ```text
  <type>(<scope>): <简明祈使句摘要>
  ```
  常用 `type`：`feat`、`fix`、`refactor`、`perf`、`test`、`docs`、`chore`、`build`、`ci`。示例：`feat(scheduler): add execution log prune seeder`、`fix(app): guard clean drawer close against default hydration`。
- 严禁提交密钥、本地 `.simplepoint/` 配置、未脱敏的私有域名/IP 或本地 IDE 临时文件。

---

## 三、后端工程规范与架构红线

1. **代码风格**：严格遵循 `checkstyle/google_checks.xml`（Checkstyle `10.23.0`，`maxWarnings = 0`）。执行 `./gradlew build` 会安装本地 `pre-commit` 钩子自动校验 `checkstyleMain`。
2. **包与模块命名**：
   - 包名遵循 `org.simplepoint.*`，类名 `PascalCase`、方法字段 `camelCase`、常量 `UPPER_SNAKE_CASE`。
   - 新模块必须在根 `settings.gradle.kts` 显式登记，并纳入 `gradle/module-boundaries.gradle.kts` 边界检查。
3. **模块化组合红线**：
   - 新领域模块必须声明 `@PlatformModule` 与 `META-INF/simplepoint/modules.imports`，区分本地依赖与远程契约（`@RemoteContract` / `@RemoteOperation`）。
   - 领域实现不得引入可选 HTTP 适配器，不得依赖具体服务宿主；迁移模块与事件 API 模块不得引入 Spring/JPA/RabbitMQ/Flowable/Flyway。
   - 数据库变更必须通过 `@ModuleMigrations` + `db/manifest.properties` 编写不可变版本 SQL；禁止在业务服务运行时引入 Flyway 或开启 Hibernate 自动建表。
   - 跨服务可靠业务事件必须使用 `simplepoint-events-api` + JDBC Outbox/Inbox + RabbitMQ 适配器，禁止直接使用 `RabbitTemplate` 或本地 Spring 事件做跨服务投递。
4. **安全与多租户红线**：
   - 租户数据必须由服务端 `AuthorizationContext` 注入并校验 `tenantId`；行级数据权限与列级字段权限必须在服务端查询、排序、Schema、写入与序列化全链路强制执行。
   - 公开领域错误必须返回稳定的命名空间 `messageKey` 与诊断 `code`，禁止将用户输入原文作为翻译参数或用英文异常文本匹配翻译。

---

## 四、前端工程规范与 UI 红线

1. **平台组件优先**（详见 [`doc/05-frontend/02-platform-ui-standards.md`](doc/05-frontend/02-platform-ui-standards.md)）：
   - 标准 CRUD 列表统一使用 `SimpleTable`；复合/内存/自定义列表统一使用 `DataTable`；禁止在业务页面直接使用原生 Ant Design `Table`、原生 `Button` 工具栏或手写第二套 CRUD 控制器。
   - 操作按钮统一通过 `TableActions` 渲染（行内动作使用 `appearance="row"`）；抽屉复用 `ResourceDrawer`；表单与选择器优先复用 `SForm`、`EntitySelect` 与域选择器。
   - 确需使用原生控件（如专用编辑器）时，必须同步更新 `simplepoint-react/scripts/ui-standards/reviewed-controls.json` 并通过严格审计。
2. **微前端与国际化**：
   - Module Federation 远端 `globalName` 不得与浏览器保留全局对象（如 `window.scheduler`、`navigator`、`history` 等）冲突。
   - 新增或修改文案必须同步更新后端模块 `i18n/{zh-CN,en-US}/*.json`，并运行 `pnpm i18n:sync` 同步本地语言包与静态校验。
   - 租户/角色作用域数据查询必须使用 `useData`/`usePage` 或 `useQueryScope()` + `scopedQueryOptions`，并透传 `signal` 以支持切换工作区即时取消。

---

## 五、提交前必跑质量门禁

### 1. 一键本地校验（推荐，对齐 CI 流水线）

```bash
./scripts/shell/verify_platform.sh
# 变更涉及前端路由/表单/微前端或发行包时，追加：
./scripts/shell/verify_platform.sh --with-dist --with-browser
# 变更涉及数据库迁移或安装器时，追加：
./scripts/shell/verify_platform.sh --with-postgres
```

### 2. 分项校验命令

**后端**：
```bash
./gradlew verifyModuleBoundaries checkstyleMain checkstyleTest test -Psimplepoint.frontend.skip=true
# 构建含前端资产的发行包（禁止加 frontend.skip=true）：
./gradlew :simplepoint-services:simplepoint-service-standalone:installDist
```

**前端**（在 `simplepoint-react/` 目录执行）：
```bash
node scripts/sync-i18n-bundles.mjs --check
node --test scripts/build-safety.test.mjs
node scripts/ui-standards/audit.mjs --strict
node scripts/audit-platform-tables.mjs --check
pnpm typecheck
pnpm build
pnpm check:bundles
# 完整发布门禁（含无头 Chrome）：
node scripts/verify-frontend.mjs --core-browser
```

**计算引擎文法变更后**：
```bash
./gradlew :simplepoint-calculation:generateTypeScriptGrammar :simplepoint-calculation:check
```

---

## 六、Pull Request 要求

1. 清晰描述变更目标、架构/数据/权限影响面及关联 Issue。
2. 若涉及 UI 变更，请附上关键页面截图或录屏；若涉及配置、数据库迁移或消息拓扑变更，请补充升级与回滚说明。
3. 列出实际执行的验证命令与通过结果，确保 GitHub Actions 4 个 CI Job 全部通过。

---

## 七、安全问题与开源协议

- 发现安全漏洞请勿提交公开 Issue，请遵循 [`SECURITY.md`](SECURITY.md) 通过私密邮件披露。
- 向本仓库提交的所有贡献均视为同意按 [`LICENSE`](LICENSE)（Apache License 2.0）授权许可。
