package org.simplepoint.plugin.portal.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional HTTP adapter for Enterprise Portal APIs; business state stays in the portal domain. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "portal-http",
    packages = "org.simplepoint.plugin.portal.rest",
    requires = @ModuleDependency(id = "portal"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class PortalHttpModule {}
