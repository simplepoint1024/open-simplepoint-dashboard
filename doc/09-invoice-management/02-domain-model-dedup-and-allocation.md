# 发票领域模型、多级查重、多科目合开一票与跨流程复用算账设计

> **文档状态**：架构设计基线（Target Architecture v1）  
> **前置阅读**：[发票管理总体架构与极简用户体验设计](01-overview-and-ux-design.md)

本文档是整个发票子系统的核心工程规范，深入给出**数据表模型（`simpoint_inv_*`）、四级防穿透查重指纹体系、三层分摊账本、价税精确计算与尾差归口算法、双模式预算扣减口径、跨人共享授权控制、同步行锁并发防双花机制以及红冲/作废跨流程联动方案**。

---

## 一、核心领域 ER 模型与表结构规划

所有表归属 `@PlatformModule(id = "invoice")` 独立管理，通过 `@ModuleMigrations` 版本化演进（PostgreSQL / MySQL 双支持），遵循租户隔离（`tenant_id`）、审计字段（`created_by`/`created_at`/`updated_by`/`updated_at`）、逻辑删除（`deleted_at`）与乐观锁（`version`）规范。

```mermaid
erDiagram
    simpoint_inv_entities ||--o{ simpoint_inv_invoices : "matches buyer"
    simpoint_inv_invoices ||--o{ simpoint_inv_invoice_lines : "contains lines"
    simpoint_inv_invoices ||--o{ simpoint_inv_allocations : "allocated to claims"
    simpoint_inv_invoice_lines ||--o{ simpoint_inv_allocations : "optional line link"
    simpoint_inv_allocations ||--o{ simpoint_inv_allocation_events : "audit ledger"
    simpoint_inv_invoices ||--o{ simpoint_inv_share_grants : "shared to users/depts"
    simpoint_inv_invoices ||--o{ simpoint_inv_verifications : "verify history"
    simpoint_inv_invoices ||--o{ simpoint_inv_risk_alerts : "triggers risk"
    simpoint_inv_providers ||--o{ simpoint_inv_verifications : "verified via"

    simpoint_inv_invoices {
        uuid id PK
        varchar tenant_id
        varchar dedup_key "UK with tenant_id"
        varchar invoice_category "DIGITAL_VAT|TRAD_VAT|RAIL|AIR|TOLL|QUOTA|OTHER"
        varchar invoice_no
        varchar invoice_code
        varchar check_code
        date issue_date
        varchar buyer_name
        varchar buyer_tax_no
        varchar seller_name
        varchar seller_tax_no
        decimal total_amount "价税合计(scale=2)"
        decimal amount_excl_tax "不含税总额(scale=2)"
        decimal tax_amount "税额合计(scale=2)"
        decimal reserved_gross "在途预占总额"
        decimal consumed_gross "已核销总额"
        decimal reserved_net "在途预占不含税"
        decimal consumed_net "已核销不含税"
        decimal reserved_tax "在途预占税额"
        decimal consumed_tax "已核销税额"
        varchar usage_status "UNUSED|PARTIALLY_USED|FULLY_USED"
        varchar verify_status "UNVERIFIED|VERIFIED|SANDBOX_VERIFIED|FAILED|VOIDED|RED_FLUSHED"
        varchar owner_user_id
        varchar ownership_scope "PRIVATE|SHARED|ENTERPRISE_POOL"
        uuid storage_object_id
        varchar file_sha256
        bigint version
    }

    simpoint_inv_invoice_lines {
        uuid id PK
        uuid invoice_id FK
        int line_no
        varchar goods_name
        varchar tax_class_code
        decimal tax_rate "0.0000 ~ 0.2500"
        boolean deductible_default
        decimal line_net
        decimal line_tax
        decimal line_gross
        decimal reserved_gross
        decimal consumed_gross
        decimal reserved_net
        decimal consumed_net
        decimal reserved_tax
        decimal consumed_tax
    }

    simpoint_inv_allocations {
        uuid id PK
        varchar tenant_id
        uuid invoice_id FK
        uuid invoice_line_id FK
        varchar idempotency_key "UK with tenant_id"
        varchar split_mode "FULL|BY_LINE|BY_AMOUNT"
        varchar source_app_id
        varchar source_form_id
        varchar source_record_id
        varchar source_detail_row_id
        varchar workflow_instance_id
        varchar claimant_user_id
        varchar expense_subject_code
        varchar budget_ledger_id
        decimal allocated_gross
        decimal allocated_net
        decimal allocated_tax
        boolean tax_deductible
        decimal deductible_tax_amount
        varchar budget_basis "GROSS|EXCL_DEDUCTIBLE_TAX"
        decimal expense_book_amount "实际计入费用/预算口径金额"
        varchar allocation_status "RESERVED|CONSUMED|RELEASED|RISK_FLAGGED"
    }

    simpoint_inv_share_grants {
        uuid id PK
        varchar tenant_id
        uuid invoice_id FK
        varchar grant_target_type "USER|DEPARTMENT|TENANT_POOL"
        varchar grant_target_id
        decimal max_share_gross "NULL表示全部剩余额度"
        varchar grant_status "ACTIVE|REVOKED"
        varchar granted_by
    }
```

