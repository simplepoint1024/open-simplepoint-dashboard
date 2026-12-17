package org.simplepoint.plugin.invoice.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/**
 * Optional HTTP adapter for Invoice Management REST APIs mounted under {@code /common/invoice/**};
 * all domain persistence, parsing, locking, and verification orchestration remain inside the
 * {@code invoice} domain module.
 */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "invoice-http",
    packages = "org.simplepoint.plugin.invoice.rest",
    requires = @ModuleDependency(id = "invoice"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class InvoiceHttpModule {}
