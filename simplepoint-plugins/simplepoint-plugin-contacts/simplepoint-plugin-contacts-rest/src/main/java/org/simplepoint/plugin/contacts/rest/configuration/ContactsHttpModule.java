package org.simplepoint.plugin.contacts.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional HTTP adapter for contacts APIs; business state stays in the contacts domain. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "contacts-http",
    packages = "org.simplepoint.plugin.contacts.rest",
    requires = @ModuleDependency(id = "contacts"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class ContactsHttpModule {}