### 1.1 全部 10 张核心表清单

| 序号 | 表名 | 核心用途与关键索引 |
| :---: | --- | --- |
| 1 | `simpoint_inv_entities` | 租户核算主体档案（公司法定抬头、纳税人识别号、一般纳税人/小规模纳税人标识、默认预算扣减口径 `GROSS`/`EXCL_DEDUCTIBLE_TAX`） |
| 2 | `simpoint_inv_invoices` | 物理发票唯一主档；核心部分唯一索引 `uk_inv_tenant_dedup (tenant_id, dedup_key) WHERE deleted_at IS NULL AND record_status <> 'DISCARDED'` 与索引 `idx_inv_tenant_sha256 (tenant_id, file_sha256)` |
| 3 | `simpoint_inv_invoice_lines` | 发票商品/服务明细行；索引 `uk_inv_line_no (invoice_id, line_no)`，承载差异化税率与进项抵扣属性 |
| 4 | `simpoint_inv_allocations` | 跨流程/跨科目/跨人分摊占用明细账本；唯一幂等索引 `uk_inv_alloc_idem (tenant_id, idempotency_key)` 与组合查询索引 `(tenant_id, source_record_id)`、`(invoice_id, allocation_status)` |
| 5 | `simpoint_inv_allocation_events` | 不可变账本操作流水（`RESERVE`、`CONSUME`、`RELEASE`、`RED_FLUSH_MARK`、`REVERSAL`），记录前后快照与操作人，永不物理删除 |
| 6 | `simpoint_inv_share_grants` | 跨人/跨部门/企业公共池共享授权记录；唯一索引 `(tenant_id, invoice_id, grant_target_type, grant_target_id)`（活跃态） |
| 7 | `simpoint_inv_verifications` | 验真调用历史与税局/沙箱权威返回报文快照（区分 `INITIAL` 初验与 `PRE_PAYMENT` 复验） |
| 8 | `simpoint_inv_providers` | OCR 与验真服务通道配置（平台级/租户级、编码、唯一默认标记、AES-256-GCM 加密凭据、连通性测试状态） |
| 9 | `simpoint_inv_compliance_rules` | 租户发票合规规则配置（抬头匹配强度、报销时效天数、敏感品名黑名单、大额专票复验阈值、跨人共享开关、预算扣减口径） |
| 10 | `simpoint_inv_risk_alerts` | 异常风险工单（`RED_FLUSHED`、`VOIDED`、`SUSPECTED_DUPLICATE`、`BUYER_MISMATCH`、`SENSITIVE_GOODS`），关联受影响的单据与处理结论 |

---

## 二、四级防穿透查重体系

发票查重必须严格区分两件事：
- **入库查重（Physical Deduplication）**：防止同一张物理发票被重复上传、建立两份档案导致绕过额度管控；
- **业务查重（Quota Deduplication）**：允许同一张物理发票在剩余可用额度 `> 0` 时被多条流程合法复用，但严禁累计占用超出票面总额。

