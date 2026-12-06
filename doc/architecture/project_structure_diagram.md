# 项目结构图（Project Structure Diagram）

本文件描述 open-simplepoint-dashboard 的源码分层与模块关系，便于快速定位代码与依赖。

## 1. 顶层模块概览
- `simplepoint-api/`：公共 API 契约与 DTO。
- `simplepoint-boot/`：Spring Boot 启动与 Web/WebFlux 通用 Starter。
- `simplepoint-core/`：核心领域与通用组件（基础设施、通用工具）。
- `simplepoint-data/`：数据访问层实现（JDBC/JPA/Calcite/迁移 SPI 等）。
- `simplepoint-events/`：平台可靠事件契约、JDBC Outbox/Inbox、RabbitMQ 传输与事件迁移适配。
- `simplepoint-platform/`：模块化组合装配、启动初始化、数据迁移安装器与架构边界校验。
- `simplepoint-plugins/`：平台内置领域模块（RBAC、OIDC、i18n、tenant、storage、personal、auditing、DNA、AI、APP、Workflow 等）。
- `simplepoint-cloud/`：云原生集成（Consul、负载均衡、OAuth 客户端、租户支持）。
- `simplepoint-security/`：安全相关组件（缓存、核心、OAuth2 授权服务器/客户端/资源服务器）。
- `simplepoint-services/`：可运行服务宿主（`host`、`authorization`、`common`、`auditing`、`dna`、`ai`、`app`、`workflow`、`standalone` 等）。
- `simplepoint-react/`：前端 pnpm 工作区（Rsbuild/Rslib + Module Federation，`modules/*` 与 `libs/*`）。
- `docker/`：Docker 与 Consul 相关部署配置。
- `doc/`：文档（架构、设计、DB、API、权限、部署等）。
- `buildSrc/`：版本库（`libs.versions.toml`）与构建脚本复用。

## 1.1 关键子模块清单（按目录）
- `simplepoint-boot/`
  - `simplepoint-boot-starter`：`@Boot` 组合注解、`Application.run(...)`、环境变量处理、Jackson 扩展预留。
  - `simplepoint-boot-starter-web`：MVC 场景启动器，聚合 Actuator、Web、Starter。
  - `simplepoint-boot-starter-webflux`：WebFlux 场景启动器。
- `simplepoint-platform/`
  - `simplepoint-platform-composition`：`@PlatformModule` 模块发现、依赖规划与初始化调度。
  - `simplepoint-platform-installation-*`：Schema 迁移、基础数据引导与 Broker 拓扑安装器。
  - `simplepoint-platform-composition-verification`：全量打包模块装配、持久化、事件声明与迁移校验测试。
- `simplepoint-plugins/`
  - `simplepoint-plugins-i18n`：多语言模块。
  - `simplepoint-plugins-oidc`：OIDC 模块。
  - `simplepoint-plugins-rbac`：RBAC 与租户权限模块。
  - `simplepoint-plugins-auditing`：审计日志、限流与 Redis 监控模块。
  - `simplepoint-plugin-dna` / `simplepoint-plugin-ai` / `simplepoint-plugin-app` / `simplepoint-plugin-workflow` / `simplepoint-plugin-personal` / `simplepoint-plugins-storage` / `simplepoint-plugin-notification`：对应领域模块。
- `simplepoint-data/`
  - `simplepoint-data-jdbc` / `-jpa` / `-calcite` / `-json` / `-cp` / `-migrations-api`：数据访问、动态结构、联邦查询与模块迁移 SPI。
- `simplepoint-events/`
  - `simplepoint-events-api` / `-jdbc` / `-rabbit` / `-composition` / `-migrations`：版本化事件契约、事务 Outbox/Inbox、RabbitMQ 传输与共享事件表迁移。
- `simplepoint-cloud/`
  - `simplepoint-cloud-consul`：注册/配置中心。
  - `simplepoint-cloud-loadbalancer`：负载均衡。
  - `simplepoint-cloud-oauth-client-flux`：OAuth 客户端（WebFlux）。
  - `simplepoint-cloud-tenant`：多租户支持。
