package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;
import org.simplepoint.plugin.infra.api.spi.ServiceRouteInspector;
import org.springframework.stereotype.Component;

/**
 * Layer 3 route inspector probing read-only Spring Cloud Gateway {@code /actuator/gateway/routes}
 * on discovered gateway/host instances outside any database transaction.
 */
@Component
class GatewayRouteInspector implements ServiceRouteInspector {

  private final InfraHttpClientSupport http;
  private final ObjectMapper mapper = new ObjectMapper();

  GatewayRouteInspector(final InfraHttpClientSupport http) {
    this.http = http;
  }

  @Override
  public RouteLayer layer() {
    return RouteLayer.GATEWAY;
  }

  @Override
  public List<ServiceRouteEntryView> inspect(
      final List<ServiceInstanceView> instances,
      final @Nullable String serviceId,
      final @Nullable String keyword) {
    if (instances == null || instances.isEmpty()) {
      return List.of();
    }
    List<ServiceInstanceView> gatewayCandidates =
        instances.stream()
            .filter(
                i ->
                    "host".equalsIgnoreCase(i.serviceId())
                        || i.serviceId().toLowerCase(Locale.ROOT).contains("gateway"))
            .toList();
    if (gatewayCandidates.isEmpty()) {
      return List.of();
    }
    String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
    List<ServiceRouteEntryView> routes = new ArrayList<>();
    for (ServiceInstanceView gateway : gatewayCandidates) {
      if (serviceId != null && !serviceId.isBlank() && !serviceId.equalsIgnoreCase(gateway.serviceId())) {
        continue;
      }
      var res =
          http.send("GET", gateway.uri() + "/actuator/gateway/routes", null, null, Map.of(), null);
      if (!res.is2xx()) {
        continue;
      }
      try {
        JsonNode array = mapper.readTree(res.body());
        if (array.isArray()) {
          for (JsonNode item : array) {
            String routeId = item.path("route_id").asText("");
            String uri = item.path("uri").asText("");
            String predicate = item.path("predicate").asText("");
            String key = routeId.isEmpty() ? predicate : routeId + " (" + predicate + ")";
            if (!kw.isEmpty()
                && !key.toLowerCase(Locale.ROOT).contains(kw)
                && !uri.toLowerCase(Locale.ROOT).contains(kw)) {
              continue;
            }
            routes.add(
                new ServiceRouteEntryView(
                    RouteLayer.GATEWAY,
                    gateway.serviceId(),
                    key,
                    uri,
                    "FORWARD",
                    "GATEWAY_ACTUATOR",
                    false,
                    0L,
                    0L,
                    0.0,
                    null));
          }
        }
      } catch (Exception ignored) {
        // Ignore gateway probe parse failures gracefully
      }
    }
    return routes;
  }
}
