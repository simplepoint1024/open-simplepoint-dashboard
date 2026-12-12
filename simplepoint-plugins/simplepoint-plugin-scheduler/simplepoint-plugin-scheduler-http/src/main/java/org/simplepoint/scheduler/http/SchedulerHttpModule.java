package org.simplepoint.scheduler.http;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.ModuleResourceOwner;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.plugin.i18n.api.initialization.I18nModuleInitializer;
import org.simplepoint.plugin.rbac.resource.api.initialization.ResourceModuleInitializer;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional browser HTTP adapter for the independent unified scheduler center. */
@PlatformModule(
    id = "scheduler-http",
    packages = {"org.simplepoint.scheduler.http", "org.simplepoint.scheduler.rest"},
    requires = @ModuleDependency(id = "scheduler"),
    initializers = {
      ModuleAuthorizationInitializer.class,
      ResourceModuleInitializer.class,
      I18nModuleInitializer.class
    })
@ModuleHttp(namespace = "/scheduler")
@ModuleMigrations(ownsSchema = false)
@ModuleResourceOwner("scheduler")
@Configuration(proxyBeanMethods = false)
public class SchedulerHttpModule {}
