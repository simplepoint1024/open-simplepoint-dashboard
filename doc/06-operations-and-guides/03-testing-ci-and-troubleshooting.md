# 测试体系、CI/CD 质量门禁与故障排查手册

SimplePoint 将 **架构边界约束、代码风格、前后端语法一致性、UI 组件规范、真实 PostgreSQL 迁移验证与分发产物自检** 全部固化为可本地复现、CI 强制阻断的自动化门禁，杜绝“仅靠人工 Code Review 维持架构洁净”。

---

## 一、GitHub Actions 4 阶段 CI 流水线

定义文件：[`/.github/workflows/ci.yml`](../../.github/workflows/ci.yml)（触发条件：`main` 推送、全部 PR 与手动触发）。

```mermaid
flowchart LR
    subgraph PARALLEL["并行基础门禁"]
        J1["1. frontend-gates<br/>pnpm 11.15.1 / Node 24<br/>verify-frontend.mjs --no-browser<br/>(typecheck + AST UI 审计 + 表格审计 +<br/>i18n 同步 + 单测 + 构建 + MF 体积预算)"]
        J2["2. backend-unit-and-boundaries<br/>JDK 21 / Gradle<br/>verifyModuleBoundaries + checkstyleMain/Test +<br/>全量后端单元测试"]
        J3["3. postgres-migration-verification<br/>pgvector/pgvector:pg17 真实库<br/>全模块迁移 + 组合验证 + 租户纳管实测"]
    end
    J4["4. distribution-verification<br/>standalone:installDist +<br/>verifyFrontendDistribution 清单与资产核验"]

    J1 --> J4
    J2 --> J4
```

### 各阶段核心验证内容
1. **`frontend-gates`**：执行 `node scripts/verify-frontend.mjs --no-browser`，一站式运行 `pnpm typecheck`、`scripts/ui-standards/audit.mjs --strict`、`scripts/audit-platform-tables.mjs --check`、`scripts/sync-i18n-bundles.mjs --check`、前端单测（含 `build-safety.test.mjs`）、全工作区构建以及 `check-mf-entry-sizes.mjs`（Remote 入口 `<= 512 KiB`、首屏同步 JS `<= 8` 文件且 gzip `<= 90 KiB`）。
2. **`backend-unit-and-boundaries`**：
   - `verifyModuleBoundaries`：强检禁止引入 vendor Starter（如 `flowable-spring-boot*`）、禁止跨模块非法依赖内部实现或仓储、禁止将 Flyway 传递暴露进业务运行时等；
   - `checkstyleMain` / `checkstyleTest`：全量 Google Java Style 检查；
   - `test`：涵盖全部内核、插件与公式内核（含 `verifyStandaloneDependencies` 与 `verifyTypeScriptGrammar` 防文法漂移）单元测试。
3. **`postgres-migration-verification`**：拉起真实 `pgvector/pgvector:pg17` 服务并准备 3 个临时库，执行：
   - `:simplepoint-platform:simplepoint-platform-composition-verification:test`
   - `:simplepoint-platform:simplepoint-platform-installation-host:test --tests "*TenantAdoptionInstallationPostgresTest"`
   - `:simplepoint-plugins:simplepoint-plugins-rbac:simplepoint-plugin-rbac-tenant-implementation:test --tests "*BuiltInTenantPreparationPostgresTest"`
4. **`distribution-verification`**：在前两项通过后构建 `:simplepoint-services:simplepoint-service-standalone:installDist`，全量打包前后端并校验打包后的 `mf-manifest.json` 及全部声明 JS/CSS 资产完整可用。

---

## 二、一键本地复现脚本 `verify_platform.sh`

开发者在提交 PR 前可通过 [`scripts/shell/verify_platform.sh`](../../scripts/shell/verify_platform.sh) 在本地完整复现与 CI 对齐的验证套件：

```bash
# 快速回归（后端边界 + Checkstyle + 全量单测 + 前端无浏览器门禁）
scripts/shell/verify_platform.sh

# 加入核心无头浏览器冒烟测试（smoke-mf + App 工作台 + App 运行态）
scripts/shell/verify_platform.sh --with-browser

# 加入单机发行包与联邦静态资产完整性校验
scripts/shell/verify_platform.sh --with-dist

# 加入真实 Docker PostgreSQL 迁移与租户纳管验证
scripts/shell/verify_platform.sh --with-postgres

# 完整全量浏览器矩阵冒烟（最严格）
scripts/shell/verify_platform.sh --with-all-browser --with-dist --with-postgres
```

