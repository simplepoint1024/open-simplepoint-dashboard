package org.simplepoint.plugin.infra.api.spi;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.RouteLayer;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceInstanceView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ServiceRouteEntryView;

/** Extensible SPI inspecting routes held by services across RPC, HTTP, and Gateway layers. */
public interface ServiceRouteInspector {

  /** Route layer inspected by this contributor. */
  RouteLayer layer();

  /** Inspects routes across the discovered service instances. */
  List<ServiceRouteEntryView> inspect(
      List<ServiceInstanceView> instances, @Nullable String serviceId, @Nullable String keyword);
}
