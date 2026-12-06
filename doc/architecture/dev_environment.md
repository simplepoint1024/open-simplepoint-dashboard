# 开发环境与规范

## 1. 环境准备
- 操作系统：Linux / macOS / Windows（推荐 Linux/macOS）。
- JDK：21（Gradle 构建工具链要求 JDK 21）。
- 构建：Gradle（wrapper 已提供 `./gradlew`）。
- Node.js：22+ 与 pnpm 11（前端位于 `simplepoint-react/`）。
- Git：版本控制，提交前请确保本地格式化与检查。
- 可选：Docker / Docker Compose（`docker/docker-compose.yaml` 用于本地依赖编排）。

### 基础安装检查
```shell
java -version
./gradlew -v
node -v   # 若需前端
```

## 2. 依赖与组件
- Spring Boot / Spring Web / WebFlux（按模块选择）。
- 数据访问：JDBC、JPA、Calcite、迁移 SPI 等模块按需引用；跨服务可靠事件使用 `simplepoint-events-*`。
- 云与配置：Consul、LoadBalancer（`simplepoint-cloud-*`）及服务路由（`simplepoint-service-router-*`）。
- 安全：OAuth2/OIDC 相关模块（`simplepoint-security-*`）。
- 领域模块：组合式模块位于 `simplepoint-plugins/`，通过 `@PlatformModule` 与类路径索引装配。
- 工具与规范：Checkstyle（`checkstyle/google_checks.xml`），版本管理 `buildSrc/libs.versions.toml`。

## 3. 本地开发流程
1) 拉取代码并同步依赖：
```shell
git clone <repo>
cd open-simplepoint-dashboard
./gradlew projects
```
2) 编译与测试：
```shell
./gradlew build
./gradlew test
```
3) 需要本地中间件时，可使用 Docker Compose：
```shell
cd docker
docker compose up -d
```

## 4. 代码规范
- 语言：Java/Kotlin，遵循 Google Checkstyle（见 `checkstyle/google_checks.xml`）。
- 格式化：提交前运行 Checkstyle/IDE 格式化，保持 import 有序、无未使用代码。
- 包扫描：`@Boot` 默认扫描 `org.simplepoint.**`，新增模块确保包路径符合约定。
- 命名与分层：接口/DTO 放 `simplepoint-api`；启动器/基座放 `simplepoint-boot`；数据访问放 `simplepoint-data`；组合装配放 `simplepoint-platform`；领域模块在 `simplepoint-plugins`；宿主服务在 `simplepoint-services`。
- 配置：公共配置通过 `conf/` 或配置中心；环境变量优先使用 `SIMPLEPOINT_*` 或 `primitive.*` 透传。
- 安全：敏感信息不入库/不写日志；必要时加密/脱敏。

## 5. 提交与质量
- 提交前自检：`./gradlew check`（若定义）、`./gradlew test`。
- 代码评审：保持变更最小化，附上必要注释与测试。
- 版本管理：遵循语义化提交（建议），遵循仓库贡献指南 `CONTRIBUTING.md`。

## 6. 常用路径速查
- 架构与设计：`doc/architecture/`
- 设计细节：`doc/design/`
- 权限：`doc/resource/`
- 数据库：`doc/database/`
- API：`doc/api/`
- 部署：`doc/deployment/`
- Docker：`docker/`

如需新增依赖，请在对应模块的 `build.gradle.kts` 中声明，并同步更新 `buildSrc/libs.versions.toml`（如使用版本库）。
