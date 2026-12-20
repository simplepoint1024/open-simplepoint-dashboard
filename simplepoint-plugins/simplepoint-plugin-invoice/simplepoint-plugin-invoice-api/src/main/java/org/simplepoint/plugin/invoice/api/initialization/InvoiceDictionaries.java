package org.simplepoint.plugin.invoice.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;
import org.simplepoint.plugin.invoice.api.constants.InvoiceDictionaryCodes;

/** Authoritative domain dictionary metadata for the enterprise invoice module. */
public final class InvoiceDictionaries implements DictionaryDefinitions {

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "invoice",
          "invoice-domain-dictionaries",
          "1",
          340,
          List.of(
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.CATEGORY,
                  "发票类型",
                  "标准化后的票据业务分类",
                  90,
                  List.of(
                      item("DIGITAL_VAT_SPECIAL", "数电专票", "invoice.category.DIGITAL_VAT_SPECIAL", 10),
                      item("DIGITAL_VAT_NORMAL", "数电普票", "invoice.category.DIGITAL_VAT_NORMAL", 20),
                      item("TRAD_VAT_SPECIAL", "增值税专票", "invoice.category.TRAD_VAT_SPECIAL", 30),
                      item("TRAD_VAT_NORMAL", "增值税普票", "invoice.category.TRAD_VAT_NORMAL", 40),
                      item("RAIL", "铁路客票", "invoice.category.RAIL", 50),
                      item("AIR", "航空行程单", "invoice.category.AIR", 60),
                      item("TOLL", "通行费票", "invoice.category.TOLL", 70),
                      item("QUOTA", "定额发票", "invoice.category.QUOTA", 80),
                      item("FISCAL", "财政票据", "invoice.category.FISCAL", 90),
                      item("OTHER", "其他票据", "invoice.category.OTHER", 100))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.USAGE_STATUS,
                  "发票使用状态",
                  "发票额度的占用与核销状态",
                  91,
                  List.of(
                      item("UNUSED", "未使用", "invoice.usage.UNUSED", 10),
                      item("PARTIALLY_USED", "部分使用", "invoice.usage.PARTIALLY_USED", 20),
                      item("FULLY_USED", "已用完", "invoice.usage.FULLY_USED", 30))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.VERIFY_STATUS,
                  "发票查验状态",
                  "税务真伪查验及票面异常状态",
                  92,
                  List.of(
                      item("UNVERIFIED", "未查验", "invoice.verify.UNVERIFIED", 10),
                      item("VERIFIED", "已验真", "invoice.verify.VERIFIED", 20),
                      item("SANDBOX_VERIFIED", "沙箱验真", "invoice.verify.SANDBOX_VERIFIED", 30),
                      item("FAILED", "查验失败", "invoice.verify.FAILED", 40),
                      item("VOIDED", "已作废", "invoice.verify.VOIDED", 50),
                      item("RED_FLUSHED", "已红冲", "invoice.verify.RED_FLUSHED", 60),
                      item(
                          "PARTIAL_RED_FLUSHED",
                          "部分红冲",
                          "invoice.verify.PARTIAL_RED_FLUSHED",
                          70),
                      item("ABNORMAL", "状态异常", "invoice.verify.ABNORMAL", 80))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.OWNERSHIP_SCOPE,
                  "发票归属范围",
                  "发票在租户内的可见性与共享范围",
                  93,
                  List.of(
                      item("PRIVATE", "个人票夹", "invoice.scope.PRIVATE", 10),
                      item("SHARED", "协同共享", "invoice.scope.SHARED", 20),
                      item("ENTERPRISE_POOL", "企业票池", "invoice.scope.ENTERPRISE_POOL", 30))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.TAXPAYER_TYPE,
                  "纳税人资格",
                  "财务核算主体的增值税纳税人分类",
                  94,
                  List.of(
                      item("GENERAL", "一般纳税人", "invoice.taxpayer.GENERAL", 10),
                      item("SMALL_SCALE", "小规模纳税人", "invoice.taxpayer.SMALL_SCALE", 20))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.BUDGET_BASIS,
                  "预算扣减口径",
                  "可抵扣增值税发票的费用与预算口径",
                  95,
                  List.of(
                      item("GROSS", "价税合计", "invoice.budgetBasis.GROSS", 10),
                      item(
                          "EXCL_DEDUCTIBLE_TAX",
                          "剔除可抵扣税额",
                          "invoice.budgetBasis.EXCL_DEDUCTIBLE_TAX",
                          20))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.PROVIDER_SCOPE,
                  "渠道归属层级",
                  "识别与查验渠道配置的管理层级",
                  96,
                  List.of(
                      item("PLATFORM", "平台级", "invoice.providerScope.PLATFORM", 10),
                      item("TENANT", "租户级", "invoice.providerScope.TENANT", 20))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.PROVIDER_CATEGORY,
                  "渠道类别",
                  "发票外部/内置服务渠道的功能类型",
                  97,
                  List.of(
                      item("OCR", "票面识别 (OCR)", "invoice.providerCategory.OCR", 10),
                      item("VERIFICATION", "税务验真", "invoice.providerCategory.VERIFICATION", 20))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.PROVIDER_TYPE,
                  "渠道适配实现",
                  "发票 OCR 与查验 SPI 提供商类型",
                  98,
                  List.of(
                      item(
                          "BUILTIN_LOCAL_OCR",
                          "内置版式/二维码解析",
                          "invoice.providerType.BUILTIN_LOCAL_OCR",
                          10),
                      item(
                          "AI_VISION_OCR",
                          "平台 AI 视觉识别",
                          "invoice.providerType.AI_VISION_OCR",
                          20),
                      item("BAIDU_OCR", "百度智能云 OCR", "invoice.providerType.BAIDU_OCR", 30),
                      item("ALIYUN_OCR", "阿里云 OCR", "invoice.providerType.ALIYUN_OCR", 40),
                      item("TENCENT_OCR", "腾讯云 OCR", "invoice.providerType.TENCENT_OCR", 50),
                      item(
                          "SANDBOX_VERIFY",
                          "沙箱模拟验真",
                          "invoice.providerType.SANDBOX_VERIFY",
                          60),
                      item(
                          "HTTP_TAX_VERIFY",
                          "HTTP 税局/第三方验真",
                          "invoice.providerType.HTTP_TAX_VERIFY",
                          70))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.RISK_TYPE,
                  "风险预警类型",
                  "发票合规与巡检触发的风险工单类别",
                  99,
                  List.of(
                      item("RED_FLUSHED", "已红冲", "invoice.riskType.RED_FLUSHED", 10),
                      item("VOIDED", "已作废", "invoice.riskType.VOIDED", 20),
                      item(
                          "PARTIAL_RED_FLUSHED",
                          "部分红冲",
                          "invoice.riskType.PARTIAL_RED_FLUSHED",
                          30),
                      item(
                          "SUSPECTED_DUPLICATE",
                          "疑似重复报销",
                          "invoice.riskType.SUSPECTED_DUPLICATE",
                          40),
                      item("BUYER_MISMATCH", "抬头不匹配", "invoice.riskType.BUYER_MISMATCH", 50),
                      item("SENSITIVE_GOODS", "敏感商品明细", "invoice.riskType.SENSITIVE_GOODS", 60),
                      item("VERIFY_FAILED", "验真失败", "invoice.riskType.VERIFY_FAILED", 70))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.RISK_SEVERITY,
                  "风险严重级别",
                  "发票风险预警工单的严重程度",
                  100,
                  List.of(
                      item("HIGH", "高风险", "invoice.riskSeverity.HIGH", 10),
                      item("MEDIUM", "中风险", "invoice.riskSeverity.MEDIUM", 20),
                      item("LOW", "低风险", "invoice.riskSeverity.LOW", 30))),
              new DictionaryDeclaration(
                  InvoiceDictionaryCodes.RISK_STATUS,
                  "风险工单状态",
                  "发票风险预警工单的处理状态",
                  101,
                  List.of(
                      item("OPEN", "待处理", "invoice.riskStatus.OPEN", 10),
                      item("ACKNOWLEDGED", "已确认", "invoice.riskStatus.ACKNOWLEDGED", 20),
                      item("RESOLVED", "已解决", "invoice.riskStatus.RESOLVED", 30)))));

  /** Public metadata constructor for module planning. */
  public InvoiceDictionaries() {}

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, name, sort);
  }
}
