package org.simplepoint.plugin.common.ui.openapi;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** Transport DTOs for the platform OpenAPI 3.1 contract catalog ({@code /common/openapi/catalog}). */
public final class OpenApiCatalogModels {

  private OpenApiCatalogModels() {}

  /** Bounded summary of one active REST controller group mounted in the current JVM host. */
  @Schema(description = "当前宿主活跃 REST 控制器分组摘要")
  public record OpenApiControllerGroupSummary(
      String service,
      String tag,
      String controller,
      String basePath,
      int endpointCount,
      List<String> methods) {}

  /** Canonical OpenAPI 3.1 service contract entry across SimplePoint platform services. */
  @Schema(description = "平台服务 OpenAPI 3.1 契约目录项")
  public record OpenApiServiceContract(
      String service,
      String title,
      String description,
      String openApiVersion,
      String specPath,
      String swaggerUiPath,
      String routePrefix,
      boolean activeInCurrentHost,
      int endpointCount,
      List<String> tags) {}

  /** Top-level OpenAPI 3.1 platform contract directory and live host controller inspection summary. */
  @Schema(description = "平台 OpenAPI 3.1 契约目录与当前宿主活跃接口摘要")
  public record OpenApiCatalogView(
      String openApiVersion,
      String activeService,
      String activeSpecPath,
      String swaggerUiPath,
      int activeEndpointCount,
      int activeControllerCount,
      List<String> activeTags,
      List<OpenApiControllerGroupSummary> activeGroups,
      List<OpenApiServiceContract> services) {}
}
