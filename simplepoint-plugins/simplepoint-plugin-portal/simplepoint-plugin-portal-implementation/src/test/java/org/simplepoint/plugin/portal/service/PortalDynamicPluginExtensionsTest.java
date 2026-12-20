package org.simplepoint.plugin.portal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;
import org.simplepoint.plugin.portal.api.PortalWidgetContributor;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.ExtensionType;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginExtensionView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginRemoteManifestView;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.PluginTier;
import org.simplepoint.plugin.registry.api.model.PluginRegistryModels.TenantPluginView;
import org.simplepoint.plugin.registry.api.service.PluginRegistryPort;

/** Verifies EP-03 dynamic plugin widget discovery and uninstall gating inside Portal catalog. */
class PortalDynamicPluginExtensionsTest {

  @Test
  void mergesDynamicPluginWidgetsAndHidesInactiveContributedWidgets() {
    AuthorizationContext ctx = tenantContext("tenant-1");
    try (MockedStatic<AuthorizationContextHolder> holder =
        mockStatic(AuthorizationContextHolder.class)) {
      holder.when(AuthorizationContextHolder::getContext).thenReturn(ctx);

      PortalWidgetContributor invoiceContributor =
          () ->
              List.of(
                  new PortalWidgetDefinition(
                      "invoice.my_wallet",
                      "1",
                      WidgetCategory.EXTENSION,
                      "我的票夹",
                      null,
                      "发票快捷入口",
                      null,
                      "FileTextOutlined",
                      new WidgetLayoutSpec(8, null, 0),
                      WidgetMobileSpec.defaults(0),
                      Map.of(),
                      Map.of("pluginId", "com.simplepoint.invoice"),
                      List.of("invoice.wallet.view"),
                      null,
                      List.of(ClientType.WEB, ClientType.MOBILE),
                      List.of("TENANT"),
                      false,
                      false,
                      false));

      PluginRegistryPort activePort =
          stubRegistry(
              true,
              List.of(
                  new PluginExtensionView(
                      "ext-1",
                      "com.acme.crm",
                      "CRM",
                      "1.0.0",
                      PluginTier.REMOTE_SERVICE,
                      ExtensionType.PORTAL_WIDGET,
                      "crm.pipeline@1",
                      "1",
                      "销售漏斗",
                      "第三方扩展卡片",
                      "crm.view",
                      "mf://crm/PipelineWidget",
                      Map.of("icon", "FundOutlined", "defaultSpan", "16"),
                      true)));

      PortalDocumentSupport activeSupport =
          new PortalDocumentSupport(
              List.of(new BuiltinPortalWidgetContributor(), invoiceContributor),
              activePort,
              JsonMapper.builder().findAndAddModules().build());

      Map<String, PortalWidgetDefinition> activeCatalog = activeSupport.indexCatalog();
      assertTrue(activeCatalog.containsKey("invoice.my_wallet"));
      PortalWidgetDefinition dynamicDef = activeCatalog.get("crm.pipeline");
      assertNotNull(dynamicDef);
      assertEquals("销售漏斗", dynamicDef.title());
      assertEquals(16, dynamicDef.defaultLayout().span());
      assertEquals("mf://crm/PipelineWidget", dynamicDef.remoteComponent());

      PluginRegistryPort inactivePort = stubRegistry(false, List.of());
      PortalDocumentSupport inactiveSupport =
          new PortalDocumentSupport(
              List.of(new BuiltinPortalWidgetContributor(), invoiceContributor),
              inactivePort,
              JsonMapper.builder().findAndAddModules().build());

      Map<String, PortalWidgetDefinition> inactiveCatalog = inactiveSupport.indexCatalog();
      assertFalse(inactiveCatalog.containsKey("invoice.my_wallet"));
      assertFalse(inactiveCatalog.containsKey("crm.pipeline"));
    }
  }

  @Test
  void failsClosedWhenRegistryThrowsTransientError() {
    AuthorizationContext ctx = tenantContext("tenant-2");
    try (MockedStatic<AuthorizationContextHolder> holder =
        mockStatic(AuthorizationContextHolder.class)) {
      holder.when(AuthorizationContextHolder::getContext).thenReturn(ctx);

      PortalWidgetContributor invoiceContributor =
          () ->
              List.of(
                  new PortalWidgetDefinition(
                      "invoice.risk_alerts",
                      "1",
                      WidgetCategory.EXTENSION,
                      "风险预警",
                      null,
                      "发票风控",
                      null,
                      "AlertOutlined",
                      new WidgetLayoutSpec(8, null, 0),
                      WidgetMobileSpec.defaults(0),
                      Map.of(),
                      Map.of(),
                      List.of(),
                      null,
                      List.of(ClientType.WEB),
                      List.of("TENANT"),
                      false,
                      false,
                      false,
                      org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch.ALL,
                      "com.simplepoint.invoice",
                      "/invoice/risks",
                      60));

      PluginRegistryPort failingPort =
          new PluginRegistryPort() {
            @Override
            public boolean isPluginActiveForTenant(final String tenantId, final String pluginId) {
              throw new IllegalStateException("registry offline");
            }

            @Override
            public List<PluginExtensionView> listActiveExtensions(
                final String tenantId, final ExtensionType type) {
              throw new IllegalStateException("registry offline");
            }

            @Override
            public List<TenantPluginView> listTenantPlugins(final String tenantId) {
              return List.of();
            }

            @Override
            public List<String> listActivePluginIds(final String tenantId) {
              return List.of();
            }

            @Override
            public List<PluginRemoteManifestView> listActiveFrontendRemotes(
                final String tenantId) {
              return List.of();
            }
          };

      PortalDocumentSupport support =
          new PortalDocumentSupport(
              List.of(invoiceContributor),
              failingPort,
              JsonMapper.builder().findAndAddModules().build());

      assertFalse(
          support.indexCatalog().containsKey("invoice.risk_alerts"),
          "Fail-Closed: transient registry error must hide plugin widgets instead of exposing them");
    }
  }

