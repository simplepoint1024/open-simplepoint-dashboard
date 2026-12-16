package org.simplepoint.plugin.mail.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional HTTP adapter for Mail APIs; persistence and SMTP orchestration stay in the mail domain. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "mail-http",
    packages = "org.simplepoint.plugin.mail.rest",
    requires = @ModuleDependency(id = "mail"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class MailHttpModule {}
