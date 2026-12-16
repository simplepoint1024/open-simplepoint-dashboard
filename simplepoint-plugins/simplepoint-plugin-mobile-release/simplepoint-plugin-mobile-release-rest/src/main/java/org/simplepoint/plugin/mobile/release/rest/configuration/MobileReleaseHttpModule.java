package org.simplepoint.plugin.mobile.release.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional HTTP adapter for Mobile Release APIs; domain persistence stays in mobile-release. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "mobile-release-http",
    packages = "org.simplepoint.plugin.mobile.release.rest",
    requires = @ModuleDependency(id = "mobile-release"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class MobileReleaseHttpModule {}
