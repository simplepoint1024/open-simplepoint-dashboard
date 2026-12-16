package org.simplepoint.plugin.settings.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/**
 * Optional HTTP adapter for System Settings APIs; business state and persistence remain in the
 * {@code settings} domain module.
 */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "settings-http",
    packages = "org.simplepoint.plugin.settings.rest",
    requires = @ModuleDependency(id = "settings"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class SettingsHttpModule {}
