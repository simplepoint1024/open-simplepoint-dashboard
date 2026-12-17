# 公共插件平台（sepp/v1）与发票管理全链路实景验证报告

- **验证时间**：2026-12-17T09:04:23.410Z ~ 2026-12-17T09:04:27.627Z
- **目标环境**：`http://127.0.0.1:18089`（独立部署容器 `simplepoint-single-live`，租户 `27063092-5412-49b6-96e2-f6fa89bf82ac`）
- **总体结论**：**ALL PASS（基础设施 + 财务应用升级 + V01–V08 全部实景通过）**

## 1. 部署与基础设施核验

- **服务就绪**：`/actuator/health/readiness` = `UP`
- **移动端服务发现**（`/.well-known/simplepoint-mobile`）：`capabilities.plugins = true`，`capabilities.invoice = true`，`endpoints.plugins = /common/plugins/extensions`，`endpoints.invoice = /common/invoice`
- **前端微前端清单**（`/common/mf/mf-manifest.json`）：已暴露全部 6 个新页面：
  `./plugins/PluginGovernance`、`./plugins/PluginCenter`、`./invoice/Wallet`、`./invoice/Pool`、`./invoice/Risks`、`./invoice/Settings`

## 2. 财务模块与驾驶舱实景升级

| 升级对象 | 标识 | 结果 |
| --- | --- | --- |
| 费用报销单 (`fin_expense_claims`) | `7b91c109-8acf-4679-87f3-9c3ab303d0a8` | 已挂载 `field.invoice@1`，发布版本 `v8` |
| 对公付款申请单 (`fin_payment_requests`) | `99a03157-97a7-40a7-9049-ab3dcfc568b5` | 已挂载 `field.invoice@1`，发布版本 `v9` |
| 供应商对账单 (`fin_supplier_statements`) | `9da46414-0acb-4012-9301-60ea85a10245` | 已挂载 `field.invoice@1`，发布版本 `v2` |
| 全面预算与财务闭环分析驾驶舱 | `91d53806-80db-47c6-b147-7b08c7c057da` | 已接入 4 张 `plugin:com.simplepoint.invoice` 插件数据源指标卡片并实时求值通过 |

## 3. 核心场景实景验证矩阵（V01–V08）

| 编号 | 场景 | 关键实测指标 | 状态 |
| --- | --- | --- | --- |
| **V01** | 插件安装/Tier 3 低代码扩展/占用阻断卸载/无损降级/重装 | 平台目录注册 9 个扩展点；在途预占时卸载预检 `canUninstall=false` 且强制卸载返回 `HTTP 409`；结清后卸载触发驾驶舱 `PLUGIN_UNINSTALLED` 降级且历史单据快照无损；重装立即恢复 | **PASS** |
| **V02** | L1 数电发票 XML 零成本原生解析 + 内置沙箱验真 | 票号 `26119999000100263410`，提取置信度 `EXACT`（`L1_DIGITAL_XML`），精确拆出 2 条明细（住宿可抵扣/餐饮不可抵扣），验真状态 `SANDBOX_VERIFIED` | **PASS** |
| **V03** | 四级查重（同人复用引导 vs 同事脱敏拦截 + L4 疑似重复预警） | 同人重复上传返回 `HTTP 200 (duplicateReusable=true)`；同事重复上传返回 `HTTP 409` 且脱敏不泄露完整邮箱；同卖方同日同金额异票号自动生成 `SUSPECTED_DUPLICATE` 预警工单 `aa3880f1-a78b-4adf-971c-2a99d1ca8379` | **PASS** |
| **V04** | 多科目合开拆票 + 跨人共享 + 跨两套审批流程复用 + 账目平衡溯源 | `¥1,060.00` 酒店+餐饮发票共享给同事（上限 ¥500），流程 1 住宿 `¥636.00`（入账 `¥600.00` + 抵扣税 `¥36.00`），流程 2 餐饮 `¥424.00`（入账 `¥424.00` + 抵扣税 `¥0.00`），整票溯源 `balanced=true` | **PASS** |
| **V05** | ¥100.00 三次按金额拆票尾差归集 + 驳回自动释放复用 | 三次拆分净额之和精确等于 `¥94.34`、税额之和精确等于 `¥5.66`（零 1 分钱漂移）；第 3 笔释放后余额瞬时恢复 `¥33.34` 并可再次核销 | **PASS** |
| **V06** | 高并发超领防护（`Promise.all` 双请求同时抢占 ¥80/¥100） | 严格返回 `[200, 409]`，最终剩余额度精确锁定为 `¥20.00`，杜绝并发超领与负余额 | **PASS** |
| **V07** | 红冲级联阻断与风控工单联动（`*9991` 沙箱红冲） | 验真检出 `RED_FLUSHED`，自动将历史预占置为 `RISK_FLAGGED`，自动创建高危预警工单 `4f6a657d-af0f-45ef-aa59-33eba5461d80`，阻断再次报销（`HTTP 409 INVOICE_RISK_BLOCKED`），财务处置后结案为 `RESOLVED` | **PASS** |
| **V08** | 可配置双预算口径 + 真实低代码表单提交 `field.invoice@1` | 同一张 `¥1,060.00` 专票在 `EXCL_DEDUCTIBLE_TAX` 口径入账 `¥1,000.00`、在 `GROSS` 口径入账 `¥1,060.00`；升级后真实财务单据 `c47d7882-b452-5ea6-8e69-2452e30dd87b` 提交成功，自动回填金额并固化自包含发票快照 | **PASS** |