### 2.1 四级唯一指纹规则（按票种自动归一化）

| 级别 | 适用票种 | 归一化 `dedup_key` 规则 | 冲突处理策略 |
| :---: | --- | --- | --- |
| **L1 强唯一** | **数电票（全电专票/普票/电子铁路/电子航空）** | `DIGITAL:{20位发票号码}`（去除空格与前导异常符号） | 数据库唯一索引强拦截；若该票已存在且属于本人或已共享给自己，**智能提示“该票已在票夹中，剩余可用 ¥X，是否直接选用？”**，不生硬报错！ |
| **L1 强唯一** | **传统增值税专票/普票/卷票/机动车/二手车** | `VAT:{10或12位发票代码}:{8位发票号码}` | 同上；若归属他人且未共享，强拦截并脱敏提示“该发票已由同事登记，如需合用请联系持票人发起共享” |
| **L2 票证唯一** | **火车票、航空运输电子客票行程单、高速通行费、财政电子票据** | `RAIL:{电子客票号/取票号+日期+金额}` / `AIR:{13位电子客票号}` / `TOLL:{代码}:{号码}` / `FISCAL:{代码}:{号码}` | 数据库唯一索引强拦截，防重复入库 |
| **L3 原件哈希** | **定额发票、出租车票、海外小票、无标准编号票据** | `FILE_SHA256:{原件二进制SHA256}` | 强拦截完全相同的电子原件/同一张照片重复上传 |
| **L4 特征模糊** | 同一定额票/小票被重复拍照（文件哈希不同） | 检索同租户近 90 天内 `(seller_name/tax_no + issue_date + total_amount)` 相同记录 | 允许入库但自动打标 `SUSPECTED_DUPLICATE` 软预警，在审批页高亮展示疑似原票供财务人工复核 |

> **关键体验优化**：当员工重复上传自己票夹里已有的电子发票（例如上次只报了住宿费，这次又把同一个 PDF 拖进招待报销单）时，系统**不应粗暴报“发票重复禁止上传”**，而是自动识别到已存在主档并展示：*“检测到该发票已在您的票夹中（剩余可用 ¥424.00），已为您自动关联该票据的剩余可用额度”*——既守住了唯一主档底线，又极大降低了用户挫败感！

---

## 三、多科目合开一票、跨流程复用与精确算账模型

### 3.1 两种分拆模式与自动识别策略

一张发票支持以下两种精确分拆模式（可按实际业务共存，且受同一套总额守恒约束保护）：

1. **模式 A：按发票商品明细行认领（`BY_LINE`，有明细行时优先推荐）**
   - 每一条 `inv_invoice_lines` 拥有独立的 `tax_rate` 与 `deductible_default`（是否可抵扣进项税）；
   - 业务单据明细行认领指定 `invoice_line_id` 的全部或部分金额（支持同一明细行被多条流程按金额二次分拆，例如 1000 元住宿行由项目 A、项目 B 各分摊 500 元）；
   - 约束：对任意明细行 `L`，必须同时满足：
     - `L.reserved_gross + L.consumed_gross + Δ_gross <= L.line_gross`
     - 且主档满足 `I.reserved_gross + I.consumed_gross + ∑Δ_gross <= I.total_amount`。
2. **模式 B：按发票总额自定义金额分摊（`BY_AMOUNT`，无明细行或员工仅按金额平摊时兜底）**
   - 仅当该发票尚未发生行级绑定（或针对未绑定明细行的残余额度）时允许使用；
   - **重要互斥规则（防行账与总账冲突）**：同一张发票一旦首次采用 `BY_LINE` 拆分，后续复用必须继续走 `BY_LINE`（除非先释放已有占用）；一旦首次采用 `BY_AMOUNT` 拆分，后续复用继续走 `BY_AMOUNT`。这样保证每张发票内部只有一套清晰可核对的账本维度，绝不出现“行账和总账互相打架”的脏账！

