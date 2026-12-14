package org.simplepoint.plugin.attendance.rest.configuration;

import org.simplepoint.platform.composition.ModuleDependency;
import org.simplepoint.platform.composition.ModuleHttp;
import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.http.servlet.ControllerHttpRoutes;
import org.simplepoint.security.oauth2.resourceserver.composition.ModuleAuthorizationInitializer;
import org.springframework.context.annotation.Configuration;

/** Optional HTTP adapter for attendance APIs; business state stays in the attendance domain. */
@PlatformModule(
    initializers = ModuleAuthorizationInitializer.class,
    id = "attendance-http",
    packages = "org.simplepoint.plugin.attendance.rest",
    requires = @ModuleDependency(id = "attendance"))
@ModuleHttp(namespace = "/common", routes = ControllerHttpRoutes.class)
@ModuleMigrations(ownsSchema = false)
@Configuration(proxyBeanMethods = false)
public class AttendanceHttpModule {}