  @Test
  void deduplicatesVersionedContributorAndPluginExtensionKeysAndClampsDefaultSpan() {
    AuthorizationContext ctx = tenantContext("tenant-3");
    try (MockedStatic<AuthorizationContextHolder> holder =
        mockStatic(AuthorizationContextHolder.class)) {
      holder.when(AuthorizationContextHolder::getContext).thenReturn(ctx);

      PortalWidgetContributor versionedInvoiceContributor =
          () ->
              List.of(
                  new PortalWidgetDefinition(
                      "invoice.my_wallet@1",
                      "1",
                      WidgetCategory.EXTENSION,
                      "我的票夹快捷卡",
                      null,
                      "发票快捷入口",
                      null,
                      "FileTextOutlined",
                      new WidgetLayoutSpec(8, 220, 0),
                      WidgetMobileSpec.defaults(0),
                      Map.of(),
                      Map.of("pluginId", "com.simplepoint.invoice"),
                      List.of("invoice.wallet.view"),
                      null,
                      List.of(ClientType.WEB, ClientType.MOBILE),
                      List.of("TENANT"),
                      true,
                      false,
                      false));

      PluginRegistryPort port =
          stubRegistry(
              true,
              List.of(
                  new PluginExtensionView(
                      "ext-wallet-dup-1",
                      "com.simplepoint.invoice",
                      "发票管理",
                      "1.0.0",
                      PluginTier.NATIVE_COMPOSABLE,
                      ExtensionType.PORTAL_WIDGET,
                      "invoice.my_wallet@1",
                      "1",
                      "重复的票夹卡片",
                      "不应产生重复",
                      "invoice.wallet.view",
                      null,
                      Map.of("defaultSpan", 8),
                      true),
                  new PluginExtensionView(
                      "ext-wallet-dup-2",
                      "com.simplepoint.invoice",
                      "发票管理",
                      "1.0.0",
                      PluginTier.NATIVE_COMPOSABLE,
                      ExtensionType.PORTAL_WIDGET,
                      "invoice.my_wallet",
                      "1",
                      "无版本后缀重复卡片",
                      "不应产生重复",
                      "invoice.wallet.view",
                      null,
                      Map.of("defaultSpan", 8),
                      true),
                  new PluginExtensionView(
                      "ext-span-over",
                      "com.acme.crm",
                      "CRM",
                      "1.0.0",
                      PluginTier.REMOTE_SERVICE,
                      ExtensionType.PORTAL_WIDGET,
                      "crm.oversized@2",
                      "2",
                      "超宽卡片",
                      "测试上限钳位",
                      null,
                      "mf://crm/Oversized",
                      Map.of("defaultSpan", 99),
                      true),
                  new PluginExtensionView(
                      "ext-span-under",
                      "com.acme.crm",
                      "CRM",
                      "1.0.0",
                      PluginTier.REMOTE_SERVICE,
                      ExtensionType.PORTAL_WIDGET,
                      "crm.undersized@1",
                      "1",
                      "负宽卡片",
                      "测试下限钳位",
                      null,
                      "mf://crm/Undersized",
                      Map.of("defaultSpan", -5),
                      true)));

      PortalDocumentSupport support =
          new PortalDocumentSupport(
              List.of(versionedInvoiceContributor),
              port,
              JsonMapper.builder().findAndAddModules().build());

      Map<String, PortalWidgetDefinition> catalog = support.indexCatalog();
      assertEquals(3, catalog.size(), "Versioned and unversioned wallet keys must deduplicate");
      assertTrue(catalog.containsKey("invoice.my_wallet"));
      assertFalse(catalog.containsKey("invoice.my_wallet@1"));
      assertEquals("我的票夹快捷卡", catalog.get("invoice.my_wallet").title());
      assertEquals(
          catalog.get("invoice.my_wallet"),
          PortalDocumentSupport.lookupWidgetDefinition(catalog, "invoice.my_wallet@1"));
      assertEquals(24, catalog.get("crm.oversized").defaultLayout().span());
      assertEquals(4, catalog.get("crm.undersized").defaultLayout().span());
    }
  }

  private static AuthorizationContext tenantContext(final String tenantId) {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("u-1");
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(Map.of("X-Tenant-Id", tenantId));
    return ctx;
  }

  private static PluginRegistryPort stubRegistry(
      final boolean invoiceActive, final List<PluginExtensionView> dynamicExtensions) {
    return new PluginRegistryPort() {
      @Override
      public boolean isPluginActiveForTenant(final String tenantId, final String pluginId) {
        return "com.simplepoint.invoice".equals(pluginId) && invoiceActive;
      }

      @Override
      public List<PluginExtensionView> listActiveExtensions(
          final String tenantId, final ExtensionType type) {
        return dynamicExtensions;
      }

      @Override
      public List<TenantPluginView> listTenantPlugins(final String tenantId) {
        return List.of();
      }

      @Override
      public List<String> listActivePluginIds(final String tenantId) {
        return invoiceActive ? List.of("com.simplepoint.invoice") : List.of();
      }

      @Override
      public List<PluginRemoteManifestView> listActiveFrontendRemotes(final String tenantId) {
        return List.of();
      }
    };
  }
}
