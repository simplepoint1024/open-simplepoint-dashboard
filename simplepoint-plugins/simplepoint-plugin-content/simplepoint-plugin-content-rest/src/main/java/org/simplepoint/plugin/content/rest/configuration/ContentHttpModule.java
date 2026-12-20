package org.simplepoint.plugin.content.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** HTTP adapter for Enterprise Content Center REST APIs mounted under {@code /common/content/**}. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "content-http",
    packages = "org.simplepoint.plugin.content.rest",
    requires = @ModuleDependency(id = "content"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class ContentHttpModule {}
