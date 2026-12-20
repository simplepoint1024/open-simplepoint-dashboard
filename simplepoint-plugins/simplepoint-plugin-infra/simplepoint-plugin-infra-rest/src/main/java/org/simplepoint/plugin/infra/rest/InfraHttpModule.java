package org.simplepoint.plugin.infra.rest;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/**
 * Optional HTTP adapter for extensible infrastructure monitoring, 3-layer service route
 * inspection, message queue operations, and configuration center APIs mounted under {@code
 * /auditing/infra/**}.
 */
@PlatformModule(
    id = "infra-http",
    packages = "org.simplepoint.plugin.infra.rest",
    requires = @ModuleDependency(id = "infra"),
    initializers = ModuleAuthorizationInitializer.class)
@ModuleHttp(namespace = "/auditing", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class InfraHttpModule {}
