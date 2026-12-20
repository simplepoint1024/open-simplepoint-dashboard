package org.simplepoint.plugin.ai.core.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.ai.core.api.constants.AiPaths;
import org.simplepoint.plugin.ai.core.api.service.AiAnalyticsService;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.CostAttributionGroupBy;
import org.simplepoint.plugin.ai.core.api.vo.AiAnalyticsModels.ModelResilienceUpdateRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Scope-isolated AI cost attribution analytics and model circuit-breaker governance endpoints. */
@RestController
@RequestMapping(AiPaths.ANALYTICS)
@Tag(name = "AI成本与路由治理", description = "提供按模型/部门/日期/供应商的费用归因、CSV 导出及模型熔断与降级路由治理")
@Slf4j
public class AiAnalyticsController {

  private static final MediaType TEXT_CSV_UTF8 =
      new MediaType("text", "csv", StandardCharsets.UTF_8);

  private final AiAnalyticsService analyticsService;

  /** Creates the AI analytics and routing governance controller. */
  public AiAnalyticsController(final AiAnalyticsService analyticsService) {
    this.analyticsService = analyticsService;
  }

  /** Returns server-derived capabilities for AI analytics and routing governance. */
  @GetMapping("/capabilities")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.analytics')"
          + " or hasAuthority('ai.workbench.analytics.view')"
          + " or hasAuthority('ai.workbench.billing.view')")
  @Operation(summary = "查询 AI 成本与路由治理操作权限")
  public Response<?> capabilities() {
    return Response.okay(analyticsService.capabilities());
  }

  /** Aggregates AI invocation calls, success rate, latency, tokens, and estimated cost. */
  @GetMapping("/cost-attribution")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.analytics')"
          + " or hasAuthority('ai.workbench.analytics.view')"
          + " or hasAuthority('ai.workbench.billing.view')")
  @Operation(summary = "查询 AI 成本归因与性能汇总")
  public Response<?> costAttribution(
      @RequestParam(name = "days", defaultValue = "30") final int days,
      @RequestParam(name = "groupBy", defaultValue = "MODEL") final String groupBy) {
    try {
      CostAttributionGroupBy dimension = parseGroupBy(groupBy);
      return Response.okay(analyticsService.costAttribution(days, dimension));
    } catch (IllegalArgumentException ex) {
      log.warn("AI cost attribution request rejected: {}", ex.getMessage());
      return error(HttpStatus.BAD_REQUEST, "AI_ANALYTICS_REQUEST_INVALID", "ai.analytics.error.invalidRequest");
    } catch (AccessDeniedException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.error("Unhandled AI cost attribution query failure", ex);
      return error(HttpStatus.INTERNAL_SERVER_ERROR, "AI_ANALYTICS_QUERY_FAILED", "ai.analytics.error.queryFailed");
    }
  }

  /** Exports the cost attribution breakdown as a UTF-8 BOM CSV file with formula neutralization. */
  @GetMapping(value = "/cost-attribution/export", produces = "text/csv;charset=UTF-8")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.analytics')"
          + " or hasAuthority('ai.workbench.analytics.view')"
          + " or hasAuthority('ai.workbench.billing.view')")
  @Operation(summary = "导出 AI 成本归因 CSV 报表")
  public ResponseEntity<?> exportCostAttribution(
      @RequestParam(name = "days", defaultValue = "30") final int days,
      @RequestParam(name = "groupBy", defaultValue = "MODEL") final String groupBy) {
    try {
      CostAttributionGroupBy dimension = parseGroupBy(groupBy);
      String csv = analyticsService.exportCostAttributionCsv(days, dimension);
      String fileName =
          "ai-cost-attribution-"
              + dimension.name().toLowerCase(Locale.ROOT)
              + "-"
              + Math.max(1, days)
              + "d.csv";
      HttpHeaders headers = new HttpHeaders();
      headers.setContentType(TEXT_CSV_UTF8);
      headers.setContentDisposition(ContentDisposition.attachment().filename(fileName).build());
      return ResponseEntity.ok()
          .headers(headers)
          .body(csv.getBytes(StandardCharsets.UTF_8));
    } catch (IllegalArgumentException ex) {
      log.warn("AI cost attribution CSV export rejected: {}", ex.getMessage());
      return ResponseEntity.badRequest()
          .contentType(MediaType.APPLICATION_JSON)
          .body(
              Map.of(
                  "code", "AI_ANALYTICS_REQUEST_INVALID",
                  "errorCode", "AI_ANALYTICS_REQUEST_INVALID",
                  "messageKey", "ai.analytics.error.invalidRequest"));
    } catch (AccessDeniedException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.error("Unhandled AI cost attribution export failure", ex);
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
          .contentType(MediaType.APPLICATION_JSON)
          .body(
              Map.of(
                  "code", "AI_ANALYTICS_EXPORT_FAILED",
                  "errorCode", "AI_ANALYTICS_EXPORT_FAILED",
                  "messageKey", "ai.analytics.error.exportFailed"));
    }
  }

  /** Lists live circuit-breaker telemetry and fallback routing configuration for visible models. */
  @GetMapping("/circuit-health")
  @PreAuthorize(
      "hasRole('Administrator') or hasAuthority('ai.workbench.analytics')"
          + " or hasAuthority('ai.workbench.analytics.view')"
          + " or hasAuthority('ai.workbench.models.view')")
  @Operation(summary = "查询模型熔断器健康状态与降级链配置")
  public Response<?> circuitHealth() {
    try {
      return Response.okay(analyticsService.listCircuitHealth());
    } catch (AccessDeniedException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.error("Unhandled AI circuit health query failure", ex);
      return error(HttpStatus.INTERNAL_SERVER_ERROR, "AI_ANALYTICS_QUERY_FAILED", "ai.analytics.error.queryFailed");
    }
  }

  /** Updates fallback models and circuit-breaker thresholds on one owned model definition. */
  @PutMapping("/circuit-health/{modelId}/resilience")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.models.edit')")
  @Operation(summary = "更新模型降级链与熔断阈值配置")
  public Response<?> updateModelResilience(
      @PathVariable("modelId") final String modelId,
      @RequestBody final ModelResilienceUpdateRequest request) {
    try {
      return Response.okay(analyticsService.updateModelResilience(modelId, request));
    } catch (IllegalArgumentException ex) {
      log.warn("AI model resilience update rejected: {}", ex.getMessage());
      return error(
          HttpStatus.BAD_REQUEST, "AI_ANALYTICS_RESILIENCE_INVALID", "ai.analytics.error.resilienceInvalid");
    } catch (AccessDeniedException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.error("Unhandled AI model resilience update failure", ex);
      return error(
          HttpStatus.INTERNAL_SERVER_ERROR, "AI_ANALYTICS_RESILIENCE_FAILED", "ai.analytics.error.resilienceFailed");
    }
  }

  /** Manually resets a model's circuit breaker back to CLOSED. */
  @PostMapping("/circuit-health/{modelId}/reset")
  @PreAuthorize("hasRole('Administrator') or hasAuthority('ai.workbench.models.edit')")
  @Operation(summary = "手动重置模型熔断器状态")
  public Response<?> resetCircuit(@PathVariable("modelId") final String modelId) {
    try {
      return Response.okay(analyticsService.resetCircuit(modelId));
    } catch (IllegalArgumentException ex) {
      log.warn("AI circuit reset rejected: {}", ex.getMessage());
      return error(
          HttpStatus.BAD_REQUEST, "AI_ANALYTICS_REQUEST_INVALID", "ai.analytics.error.invalidRequest");
    } catch (AccessDeniedException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      log.error("Unhandled AI circuit reset failure", ex);
      return error(
          HttpStatus.INTERNAL_SERVER_ERROR, "AI_ANALYTICS_RESILIENCE_FAILED", "ai.analytics.error.resilienceFailed");
    }
  }

  private static CostAttributionGroupBy parseGroupBy(final String raw) {
    if (raw == null || raw.isBlank()) {
      return CostAttributionGroupBy.MODEL;
    }
    try {
      return CostAttributionGroupBy.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("Unsupported groupBy dimension: " + raw, ex);
    }
  }

  private static Response<Map<String, String>> error(
      final HttpStatus status, final String code, final String messageKey) {
    return Response.of(
        ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("code", code, "errorCode", code, "messageKey", messageKey)));
  }
}
