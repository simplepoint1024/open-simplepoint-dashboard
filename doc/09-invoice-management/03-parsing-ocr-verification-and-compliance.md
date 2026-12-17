# 三级识别解析引擎、多通道验真 SPI 与税务合规风控设计

> **文档状态**：架构设计基线（Target Architecture v1）  
> **前置阅读**：  
> - [发票管理总体架构与极简用户体验设计](01-overview-and-ux-design.md)  
> - [发票领域模型、多级查重、多科目合开一票与跨流程复用算账设计](02-domain-model-dedup-and-allocation.md)

针对当前暂无确定第三方付费 API 的实际情况，本文档采用 **“原生零成本能力打底 + 标准 Provider SPI 可插拔 + 内置沙箱全链路可验证 + 平台 AI 视觉降级兜底”** 的工程架构，保证系统第一天即可完整运行，未来采购任意商业服务商只需配置密钥即可无缝切换，零业务代码改造。

---

## 一、三级识别解析流水线（结构化优先，OCR 降级）

中国当前已全面推广数电票，企业收到的电子发票原件（XML / OFD / 电子 PDF）本身就包含权威结构化数据。采用分级流水线可节省 **70%–90%** 的商用 OCR 调用费用，同时把电子票识别准确率推至接近 **100%**。

```mermaid
flowchart TB
    UP["用户上传原件<br/>(XML / OFD / PDF / JPG / PNG / HEIC)"] --> STG["1. 原件落入 ObjectStorage<br/>计算 file_sha256 · 校验大小与 MIME"]
    STG --> L1{"L1 原生结构化解析<br/>(零外部依赖 · 零费用)"}
    L1 -->|"XML / OFD 直接解析成功"| NORM["统一归一化为 ParsedInvoiceDraft<br/>confidence = EXACT (1.0)"]
    L1 -->|"电子 PDF 文本层 + 二维码解析成功"| NORM
    L1 -->|"扫描 PDF / 手机拍照 / 纸质混贴图片"| L2{"租户/平台是否配置了<br/>商用 L2 OCR Provider?"}
    L2 -->|"已配置"| OCR["调用默认/指定 InvoiceOcrProvider<br/>支持多票混贴自动切分返回多条 ParsedInvoiceDraft<br/>confidence = HIGH"]
    L2 -->|"未配置或降级"| L3{"是否开启 L3 平台 AI<br/>视觉模型兜底?"}
    L3 -->|"开启"| AIV["调用 simplepoint-plugin-ai 视觉模型<br/>受控 Prompt 输出严格 JSON<br/>confidence = MEDIUM/LOW (提示人工核对)"]
    L3 -->|"未开启"| MAN["返回原件预览 + 手工快速补录草稿<br/>confidence = MANUAL"]
    OCR --> NORM
    AIV --> NORM
    MAN --> NORM
    NORM --> DEDUP["进入四级查重 → 初次验真 → 合规规则体检 → 入库票夹"]
```

### 1.1 各级解析器职责与技术实现选型

| 层级 | 支持输入 | 关键实现方案 | 提取字段覆盖 |
| --- | --- | --- | --- |
| **L1-A 数电票 XML** | `.xml`（国税数电标准 XML） | 纯 JDK StAX/DOM 安全解析器（强制禁用 XXE / 外部 DTD，单文件上限 `5 MiB`） | **100% 完整**：20 位发票号码、购销方全信息、开票日期、价税三元组、**全部商品明细行及各自税率** |
| **L1-B 电子发票 OFD** | `.ofd`（ZIP 容器含 `Doc_0/Attachs/original_invoice.xml` 或版式语义节点） | 安全 ZIP 读取（防 Zip Slip）+ 内嵌 XML 提取；无内嵌 XML 时解析 OFD 文本节点与二维码 | **接近 100% 完整**（含商品明细行） |
| **L1-C 电子发票 PDF** | `.pdf`（非扫描件） | Apache PDFBox 提取文本层 + ZXing 解码左上角国税二维码（`01,票种,代码,号码,金额,日期,校验码,CRC`） | 票头关键字段 + 常见版式明细行；若仅拿到二维码关键要素，结合验真接口直接回填完整明细行 |
| **L2 商用票据 OCR SPI** | 拍照/扫描件/混贴多票 | `InvoiceOcrProvider` SPI，支持多张票据混贴一张照片自动拆分成多条 `ParsedInvoiceDraft` | 全票种（含火车票/机票/出租车/定额票/过路费/专普票） |
| **L3 平台 AI 视觉兜底** | 拍照/扫描件 | 复用 `simplepoint-plugin-ai` 视觉模型网关，走受控 JSON Schema 提取，并走租户 AI 配额统计 | 自动标黄低置信度字段，引导员工一键核对 |

