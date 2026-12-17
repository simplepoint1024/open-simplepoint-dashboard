# 发票插件化装配、低代码财务闭环联动与移动端全链路设计

> **文档状态**：架构设计基线（Target Architecture v1）  
> **前置阅读**：  
> - 公共插件标准：[08 · 公共插件体系与低代码扩展标准](../08-plugin-platform/01-plugin-architecture-and-lifecycle.md)  
> - 发票核心设计：[01 总体架构与极简体验](01-overview-and-ux-design.md) · [02 领域模型与复用算账](02-domain-model-dedup-and-allocation.md) · [03 识别验真与合规风控](03-parsing-ocr-verification-and-compliance.md)

本文档聚焦 **“发票插件如何落地公共插件标准，并与现有低代码财务单据、企业门户、财务驾驶舱及移动端形成完整闭环”**，同时给出分阶段实施路线与端到端验收矩阵。

---

## 一、发票插件在公共插件标准（`sepp/v1`）下的具体装配

`com.simplepoint.invoice` 作为平台首个 Tier 1 原生编排插件，向公共插件控制面（`simplepoint-plugin-registry`）声明 6 类扩展贡献：

| 扩展点 | 发票插件贡献标识 | 能力与使用方式 |
| --- | --- | --- |
| **EP-01 表单组件** | `field.invoice@1` | 可拖入任意低代码表单主表或明细表；支持直接上传/票夹选票/跨人共享选票/行级或金额分拆/自动金额回填 |
| **EP-02 生命周期钩子** | `invoice.reserve_allocations`（`SYNC_GUARD`）<br/>`invoice.consume_allocations`（`ASYNC_ACTION`）<br/>`invoice.release_allocations`（`ASYNC_ACTION`）<br/>`invoice.pre_payment_reverify`（`SYNC_GUARD`） | 提交时同步行锁预占额度、审批通过核销、驳回/撤回释放、付款节点前自动复验防红冲 |
| **EP-03 门户卡片** | `invoice.my_wallet@1`（我的票夹快捷卡）<br/>`invoice.risk_alerts@1`（财务风险预警卡） | 员工首页一键传票/查看待报销余额；财务首页实时看到待处理红冲/作废与异常票数 |
| **EP-04 驾驶舱数据源** | `invoice.tax_summary@1`（进项税额与抵扣分布）<br/>`invoice.compliance_metrics@1`（验真率/合规率/复用统计） | 直接编排进现有《全面预算与财务闭环分析驾驶舱》，支持点击钻取到企业收票池与风险中心 |
| **EP-06 通道 Provider** | `invoice.ocr`（票据识别通道）<br/>`invoice.verification`（税局真伪查验通道） | 复用统一通道配置范式，支持平台/租户双层配置、唯一默认、编码指定路由与连通性测试 |
| **EP-08 AI / MCP 工具** | `invoice.wallet.query`、`invoice.dedup.check`、`invoice.allocation.trace` | 遵守当前用户 RBAC 的只读查询工具，支持 AI 助手帮员工查剩多少未报销发票、帮财务查整票去向 |

### 1.1 发票插件的卸载影响预检与降级保护
当租户管理员在【插件中心】点击卸载“发票管理”插件时：
1. **强阻塞检查**：若当前租户存在 `allocation_status = 'RESERVED'`（尚在审批流中预占）的发票分摊记录，阻断卸载并列出在途单据清单，提示先完成审批或撤回后再卸载；
2. **优雅降级**：无在途预占时执行正式下线撤权（`resource.offline.requested.v1`），自动取消定时复验任务；历史已提交报销单/付款单中的 `field.invoice@1` 值因为保存了标准 `fallbackSummary` 快照，在列表、详情、打印抽屉与审批记录中仍清晰显示 *「数电专票 `2444...8912` · 含税 ¥636.00（不含税 ¥600.00 + 税 ¥36.00）· 已核销」*，**完全不影响财务查账与审计**。

---

## 二、`field.invoice@1` 低代码桥接组件契约

### 2.1 存储值 JSON 结构（持久化于表单 `JSON` 列，含自包含只读快照）

为保证“表单运行态列表快、打印不串库、插件卸载后历史仍可读”，组件存储在业务单据中的 JSON 同时保存**权威关联 ID**与**不可变摘要快照**：

