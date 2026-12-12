# 单体版独立入口部署说明（已迁入新版运维手册）

> [!NOTE]
> 本文档原记录早期单机聚合入口验证过程，现已脱敏归档。关于最新 **37 个 `@PlatformModule` 生产模块单机聚合部署（`simplepoint-service-standalone`）、离线安装器 CLI 流程、反代隔离与上线双验证规范**，请统一参阅新版中文文档：
> - [服务拓扑、网关路由与通信协议](../01-architecture/03-service-topology.md)
> - [本地开发、Docker Compose、单机生产部署与离线安装指南](../06-operations-and-guides/02-local-development-and-deployment.md)

## 核心生产入口安全与运维基线

- **入口隔离**：外部 HTTPS 反向代理仅转发公开业务与认证路径，`/actuator` 与 `/internal` 路径一律拒绝公网访问；边缘 `/edge-health` 仅表示代理存活，不能替代服务业务就绪检查。
- **配置与备份私有化**：运行配置（`chmod 600`）、TLS 证书、密钥与升级前数据库快照必须保存在本地私有目录，**严禁提交至 Git 仓库**。
- **双轨验证**：上线后必须同时核验服务健康态、微前端 `mf-manifest.json` 静态资产可达性以及事件总线队列状态；不可直接用旧版本备份覆盖上线后产生的新增业务数据。

## 历史验证证据归档

- [单机聚合正式上线验证记录](../verification/20261022-composition-production-single.json)
- [原入口预置历史记录](../verification/20261021-single-entry.json)
