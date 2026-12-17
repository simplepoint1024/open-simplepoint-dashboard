package org.simplepoint.plugin.invoice.module;

import java.util.List;
import java.util.Map;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.invoice.api.service.InvoiceAllocationService;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionDeclaration;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginManifestSpec;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginPreflightItem;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.UninstallPolicyMode;
import org.simplepoint.plugin.registry.api.spi.PluginCatalogContributor;
import org.simplepoint.plugin.registry.api.spi.PluginUninstallGuard;
import org.springframework.stereotype.Component;

/**
 * Registers the flagship Invoice Management plugin with the universal plugin control plane and
 * blocks unsafe uninstallation whenever in-flight {@code RESERVED} invoice allocations exist.
 */
@Component
public class InvoicePluginRegistryBridge implements PluginCatalogContributor, PluginUninstallGuard {

  /** Globally unique plugin identifier declared by the Invoice Management module. */
  public static final String PLUGIN_ID = "com.simplepoint.invoice";

  private final InvoiceAllocationService allocationService;

  /**
   * Creates the invoice-to-registry bridge backed by the local invoice allocation domain service.
   *
   * @param allocationService invoice allocation service for active reservation inspection
   */
  public InvoicePluginRegistryBridge(final InvoiceAllocationService allocationService) {
    this.allocationService = allocationService;
  }

  @Override
  public String pluginId() {
    return PLUGIN_ID;
  }

  @Override
  public PluginManifestSpec manifest() {
    return new PluginManifestSpec(
        PluginRegistryModels.SCHEMA_VERSION,
        PLUGIN_ID,
        "1.0.0",
        PluginTier.NATIVE_COMPOSABLE,
        "发票管理",
        new LocalizedText("发票管理", "zh-CN", Map.of("zh-CN", "发票管理", "en-US", "Invoice Management")),
        "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
        new LocalizedText(
            "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
            "zh-CN",
            Map.of(
                "zh-CN",
                "电子发票识别、四级查重、两阶段验真、多科目合开拆票复用与财务闭环",
                "en-US",
                "Invoice parsing, 4-tier dedup, 2-stage verification, multi-workflow split & finance integration")),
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
                Map.of("mode", "ASYNC_ACTION", "triggers", List.of("APPROVED", "REJECTED", "WITHDRAWN"))),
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
                Map.of("category", "VERIFICATION"))),
        UninstallPolicyMode.ARCHIVE_AND_DEGRADE,
        PluginRegistryModels.DEFAULT_PURGE_AFTER_DAYS,
        true);
  }

  @Override
  public List<PluginPreflightItem> inspectUninstall(final String tenantId) {
    if (tenantId == null || tenantId.isBlank()) {
      return List.of();
    }
    long activeReserved = allocationService.countActiveReservations(tenantId);
    if (activeReserved > 0) {
      return List.of(
          new PluginPreflightItem(
              PluginPreflightItem.SEVERITY_BLOCK,
              "INVOICE_ALLOCATION",
              tenantId,
              "在途审批预占发票",
              "当前租户仍有 " + activeReserved + " 笔审批中预占的发票分摊记录，请先审批完结或撤回相关单据后再卸载发票插件"));
    }
    return List.of(
        new PluginPreflightItem(
            PluginPreflightItem.SEVERITY_INFO,
            "INVOICE_ARCHIVE",
            tenantId,
            "历史凭证只读降级保护",
            "卸载后历史已报销单据中的发票信息将按快照以只读摘要展示，不会影响财务查账与审计留痕"));
  }
}