```json
{
  "schemaVersion": 1,
  "allocations": [
    {
      "allocationId": "8f2b...c104",
      "invoiceId": "3a91...0d22",
      "invoiceLineId": "6c44...91ef",
      "splitMode": "BY_LINE",
      "allocatedGross": "636.00",
      "allocatedNet": "600.00",
      "allocatedTax": "36.00",
      "taxDeductible": true,
      "deductibleTaxAmount": "36.00",
      "budgetBasis": "EXCL_DEDUCTIBLE_TAX",
      "expenseBookAmount": "600.00",
      "snapshot": {
        "invoiceNo": "24442000000012345678",
        "invoiceCategory": "DIGITAL_VAT_SPECIAL",
        "sellerName": "深圳某某大酒店有限公司",
        "issueDate": "2026-12-15",
        "goodsSummary": "*住宿服务*标准间住宿费",
        "verifyStatus": "VERIFIED",
        "totalAmount": "1060.00",
        "sharedMultiClaim": true
      }
    }
  ],
  "totals": {
    "count": 1,
    "grossTotal": "636.00",
    "netTotal": "600.00",
    "taxTotal": "36.00",
    "deductibleTaxTotal": "36.00",
    "expenseBookTotal": "600.00"
  }
}
```

### 2.2 表单设计器配置项（极简化设计，避免复杂配置负担）

在 `FormDesigner` 中，`field.invoice@1` 注册独立属性标签页（`key: 'invoice'`，`icon: 'FileTextOutlined'`）：

- **基础配置（默认展开，仅 3 项，开箱即有合理默认值）**：
  1. **允许一票拆报/复用**（`allowPartialSplit`，默认 `true`）；
  2. **自动回填目标字段**（下拉选择同表/同行字段，按需绑定，均可选）：
     - 报销/支付含税金额字段（绑定 `totals.grossTotal`）；
     - 费用/预算核算金额字段（绑定 `totals.expenseBookTotal`，自动随租户含税/不含税口径联动）；
     - 可抵扣进项税额字段（绑定 `totals.deductibleTaxTotal`）；
  3. **多票模式**（`allowMultiple`，默认 `true`，支持一行或一单关联多张发票）。
- **高级配置（默认折叠，仅特殊表单需要时展开）**：
  - `budgetBasisOverride`：`INHERIT_TENANT`（默认继承租户配置）/ `GROSS` / `EXCL_DEDUCTIBLE_TAX`；
  - `requireVerifiedOverride`：`INHERIT_TENANT` / `WARN` / `BLOCK`；
  - `allowedCategories`：限定允许票种（例如差旅交通明细行可仅限高铁/机票/打车/住宿票）；
  - `allowCrossUserShared`：是否允许选用同事共享或企业公共池发票（默认继承租户设置）。

---

## 三、与现有财务低代码单据的无缝联动方案

基于当前已落地的全面预算与财务闭环（见 [20261216-finance-complete-closure.md](../verification/20261216-finance-complete-closure.md) 与 [`scripts/business/finance-complete/`](../../scripts/business/finance-complete/)），发票插件按**最小改动原则**接入 5 类现有财务单据：

```mermaid
flowchart LR
    INV["发票管理插件<br/>(票夹 / 验真 / 查重 / 分摊账本)"]

    INV -->|"明细行挂载 field.invoice@1<br/>支持多科目合开拆票 & 跨人复用"| EXP["fin_expense_claims<br/>费用报销单"]
    INV -->|"主表/明细挂载 field.invoice@1<br/>支持大额专票分期付款核销"| PAY["fin_payment_requests<br/>对公付款申请单"]
    INV -->|"主表挂载 field.invoice@1<br/>月度对账三单+发票四流校验"| STMT["fin_supplier_statements<br/>供应商月度对账单"]

    EXP -->|"expenseBookAmount<br/>按租户口径(含税/不含税)"| BDG["fin_budget_ledgers<br/>预算执行台账"]
    PAY -->|"付款前复验防红冲"| BDG
    EXP & PAY -->|"含税/不含税/可抵扣进项税明细"| GL["fin_gl_vouchers<br/>总账记账凭证草稿"]
    INV -->|"当期可抵扣进项税汇总"| TAX["fin_tax_filings<br/>税务申报与缴税台账"]
```

### 3.1 各财务单据具体联动细节

