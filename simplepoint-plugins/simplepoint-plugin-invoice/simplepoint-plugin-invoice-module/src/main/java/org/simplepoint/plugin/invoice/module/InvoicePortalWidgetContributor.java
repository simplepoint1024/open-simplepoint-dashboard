package org.simplepoint.plugin.invoice.module;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.plugin.portal.api.PortalException;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.AnnotatedPortalWidgetContributor;
import org.simplepoint.plugin.portal.api.declarative.ModulePortalWidgets;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Declaratively registers the invoice plugin's portal widgets ({@code invoice.my_wallet@1} and
 * {@code invoice.risk_alerts@1}) with explicit {@code pluginId = "com.simplepoint.invoice"},
 * scoped authority gating, and JSON Schema-backed config DTOs.
 */
@Component
@ModulePortalWidgets({
  InvoicePortalWidgetContributor.MyWalletWidget.class,
  InvoicePortalWidgetContributor.RiskAlertsWidget.class
})
public class InvoicePortalWidgetContributor extends AnnotatedPortalWidgetContributor {

  /** Logical plugin identifier for the flagship Invoice Management plugin. */
  public static final String PLUGIN_ID = "com.simplepoint.invoice";

  /** Portal widget key for the personal and shared invoice wallet quick card. */
  public static final String WIDGET_MY_WALLET = "invoice.my_wallet@1";

  /** Portal widget key for the finance red-flush and anomaly risk alerts card. */
  public static final String WIDGET_RISK_ALERTS = "invoice.risk_alerts@1";

  /** Creates a standalone contributor (used in unit tests without Spring). */
  public InvoicePortalWidgetContributor() {
    super();
  }

  /** Creates the Spring-managed contributor wired to the global {@link JsonSchemaGenerator}. */
  @Autowired
  public InvoicePortalWidgetContributor(
      final ObjectProvider<JsonSchemaGenerator> schemaGeneratorProvider,
      final ObjectProvider<ObjectMapper> objectMapperProvider) {
    super(
        schemaGeneratorProvider == null ? null : schemaGeneratorProvider.getIfAvailable(),
        objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable());
  }

  /** Config DTO for {@code invoice.my_wallet@1}. */
  public static class MyWalletConfig {
    @Order(0)
    @Schema(title = "展示同事共享票数")
    public boolean showSharedCount = true;

    @Order(1)
    @Schema(title = "显示一键上传入口")
    public boolean showQuickUpload = true;
  }

  /** Declarative spec for {@code invoice.my_wallet@1}. */
  @PortalWidget(
      type = WIDGET_MY_WALLET,
      version = "1",
      category = WidgetCategory.EXTENSION,
      title = "我的票夹快捷卡",
      titleEn = "My Invoice Wallet",
      description = "展示个人待报销发票剩余额度、同事共享票据数量，并支持一键上传或跳转票夹",
      descriptionEn =
          "Shows available reimbursement invoice quota, shared colleague invoices, and quick upload",
      icon = "FileTextOutlined",
      order = 10,
      defaultSpan = 8,
      defaultMinHeight = 220,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      builtin = false,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"invoice.wallet.view"},
      pluginId = PLUGIN_ID,
      remoteComponent = "mf://invoice/PortalWalletWidget",
      dataEndpoint = "/invoice/wallet",
      configClass = MyWalletConfig.class)
  public static final class MyWalletWidget implements PortalWidgetSpec<MyWalletConfig> {}

  /** Config DTO for {@code invoice.risk_alerts@1}. */
  public static class RiskAlertsConfig {
    @Order(0)
    @Schema(title = "展示工单条数(1-10)", minimum = "1", maximum = "10")
    public int limit = 5;
  }

  /** Declarative spec for {@code invoice.risk_alerts@1}. */
  @PortalWidget(
      type = WIDGET_RISK_ALERTS,
      version = "1",
      category = WidgetCategory.EXTENSION,
      title = "发票风险预警卡",
      titleEn = "Invoice Risk Alerts",
      description = "实时汇聚红冲、作废、抬头不符与疑似重复发票风险工单，点击直接钻取至发票风险中心",
      descriptionEn =
          "Surfaces open red-flush, voided, buyer mismatch, and duplicate invoice alerts",
      icon = "AlertOutlined",
      order = 11,
      defaultSpan = 8,
      defaultMinHeight = 240,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      builtin = false,
      defaultRefreshIntervalSeconds = 60,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"invoice.risks.view"},
      pluginId = PLUGIN_ID,
      remoteComponent = "mf://invoice/PortalRiskAlertsWidget",
      dataEndpoint = "/invoice/risks",
      configClass = RiskAlertsConfig.class)
  public static final class RiskAlertsWidget implements PortalWidgetSpec<RiskAlertsConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final RiskAlertsConfig config) {
      Object rawLimit = instance.config().get("limit");
      if (rawLimit instanceof Number number) {
        int limit = number.intValue();
        if (limit < 1 || limit > 10) {
          throw new PortalException(
              400,
              "PORTAL_WIDGET_INVALID_LIMIT",
              "portal.error.widgetInvalidLimit",
              "发票风险预警卡展示条数须在 1 到 10 之间");
        }
      }
    }
  }
}