> **安全解析护栏**：XML 解析必须开启 `FEATURE_SECURE_PROCESSING` 并禁用 `disallow-doctype-decl` 之外的外部实体；PDF/图像渲染限制最大页数（默认 `<= 10` 页）与最大像素尺寸（防解压炸弹 OOM）；所有解析在有界线程池内执行并设置单次超时（默认 `8s`）。

---

## 二、多通道 OCR 与验真 Provider SPI 设计

为贴合平台既有基础设施范式（完全对齐 `simplepoint-plugin-mail` 的多账号配置与 `simplepoint-plugins-storage` 的多驱动 SPI），OCR 与验真均采用 **“统一 SPI + 平台/租户双层通道管理 + 编码路由 + 密文凭据”** 设计。

### 2.1 核心 Java SPI 契约（位于 `simplepoint-plugin-invoice-api`）

```java
/** 可插拔票据 OCR 识别通道 SPI */
public interface InvoiceOcrProvider {
  String providerType(); // 如 "BUILTIN_AI_VISION", "ALIYUN_OCR", "TENCENT_OCR", "BAIDU_OCR", "HTTP_WEBHOOK"

  List<ParsedInvoiceDraft> recognize(InvoiceOcrRequest request, ProviderRuntimeConfig config);

  ProviderHealthCheckResult testConnection(ProviderRuntimeConfig config);
}

/** 可插拔发票真伪查验通道 SPI */
public interface InvoiceVerificationProvider {
  String providerType(); // 如 "BUILTIN_SANDBOX", "BAIWANG", "NUONUO", "AISINO", "HTTP_WEBHOOK"

  InvoiceVerificationOutcome verify(InvoiceVerifyRequest request, ProviderRuntimeConfig config);

  ProviderHealthCheckResult testConnection(ProviderRuntimeConfig config);
}
```

### 2.2 内置开箱通道（无需第三方 Key 即可验证全流程）

1. **`BUILTIN_SANDBOX`（内置沙箱/规则模拟验真通道）**：
   - 安装插件后自动激活，适合开发、演示、端到端自动化测试及暂未采购商用验真接口的初期上线阶段；
   - 执行严格的**本地结构化真伪规则校验**（20 位全电票号规则/地区码、传统 10/12 位代码+8 位号码校验、开票日期合法性、价税算术一致性 `|net + tax - gross| <= 0.01`、校验码格式），并支持按测试约定尾号模拟返回 `NORMAL` / `VOIDED` / `RED_FLUSHED` / `NOT_FOUND`，让整个风控与红冲阻断闭环可 100% 自动化测试！
   - 沙箱验真通过的发票明确标记为 `SANDBOX_VERIFIED`（界面展示柔和蓝色标签「本地核验通过」），与真实税局查验的绿色标签 `VERIFIED`（「税局已验真」）严格区分，**绝不拿沙箱结果冒充税局真伪存证**！
2. **`HTTP_WEBHOOK`（通用自定义 HTTP 通道适配器）**：
   - 允许企业对接自建税控网关或任意尚未内置的第三方 API，通过声明式请求模板 + 响应 JSONPath 映射 + 出口白名单防 SSRF 接入，无需改 Java 代码。
3. **主流商业厂商预留适配器位置**：`ALIYUN_OCR`、`TENCENT_OCR`、`BAIWANG`、`NUONUO`、`AISINO` 等均以独立适配器类注册到 SPI 工厂，后续采购哪家即可启用哪家。

### 2.3 平台级 + 租户级双层通道路由规则

与平台邮件管理保持完全一致的运维心智模型：
- **平台级通道（`scope = PLATFORM`）**：由平台管理员统一采购配置并设为平台默认（例如大型集团或 SaaS 运营方统一接入百望验真供旗下所有租户使用）；
- **租户级通道（`scope = TENANT`）**：独立法人租户可配置自己的 OCR/验真账号并设为租户默认；
- **路由优先级**：显式指定通道 `code` → 当前租户默认通道 → 平台默认通道 → 内置兜底通道（`BUILTIN_SANDBOX` / `L1`）；
- **凭据安全**：所有 `appSecret` / `apiKey` / `privateKey` 通过 `InvoiceCredentialCipher`（AES-256-GCM）密文落库，接口仅返回掩码（如 `ak_****9f2a`），禁止打印至日志或审计报文。

---

## 三、两阶段验真防伪与合规风控引擎

### 3.1 为什么必须“两阶段验真”

企业财务最经典的舞弊漏洞之一是 **“先验真报销，等钱到账或审批中再让开票方红冲/作废发票”**。单次上传验真完全防不住这种行为，因此采用两阶段机制：