| 现有财务单据 | 表单增量改动（利用现有非破坏性子表演进能力） | 业务闭环价值 |
| --- | --- | --- |
| **`fin_expense_claims`<br/>费用报销单** | 在 `expenseItems` 明细表追加 `invoiceBinding`（`field.invoice@1`）、`netAmount`、`deductibleTaxAmount`、`budgetChargeAmount`；提交触发 `SYNC_GUARD` 预占发票，审批 `APPROVED` 核销、`REJECTED`/`WITHDRAWN` 释放 | 彻底解决“一张酒店/电商/综合专票同时含多个科目，分别挂不同预算台账或提交不同报销流程”的难题；报销明细同时按租户口径精确扣减 `fin_budget_ledgers` |
| **`fin_payment_requests`<br/>对公付款申请单** | 追加 `invoiceBinding`（`field.invoice@1`，默认支持企业收票池选票与大额专票分期核销）；付款审批前自动执行 `PRE_PAYMENT` 复验 | 一张 10 万元供应商采购专票可拆给 30% 首付、50% 验收款、20% 尾款三条付款流按比例核销；出款前若发票被红冲自动硬拦截 |
| **`fin_supplier_statements`<br/>供应商月度对账单** | 追加 `invoiceBinding` 关联当月供应商进项专票集合，通过计算公式校验“对账总额 vs 关联发票总额差异” | 实现“订单—入库—对账—发票—付款”完整四流核对 |
| **`fin_gl_vouchers`<br/>总账记账凭证** | 报销/付款终审生成凭证草稿时，自动拆出分录：<br/>• 借：对应费用科目（`allocated_net` 或不可抵扣 `allocated_gross`）<br/>• 借：应交税费—应交增值税（进项税额）（`deductible_tax_amount`）<br/>• 贷：银行存款 / 应付账款 / 其他应收款（`allocated_gross`） | 借贷自动精准平衡，彻底消除财务手工拆分进项税与尾差调整工作量 |
| **`fin_tax_filings`<br/>税务申报台账** | 提供一键引用当期已验真可抵扣进项税汇总数据（通过驾驶舱/统计接口拉取） | 增值税进项抵扣有据可查，贯通税务闭环 |

### 3.2 财务驾驶舱新增 4 个核心指标组件
借助 `EP-04 AnalyticsDataSourceContributor`，向现有《全面预算与财务闭环分析驾驶舱》无缝追加：
1. **本月可抵扣进项税总额（KPI）**：汇总当期 `VERIFIED` 且 `tax_deductible = true` 的可抵扣税额；
2. **发票真伪查验率 & 合规通过率（GAUGE）**：实时监控全租户票据合规健康度；
3. **跨流程复用发票与分摊占比（BREAKDOWN）**：按费用科目/部门展示进项发票归集分布；
4. **待处理高风险发票预警台账（ALERT_LIST）**：展示红冲/作废/抬头异常/疑似重复工单，点击直接钻取至发票风险中心。

---

## 四、移动端全链路体验设计（`open-simplepoint-mobile`）

员工日常 80% 的差旅、打车、餐饮和零星办公报销发生在手机上，移动端设计同样以 **“省心、极速、少点击”** 为首要标准：

### 4.1 架构对齐（遵守移动端仓库规范）
- **单一事实源**：在 `open-simplepoint-mobile/shared`（KMP）新增 `InvoiceStore`、`InvoiceApi` 与 `InvoiceModels`，Android（Jetpack Compose）与 iOS（SwiftUI）仅负责原生界面交互；
- **动态能力开关**：仅当 `MobileDiscoveryDocument.capabilities` 声明当前租户已启用 `invoice` 插件时，展示「我的票夹」入口与 `field.invoice@1` 原生选择器；卸载插件后自动隐藏入口并保持历史单据摘要可读；
- **安全与作用域隔离**：切换租户、角色、服务器或登出时立即 `clearForScopeChange()`；绝不在本地未加密缓存中持久化任何敏感票据字段或被 `FieldScope` 隐藏/脱敏的值。

### 4.2 核心移动端交互路径
1. **4 种极速收票入口**：
   - **拍一张 / 连拍混贴**：调用系统相机或相册多选，支持一次拍多张纸质票自动拆票；
   - **导入电子发票文件**：支持从手机文件系统及微信/钉钉/邮件“用其他应用打开”直接导入 `.pdf` / `.ofd` / `.xml`（零成本 L1 毫秒级解析）；
   - **扫二维码录票**：扫描发票左上角国税二维码直接提取查验要素并触发验真回填；
   - **企业/同事共享**：直接接收同事分享来的合开发票，进入「他人共享」页签随时选用。
2. **报销单内极简选票与分拆**：
   - 表单内点击 `field.invoice` 区域 → 底部弹出票夹选择器（带滚动分页自动加载，3 个页签：「我的票夹」「同事共享」「企业收票池」）；
   - 单选或多选勾选即自动汇总；若某张票有多个商品明细或只想报部分金额，点该卡片右侧 **「拆票」** 展开行勾选 / 金额输入框，实时显示剩余可用额度与本次计入费用金额；
   - 离线草稿保存仅存安全的已选 `invoiceId` 与分配金额草稿，重新联网提交时由服务端执行同步行锁预占与实时验真校验。

---

## 五、分阶段实施路线图与验收矩阵

为控制交付风险，建议按 **3 个可独立验收的里程碑** 推进实施：

### 阶段规划