### 3.2 价税三元组精确核算与“尾差归口”算法

所有金额均以 Java `BigDecimal`（`scale = 2`，`RoundingMode.HALF_UP`）精确核算，任何中间计算禁止使用 `double`/`float`。

记目标核算单元（单条明细行 `L` 或整票 `I`）的票面总额为 `(G_total, N_total, T_total)`（满足 `N_total + T_total = G_total`），当前已占+已核销累计为 `(G_used, N_used, T_used)`，则当前剩余可用三元组为：
- `G_rem = G_total - G_used`
- `N_rem = N_total - N_used`
- `T_rem = T_total - T_used`

当新流程申领含税金额 `g`（`0 < g <= G_rem`）时：

```text
if (g.compareTo(G_rem) == 0) {
    // 规则 1：尾差归口（Last-Allocation Tail Adjustment）
    // 恰好用完该行/该票最后剩余额度时，直接承接全部剩余不含税额与税额，确保总账绝对守恒！
    allocated_gross = G_rem
    allocated_net   = N_rem
    allocated_tax   = T_rem
} else if (T_total.signum() == 0) {
    // 规则 2：免税/零税率/普票无税额拆解场景
    allocated_gross = g
    allocated_net   = g
    allocated_tax   = 0.00
} else {
    // 规则 3：按精确比例拆分（优先使用明细行法定税率 tax_rate；整票混税率按 T_total / G_total 有效比例）
    // 中间计算保持 scale=10，最终税额四舍五入至分，不含税额用减法反推保证恒等式 N + T = G
    if (hasExactLineTaxRate) {
        allocated_net = g.divide(1 + tax_rate, 2, HALF_UP)
        allocated_tax = g - allocated_net
    } else {
        allocated_tax = g.multiply(T_total).divide(G_total, 2, HALF_UP)
        allocated_net = g - allocated_tax
    }
    // 边界保护：防止极端舍入导致局部净额或税额超过剩余值
    allocated_net = min(allocated_net, N_rem)
    allocated_tax = g - allocated_net
}
```

### 3.3 可抵扣进项税与双模式预算扣减口径

每个租户在 `simpoint_inv_compliance_rules`（及核算主体 `simpoint_inv_entities`）配置默认预算口径 `budget_basis`（并支持表单组件级按需覆写）：

1. **判断本笔分摊是否可抵扣进项税（`tax_deductible`）**：
   - 同时满足以下条件时为 `true`，否则为 `false`：
     - 核算主体为 **一般纳税人**；
     - 发票类型为 **增值税专用发票（数电专票/传统专票）或法定的旅客运输可抵扣凭证**；
     - 该商品/服务明细行不属于税法不可抵扣类别（如餐饮服务、居民日常服务、娱乐服务、集体福利等默认 `deductible_default = false`，财务审核人可在审单时按法规调整）。
2. **计算进项税额与费用/预算扣减额（`expense_book_amount`）**：
   - `deductible_tax_amount = tax_deductible ? allocated_tax : 0.00`
   - 若 `budget_basis == GROSS`（按价税合计扣预算）：`expense_book_amount = allocated_gross`
   - 若 `budget_basis == EXCL_DEDUCTIBLE_TAX`（可抵扣进项税不占部门费用预算）：
     - `expense_book_amount = allocated_gross - deductible_tax_amount`
     - （即：可抵扣专票用不含税额 `allocated_net` 扣部门预算，进项税单列进税务科目；普票或餐饮等不可抵扣专票自动用含税额 `allocated_gross` 全额扣预算！）

---

### 3.4 三个典型真实场景的完整算账演练

#### 演练 1：酒店合开专票（多科目、可抵扣与不可抵扣混合、分走两条不同流程）
- **原始数电专票**：深圳某大酒店，总额 `¥1,060.00`（不含税 `¥1,000.00` + 税额 `¥60.00`），含 2 条商品明细：
  - 行 1：`*住宿服务*标准间`（6% 专票，**可抵扣**）：净额 `¥600.00` + 税额 `¥36.00` = 含税 `¥636.00`
  - 行 2：`*餐饮服务*晚餐`（6% 专票，**不可抵扣**）：净额 `¥400.00` + 税额 `¥24.00` = 含税 `¥424.00`