### 常用专项验证命令
- **独立校验公式交付验收矩阵**：`node scripts/verification/audit-form-calculation.mjs`（校验 [`doc/verification/form-calculation-acceptance-matrix.json`](../verification/form-calculation-acceptance-matrix.json)）。
- **单独运行前端某项审计**：
  ```bash
  cd simplepoint-react
  pnpm typecheck
  node scripts/ui-standards/audit.mjs --strict
  node scripts/audit-platform-tables.mjs --check
  node scripts/sync-i18n-bundles.mjs --check
  ```
- **单独运行指定后端模块测试**：
  ```bash
  ./gradlew :simplepoint-plugins:simplepoint-plugins-scheduler:simplepoint-plugin-scheduler-implementation:test -Psimplepoint.frontend.skip=true
  ```

---

## 三、高频故障定位与排查手册

| 现象 / 报错特征 | 根因定位 | 排查与解决步骤 |
| --- | --- | --- |
| **Java 服务 `/actuator/health` 为 `UP`，但页面白屏或菜单点击后 404 / Chunk 加载失败** | 构建发行包时误加 `-Psimplepoint.frontend.skip=true`，或静态归档/清单未正确同步 | 1. 核查浏览器 Network 中 `mf-manifest.json` 与首屏 JS 状态码<br/>2. 去掉 `-Psimplepoint.frontend.skip=true` 重新执行 `installDist` 让 `verifyFrontendDistribution` 通过<br/>3. 确认反向代理未拦截带哈希静态路径或错误改写 `Content-Type` |
| **启动报错：未纳管的已有表、Schema 校验和漂移或缺失表** | 模块化运行态禁止自动 DDL；直接手改过表结构或尚未运行离线安装器 | 1. 运行 `<installation-host> verify /private/installation.properties` 查看差异报告<br/>2. 全新环境执行 `migrate`；存量升级环境先 `schema-review` 再 `schema-adopt`，**严禁手工修改历史迁移 SQL** |
| **离线安装器启动即报 `Installation input must be an owner-only regular file`** | 配置文件权限过于宽松（如 `644`）或为软链接 | 执行 `chmod 600 /private/installation.properties` 并确保指向真实普通文件 |
| **前端严格 UI 审计失败，提示某个已登记例外不存在或多余** | 移动/重构了原白名单里的原生 AntD 控件，但未同步清理或更新白名单 | 更新 `simplepoint-react/scripts/ui-standards/` 中对应的精确白名单条目，再运行 `node scripts/ui-standards/audit.mjs --strict` |
| **调度任务进入 `CIRCUIT_OPEN` 不再自动触发** | 任务连续失败达到 `circuitBreakerThreshold`（默认 5 次）触发熔断保护 | 1. 打开调度中心或单据详情的 `RecordScheduledJobs` 查看最近执行记录堆栈<br/>2. 修复下游表单/通知原因后点击「恢复」（重置连续失败计数并递增 `generation`） |
| **APP 表单发布或提交后提示字段权限/数据范围拒绝，或无法按某字段筛选排序** | 该字段在列级权限中为 `HIDDEN` 或 `MASKED`，或角色缺少写/读策略 | 1. 核查角色对目标表单字段的授权（服务端强制禁止对隐藏/脱敏字段过滤和排序防侧信道推理）<br/>2. 若是计算字段，排查其传递依赖源字段是否含受限字段 |
| **流程审批通过但表单节点停住未流转** | 节点配置了表单后置动作，正在等待 `simplepoint.form-action-completed` 信号，可能事件队列积压或死信 | 1. 检查 `sp_event_outbox` / `sp_event_inbox` 及 RabbitMQ 死信队列状态<br/>2. 排查 APP 侧权限自动化/业务动作异常，修复后通过受审计的死信重放恢复 |
| **切换租户后界面短暂报 403 或仍请求旧租户资源** | 未通过 `useQueryScope()` 隔离查询 Key 或页签浮层未绑定页签身份 | 检查页面 Query Key 是否包含作用域标识、编辑抽屉是否接入 `loadEditingRecord` 并在作用域切换时响应取消信号 |
| **AI 工具容器调用报 `409 Conflict` 或镜像拉取被拒** | `409` 为租约 Fencing Token 过期防脑裂；镜像被拒为 `tool-image-verifier` Fail-Closed 门禁未通过 | 1. 确认目标镜像已使用不可变 digest 且完成 Cosign 签名、SBOM 证明与 Trivy 漏洞达标<br/>2. 检查 `runtime-pki` 颁发的 mTLS 证书有效期与 `tool-runtime-node` 租约状态 |
| **修改 `Calculation.g4` 后 Gradle `check` 失败** | 未重新生成前端 ANTLR4 TypeScript 解析器导致双端文法漂移 | 执行 `./gradlew :simplepoint-calculation:generateTypeScriptGrammar` 同步产物并提交变更，确保 `formula-syntax.tsv` 前后端双端测试通过 |
