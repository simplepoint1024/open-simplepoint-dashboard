package org.simplepoint.plugin.invoice.module;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.springframework.stereotype.Component;

/**
 * Registers the invoice plugin's extension widgets ({@code invoice.my_wallet@1} and
 * {@code invoice.risk_alerts@1}) into the Enterprise Portal widget catalog.
 */
@Component
public class InvoicePortalWidgetContributor implements PortalWidgetContributor {

  /** Portal widget key for the personal and shared invoice wallet quick card. */
  public static final String WIDGET_MY_WALLET = "invoice.my_wallet@1";

  /** Portal widget key for the finance red-flush and anomaly risk alerts card. */
  public static final String WIDGET_RISK_ALERTS = "invoice.risk_alerts@1";

  private static final List<String> TENANT_ONLY_SCOPES = List.of("TENANT");
  private static final List<ClientType> WEB_AND_MOBILE =
      List.of(ClientType.WEB, ClientType.MOBILE);

  private final List<PortalWidgetDefinition> definitions = buildDefinitions();

  @Override
  public List<PortalWidgetDefinition> widgets() {
    return definitions;
  }

  private static List<PortalWidgetDefinition> buildDefinitions() {
    return List.of(
        new PortalWidgetDefinition(
            WIDGET_MY_WALLET,
            "1",
            WidgetCategory.EXTENSION,
            "我的票夹快捷卡",
            zhEn("我的票夹快捷卡", "My Invoice Wallet"),
            "展示个人待报销发票剩余额度、同事共享票据数量，并支持一键上传或跳转票夹",
            zhEn(
                "展示个人待报销发票剩余额度、同事共享票据数量，并支持一键上传或跳转票夹",
                "Shows available reimbursement invoice quota, shared colleague invoices, and quick upload"),
            "FileTextOutlined",
            new WidgetLayoutSpec(8, 220, 10),
            new WidgetMobileSpec(true, 10, MobileDisplayMode.COMPACT),
            mapOf(
                "showSharedCount", mapOf("type", "boolean", "title", "展示同事共享票数"),
                "showQuickUpload", mapOf("type", "boolean", "title", "显示一键上传入口")),
            mapOf("showSharedCount", true, "showQuickUpload", true),
            List.of("invoice.wallet.view"),
            "mf://invoice/PortalWalletWidget",
            WEB_AND_MOBILE,
            TENANT_ONLY_SCOPES,
            true,
            false,
            false),
        new PortalWidgetDefinition(
            WIDGET_RISK_ALERTS,
            "1",
            WidgetCategory.EXTENSION,
            "发票风险预警卡",
            zhEn("发票风险预警卡", "Invoice Risk Alerts"),
            "实时汇聚红冲、作废、抬头不符与疑似重复发票风险工单，点击直接钻取至发票风险中心",
            zhEn(
                "实时汇聚红冲、作废、抬头不符与疑似重复发票风险工单，点击直接钻取至发票风险中心",
                "Surfaces open red-flush, voided, buyer mismatch, and duplicate invoice alerts"),
            "AlertOutlined",
            new WidgetLayoutSpec(8, 240, 11),
            new WidgetMobileSpec(true, 11, MobileDisplayMode.COMPACT),
            mapOf("limit", mapOf("type", "integer", "title", "展示工单条数(1-10)")),
            mapOf("limit", 5),
            List.of("invoice.risks.view"),
            "mf://invoice/PortalRiskAlertsWidget",
            WEB_AND_MOBILE,
            TENANT_ONLY_SCOPES,
            true,
            false,
            false));
  }

  private static LocalizedText zhEn(final String zh, final String en) {
    return new LocalizedText(zh, "zh-CN", Map.of("zh-CN", zh, "en-US", en));
  }

  private static Map<String, Object> mapOf(final Object... keyValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < keyValues.length; i += 2) {
      map.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
    }
    return Map.copyOf(map);
  }
}
