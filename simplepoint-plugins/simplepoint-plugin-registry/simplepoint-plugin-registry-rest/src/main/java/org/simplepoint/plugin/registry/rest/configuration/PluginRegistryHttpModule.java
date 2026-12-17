package org.simplepoint.plugin.registry.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/**
 * Optional HTTP adapter for universal plugin control-plane endpoints mounted under {@code
 * /common/plugins/**}; all persistence and lifecycle orchestration stay inside {@code
 * plugin-registry}.
 */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "plugin-registry-http",
    packages = "org.simplepoint.plugin.registry.rest",
    requires = @ModuleDependency(id = "plugin-registry"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class PluginRegistryHttpModule {}