- **跨流程分拆结果（一般纳税人，配置 `EXCL_DEDUCTIBLE_TAX` 口径）**：

| 业务流程 | 报销人 | 认领行 | 含税报销额（付款给员工） | 不含税额 | 可抵扣进项税 | 计入部门费用与预算 |
| --- | --- | --- | ---: | ---: | ---: | ---: |
| 流程 A：差旅报销 | 张三 | 行 1（住宿） | ¥636.00 | ¥600.00 | **¥36.00** | **¥600.00**（差旅预算） |
| 流程 B：业务招待报销 | 李四（通过共享） | 行 2（餐饮） | ¥424.00 | ¥400.00 | **¥0.00**（不可抵扣） | **¥424.00**（招待预算） |
| **合计核对** | — | 整票平衡 | **¥1,060.00** | **¥1,000.00** | ¥36.00（+¥24.00转出） | ¥1,024.00 + 进项 ¥36.00 = ¥1,060.00 |

- 若租户切换为 `GROSS` 口径，则两笔预算分别扣减 ¥636.00 与 ¥424.00，**付款给员工的金额始终是实际支付的含税总额 ¥636.00 与 ¥424.00**，总账凭证仍能准确拆分进项税 ¥36.00！

#### 演练 2：三部门平摊 100 元专票（尾差归口 1 分不差）
- **原始数电专票**：办公耗材 13% 专票，含税 `¥100.00`，不含税 `¥88.50`，税额 `¥11.50`。
- 被 3 个项目的报销单依次申领 `¥33.33`、`¥33.33`、`¥33.34`：
  1. 第 1 笔（申领 `33.33`）：`net = 33.33 / 1.13 = 29.50`，`tax = 33.33 - 29.50 = 3.83`（剩余：`gross=66.67, net=59.00, tax=7.67`）
  2. 第 2 笔（申领 `33.33`）：`net = 33.33 / 1.13 = 29.50`，`tax = 33.33 - 29.50 = 3.83`（剩余：`gross=33.34, net=29.50, tax=3.84`）
  3. 第 3 笔（申领 `33.34 == G_rem`，触发**尾差归口**）：直接取 `net = 29.50`，`tax = 3.84`！
- **核对**：`∑net = 29.50 + 29.50 + 29.50 = 88.50`，`∑tax = 3.83 + 3.83 + 3.84 = 11.50`，`∑gross = 100.00`，**完全守恒，零 0.01 元误差**！

#### 演练 3：中途驳回释放 + 再次申领
- 接演练 2，若第 2 笔流程被审批驳回：
  - 系统仅将第 2 笔对应的 `allocation` 置为 `RELEASED`，精确回退 `reserved_gross -= 33.33`、`reserved_net -= 29.50`、`reserved_tax -= 3.83`；
  - 发票状态自动从 `FULLY_USED` 回退为 `PARTIALLY_USED`，释放出的 `¥33.33`（`net=29.50, tax=3.83`）立即重新可供其他单据或重新修改后的流程申领；第 1 笔和第 3 笔完全不受影响。

---

## 四、跨人共享权限与隐私隔离模型

支持**同事间/跨部门合法共享复用同一张发票**，同时严格保护个人票夹隐私：

1. **三类可见作用域（`ownership_scope`）**：
   - `PRIVATE`（默认）：仅持票人本人（`owner_user_id`）及具备企业财务审票权限的角色可见；
   - `SHARED`：持票人显式创建 `simpoint_inv_share_grants` 授权给指定同事（`USER`）或部门（`DEPARTMENT`），可附加可选额度上限 `max_share_gross`；
   - `ENTERPRISE_POOL`：持票人或财务放入企业公共收票池（适合对公采购/行政大额专票），具备相应范围权限的成员均可在剩余额度内认领。