- `simplepoint-security/`
  - `simplepoint-security-core`：安全核心能力。
  - `simplepoint-security-cache`：安全缓存。
  - `simplepoint-security-oauth2-server` / `-client` / `-resource`：OAuth2 授权服务器、客户端与资源服务器。
- `simplepoint-services/`：微服务与单体组合宿主（按需装配）。
- `docker/`
  - `docker-compose.yaml`：本地/测试环境编排。
  - `consul/`：Consul 相关配置。

## 2. 模块关系示意（Mermaid）
```mermaid
graph LR
  subgraph API & Contracts
    API[simplepoint-api]
  end

  subgraph Boot & Core
    BOOT[simplepoint-boot]
    CORE[simplepoint-core]
  end

  subgraph Data & Events
    DATA[simplepoint-data]
    EVENTS[simplepoint-events]
  end

  subgraph Composition & Domains
    PLATFORM[simplepoint-platform]
    PLUGINS[simplepoint-plugins]
  end

  subgraph Cloud & Security
    CLOUD[simplepoint-cloud]
    SEC[simplepoint-security]
  end

  subgraph Services
    SRV[simplepoint-services]
  end

  API --> BOOT
  API --> CORE
  BOOT --> CORE
  CORE --> DATA
  CORE --> EVENTS
  PLATFORM --> PLUGINS

  CORE --> CLOUD
  BOOT --> CLOUD
  CORE --> SEC
  BOOT --> SEC

  DATA --> SRV
  EVENTS --> SRV
  CLOUD --> SRV
  SEC --> SRV
  PLUGINS --> SRV
```

## 3. 依赖层次与职责
- API 定义公共契约，减少服务间耦合。
- Core/Boot 提供基础设施、启动器与通用中间件封装。
- Data/Events 层统一数据访问、动态结构、迁移 SPI 与事务 Outbox/Inbox 可靠事件。
- Platform + Plugins 提供 `@PlatformModule` 声明式模块组合装配与内置领域能力。
- Cloud/Security 聚焦云原生与安全基座（注册发现、负载均衡、OAuth2/OIDC、资源服务器）。
- Services 组合上述能力运行微服务或单体宿主。

## 4. 研发与部署提示
- Starter 模块优先被业务/服务引用，确保与 API 契约兼容。
- 领域模块通过 `@PlatformModule` 与类路径索引声明装配边界，复用同一实现支持微服务与单体部署。
- 数据与安全相关改动需关注跨模块兼容（API、Data、Security、Cloud）。
- 构建入口：根目录 `settings.gradle.kts` 显式登记当前所有实际构建模块，Gradle 项目 ID 与目录层级一致；`buildSrc/libs.versions.toml` 管理版本。
- 分组父项目只组织 IDE/Gradle 层级，不创建 Java 源集、测试或空 JAR；公共构建约定集中在 `gradle/project-conventions.gradle.kts`。
- P0/P1 合并映射、实现模块与服务 REST 归属见 `doc/architecture/module_consolidation.md`。
- 需要排除子模块时可使用 `-PexcludeProjects` 参数，匹配 settings 脚本中的处理逻辑。

## 5. 关联文档
- 系统概览：`doc/architecture/system_overview.md`
- 服务拓扑：`doc/architecture/service_topology.md`
- 组件设计：`doc/architecture/component_design.md`
- 多租户模型：`doc/architecture/multi_tenant_model.md`
- Schema 驱动 UI：`doc/architecture/schema_driven_ui.md`
- 部署架构：`doc/architecture/deployment_diagram.md`
- 前端微前端指引：`doc/architecture/frontend_microfrontend.md`
- 资源授权模型：`doc/resource/`
- 数据库设计：`doc/database/`
- API 契约：`doc/api/`
- 部署指南：`doc/deployment/`