1. **阶段 1 · 收票入池初验（`INITIAL`）**：
   - 上传或补录要素齐全后立即触发；
   - 若真实查验通道返回成功，**自动以权威查验报文回填/覆盖 OCR 识别的购销方信息、价税总额与全部商品明细行**（大幅提升准确度），并将原始报文存入 `simpoint_inv_verifications` 作为电子审计凭证。
2. **阶段 2 · 付款/终审前复验 + 定时巡检（`PRE_PAYMENT` / `SCHEDULED_RECHECK`）**：
   - **触发条件可配**（避免过度消耗查验次数）：例如「单张金额 `>= 5,000` 元」或「增值税专用发票」或「距离上次验真超过 `7` 天」时，在财务终审通过前 / 对公付款出款前自动复验一次；
   - **定时复验任务**：通过平台 `scheduler`（`db-scheduler`）对近 60 天内已核销的大额专票按可配频率抽检/全检；
   - **状态漂移联防**：一旦复验发现状态由 `NORMAL` 变为 `VOIDED`（作废）、`RED_FLUSHED`（全额红冲）、`PARTIAL_RED_FLUSHED`（部分红冲）或 `ABNORMAL`（异常/失控），立即按 [02 领域模型文档](02-domain-model-dedup-and-allocation.md#52-占用状态机与红冲作废跨流程联动) 阻断在途审批并向已入账单据派发财务风险工单。

### 3.2 可配置税务合规规则引擎（`simpoint_inv_compliance_rules`）

为不增加管理员负担，安装插件时自动预置一套**中国企业通用默认规则**，每条规则均支持 3 档动作：**`OFF`（关闭）/ `WARN`（软预警，单据高亮提示且允许带说明放行）/ `BLOCK`（硬拦截，服务端禁止提交）**：

| 规则编码 | 检查项 | 默认策略 | 业务价值 |
| --- | --- | :---: | --- |
| `BUYER_NAME_TAX_MATCH` | 购方名称与纳税人识别号是否匹配本租户已登记核算主体 | `BLOCK`（可切 `WARN`） | 防止拿私人发票、抬头写错的发票、关联公司发票混入报销 |
| `REQUIRE_VERIFIED` | 提交报销/付款前是否必须通过真伪查验（区分 `VERIFIED` 与 `SANDBOX_VERIFIED`） | 沙箱期 `WARN` / 生产建议 `BLOCK` | 杜绝假票、错票、已作废票流入财务入账 |
| `ISSUE_DATE_MAX_DAYS` | 开票日期距今最大允许天数（默认 `180` 天）与是否禁止跨会计年度报销 | `WARN`（跨年默认 `WARN`） | 防过期旧票补报与跨期税务成本错配 |
| `SENSITIVE_GOODS_BLOCKLIST` | 商品/服务明细行命中敏感词（默认预置：烟、酒、购物卡、预付卡、高档礼品等，支持租户自定义增删） | `WARN` | 防违规消费与不可税前扣除费用混入普通科目 |
| `REQUIRE_ORIGINAL_ARCHIVE` | 电子发票是否强制留存原始版式文件（XML / OFD / 电子 PDF，仅凭照片报销给预警） | `WARN` | 满足财政部财会〔2020〕6 号电子会计凭证原件归档要求 |
| `PRE_PAYMENT_REVERIFY` | 终审/付款前自动触发复验（默认：专票且金额 `>= 5,000` 元且距上次查验 `>= 7` 天） | `ON`（仅真实通道生效） | 堵住“先报销后红冲/作废”的财务漏洞 |
| `ALLOW_CROSS_USER_SHARE` | 是否允许持票人将发票共享给同事/部门跨流程分摊复用 | `ON` | 满足合开发票由不同员工分别提报不同流程的实际业务需求 |
| `DEFAULT_BUDGET_BASIS` | 费用与预算扣减默认口径（`GROSS` 含税 / `EXCL_DEDUCTIBLE_TAX` 可抵扣专票按不含税） | `GROSS`（一般纳税人可一键切后者） | 精准匹配不同纳税人类型与企业预算管理制度 |

### 3.3 统一合规体检输出契约

每次发票解析入池或提交预检，合规引擎输出统一的 `InvoiceComplianceReport`：
- `overallLevel`：`PASS` / `WARNING` / `BLOCKED`
- `items[]`：每项包含 `ruleCode`、`level`、`messageKey`（多语言国际化键，绝不硬编码英文异常匹配）、简明中文原因说明与修复建议（例如：“购方税号不符：票面为 914403...，当前主体为 911101...，请退回供应商重开”）。
- 前端与移动端直接基于 `InvoiceComplianceReport` 渲染“三色体检卡”，确保所有端规则 100% 由服务端权威裁定，客户端绝不绕过。