| 阶段 | 交付内容 | 独立验收里程碑 |
| --- | --- | --- |
| **Phase 1<br/>公共插件底座 + 发票核心闭环 MVP** | 1. 落地 `simplepoint-plugin-registry`（控制面表、`.sppkg` 校验、租户一键装卸与优雅降级、复合组件注册表、同步/异步钩子协议）<br/>2. 落地 `simplepoint-plugin-invoice` 核心（10 张 `simpoint_inv_*` 表与迁移、L1 原生 XML/OFD/PDF 解析、四级查重、内置沙箱验真、三层分摊账本 + 同步行锁 + 尾差归口 + 跨人共享 + 双预算口径）<br/>3. 前端 `simplepoint-invoice`（我的票夹/收票池/设置页 + `field.invoice@1` 组件）<br/>4. 挂载到现有费用报销单与对公付款单 | 无任何第三方付费 Key 即可端到端跑通：一键装卸插件 → 传数电 XML/OFD/PDF → 合开专票按行分拆到 2 条不同审批流 + 跨人共享 → 并发防超领 + 尾差归口 1 分不差 + 驳回释放 |
| **Phase 2<br/>多通道 OCR/验真、风控复验与门户/驾驶舱** | 1. 落地 `InvoiceOcrProvider` / `InvoiceVerificationProvider` 多通道管理台 + 通用 HTTP Webhook 适配器 + 平台 AI 视觉兜底识别<br/>2. 落地付款前复验与 `db-scheduler` 定时红冲巡检 + 风险预警中心<br/>3. 落地门户扩展卡片与驾驶舱扩展数据源（接入财务驾驶舱）<br/>4. 增强报销/付款审批自动生成含进项税分录的总账凭证草稿 | 真实/模拟红冲阻断在途审批并派发已入账风险工单；通道热切换与连通性测试通过；门户与财务驾驶舱实时呈现发票与进项税指标；凭证借贷精准平衡 |
| **Phase 3<br/>移动端闭环与生态扩展升级** | 1. `open-simplepoint-mobile` 补齐 KMP `InvoiceStore` 与 Android/iOS 票夹、拍照/PDF·OFD·XML 导入、选票拆票与一键分享<br/>2. 公共插件平台升级支持 Tier 2 远程热插拔插件（SEP v1）与 Tier 3 低代码自定义扩展包设计器 | 手机端完成收票 → 分享 → 跨流程拆报全闭环；验证第三方/租户自定义低代码扩展的在线安装与安全卸载 |

### 关键端到端验收场景清单（后续研发落地必测项）

| 编号 | 验收场景 | 预期结果（服务端强断言） |
| :---: | --- | --- |
| **V01** | 插件一键安装、停用与卸载降级 | 租户一键安装后菜单与 `field.invoice@1` 立即生效；存在在途预占时阻断卸载；清零在途后卸载成功，权限立即撤销，历史报销单以只读快照正常展示无报错 |
| **V02** | 数电票 XML / OFD / PDF L1 零成本解析 | 零外部 OCR 依赖下正确提取 20 位票号、购销方、价税三元组及全部多税率商品明细行 |
| **V03** | 四级查重与智能引导 | 同一数电票二次上传被唯一索引拦截，本人重复上传智能引导复用剩余额度，他人未授权上传脱敏阻断；同图定额票被 SHA-256 拦截，重拍同额小票触发软预警 |
| **V04** | 合开专票多科目分走不同审批流 + 跨人共享 | ¥1,060 酒店专票（6% 住宿可抵扣 ¥636 + 6% 餐饮不可抵扣 ¥424）由张三报差旅、共享给李四报招待，各自预算按口径精确扣减、总账凭证进项税与费用分录一分不差 |
| **V05** | 三流程平摊尾差归口与驳回释放 | ¥100.00（13%，净额 88.50，税 11.50）按 33.33 / 33.33 / 33.34 分拆后累计绝对守恒；其中一单驳回后精确释放对应三元组且不误伤其余两单 |
| **V06** | 并发提交防双花压测 | 2 个并发请求同时申领同一张 ¥1,060 发票的 ¥636 与 ¥600，同步行锁严格保证仅 1 笔成功、另 1 笔返回 HTTP `409 INVOICE_QUOTA_EXCEEDED` |
| **V07** | 先报销后红冲/作废复验联防 | 沙箱/真实复验返回 `RED_FLUSHED` 时，立即冻结剩余额度、阻断在途审批单，并为已核销单据生成高危风险工单与站内通知 |
| **V08** | 双模式预算扣减口径切换 | 同一张可抵扣专票在 `GROSS` 口径下按含税额扣预算、在 `EXCL_DEDUCTIBLE_TAX` 口径下按不含税额扣预算，付款给员工金额均保持含税实付总额不变 |
