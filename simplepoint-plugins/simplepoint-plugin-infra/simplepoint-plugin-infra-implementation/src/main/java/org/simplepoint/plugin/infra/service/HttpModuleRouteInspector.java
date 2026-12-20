package org.simplepoint.plugin.infra.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.platform.composition.ModuleHttpPlan;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.spi.ServiceRouteInspector;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Layer 2 route inspector exposing local {@link ModuleHttpPlan} module namespaces and active Spring
 * MVC controller endpoints held by the running service.
 */
@Component
class HttpModuleRouteInspector implements ServiceRouteInspector {

  private final @Nullable ModuleHttpPlan httpPlan;
  private final @Nullable RequestMappingHandlerMapping handlerMapping;
  private final @Nullable Environment environment;

  HttpModuleRouteInspector(
      final @Nullable ObjectProvider<ModuleHttpPlan> httpPlanProvider,
      final @Nullable ObjectProvider<RequestMappingHandlerMapping> handlerMappingProvider,
      final @Nullable Environment environment) {
    this.httpPlan = httpPlanProvider == null ? null : httpPlanProvider.getIfAvailable();
    this.handlerMapping =
        handlerMappingProvider == null
            ? null
            : handlerMappingProvider.orderedStream().findFirst().orElse(null);
    this.environment = environment;
  }

  @Override
  public RouteLayer layer() {
    return RouteLayer.HTTP;
  }

  @Override
  public List<ServiceRouteEntryView> inspect(
      final List<ServiceInstanceView> instances,
      final @Nullable String serviceId,
      final @Nullable String keyword) {
    String localApp =
        environment == null
            ? "simplepoint-standalone"
            : environment.getProperty("spring.application.name", "simplepoint-standalone");
    if (serviceId != null && !serviceId.isBlank() && !serviceId.equalsIgnoreCase(localApp)) {
      return List.of();
    }
    Map<String, ServiceRouteEntryView> entries = new LinkedHashMap<>();
    if (httpPlan != null) {
      httpPlan
          .routes()
          .forEach(
              (moduleId, roots) -> {
                for (String root : roots) {
                  entries.put(
                      "MODULE|" + moduleId + "|" + root,
                      new ServiceRouteEntryView(
                          RouteLayer.HTTP,
                          localApp,
                          root,
                          moduleId,
                          "NAMESPACE",
                          "MODULE_HTTP_PLAN",
                          false,
                          0L,
                          0L,
                          0.0,
                          null));
                }
              });
    }
    if (handlerMapping != null) {
      for (Map.Entry<RequestMappingInfo, HandlerMethod> mapping :
          handlerMapping.getHandlerMethods().entrySet()) {
        Set<String> patterns = mapping.getKey().getPatternValues();
        String methods =
            mapping.getKey().getMethodsCondition().getMethods().isEmpty()
                ? "ALL"
                : mapping.getKey().getMethodsCondition().getMethods().stream()
                    .map(RequestMethod::name)
                    .sorted()
                    .collect(Collectors.joining(","));
        String target =
            mapping.getValue().getBeanType().getSimpleName()
                + "#"
                + mapping.getValue().getMethod().getName();
        for (String pattern : patterns) {
          entries.putIfAbsent(
              "MVC|" + methods + "|" + pattern,
              new ServiceRouteEntryView(
                  RouteLayer.HTTP,
                  localApp,
                  pattern,
                  target,
                  methods,
                  "SPRING_MVC",
                  false,
                  0L,
                  0L,
                  0.0,
                  null));
        }
      }
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<ServiceRouteEntryView> out = new ArrayList<>();
    for (ServiceRouteEntryView entry : entries.values()) {
      if (!kw.isEmpty()
          && !entry.routeKey().toLowerCase(Locale.ROOT).contains(kw)
          && !entry.target().toLowerCase(Locale.ROOT).contains(kw)) {
        continue;
      }
      out.add(entry);
    }
    return out;
  }
}
