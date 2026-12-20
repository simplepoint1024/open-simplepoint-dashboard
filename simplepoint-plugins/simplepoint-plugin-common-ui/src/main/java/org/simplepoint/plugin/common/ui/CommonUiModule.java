package org.simplepoint.plugin.common.ui;

import org.simplepoint.core.locale.CacheSimpleMessageSource;
import org.simplepoint.core.locale.I18nMessageService;
import org.simplepoint.core.locale.SimpleMessageSource;
import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.ModulePlan;
import org.simplepoint.platform.composition.ModuleResourceOwner;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.i18n.api.initialization.I18nModuleInitializer;
import org.simplepoint.plugin.rbac.resource.api.initialization.ResourceModuleInitializer;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Complete historical Common resource snapshot, shared UI platform endpoints (global unified
 * search and OpenAPI 3.1 contract catalog), and local permission descriptor providers.
 */
@PlatformModule(
    id = "common-ui",
    packages = "org.simplepoint.plugin.common.ui",
    requires = {
      @ModuleDependency(id = "identity-http"),
      @ModuleDependency(id = "oidc-http"),
      @ModuleDependency(id = "i18n-http"),
      @ModuleDependency(id = "personal-http"),
      @ModuleDependency(id = "attendance-http"),
      @ModuleDependency(id = "contacts-http"),
      @ModuleDependency(id = "portal-http"),
      @ModuleDependency(id = "notification-http"),
      @ModuleDependency(id = "mail-http"),
      @ModuleDependency(id = "settings-http"),
      @ModuleDependency(id = "mobile-release-http"),
      @ModuleDependency(id = "plugin-registry-http"),
      @ModuleDependency(id = "invoice-http"),
      @ModuleDependency(id = "content-http"),
      @ModuleDependency(id = "storage-http")
    },
    consumes = {
      I18nMessageService.class,
      WorkflowAiToolPort.class,
      AiKnowledgeSyncPort.class
    },
    initializers = {
      ResourceModuleInitializer.class,
      I18nModuleInitializer.class,
      ModuleAuthorizationInitializer.class
    })
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@ModuleResourceOwner("common")
@Configuration(proxyBeanMethods = false)
public class CommonUiModule {
  /** Shared UI translations use this module's declared service identity. */
  @Bean
  @ConditionalOnBean(ModulePlan.class)
  public CacheSimpleMessageSource cacheSimpleMessageSource(final I18nMessageService messages) {
    return new CacheSimpleMessageSource(messages);
  }

  /** Retains the platform locale adapter without an unowned RPC client in shared auto-configuration. */
  @Bean
  @Primary
  @ConditionalOnBean(ModulePlan.class)
  public SimpleMessageSource simpleMessageSource(final CacheSimpleMessageSource messages) {
    return new SimpleMessageSource(messages);
  }
}