2. **随时撤回与已占保护**：
   - 持票人随时可将某条共享授权置为 `REVOKED`，被授权人立即无法再为**新单据**选用该发票；
   - 但对撤回前**已经提交进入审批（`RESERVED`）或已核销（`CONSUMED`）的历史分摊记录不做破坏性删除**，确保财务流程完整与可追溯。
3. **跨人防穿透校验**：
   - 同步预占接口 `reserve(...)` 必须在服务端重新核验：`actor == owner || hasActiveShareGrant(actor, invoice) || hasEnterprisePoolAccess(actor)`，且若存在个人共享上限，需校验 `该被共享人累计(RESERVED + CONSUMED) + 本次 <= grant.max_share_gross`。

---

## 五、同步行锁并发防双花与红冲级联风控

### 5.1 并发防双花协议（杜绝多流程抢同一张票超领）

```mermaid
sequenceDiagram
    participant F1 as 流程 A (报销 ¥636)
    participant F2 as 流程 B (同时报销 ¥600)
    participant SVC as InvoiceAllocationService (强事务)
    participant DB as PostgreSQL/MySQL

    par 并发提交同一张 ¥1,060 发票
        F1->>SVC: reserve(idemKey=A, invoiceIds=[I1], amount=636)
        F2->>SVC: reserve(idemKey=B, invoiceIds=[I1], amount=600)
    end
    SVC->>DB: BEGIN TX + SELECT * FROM simpoint_inv_invoices WHERE id IN (...) ORDER BY id FOR UPDATE
    Note over SVC,DB: 强制按 invoice_id 字典序加行锁，彻底杜绝多张发票交叉引用死锁！
    DB-->>SVC: 流程 A 优先获得行锁 (available=1060)
    SVC->>DB: 校验 636 <= 1060 通过 → 插入 allocation(RESERVED) + 更新 reserved_gross=636 → COMMIT
    SVC-->>F1: 200 OK (预占成功，剩余 424)
    DB-->>SVC: 流程 B 获得行锁 (读到最新 committed available=424)
    SVC->>SVC: 校验 600 <= 424 失败！
    SVC->>DB: ROLLBACK
    SVC-->>F2: 409 INVOICE_QUOTA_EXCEEDED ("发票剩余可用额度 ¥424.00，不足本次申领 ¥600.00")
```

**关键死锁防御**：若一张报销单同时引用了多张发票 `[I3, I1, I2]`，预占事务内部必须先将 `invoice_id`（以及 `invoice_line_id`）按**稳定字典序升序排序后再执行 `SELECT ... FOR UPDATE`**，从数学上根除 AB-BA 死锁。

### 5.2 占用状态机与红冲/作废跨流程联动

```mermaid
stateDiagram-v2
    [*] --> RESERVED : 业务单据提交 (同步行锁预占 + 幂等键)
    RESERVED --> CONSUMED : 审批通过 (Outbox幂等核销)
    RESERVED --> RELEASED : 审批驳回 / 撤回 / 提交补偿回滚 (Outbox幂等释放)
    RESERVED --> RISK_FLAGGED : 复验发现发票已作废或红冲 (阻断审批/付款)
    CONSUMED --> RISK_FLAGGED : 事后复验发现发票已红冲/作废 (生成财务冲销风险工单)
    RISK_FLAGGED --> RELEASED : 财务确认冲销或退回单据后释放/关闭
```

当两阶段验真或定时复验发现某张已被多个流程复用的发票状态变为 `VOIDED`（作废）或 `RED_FLUSHED`（红冲）时：
1. 立即更新主档 `verify_status` 并冻结所有剩余额度（不再允许任何新单据选用）；
2. 对该票下所有 `RESERVED`（在途审批）的 `allocations` 打标 `RISK_FLAGGED`，推送紧急站内通知给当前审批人与提交人，并在付款/审批节点触发阻断校验；
3. 对该票下已经 `CONSUMED`（已报销入账/已付款）的 `allocations` 生成高优先级 `simpoint_inv_risk_alerts` 风险工单，一键关联全部受影响的报销单/付款单/凭证号，驱动财务执行红字冲销或向供应商追责。
