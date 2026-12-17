package org.simplepoint.plugin.registry.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.registry.api.PluginRegistryException;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;

/**
 * Provides default built-in Tier 1 plugin manifests (such as {@code com.simplepoint.invoice} when
 * not already contributed by an active bean) and identifier/version validation helpers.
 */
final class PluginBuiltInCatalogDefaults {

  static final String BUILTIN_INVOICE_PLUGIN_ID = "com.simplepoint.invoice";

  static final List<String> RESERVED_TENANT_PREFIXES =
      List.of("com.simplepoint.", "invoice.", "platform.", "system.");

  private static final Pattern PLUGIN_ID_PATTERN =
      Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._-]{1,126}$");

  private static final Pattern VERSION_PATTERN =
      Pattern.compile("^[0-9A-Za-z][0-9A-Za-z._+-]{0,62}$");

  private static final Pattern STRICT_SEMVER =
      Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$");

  private PluginBuiltInCatalogDefaults() {}

  /** Builds the canonical default {@code sepp/v1} manifest synced with InvoicePluginRegistryBridge. */
  static PluginManifestSpec defaultInvoiceManifest() {
    LocalizedText nameLoc =
        new LocalizedText(
            "发票管理", "zh-CN", Map.of("zh-CN", "发票管理", "en-US", "Invoice Management"));
    LocalizedText summaryLoc =
        new LocalizedText(
            "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
            "zh-CN",
            Map.of(
                "zh-CN",
                "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
                "en-US",
                "Invoice parsing, 4-tier dedup, 2-stage verification, multi-workflow split & finance integration"));

    List<ExtensionDeclaration> extensions =
        List.of(
            new ExtensionDeclaration(
                ExtensionType.FORM_COMPONENT,
                "field.invoice@1",
                "1",
                "发票选择与拆票组件",
                "支持票夹选票、同事共享复用、按明细行或按金额分拆及自动回填金额",
                "invoice.wallet.view",
                null,
                Map.of(
                    "componentType", "field.invoice",
                    "supportedFieldTypes", List.of("JSON"),
                    "fallbackSummaryField", "totals.grossTotal")),
            new ExtensionDeclaration(
                ExtensionType.FORM_LIFECYCLE_HOOK,
                "invoice.reserve_allocations",
                "1",
                "提交同步行锁预占发票额度",
                "表单提交时同步校验并锁定所选发票可用额度，杜绝并发超领",
                null,
                null,
                Map.of("mode", "SYNC_GUARD", "trigger", "SUBMITTED")),
            new ExtensionDeclaration(
                ExtensionType.FORM_LIFECYCLE_HOOK,
                "invoice.settle_allocations",
                "1",
                "审批终态幂等核销或释放发票额度",
                "审批通过转已核销，驳回或撤回立即释放额度供再次复用",
                null,
                null,
                Map.of(
                    "mode",
                    "ASYNC_ACTION",
                    "triggers",
                    List.of("APPROVED", "REJECTED", "WITHDRAWN"))),
            new ExtensionDeclaration(
                ExtensionType.PORTAL_WIDGET,
                "invoice.my_wallet@1",
                "1",
                "我的票夹",
                "展示个人待报销与共享可用发票余额，一键传票或发起报销",
                "invoice.wallet.view",
                null,
                Map.of("icon", "FileTextOutlined", "defaultSpan", 8)),
            new ExtensionDeclaration(
                ExtensionType.PORTAL_WIDGET,
                "invoice.risk_alerts@1",
                "1",
                "发票风控预警",
                "实时展示红冲、作废、抬头不符与疑似重复待处理风险工单",
                "invoice.risks.view",
                null,
                Map.of("icon", "AlertOutlined", "defaultSpan", 8)),
            new ExtensionDeclaration(
                ExtensionType.ANALYTICS_DATASOURCE,
                "invoice.tax_summary@1",
                "1",
                "进项税额与抵扣汇总",
                "向财务经营驾驶舱提供当期进项价税合计与可抵扣进项税统计",
                "invoice.pool.view",
                null,
                Map.of("drillRoute", "/invoice/pool")),
            new ExtensionDeclaration(
                ExtensionType.ANALYTICS_DATASOURCE,
                "invoice.compliance_metrics@1",
                "1",
                "发票验真率与合规风控指标",
                "向财务经营驾驶舱提供验真通过率、跨流程复用与风险工单指标",
                "invoice.risks.view",
                null,
                Map.of("drillRoute", "/invoice/risks")),
            new ExtensionDeclaration(
                ExtensionType.PROVIDER_CHANNEL,
                "invoice.ocr",
                "1",
                "票据 OCR 识别通道",
                "支持平台与租户双层多通道配置、默认路由与连通性测试",
                "invoice.settings.manage",
                null,
                Map.of("category", "OCR")),
            new ExtensionDeclaration(
                ExtensionType.PROVIDER_CHANNEL,
                "invoice.verification",
                "1",
                "发票真伪查验通道",
                "内置沙箱规则查验，支持热切换百望/诺诺/航信或自定义 HTTP 查验通道",
                "invoice.settings.manage",
                null,
                Map.of("category", "VERIFICATION")));

    return new PluginManifestSpec(
        PluginRegistryModels.SCHEMA_VERSION,
        BUILTIN_INVOICE_PLUGIN_ID,
        "1.0.0",
        PluginTier.NATIVE_COMPOSABLE,
        "发票管理",
        nameLoc,
        "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
        summaryLoc,
        "SimplePoint Official",
        "FileTextOutlined",
        "1.0.0",
        List.of("identity", "storage", "app-form", "workflow"),
        List.of("PLATFORM", "TENANT"),
        "invoice",
        "/common/invoice",
        null,
        "common",
        "/common/mf/mf-manifest.json",
        "1.0.0",
        extensions,
        UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
        PluginRegistryModels.DEFAULT_PURGE_AFTER_DAYS,
        Boolean.TRUE);
  }

  static boolean hasReservedTenantPrefix(final String value) {
    if (value == null || value.isBlank()) {
      return false;
    }
    String lowered = value.trim().toLowerCase(Locale.ROOT);
    for (String prefix : RESERVED_TENANT_PREFIXES) {
      if (lowered.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Ensures a semantic version upgrade progresses strictly forward whenever both the current and
   * target versions follow standard {@code MAJOR.MINOR.PATCH} SemVer syntax.
   */
  static void assertVersionProgression(final String currentVersion, final String targetVersion) {
    if (currentVersion == null || targetVersion == null) {
      return;
    }
    Matcher curr = STRICT_SEMVER.matcher(currentVersion.trim());
    Matcher next = STRICT_SEMVER.matcher(targetVersion.trim());
    if (!curr.matches() || !next.matches()) {
      return;
    }
    int cmp = compareSemver(curr, next);
    if (cmp >= 0) {
      throw new PluginRegistryException(
          409,
          "PLUGIN_VERSION_DOWNGRADE_FORBIDDEN",
          "plugin.error.versionDowngradeForbidden",
          "新版本号必须高于当前已安装版本，禁止回退或覆盖版本");
    }
  }

  private static int compareSemver(final Matcher left, final Matcher right) {
    for (int i = 1; i <= 3; i++) {
      long a = Long.parseLong(left.group(i));
      long b = Long.parseLong(right.group(i));
      if (a != b) {
        return Long.compare(a, b);
      }
    }
    String preA = left.group(4);
    String preB = right.group(4);
    if (preA == null && preB == null) {
      return 0;
    }
    if (preA == null) {
      return 1;
    }
    if (preB == null) {
      return -1;
    }
    return preA.compareTo(preB);
  }

  static String validatePluginId(final String rawPluginId) {
    String normalized = PluginActorAccess.trimToNull(rawPluginId);
    if (normalized == null || !PLUGIN_ID_PATTERN.matcher(normalized).matches()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_ID_INVALID",
          "plugin.error.pluginIdInvalid",
          "插件标识 pluginId 格式非法，仅允许字母、数字、点、下划线和连字符（2~127 字符）");
    }
    return normalized;
  }

  static String validateVersion(final String rawVersion) {
    String normalized = PluginActorAccess.trimToNull(rawVersion);
    if (normalized == null || !VERSION_PATTERN.matcher(normalized).matches()) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_VERSION_INVALID",
          "plugin.error.versionInvalid",
          "插件版本号格式非法");
    }
    return normalized;
  }

  static String requireName(final String rawName) {
    String normalized = PluginActorAccess.trimToNull(rawName);
    if (normalized == null || normalized.length() > 160) {
      throw new PluginRegistryException(
          400,
          "PLUGIN_NAME_INVALID",
          "plugin.error.nameInvalid",
          "插件名称不能为空且长度不能超过 160 个字符");
    }
    return normalized;
  }
}
