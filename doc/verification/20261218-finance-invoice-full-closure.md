# 财务全流程与发票闭环治理与验收报告（2026-12-18）

## 1. 验收概览

- **验收环境**：`https://single.simplepoint.online:8000`（容器 `simplepoint-single-live`，镜像 `simplepoint-standalone:20261218-finance-invoice-closure`，健康探针 `/actuator/health/readiness` = `UP`）
- **验收租户**：`SimplePoint 示例组织`（`27063092-5412-49b6-96e2-f6fa89bf82ac`）
- **目标应用**：`财务管理`（`5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a`）
- **数据库迁移**：已通过平台官方 CLI `simplepoint-platform-installation-host migrate` 完成 `invoice` 模块 `V2__invoice_traceability_enrichment.sql`（新增 `simpoint_inv_files` 原件归档表，以及 `simpoint_inv_allocations` 的 `source_page_id`、`source_bill_no`、`source_title`、`claimant_display_name` 字段及索引，`schemaVerified: true`）
- **前端微前端清单**：全部 7 个远端 MF 清单（`/common`、`/app`、`/workflow`、`/dna`、`/ai`、`/scheduler`、`/auditing`）均返回 `HTTP 200`
- **机读证据**：
  - API 全链路闭环证据：[20261218-finance-invoice-full-closure.json](file:///data/sourcecode/open-simplepoint-dashboard/doc/verification/20261218-finance-invoice-full-closure.json)
  - 无头 Chrome UI 与 12 路由巡检证据：[20261218-finance-invoice-browser-ui.json](file:///data/sourcecode/open-simplepoint-dashboard/doc/verification/20261218-finance-invoice-browser-ui.json)

---

## 2. 平台级能力缺口修复清单

### 2.1 发票后端能力补全（`simplepoint-plugin-invoice`）
- **原件归档与安全预览**：新增 `simpoint_inv_files`（按租户 + SHA-256 去重），新增 `GET /common/invoice/wallet/{id}/file` 端点；严格在数据库事务外读取对象存储，强制返回 `X-Content-Type-Options: nosniff`、`Cache-Control: no-store`，仅对白名单 `PDF/PNG/JPEG/WEBP` 允许 `inline` 预览，XML/OFD 等默认 `attachment` 下载，并支持 `?download=true`。
- **原子修改对账与溯源富化**：`InvoiceAllocationPort` 新增幂等 `reconcileAllocations`（按发票 ID 升序加锁防死锁，一次事务内完成旧分摊释放与新分摊预占，杜绝换票/清票额度泄漏）与 `bindSourceRecord`（回填真实 `recordId`、`sourcePageId`、`sourceBillNo`、`sourceTitle`、`claimantDisplayName`）；`traceBySourceRecord` 同时支持按 `recordId` 和真实单号 `EXP-/PAY-/AP-` 反查。

### 2.2 低代码表单引擎与发票生命周期闭环（`simplepoint-plugin-app-form`）
- **主表 + 明细行全覆盖**：`FormInvoiceLifecycleCoordinator` 统一支持主表字段和 `data.detail` 明细行内的 `field.invoice@1` 组件预占、快照合并、金额自动回填、删行释放与整单删除释放。
- **修改对账与局部回写保护**：
  - 接入 `reconcileBeforeUpdate`，支持 `SUBMITTED -> SUBMITTED` 换票/清票/删行原子释放与 `SUBMITTED -> DRAFT` 全额释放。
  - 修复工作流/跨单局部写回（如 `mark_approved` 仅传 `{"approvalStatus":"APPROVED"}` 或 `writeback_ap_bill` 仅传 `{"paidAmount":"2260"}`）误触发票释放的问题：省略发票字段的局部更新完整保留既有分摊记录。
  - 修复 `PUT` 换票省略自动回填金额目标字段时的前置校验冲突（`stripStaleAutoFillTargetsForUpdate`），并在发票自动回填后重新执行 `details.validate(...)`，杜绝直接调用 API 绕过 `invoiceGrossTotal <= totalAmount` 对账约束。
- **报销人真实显示名解析**：优先从授权上下文及 Spring Security `User`（`nickname` / `name` / `email`）提取可读姓名，过滤裸 UUID，溯源记录真实显示 `Simple Point`。
- **明细行一键生成配置契约**：`InvoiceComponentContributor` 新增可选配置属性 `detailTargetId`、`detailDateFieldId`、`detailInvoiceNoFieldId`、`detailAmountFieldId`、`detailDescriptionFieldId`。

### 2.3 前端运行时修复与交互增强（`simplepoint-react`）
- **根治 P0 选票后金额不实时自动回填**：`SceneForm.tsx` 与 `Detail/Field.tsx` 在 `InvoiceSiblingUpdateContext` 提供原子 `updateFieldAndSiblings` 与 `appendDetailRows`，同步维护 `latestValueRef.current`，彻底解决 RJSF `setState` 异步回调覆写兄弟金额字段的问题。
- **票据高频操作提效**：
  - 支持已选发票卡片上直接「调整分摊」（回显原分摊并原位更新，无需先删后选）与「查看原票」（全新 `FilePreviewDrawer.tsx`，基于 `ResourceDrawer` + `TableActions` + `usePageSelected()`）。
  - 支持主表单发票组件一键「按发票生成明细」，自动将勾选发票/明细行写入费用/付款/对账明细子表。
  - `PickerModal.tsx` 增加「已选用」标识与「确认并继续选票」连续加票体验。
  - `TraceabilityDrawer.tsx` 展示真实单号、报销人姓名与绿标账目平衡结论，单号可点击穿透至 `#/app/runtime/{appId}/{pageId}?recordId={recordId}`，目标页提供「返回完整列表」一键退出单条聚焦模式。

---

## 3. 财务应用单据、工作流与规则升级结果

通过幂等升级脚本 [upgrade-finance-full-closure.mjs](file:///data/sourcecode/open-simplepoint-dashboard/scripts/business/finance-invoice/upgrade-finance-full-closure.mjs) 及完整基线规则 [baseline-plans.json](file:///data/sourcecode/open-simplepoint-dashboard/scripts/business/finance-invoice/baseline-plans.json) 完成实时升级：

| 业务单据 | 升级后表单版本 | 工作流定义版本 | 执行计划步数 | 关键升级内容 |
| :--- | :---: | :---: | :---: | :--- |
| `fin_ap_bills`（应付账单） | **v3** | — | — | 新增 `field.invoice@1` + 发票三金额自动回填 + `c_ap_inv_le_payable` 约束 |
| `fin_expense_claims`（费用报销） | **v9** | `fin_expense_approval` **v9** | **15 步**（完整恢复） | 场景非破坏性隐藏旧 `invoiceId/invoiceTotalAmount`；启用 `detailTargetId: expenseItems` 一键生成明细；`c_exp_inv_le_total` 约束；保留预算/事前/借款核销/项目支出/资金流水及 3 行含税 `JI` 凭证 |
| `fin_payment_requests`（付款申请） | **v10** | `fin_payment_approval` **v11** | **29 步**（完整恢复） | 场景隐藏旧发票字段；启用 `detailTargetId: paymentItems`；`c_pay_inv_le_total` 约束；**预算预占与执行扣减改为不含税口径** `COALESCE([paymentTotal],0) - COALESCE([invoiceDeductibleTax],0)`；保留 AP 回写、银行扣款、Saga 冲回、资金流水、合同/采购/项目写回及 3 行含税 `FU` 凭证 |
| `fin_supplier_statements`（供应商月度对账单） | **v3** | `fin_supplier_statement_approval` **v3** | **4 步** | 启用 `detailTargetId: statementItems`；`c_sst_inv_le_total` 约束；审批通过自动转 `fin_ap_bills` v3 并透传发票汇总金额 |
| `fin_invoices`（历史发票台账） | **v2** | — | — | 新增迁移提示横幅，完整保留历史记录与关联关系 |
| `fin_budget_finance_cockpit`（全面预算与财务闭环分析驾驶舱） | — | — | 20 个组件 | 实时评估全部 20 项财务指标正常返回 |

---

## 4. 质量门禁与自动化测试验证

- **发票模块全量 Gradle `check`**（`api` / `implementation` / `module` / `rest`）：编译、JUnit、Checkstyle（Main/Test）、SpotBugs、JaCoCo 全部通过。
- **低代码表单引擎验证**（`simplepoint-plugin-app-form-implementation`）：`checkstyleMain`、`checkstyleTest`、`spotbugsMain` 以及 `*Invoice*` / `*ApplicationFormRecord*` 全部单元测试通过（含新增局部回写保护、省略目标字段换票校验、安全上下文报销人名称解析单测）。
- **前端工作空间质量门禁**：`oxlint --deny-warnings`、`biome check`、`model.test.mjs`（4/4）、`sync-i18n-bundles.mjs --check`、`ui-standards/audit.mjs --strict`、`code-quality/audit.mjs`、`pnpm typecheck`（10/10）、`pnpm build`、`check-mf-entry-sizes.mjs` 以及 `verifyFrontendDistribution` 全部通过。

---

## 5. 端到端实时环境验收结果

### 5.1 API 全链路闭环验证（`verify-finance-invoice-closure.mjs` — 6/6 全部通过）

| 场景 | 验证内容 | 实时环境实测结果 | 结论 |
| :--- | :--- | :--- | :---: |
| **T1** | 多明细数电专票 XML + 电子发票 PDF 上传与原件预览端点 | XML（1,627 B）返回 `attachment` + `nosniff` + `no-store` 且字节完全一致；PDF 返回 `inline` + `?download=true` 切换 `attachment` + `nosniff` | **PASS** |
| **T2** | 直接 API 绕过测试（省略 `invoiceGrossTotal`，发票 ¥636 > 报销额 ¥500） | 服务端自动回填后复检阻断（HTTP 400 `Calculated aggregate violates its published validation rules`），发票可用余额完整恢复为 `¥1060.00`（零泄漏） | **PASS** |
| **T3** | 真实单号溯源绑定 + `SUBMITTED -> SUBMITTED` 换票对账（省略目标金额）+ 删单释放 | `EXP-2026120051` 绑定 `sourcePageId`、`sourceBillNo`、`claimantDisplayName: "Simple Point"` 且支持按单号反查；`AP--2026120019` 从明细行 1（¥636）换为行 2（¥424）后余额精确为 `¥636.00`，删单后恢复 `¥1060.00` | **PASS** |
| **T4** | 费用报销工作流审批（明细行 1 住宿费 ¥636，可抵扣税额 ¥36） | `EXP-2026120052` 审批通过（`approvalStatus = APPROVED`），分摊转 `CONSUMED`，自动生成平衡 3 行记账凭证 `VCH-2026120018`：`借 6602 600`、`借 22210101 36`、`贷 2241 636` | **PASS** |
| **T5** | 同票明细行 2（餐饮不可抵扣 ¥424）驳回释放 -> 复提审批 -> 全票账目平衡溯源 | `EXP-2026120053` 驳回后自动释放额度（`¥424.00`）与预算；复提 `EXP-2026120054` 审批通过，生成 2 行凭证 `VCH-2026120019`；整票溯源 `balanced = true`：`已核销 ¥1060.00 + 审批中 ¥0.00 + 剩余 ¥0.00 = 票面 ¥1060.00（账目平衡）` | **PASS** |
| **T6** | P2P 全闭环（对账单 -> 自动 AP -> 13% 专票 ¥2,260 对公付款 -> 不含税预算 + 银行 + AP + 3 行 `FU` 凭证） | 供应商对账单自动转 `AP--2026120020`（¥2,260）；付款单 `PAY-2026120017` 审批前预算预占 **`+¥2,000.00`**（扣减 ¥260 可抵扣进项税），审批通过后预算执行 **`+¥2,000.00`**、银行扣款 **`-¥2,260.00`**、AP 已付 **`¥2,260.00`**、发票状态 `FULLY_USED`，自动生成 3 行平衡 `FU` 凭证 `VCH-2026120020`：`借 2202 2000`、`借 22210101 260`、`贷 1002 2260` | **PASS** |

- **执行计划全量审计**：查询 `simpoint_app_form_approval_executions` 确认本次 T4–T6 触发的全部 32 组计划步骤（含预算、项目、AP、银行余额、资金流水、状态回写、通知、3 行 VAT 记账凭证）**零 `ATTENTION`、零 `FAILED`、零 `error_code`**。

### 5.2 真实无头 Chrome 浏览器 UI 验收（`verify-browser-ui.mjs` — 全部通过）

- **费用报销新增抽屉交互验证**：
  - 旧字段 `invoiceId` / `invoiceTotalAmount` 确认未渲染；
  - 选票确认明细行 1 后，表单输入框实时同步回填 `invoiceGrossTotal = 636.00`、`invoiceExpenseBookAmount = 600.00`、`invoiceDeductibleTax = 36.00`（P0 问题在真实浏览器中彻底根治）；
  - 点击「按发票生成明细」立即在明细表写入含真实发票号与金额 `636.00` 的新行；
  - 点击卡片「调整分摊」原位切换至明细行 2 后，三项金额实时更新为 `424.00 / 424.00 / 0.00`；
  - 点击「查看原票」打开 `发票原件预览` 抽屉，正常渲染 XML 内容并提供「下载原件」操作。
- **票夹溯源与单据穿透验证**：
  - 在「我的票夹」打开 T5 全额核销发票（`26121800000011025044`）的溯源抽屉，正确展示 `EXP-2026120052`、`EXP-2026120054`、报销人 `Simple Point` 及 `账目平衡` 绿标；
  - 点击 `EXP-2026120052` 成功穿透至 `#/app/runtime/.../2abc8ce7-7bd7-4bc1-8929-eda4a74f3c94?recordId=a43647fa-2411-5ebe-b463-241ad1959b79` 并展示「返回完整列表」按钮，点击后正常恢复完整列表视图。
- **12 个财务与发票核心页面零异常巡检**：
  - 依次访问：`费用报销`、`付款申请`、`应付账单`、`供应商月度对账单`、`财务记账凭证`、`全面预算与财务闭环分析驾驶舱`、`我的票夹`、`企业收票池`、`发票风险预警`、`合规与巡检设置`、`核算主体抬头`、`OCR与验真通道`；
  - **全量巡检结果**：**0 未捕获 JS 异常、0 HTTP 5xx 错误、0 Error Boundary 触发**。
